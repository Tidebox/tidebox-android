package dev.tidebox.app.backup

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dev.tidebox.app.AppGraph
import dev.tidebox.app.MainActivity
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.BackgroundRun
import dev.tidebox.app.core.BackupConfig
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Notifications
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.isRetryable
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.db.BackupMediaEntity
import dev.tidebox.app.data.db.BackupState
import dev.tidebox.app.graph
import dev.tidebox.app.upload.SourceException
import dev.tidebox.app.upload.UploadRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * One camera backup pass (docs/mobile-api.md, "Camera backup, step by step"):
 * scan MediaStore, hash new items, skip what the server already has (lookup),
 * upload the rest, report the status in the device settings.
 */
class CameraBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val graph: AppGraph get() = applicationContext.graph
    private val dao get() = graph.db.backup()
    private var foregroundTried = false
    private var lastNotified = 0L

    /** What this run saw so far (saved for the settings screen and reported to the server). */
    private var stats = BackupRunStats()
    private var scanned = false

    override suspend fun doWork(): Result {
        // Periodic, triggered and manual runs must never upload the same photos twice at once.
        if (!RUN_LOCK.tryLock()) return Result.success()
        val status = BackupStatusStore.get(applicationContext)
        try {
            if (!graph.sessions.isPaired || graph.sessions.revoked.value) return Result.success()
            // An admin disabled the account: nothing to do until it works again.
            if (graph.sessions.accountDisabled.value) return Result.retry()
            if (!graph.server.state.value.loaded) {
                graph.server.loadCached()
                if (!graph.server.state.value.loaded) runCatching { graph.server.refresh() }
            }
            if (!graph.server.has(Feature.FILES) || !graph.server.has(Feature.UPLOADS)) return Result.success()
            var config = graph.settings.backupConfig()
            if (!config.enabled || config.folderId == null || config.pausedReason != null) return Result.success()
            val access = MediaSource.access(applicationContext)
            if (access == MediaAccess.NONE) {
                // Say so (here and on the server) instead of "succeeding" with nothing to do.
                status.finished(applicationContext.getString(R.string.backup_error_no_permission))
                report(config, null, errorCode = NO_PERMISSION)
                return Result.success()
            }
            if (config.enabledSince == 0L && !config.includeExisting) {
                val now = System.currentTimeMillis() / 1000
                graph.settings.updateBackup { it.copy(enabledSince = now) }
                config = config.copy(enabledSince = now)
            }
            status.setPhase(BackupPhase.SCANNING)
            // A run started from the app shows its notification (and stays alive) from the start.
            if (inputData.getBoolean(KEY_MANUAL, false)) notifyProgress(R.string.backup_notification_preparing, 0, 0, null)

            if (!checkServerFolder()) return Result.success()

            val inScope = scan(config, partial = access == MediaAccess.PARTIAL)
            if (isStopped) return Result.success()
            hashPending()
            if (isStopped) return Result.success()
            if (graph.server.has(Feature.LOOKUP)) lookup()
            if (isStopped) return Result.success()
            summarize(inScope)
            val error = uploadPending(config)
            summarize(inScope)
            if (isStopped) return Result.success()

            // A pause has already recorded its own status and alert.
            if (error is PausedException) return Result.success()
            status.finished(error?.userMessage(applicationContext))
            report(graph.settings.backupConfig(), error)
            graph.cameraBackup.armTrigger(
                graph.settings.backupConfig(),
                fromRunningWork = true,
                fromTriggerRun = tags.contains(CameraBackupManager.TRIGGER_TAG),
            )
            return if (error != null && error.isRetryable() && runAttemptCount < 5) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            // Stopped by the system (time limit, constraints): keep the numbers, the next run resumes.
            if (scanned) status.saveStats(stats.copy(interrupted = true))
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Camera backup failed: ${e.message}")
            if (scanned) status.saveStats(stats)
            status.finished(e.userMessage(applicationContext))
            runCatching { report(graph.settings.backupConfig(), e) }
            return if (e.isRetryable() && runAttemptCount < 5) Result.retry() else Result.failure()
        } finally {
            if (plainPosted) NotificationManagerCompat.from(applicationContext).cancel(Notifications.ID_BACKUP)
            if (isStopped && scanned) {
                status.saveStats(stats.copy(interrupted = true))
                // Stopped by the system halfway: say how to let it run with the screen off.
                BackgroundRun.notifyLimited(applicationContext)
            }
            status.setRunning(false)
            RUN_LOCK.unlock()
        }
    }

    /** False when the server says the backup folder is in the trash or gone (the backup pauses). */
    private suspend fun checkServerFolder(): Boolean {
        if (!graph.server.has(Feature.DEVICE_SETTINGS)) return true
        val remote = try {
            apiCall { graph.api().deviceSettings() }.settings.cameraBackup
        } catch (e: ApiException) {
            if (e.isTransient) throw e
            return true
        }
        val folderStatus = remote?.folderStatus
        val localFolder = graph.settings.backupConfig().folderId
        // Only trust the status when it is about the folder this phone uses.
        if (remote != null && folderStatus != null && (folderStatus == "trashed" || folderStatus == "missing") &&
            (remote.folderId == null || remote.folderId == localFolder)
        ) {
            pause(folderStatus)
            return false
        }
        return true
    }

    private suspend fun pause(reason: String) {
        graph.settings.updateBackup { it.copy(pausedReason = reason) }
        graph.cameraBackup.cancelAll()
        BackupStatusStore.get(applicationContext).finished(applicationContext.getString(R.string.backup_paused_notification_text))
        postPausedAlert()
    }

    @SuppressLint("MissingPermission")
    private fun postPausedAlert() {
        if (!Notifications.canPost(applicationContext)) return
        val intent = Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(applicationContext, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(applicationContext, Notifications.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_tidebox)
            .setContentTitle(applicationContext.getString(R.string.backup_paused_notification_title))
            .setContentText(applicationContext.getString(R.string.backup_paused_notification_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(applicationContext.getString(R.string.backup_paused_notification_text)))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(Notifications.ID_BACKUP_ALERT, notification)
    }

    /**
     * MediaStore -> database: new or changed items become NEW. Returns the keys
     * in scope (chosen albums, minus the photos left out by "new photos only").
     */
    private suspend fun scan(config: BackupConfig, partial: Boolean): Set<String> {
        val all = MediaSource.scan(applicationContext, if (config.allAlbums) null else config.buckets, config.includeVideos)
        val since = if (config.includeExisting) 0L else config.enabledSince
        val media = if (since > 0) all.filter { it.dateAdded >= since } else all
        stats = BackupRunStats(found = all.size, beforeStart = all.size - media.size, partialAccess = partial)
        scanned = true
        BackupStatusStore.get(applicationContext).saveStats(stats)
        val known = dao.all().associateBy { it.key }
        val changed = mutableListOf<BackupMediaEntity>()
        val seen = HashSet<String>(media.size)
        for (m in media) {
            seen += m.key
            val old = known[m.key]
            if (old == null || old.size != m.size || old.dateModified != m.dateModified) {
                changed += BackupMediaEntity(
                    key = m.key,
                    uri = m.uri.toString(),
                    bucketId = m.bucketId,
                    name = m.name,
                    mime = m.mime,
                    size = m.size,
                    dateModified = m.dateModified,
                    dateTaken = m.dateTaken,
                    state = BackupState.NEW,
                )
            } else if (old.name != m.name || old.bucketId != m.bucketId) {
                changed += old.copy(name = m.name, bucketId = m.bucketId)
            }
        }
        changed.chunked(500).forEach { dao.upsertAll(it) }
        // Items that disappeared (deleted, album unselected) and were never backed up are forgotten.
        val gone = known.values.filter {
            it.key !in seen && it.state in setOf(BackupState.NEW, BackupState.HASHED, BackupState.FAILED, BackupState.SKIPPED)
        }.map { it.key }
        gone.chunked(500).forEach { dao.deleteKeys(it) }
        return seen
    }

    /** Recounts the items in scope by state (the totals of [stats]). */
    private suspend fun summarize(inScope: Set<String>) {
        val items = dao.all().filter { it.key in inScope }
        val skipped = items.filter { it.state == BackupState.SKIPPED }
        stats = stats.copy(
            onServer = items.count { it.state == BackupState.PRESENT },
            backedUp = items.count { it.state == BackupState.UPLOADED },
            skipped = skipped.size,
            pending = items.count {
                it.state == BackupState.NEW || it.state == BackupState.HASHED ||
                    (it.state == BackupState.FAILED && it.attempts < MAX_ATTEMPTS)
            },
            // Why the items still not backed up failed (retried) or were given up.
            reasons = items.filter { it.state == BackupState.FAILED || it.state == BackupState.SKIPPED }
                .groupingBy { reasonOf(it.error) }.eachCount(),
        )
        BackupStatusStore.get(applicationContext).saveStats(stats)
    }

    private fun countFailure() {
        stats = stats.copy(failed = stats.failed + 1)
    }

    private fun reasonOf(error: String?): String = error?.trim()?.take(60)?.ifEmpty { null } ?: "unknown"

    /** Streaming SHA-256 of every NEW item, of the original bytes. */
    private suspend fun hashPending() {
        val items = dao.toHash(MAX_ATTEMPTS)
        val status = BackupStatusStore.get(applicationContext)
        // Thousands of photos take a while: show it (and ask to stay alive) like the upload.
        val notify = items.size >= HASH_NOTIFY_MIN || inputData.getBoolean(KEY_MANUAL, false)
        items.forEachIndexed { index, item ->
            if (isStopped) return
            status.setPhase(BackupPhase.HASHING, index, items.size)
            if (notify) notifyProgress(R.string.backup_notification_preparing, index, items.size, item.name)
            val uri = MediaSource.readUri(applicationContext, Uri.parse(item.uri))
            try {
                val (sha, length) = withContext(Dispatchers.IO) { hash(uri) }
                dao.upsert(
                    item.copy(
                        sha256 = sha,
                        size = length,
                        state = BackupState.HASHED,
                        error = null,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val attempts = item.attempts + 1
                val reason = "read_error"
                Log.i(TAG, "Cannot read ${item.key}: ${e.message}")
                dao.upsert(
                    item.copy(
                        state = if (attempts >= MAX_ATTEMPTS) BackupState.SKIPPED else BackupState.FAILED,
                        attempts = attempts,
                        error = reason,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                countFailure()
            }
        }
    }

    private fun hash(uri: Uri): Pair<String, Long> {
        val md = MessageDigest.getInstance("SHA-256")
        var length = 0L
        (applicationContext.contentResolver.openInputStream(uri) ?: throw SourceException("Cannot read")).use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
                length += n
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) } to length
    }

    /** POST files/lookup: what the server already has anywhere in the account is not uploaded again. */
    private suspend fun lookup() {
        val max = (graph.server.state.value.caps?.limits?.lookupMax ?: 1000).coerceIn(1, 1000)
        val hashed = dao.byState(BackupState.HASHED, Int.MAX_VALUE).filter { it.sha256 != null }
        val status = BackupStatusStore.get(applicationContext)
        var checked = 0
        for (batch in hashed.chunked(max)) {
            if (isStopped) return
            status.setPhase(BackupPhase.CHECKING, checked, hashed.size)
            checked += batch.size
            val body = buildJsonObject {
                putJsonArray("items") {
                    batch.forEach { m ->
                        addJsonObject {
                            put("sha256", m.sha256)
                            put("size", m.size)
                        }
                    }
                }
                put("include_trashed", false)
            }
            val results = apiCall { graph.api().lookup(body) }.results
            val bySha = batch.groupBy { it.sha256!!.lowercase() }
            for (r in results) {
                if (!r.found) continue
                bySha[r.sha256.lowercase()]?.forEach { m ->
                    dao.upsert(
                        m.copy(
                            state = BackupState.PRESENT,
                            uploadedItemId = r.files.firstOrNull()?.id,
                            error = null,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }
    }

    /**
     * Uploads what is left. Returns the error that stopped the run (network,
     * quota, folder gone), or null when everything went through.
     */
    private suspend fun uploadPending(config: BackupConfig): Exception? {
        val items = dao.toUpload(MAX_ATTEMPTS)
        stats = stats.copy(queued = items.size)
        BackupStatusStore.get(applicationContext).saveStats(stats)
        if (items.isEmpty()) return null
        val folderId = config.folderId ?: return null
        val status = BackupStatusStore.get(applicationContext)
        var lastError: Exception? = null
        items.forEachIndexed { index, item ->
            if (isStopped) return lastError
            // An album taken off while the backup runs stops here, not at the next run.
            val now = graph.settings.backupConfig()
            if (!now.allAlbums && item.bucketId !in now.buckets) {
                dao.deleteKeys(listOf(item.key))
                stats = stats.copy(queued = stats.queued - 1, pending = (stats.pending - 1).coerceAtLeast(0))
                status.saveStats(stats)
                return@forEachIndexed
            }
            status.setPhase(BackupPhase.UPLOADING, index, items.size)
            notifyProgress(R.string.backup_notification_title, index, items.size, item.name)
            val request = UploadRequest(
                uri = MediaSource.readUri(applicationContext, Uri.parse(item.uri)),
                name = item.name,
                size = item.size,
                parentId = folderId,
                relativePath = if (config.subfolders == "year_month") yearMonth(item) else null,
                mime = item.mime,
                modifiedAt = item.dateModified * 1000,
                sha256 = item.sha256,
                onConflict = config.onConflict,
            )
            // A busy server ("too many requests", a restart, a dropped connection) is waited
            // out here, on the same photo, instead of ending the whole run with an error.
            var waits = 0
            while (true) {
                try {
                    val done = graph.uploader.upload(request)
                    dao.upsert(
                        item.copy(
                            state = BackupState.UPLOADED,
                            uploadedItemId = done.item?.id,
                            error = null,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                    stats = stats.copy(
                        uploaded = stats.uploaded + 1,
                        backedUp = stats.backedUp + 1,
                        pending = (stats.pending - 1).coerceAtLeast(0),
                    )
                    status.saveStats(stats)
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    when (e.code) {
                        "parent_missing", "parent_invalid" -> {
                            pause(if (e.code == "parent_missing") "trashed" else "missing")
                            return PausedException()
                        }
                        "quota_exceeded", "disk_full", "storage_unavailable", "account_disabled" -> return e
                        "checksum_mismatch" -> {
                            // Changed while uploading: hash it again next time.
                            dao.upsert(item.copy(state = BackupState.NEW, sha256 = null, attempts = item.attempts + 1, error = e.code))
                            countFailure()
                            lastError = e
                            break
                        }
                        "too_large" -> {
                            dao.upsert(item.copy(state = BackupState.SKIPPED, attempts = MAX_ATTEMPTS, error = e.code))
                            countFailure()
                            lastError = e
                            break
                        }
                        else -> {
                            if (e.isTransient || e.code == "too_many_uploads" || e.code == "store_busy") {
                                if (!waitBeforeRetry(e, ++waits)) return e
                                continue
                            }
                            markFailed(item, e)
                            lastError = e
                            break
                        }
                    }
                } catch (e: SourceException) {
                    markFailed(item, e, "read_error")
                    lastError = e
                    break
                } catch (e: IOException) {
                    // Network trouble: wait a little; if it lasts, stop here and the next run resumes.
                    if (!waitBeforeRetry(e, ++waits)) return e
                } catch (e: Exception) {
                    markFailed(item, e)
                    lastError = e
                    break
                }
            }
        }
        return lastError
    }

    /**
     * Waits before trying the same photo again: the server's Retry-After when
     * it sends one, otherwise a growing pause. False when it is time to give up.
     */
    private suspend fun waitBeforeRetry(e: Exception, attempt: Int): Boolean {
        if (attempt > MAX_WAITS || isStopped) return false
        val asked = (e as? ApiException)?.retryAfter?.times(1000)
        delay((asked ?: (5_000L * attempt)).coerceIn(2_000L, 120_000L))
        return !isStopped
    }

    private suspend fun markFailed(item: BackupMediaEntity, e: Exception, reason: String? = null) {
        val attempts = item.attempts + 1
        val why = reason ?: (e as? ApiException)?.code ?: e.javaClass.simpleName
        Log.i(TAG, "Upload of ${item.key} failed: ${e.message}")
        dao.upsert(
            item.copy(
                state = if (attempts >= MAX_ATTEMPTS) BackupState.SKIPPED else BackupState.FAILED,
                attempts = attempts,
                error = why,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        countFailure()
    }

    /** Needed for expedited runs on Android 11 and older, which start as a foreground service. */
    override suspend fun getForegroundInfo(): ForegroundInfo =
        ForegroundInfo(Notifications.ID_BACKUP, startingNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private fun startingNotification(): android.app.Notification =
        NotificationCompat.Builder(applicationContext, Notifications.CHANNEL_BACKUP)
            .setSmallIcon(R.drawable.ic_stat_tidebox)
            .setContentTitle(applicationContext.getString(R.string.backup_notification_starting))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()

    /**
     * The progress notification; it also makes the work a foreground service
     * (data sync) so a long first backup is not stopped after 10 minutes. From
     * the background Android 12+ refuses that unless the app is exempt from
     * battery optimisation (core/BackgroundRun): the run then goes on as
     * ordinary work and the next run resumes where it stopped.
     */
    private suspend fun notifyProgress(titleRes: Int, index: Int, total: Int, name: String?) {
        val now = System.currentTimeMillis()
        if (foregroundTried && now - lastNotified < 1000) return
        lastNotified = now
        val intent = Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(applicationContext, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(applicationContext, Notifications.CHANNEL_BACKUP)
            .setSmallIcon(R.drawable.ic_stat_tidebox)
            .setContentTitle(
                if (total > 0) applicationContext.getString(titleRes, index + 1, total)
                else applicationContext.getString(R.string.backup_notification_starting),
            )
            .setContentText(name)
            .setProgress(total, index, total == 0)
            .setContentIntent(pending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        try {
            setForeground(ForegroundInfo(Notifications.ID_BACKUP, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Background start not allowed (Android 12+): continue as ordinary work, with the
            // same progress as an ordinary notification (removed at the end of the run).
            if (!foregroundTried) Log.i(TAG, "Backup not in the foreground: ${e.message}")
            postPlain(notification)
        }
        foregroundTried = true
    }

    private var plainPosted = false

    @SuppressLint("MissingPermission")
    private fun postPlain(notification: android.app.Notification) {
        if (!Notifications.canPost(applicationContext)) return
        NotificationManagerCompat.from(applicationContext).notify(Notifications.ID_BACKUP, notification)
        plainPosted = true
    }

    /** `yyyy/MM` of the capture time (else the modification time), in the phone's time zone. */
    private fun yearMonth(item: BackupMediaEntity): String {
        val millis = if (item.dateTaken > 0) item.dateTaken else item.dateModified * 1000
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(YEAR_MONTH)
    }

    /** Mirrors the configuration and the run status to the server (merge patch). */
    private suspend fun report(config: BackupConfig, error: Exception?, errorCode: String? = null) {
        if (!graph.server.has(Feature.DEVICE_SETTINGS)) return
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
        val uploaded = dao.uploadedCount().toLong()
        val pending = dao.pendingCount().toLong()
        val code = errorCode ?: error?.let { (it as? ApiException)?.code ?: it.javaClass.simpleName }
        val body: JsonObject = buildJsonObject {
            putJsonObject("camera_backup") {
                put("enabled", config.enabled && config.pausedReason == null)
                if (config.pausedReason == null) config.folderId?.let { put("folder_id", it) }
                put("subfolders", config.subfolders)
                put("include_videos", config.includeVideos)
                put("wifi_only", config.wifiOnly)
                put("charging_only", config.chargingOnly)
                put("on_conflict", config.onConflict)
                putJsonObject("status") {
                    put("last_run_at", now)
                    if (code == null) put("last_success_at", now)
                    put("last_error", code)
                    put("uploaded_total", uploaded)
                    put("pending", pending)
                    // What the run saw (stored as sent by the server, for diagnosis).
                    put("found", stats.found)
                    put("before_start", stats.beforeStart)
                    put("already_on_server", stats.onServer)
                    put("uploaded_last_run", stats.uploaded)
                    put("failed_last_run", stats.failed)
                    put("skipped", stats.skipped)
                    put("partial_access", stats.partialAccess)
                    put("include_existing", config.includeExisting)
                }
            }
        }
        try {
            apiCall { graph.api().patchDeviceSettings(body) }
        } catch (e: ApiException) {
            if (e.code == "parent_invalid") pause("missing")
        } catch (e: IOException) {
            Log.i(TAG, "Backup status not reported: ${e.message}")
        }
    }

    /** The run stopped because the backup was paused. */
    private class PausedException : Exception("paused")

    companion object {
        const val KEY_MANUAL = "manual"
        private const val MAX_ATTEMPTS = 5

        /** Waits on the same photo for a busy server or network before ending the run. */
        private const val MAX_WAITS = 6
        private const val NO_PERMISSION = "no_media_permission"

        /** From this many photos to read, the preparation shows a notification too. */
        private const val HASH_NOTIFY_MIN = 50
        private const val TAG = "CameraBackupWorker"
        private val RUN_LOCK = Mutex()
        private val YEAR_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM")
    }
}
