package dev.tidebox.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.tidebox.app.graph
import kotlinx.coroutines.launch

/**
 * The app was replaced by another version (by a store, by itself or by
 * hand): the updater tidies up and the background work starts again. The
 * first start of the new version runs this in a fresh process; the UI
 * starts normally when the user opens the app.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val graph = context.graph
        val pending = goAsync()
        graph.appScope.launch {
            try {
                graph.updates.onPackageReplaced()
                if (graph.sessions.isPaired && !graph.sessions.revoked.value) {
                    graph.uploads.kick()
                    graph.offline.ensureScheduled()
                    graph.cameraBackup.reschedule(keepRun = true)
                }
            } catch (e: Exception) {
                Log.w("Tidebox", "Steps after an update failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
