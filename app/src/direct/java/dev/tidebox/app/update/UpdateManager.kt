package dev.tidebox.app.update

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dev.tidebox.app.AppGraph
import dev.tidebox.app.BuildConfig
import dev.tidebox.app.MainActivity
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.NotPairedException
import dev.tidebox.app.core.Notifications
import dev.tidebox.app.core.parseApiError
import dev.tidebox.app.core.toApiException
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.AppRelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What the updater is doing right now (in this process). */
sealed interface UpdatePhase {
    data object Idle : UpdatePhase
    data object Checking : UpdatePhase
    data class Downloading(val done: Long, val total: Long) : UpdatePhase
    data object Verifying : UpdatePhase

    /** A verified APK of [versionCode] is waiting to be installed. */
    data class Ready(val versionCode: Long) : UpdatePhase

    /** The install session is committed; the system installs (and restarts the app). */
    data object Installing : UpdatePhase

    /** The system asked the user to confirm the install. */
    data object AwaitingConfirmation : UpdatePhase

    /** "Install unknown apps" is not allowed for Tidebox. */
    data object NeedsPermission : UpdatePhase

    data class Failed(val message: String) : UpdatePhase
}

fun createAppUpdates(graph: AppGraph): AppUpdates = UpdateManager(graph)

/** The updater of this build, with all it can do. */
val AppGraph.updater: UpdateManager get() = updates as UpdateManager

/**
 * Over-the-air updates from the paired server (`app_updates`, see the README
 * and docs/mobile-api.md of the server):
 *
 * - [checkIfDue] at start-up (at most every [START_CHECK_INTERVAL_MS]) and
 *   [UpdateCheckWorker] once a day ask `GET /api/v1/app/android/latest`;
 *   a newer version shows the banner and one notification per version.
 * - With "download automatically on Wi-Fi" on, [UpdateDownloadWorker]
 *   downloads it on an unmetered network and, while the app is not in use,
 *   installs it.
 * - [installFromUser] (banner, settings, notification) downloads when
 *   needed and installs right away.
 *
 * Downloads resume with `Range`/`If-Range` into app-private storage and are
 * checked by [ApkVerifier] before a [PackageInstaller] session is opened.
 * On Android 12+ the session asks for no user action: the system skips the
 * prompt when the app updates itself and it has "install unknown apps";
 * otherwise [InstallStatusReceiver] gets STATUS_PENDING_USER_ACTION and the
 * confirmation is shown (directly, or from a notification in the background).
 */
class UpdateManager(private val graph: AppGraph) : AppUpdates {
    private val context = graph.context
    val store = UpdateStore(context)

    private val _phase = MutableStateFlow<UpdatePhase>(UpdatePhase.Idle)
    val phase: StateFlow<UpdatePhase> = _phase.asStateFlow()

    private val _openSettings = MutableStateFlow(false)
    override val openSettings: StateFlow<Boolean> = _openSettings.asStateFlow()
    override fun settingsOpened() {
        _openSettings.value = false
    }

    /** The install confirmation the system handed us, kept until it is shown. */
    @Volatile private var pendingConfirmation: Intent? = null

    private val checkMutex = Mutex()
    private val downloadMutex = Mutex()

    private val workManager get() = WorkManager.getInstance(context)

