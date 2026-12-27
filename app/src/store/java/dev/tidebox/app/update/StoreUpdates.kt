package dev.tidebox.app.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.work.WorkManager
import dev.tidebox.app.AppGraph
import dev.tidebox.app.core.Notifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

fun createAppUpdates(graph: AppGraph): AppUpdates = StoreUpdates(graph)

/**
 * No updater: the store that installed the app brings the updates. The only
 * thing to do is to remove what a `direct` build left when this one was
 * installed over it.
 */
private class StoreUpdates(private val graph: AppGraph) : AppUpdates {
    private val context: Context = graph.context
    private val files get() = File(context.filesDir, AppUpdates.DIR)
    private val store get() = context.preferencesDataStoreFile(AppUpdates.STORE)

    override val openSettings: StateFlow<Boolean> = MutableStateFlow(false)
    override fun settingsOpened() = Unit

    /** An app that was force-stopped is not told that it was replaced: look again when it opens. */
    override fun schedule() {
        graph.appScope.launch(Dispatchers.IO) {
            if (files.exists() || store.exists()) onPackageReplaced()
        }
    }

    override fun checkIfDue() = Unit
    override fun resumeAfterPermission() = Unit
    override fun handleIntent(activity: Activity, intent: Intent): Boolean = false

    override suspend fun onPackageReplaced() = withContext(Dispatchers.IO) {
        fun step(block: () -> Unit) = try { block() } catch (e: Exception) { Log.w("Tidebox", "Old updater not removed", e); Unit }
        step {
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(AppUpdates.PERIODIC_WORK)
            work.cancelUniqueWork(AppUpdates.DOWNLOAD_WORK)
        }
        step {
            val notifications = NotificationManagerCompat.from(context)
            notifications.cancel(Notifications.ID_UPDATE)
            notifications.deleteNotificationChannel(AppUpdates.CHANNEL)
        }
        step { store.delete() }
        wipe()
    }

    override fun wipe() {
        files.deleteRecursively()
    }
}
