package dev.tidebox.app.offline

import android.content.Context
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Notifications
import dev.tidebox.app.core.isRetryable
import dev.tidebox.app.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Keeps the offline pins in step with the server (periodic every 15 min, and on demand). */
class OfflineSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private var lastNotified = 0L
    private var foregroundTried = false

    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        if (!graph.sessions.isPaired || graph.sessions.revoked.value) return Result.success()
        // An admin disabled the account: keep every local copy, sync again later.
        if (graph.sessions.accountDisabled.value) return Result.retry()
        if (graph.db.offline().pins().isEmpty()) return Result.success()

        val force = inputData.getBoolean(KEY_FORCE, false)
        val last = graph.settings.lastOfflineSync.first()
        if (!force && System.currentTimeMillis() - last < MIN_INTERVAL_MS) return Result.success()

        if (!graph.server.state.value.loaded) {
            graph.server.loadCached()
            if (!graph.server.state.value.loaded) runCatching { graph.server.refresh() }
        }
        if (!graph.server.has(Feature.FILES)) return Result.success()

        return try {
            OfflineSync(graph) { name -> notifyProgress(name) }.run()
            graph.settings.setLastOfflineSync(System.currentTimeMillis())
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Offline sync failed: ${e.message}")
            if (e.isRetryable() && runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    /** Becomes foreground work on the first download (long runs), then updates the text. */
    private suspend fun notifyProgress(name: String) {
        val now = System.currentTimeMillis()
        if (foregroundTried && now - lastNotified < 1000) return
        lastNotified = now
        val notification = NotificationCompat.Builder(applicationContext, Notifications.CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_stat_tidebox)
            .setContentTitle(applicationContext.getString(R.string.offline_sync_notification_title))
            .setContentText(name)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .build()
        try {
            setForeground(ForegroundInfo(Notifications.ID_SYNC, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not allowed from the background (Android 12+): carry on as normal work.
            Log.i(TAG, "Sync not in the foreground: ${e.message}")
        }
        foregroundTried = true
    }

    companion object {
        const val KEY_FORCE = "force"
        private const val MIN_INTERVAL_MS = 60_000L
        private const val TAG = "OfflineSyncWorker"
    }
}