    init {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(AppUpdates.CHANNEL, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    val installedVersionCode: Long get() = BuildConfig.VERSION_CODE.toLong()

    /** Whether [release] is newer than this app and can be installed on this phone. */
    fun isApplicable(release: AppRelease?): Boolean =
        release != null &&
            release.versionCode > installedVersionCode &&
            release.packageName == context.packageName &&
            Build.VERSION.SDK_INT >= release.minSdk

    /** The release to offer, from the last check (null when none). */
    suspend fun availableRelease(): AppRelease? = store.current().latest?.takeIf { isApplicable(it) }

    override fun handleIntent(activity: Activity, intent: Intent): Boolean {
        when (intent.action) {
            ACTION_SHOW_UPDATES -> _openSettings.value = true
            ACTION_INSTALL_UPDATE -> {
                _openSettings.value = true
                installFromUser()
            }
            ACTION_CONFIRM_UPDATE -> resumeConfirmation(activity)
            else -> return false
        }
        return true
    }

    override fun wipe() {
        File(context.filesDir, AppUpdates.DIR).listFiles()?.forEach { it.deleteRecursively() }
    }

    // ---- checking ----------------------------------------------------------

    /** Daily check in the background (any network). */
    override fun schedule() {
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(AppUpdates.PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** At start-up and when the app comes back: a check when the last one is old enough. */
    override fun checkIfDue() {
        graph.appScope.launch {
            val last = store.current().lastCheckAt
            if (System.currentTimeMillis() - last >= START_CHECK_INTERVAL_MS) check(manual = false)
        }
    }

    /** "Check now" in the settings. */
    fun checkNow() {
        graph.appScope.launch { check(manual = true) }
    }

    /**
     * Ask the server for its newest release and remember the answer. Never
     * throws (failures are stored and shown in the settings).
     */
    suspend fun check(manual: Boolean): CheckResult {
        if (!checkMutex.tryLock()) return store.current().lastResult
        try {
            if (!graph.sessions.isPaired || graph.sessions.revoked.value) return CheckResult.NEVER
            val busy = _phase.value
            val showChecking = busy == UpdatePhase.Idle || busy is UpdatePhase.Failed
            if (showChecking) _phase.value = UpdatePhase.Checking
            try {
                return checkLocked(manual)
            } finally {
                if (_phase.value == UpdatePhase.Checking) _phase.value = UpdatePhase.Idle
            }
        } finally {
            checkMutex.unlock()
        }
    }

    private suspend fun checkLocked(manual: Boolean): CheckResult {
        val now = System.currentTimeMillis()
        try {
            if (!graph.server.state.value.loaded) {
                graph.server.loadCached()
                if (!graph.server.state.value.loaded || manual) runCatching { graph.server.refresh() }
            } else if (manual) {
                runCatching { graph.server.refresh() }
            }
            val server = graph.server.state.value
            if (server.caps == null && !server.legacy) {
                // Capabilities unknown (offline, server down): not the same as "unsupported".
                throw server.lastError ?: IOException("Capabilities not available")
            }
            if (!server.has(Feature.APP_UPDATES)) {
                store.checked(now, CheckResult.UNSUPPORTED, null)
                return CheckResult.UNSUPPORTED
            }
            val response = graph.api().latestAndroidRelease(context.packageName)
            if (!response.isSuccessful) throw response.toApiException()
            // 204: nothing published. A server up to 0.5.0 may still hand out the
            // app from before it changed its id: that is nothing either.
            val latest = if (response.code() == 204) null else response.body()?.takeIf { it.packageName == context.packageName }
            val result = if (isApplicable(latest)) CheckResult.AVAILABLE else CheckResult.CURRENT
            store.checked(now, result, latest)
            if (result == CheckResult.AVAILABLE && latest != null) onAvailable(latest)
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: NotPairedException) {
            return CheckResult.NEVER
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed: ${e.message}")
            store.checkFailed(now, e.userMessage(context))
            return CheckResult.ERROR
        }
    }

    private suspend fun onAvailable(release: AppRelease) {
        if (store.notifiedVersion() < release.versionCode) {
            notifyAvailable(release)
            store.setNotifiedVersion(release.versionCode)
        }
        val ready = readyFile(release) != null
        if (ready) {
            if (_phase.value == UpdatePhase.Idle) _phase.value = UpdatePhase.Ready(release.versionCode)
        } else if (store.current().autoDownloadWifi) {
            enqueueBackgroundDownload()
        }
    }

    /** Background download (and unattended install) on an unmetered network. */
    fun enqueueBackgroundDownload() {
        val request = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniqueWork(AppUpdates.DOWNLOAD_WORK, ExistingWorkPolicy.KEEP, request)
    }

    suspend fun setAutoDownloadWifi(value: Boolean) {
        store.setAutoDownloadWifi(value)
        if (value) {
            if (availableRelease() != null) enqueueBackgroundDownload()
        } else {
            workManager.cancelUniqueWork(AppUpdates.DOWNLOAD_WORK)
        }
    }

    // ---- downloading -------------------------------------------------------

    private fun updatesDir(): File = File(context.filesDir, AppUpdates.DIR).apply { mkdirs() }

    private fun apkFile(release: AppRelease) = File(updatesDir(), "tidebox-${release.versionCode}.apk")

    /** The downloaded and verified APK of [release], or null. */
    suspend fun readyFile(release: AppRelease): File? = withContext(Dispatchers.IO) {
        val apk = apkFile(release)
        val marker = File(apk.path + ".ok")
        if (apk.isFile && apk.length() == release.size && marker.isFile &&
            runCatching { marker.readText() }.getOrNull() == release.sha256.lowercase()
        ) {
            apk
        } else {
            null
        }
    }

    /**
     * Download (resuming a partial file) and verify [release]. Returns the
     * verified APK.
     *
     * @throws VerifyException when the file is not what the manifest promised (it is deleted)
     * @throws IOException / [ApiException] on network or server trouble (a partial file stays)
     */
    suspend fun downloadAndVerify(release: AppRelease): File = downloadMutex.withLock {
        readyFile(release)?.let {
            _phase.value = UpdatePhase.Ready(release.versionCode)
            return@withLock it
        }
        try {
            _phase.value = UpdatePhase.Downloading(0, release.size)
            val apk = download(release)
            _phase.value = UpdatePhase.Verifying
            withContext(Dispatchers.IO) {
                try {
                    ApkVerifier.verify(context, apk, release)
                } catch (e: VerifyException) {
                    apk.delete()
                    throw e
                }
                File(apk.path + ".ok").writeText(release.sha256.lowercase())
            }
            _phase.value = UpdatePhase.Ready(release.versionCode)
            apk
        } catch (e: CancellationException) {
            _phase.value = UpdatePhase.Idle
            throw e
        } catch (e: Exception) {
            _phase.value = UpdatePhase.Failed(failureText(e))
            throw e
        }
    }

    private suspend fun download(release: AppRelease): File = withContext(Dispatchers.IO) {
        val dir = updatesDir()
        val prefix = "tidebox-${release.versionCode}.apk"
        // Older downloads are of no use any more.
        dir.listFiles()?.forEach { if (!it.name.startsWith(prefix)) it.deleteRecursively() }
        val apk = apkFile(release)
        File(apk.path + ".ok").delete()
        if (apk.isFile && apk.length() == release.size) return@withContext apk
        apk.delete()

        val part = File(apk.path + ".part")
        if (part.isFile && part.length() > release.size) part.delete()
        var have = if (part.isFile) part.length() else 0L

        if (have < release.size) {
            val session = graph.sessions.current ?: throw NotPairedException()
            val url = session.absolute(release.apkUrl ?: "/api/v1/app/android/releases/${release.versionCode}/apk")
            val builder = Request.Builder().url(url).get()
            if (have > 0) {
                builder.header("Range", "bytes=$have-")
                // Only while the bytes are still the ones of this release.
                builder.header("If-Range", "\"${release.sha256.lowercase()}\"")
            }
            graph.apiProvider.okHttp.newCall(builder.build()).execute().use { response ->
                if (response.code == 416) {
                    part.delete()
                    throw IOException("The server refused the resume range")
                }
                if (!response.isSuccessful) {
                    throw parseApiError(response.code, runCatching { response.body.string() }.getOrNull(), response.header("Retry-After"))
                }
                val resumed = response.code == 206
                if (resumed && response.header("Content-Range")?.startsWith("bytes $have-") != true) {
                    part.delete()
                    throw IOException("Unexpected Content-Range ${response.header("Content-Range")}")
                }
                if (!resumed) have = 0
                FileOutputStream(part, resumed).use { out ->
                    response.body.byteStream().use { input ->
                        val buf = ByteArray(128 * 1024)
                        var done = have
                        var lastReport = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (done > release.size) throw IOException("More bytes than announced")
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 250) {
                                lastReport = now
                                _phase.value = UpdatePhase.Downloading(done, release.size)
                            }
                        }
                    }
                }
            }
        }
        if (part.length() != release.size) throw IOException("Download incomplete: ${part.length()} of ${release.size} bytes")
        if (!part.renameTo(apk)) throw IOException("Cannot move the download into place")
        apk
    }

    // ---- installing --------------------------------------------------------

    /** Whether the user allowed Tidebox to install apps ("Install unknown apps"). */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** The system screen where the user allows Tidebox to install apps. */
    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())

    /**
     * Banner, settings, notification: download if needed, then install now.
     * Without the install permission the phase becomes [UpdatePhase.NeedsPermission].
     */
    fun installFromUser() {
        graph.appScope.launch {
            dismissNotification()
            var release = availableRelease()
            if (release == null) {
                // E.g. from an old notification: ask the server again.
                check(manual = true)
                release = availableRelease() ?: return@launch
            }
            if (!canInstall()) {
                _phase.value = UpdatePhase.NeedsPermission
                return@launch
            }
            try {
                val apk = downloadAndVerify(release)
                install(apk, release)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update failed: ${e.message}")
                // downloadAndVerify / install set the Failed phase.
            }
        }
    }

    /** Back from the "install unknown apps" screen: carry on when it was allowed. */
    override fun resumeAfterPermission() {
        if (_phase.value == UpdatePhase.NeedsPermission && canInstall()) installFromUser()
    }

    /**
     * Hand a verified APK to the package installer. Unattended when the
     * system allows it (see the class comment), otherwise the system asks.
     */
    suspend fun install(apk: File, release: AppRelease) {
        if (!canInstall()) {
            _phase.value = UpdatePhase.NeedsPermission
            if (!isForeground()) notifyNeedsPermission(release)
            return
        }
        try {
            withContext(Dispatchers.IO) {
                // The file is re-checked right before it is handed over.
                ApkVerifier.verify(context, apk, release)
                commitSession(apk, release)
            }
            store.setInstallError(null)
            _phase.value = UpdatePhase.Installing
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Install failed: ${e.message}")
            if (e is VerifyException) apk.delete()
            val text = failureText(e)
            store.setInstallError(text)
            _phase.value = UpdatePhase.Failed(text)
            if (!isForeground()) notifyFailed(text)
        }
    }

    private fun commitSession(apk: File, release: AppRelease) {
        val installer = context.packageManager.packageInstaller
        // Sessions of an earlier attempt would only hold storage.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // No prompt when the system allows it (app updating itself, targetSdk high
                // enough, UPDATE_PACKAGES_WITHOUT_USER_ACTION declared); otherwise the
                // system still answers STATUS_PENDING_USER_ACTION.
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { input -> input.copyTo(out, 256 * 1024) }
                    session.fsync(out)
                }
                val status = Intent(context, InstallStatusReceiver::class.java)
                    .setAction(InstallStatusReceiver.ACTION)
                    .putExtra(InstallStatusReceiver.EXTRA_VERSION_CODE, release.versionCode)
                    .putExtra(InstallStatusReceiver.EXTRA_VERSION_NAME, release.versionName)
                // Mutable: the installer adds the status extras.
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    status,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }

