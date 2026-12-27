package dev.tidebox.app

import android.content.Context
import android.net.Uri
import androidx.work.WorkManager
import dev.tidebox.app.core.ApiProvider
import dev.tidebox.app.core.AppSettings
import dev.tidebox.app.core.SecureStore
import dev.tidebox.app.core.ServerRepository
import dev.tidebox.app.core.SessionManager
import dev.tidebox.app.core.ThemeSync
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.db.AppDatabase
import dev.tidebox.app.data.files.Downloader
import dev.tidebox.app.upload.Uploader
import dev.tidebox.app.upload.UploadQueue
import dev.tidebox.app.offline.OfflineManager
import dev.tidebox.app.backup.CameraBackupManager
import dev.tidebox.app.update.AppUpdates
import dev.tidebox.app.update.createAppUpdates
import coil3.SingletonImageLoader
import android.provider.DocumentsContract
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Manual dependency container, one per process (see [TideboxApp.graph]). */
class AppGraph(val context: Context) {
    /** Long-lived work that must survive a screen; failures are logged, never fatal. */
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> android.util.Log.w("Tidebox", "Background task failed", e) },
    )
    val secureStore = SecureStore(context)
    val sessions = SessionManager(secureStore)
    val settings = AppSettings(context)
    val apiProvider = ApiProvider(context, sessions)
    val server = ServerRepository(apiProvider, sessions, settings)
    val db: AppDatabase by lazy { AppDatabase.build(context) }
    val downloader: Downloader by lazy { Downloader(context, apiProvider, sessions, db.offline()) }
    val uploader: Uploader by lazy { Uploader(context, apiProvider) }
    val uploads: UploadQueue by lazy { UploadQueue(this) }
    val offline: OfflineManager by lazy { OfflineManager(this) }
    val cameraBackup: CameraBackupManager by lazy { CameraBackupManager(this) }
    val updates: AppUpdates by lazy { createAppUpdates(this) }
    /** Account theme; created by the activity (background work never needs it). */
    val theme: ThemeSync by lazy { ThemeSync(appScope, apiProvider, sessions, server, settings) }

    /** The paired server's API (throws NotPairedException when not paired). */
    fun api() = apiProvider.api()

    /** Items shown by the image viewer pager (set before navigating there). */
    val viewerItems = MutableStateFlow<List<FileItem>>(emptyList())

    /**
     * Changes made in the full-screen viewer (trash, star), so the gallery and
     * album lists behind it show them when the user comes back.
     */
    val itemChanges = MutableSharedFlow<ItemChange>(extraBufferCapacity = 64)

    /** URIs received with "Share to Tidebox", waiting for a destination folder. */
    val pendingShare = MutableStateFlow<List<Uri>>(emptyList())

    /** Deep links (pairing, quick sign-in) waiting to be handled by the UI. */
    val pendingLink = MutableStateFlow<Uri?>(null)

    /** Forget everything local: after unpairing or when the device was revoked. */
    suspend fun wipeLocalData() = withContext(Dispatchers.IO) {
        // Every step runs even when an earlier one fails: the session must go in any case.
        fun step(block: () -> Unit) = try { block() } catch (e: Exception) { android.util.Log.w("Tidebox", "Wipe step failed", e) }
        step { WorkManager.getInstance(context).cancelAllWork().result.get() }
        step { WorkManager.getInstance(context).pruneWork() }
        step { db.clearAllTables() }
        try { settings.clearAll() } catch (e: Exception) { android.util.Log.w("Tidebox", "Wipe step failed", e) }
        step { dev.tidebox.app.backup.BackupStatusStore.get(context).clear() }
        sessions.clear()
        server.reset()
        viewerItems.value = emptyList()
        pendingShare.value = emptyList()
        listOf(File(context.filesDir, "offline"), File(context.filesDir, "staging"), context.cacheDir).forEach {
            step { it.listFiles()?.forEach { f -> f.deleteRecursively() } }
        }
        step { updates.wipe() }
        step {
            SingletonImageLoader.get(context).memoryCache?.clear()
            SingletonImageLoader.get(context).diskCache?.clear()
        }
    }

    init {
        // The system Files app shows the Tidebox root only while paired and not revoked.
        appScope.launch {
            combine(sessions.session, sessions.revoked) { s, r -> (s != null) to r }
                .distinctUntilChanged()
                .collect {
                    runCatching {
                        context.contentResolver.notifyChange(
                            DocumentsContract.buildRootsUri(BuildConfig.APPLICATION_ID + ".documents"),
                            null,
                        )
                    }
                }
        }
    }

    /** Private directory for copies of shared files waiting to be uploaded. */
    fun stagingDir(): File = File(context.filesDir, "staging").apply { mkdirs() }

    /** Root directory of offline copies. */
    fun offlineDir(): File = File(context.filesDir, "offline").apply { mkdirs() }
}

/** A change to items made on one screen that lists elsewhere should apply. */
sealed interface ItemChange {
    data class Trashed(val ids: Set<String>) : ItemChange
    data class Starred(val id: String, val starred: Boolean) : ItemChange
}