    /** Called by [InstallStatusReceiver] with the installer's answer. */
    suspend fun onInstallStatus(status: Int, message: String?, confirmation: Intent?, versionName: String) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (confirmation == null) {
                    onInstallFailed(context.getString(R.string.update_failed_generic), versionName)
                    return
                }
                pendingConfirmation = confirmation
                _phase.value = UpdatePhase.AwaitingConfirmation
                if (isForeground()) {
                    try {
                        context.startActivity(Intent(confirmation).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        pendingConfirmation = null
                        return
                    } catch (e: Exception) {
                        Log.w(TAG, "Cannot show the install confirmation: ${e.message}")
                    }
                }
                notifyConfirm(versionName)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                // Usually never seen: the process is replaced before this arrives.
                store.setInstallError(null)
                _phase.value = UpdatePhase.Idle
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                // The user said no (or the confirmation was dismissed): offer it again.
                val release = availableRelease()
                val ready = release?.let { readyFile(it) }
                _phase.value = if (release != null && ready != null) UpdatePhase.Ready(release.versionCode) else UpdatePhase.Idle
            }
            else -> {
                if (status == PackageInstaller.STATUS_FAILURE_INVALID || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
                    withContext(Dispatchers.IO) { File(context.filesDir, AppUpdates.DIR).listFiles()?.forEach { it.delete() } }
                }
                val text = when (status) {
                    PackageInstaller.STATUS_FAILURE_STORAGE -> context.getString(R.string.update_failed_storage)
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                        context.getString(R.string.update_failed_incompatible)
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> context.getString(R.string.update_failed_blocked)
                    else -> context.getString(R.string.update_failed_generic)
                } + (message?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
                onInstallFailed(text, versionName)
            }
        }
    }

    private suspend fun onInstallFailed(text: String, versionName: String) {
        Log.w(TAG, "Install of $versionName failed: $text")
        store.setInstallError(text)
        _phase.value = UpdatePhase.Failed(text)
        if (!isForeground()) notifyFailed(text)
    }

    /**
     * From the "confirm the update" notification: show the system's
     * confirmation, or start over when it was lost with the process.
     */
    private fun resumeConfirmation(activity: Activity) {
        NotificationManagerCompat.from(context).cancel(Notifications.ID_UPDATE)
        val confirmation = pendingConfirmation
        pendingConfirmation = null
        if (confirmation != null) {
            try {
                activity.startActivity(confirmation)
                return
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "Install confirmation gone: ${e.message}")
            } catch (e: SecurityException) {
                Log.w(TAG, "Install confirmation refused: ${e.message}")
            }
        }
        installFromUser()
    }

    /** After the app was replaced by a new version (ACTION_MY_PACKAGE_REPLACED). */
    override suspend fun onPackageReplaced() {
        withContext(Dispatchers.IO) { File(context.filesDir, AppUpdates.DIR).deleteRecursively() }
        store.setInstallError(null)
        _phase.value = UpdatePhase.Idle
        // The last check may still list the version now installed as "available".
        val info = store.current()
        if (info.latest != null && !isApplicable(info.latest)) store.checked(info.lastCheckAt, CheckResult.CURRENT, info.latest)
        notifyInstalled()
        schedule()
    }

    fun isForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    fun failureText(e: Throwable): String = when (e) {
        is VerifyException -> context.getString(
            when (e.failure) {
                VerifyFailure.SIZE, VerifyFailure.CHECKSUM -> R.string.update_verify_checksum
                VerifyFailure.UNREADABLE -> R.string.update_verify_unreadable
                VerifyFailure.PACKAGE -> R.string.update_verify_package
                VerifyFailure.VERSION -> R.string.update_verify_version
                VerifyFailure.SIGNATURE -> R.string.update_verify_signature
            },
        )
        else -> e.userMessage(context)
    }

    // ---- notifications -----------------------------------------------------

    private fun activityIntent(action: String, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun language(): String = context.resources.configuration.locales[0]?.language ?: "en"

    @SuppressLint("MissingPermission")
    private fun post(builder: NotificationCompat.Builder) {
        if (!Notifications.canPost(context)) return
        NotificationManagerCompat.from(context).notify(Notifications.ID_UPDATE, builder.build())
    }

    private fun builder(title: String, text: String) = NotificationCompat.Builder(context, AppUpdates.CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_tidebox)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setAutoCancel(true)

    private fun notifyAvailable(release: AppRelease) {
        val notes = release.notesFor(language()).ifBlank { context.getString(R.string.update_notification_no_notes) }
        post(
            builder(context.getString(R.string.update_available_title, release.versionName), notes)
                .setContentIntent(activityIntent(ACTION_SHOW_UPDATES, 1))
                .addAction(0, context.getString(R.string.update_action_update), activityIntent(ACTION_INSTALL_UPDATE, 2)),
        )
    }

    fun notifyReady(release: AppRelease) {
        post(
            builder(
                context.getString(R.string.update_ready_title, release.versionName),
                context.getString(R.string.update_ready_text),
            ).setContentIntent(activityIntent(ACTION_INSTALL_UPDATE, 2)),
        )
    }

    private fun notifyConfirm(versionName: String) {
        post(
            builder(
                context.getString(R.string.update_confirm_title, versionName),
                context.getString(R.string.update_confirm_text),
            ).setContentIntent(activityIntent(ACTION_CONFIRM_UPDATE, 3)),
        )
    }

    private fun notifyNeedsPermission(release: AppRelease) {
        val pending = PendingIntent.getActivity(
            context,
            4,
            installPermissionIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        post(
            builder(
                context.getString(R.string.update_ready_title, release.versionName),
                context.getString(R.string.update_permission_text),
            ).setContentIntent(pending),
        )
    }

    private fun notifyFailed(text: String) {
        post(
            builder(context.getString(R.string.update_failed_title), text)
                .setContentIntent(activityIntent(ACTION_SHOW_UPDATES, 1)),
        )
    }

    private fun notifyInstalled() {
        post(
            builder(
                context.getString(R.string.update_installed_title, BuildConfig.VERSION_NAME),
                context.getString(R.string.update_installed_text),
            ).setContentIntent(activityIntent(Intent.ACTION_MAIN, 5)),
        )
    }

    /** The user acted on the update (banner, settings): the "available" notification is done. */
    fun dismissNotification() {
        NotificationManagerCompat.from(context).cancel(Notifications.ID_UPDATE)
    }

    companion object {
        private const val ACTION_SHOW_UPDATES = "dev.tidebox.app.action.SHOW_UPDATES"
        private const val ACTION_INSTALL_UPDATE = "dev.tidebox.app.action.INSTALL_UPDATE"
        private const val ACTION_CONFIRM_UPDATE = "dev.tidebox.app.action.CONFIRM_UPDATE"

        /** At most one check per this interval at start-up (the daily worker checks too). */
        const val START_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

        private const val TAG = "TideboxUpdate"
    }
}
