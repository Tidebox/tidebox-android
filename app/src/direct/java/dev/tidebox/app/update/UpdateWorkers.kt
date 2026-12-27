package dev.tidebox.app.update

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.tidebox.app.core.isRetryable
import dev.tidebox.app.graph
import kotlinx.coroutines.CancellationException

/** The daily update check ([UpdateManager.schedule]). */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        if (!graph.sessions.isPaired || graph.sessions.revoked.value) return Result.success()
        // The app checked a moment ago when it was opened.
        val last = graph.updater.store.current().lastCheckAt
        if (System.currentTimeMillis() - last < MIN_INTERVAL_MS) return Result.success()
        graph.updater.check(manual = false)
        return Result.success()
    }

    private companion object {
        const val MIN_INTERVAL_MS = 60 * 60 * 1000L
    }
}

/**
 * Downloads the available update on an unmetered network ("download
 * automatically on Wi-Fi") and verifies it. Then installs it when the app
 * is not in use and no upload is running (unattended on Android 12+ when
 * the system allows it, see the README); otherwise a notification says the
 * update is ready.
 */
class UpdateDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        if (!graph.sessions.isPaired || graph.sessions.revoked.value) return Result.success()
        val updates = graph.updater
        if (!updates.store.current().autoDownloadWifi) return Result.success()
        val release = updates.availableRelease() ?: return Result.success()
        return try {
            val apk = updates.downloadAndVerify(release)
            val busy = graph.db.uploads().runningCount() > 0
            if (!updates.isForeground() && !busy) {
                updates.install(apk, release)
            } else {
                updates.notifyReady(release)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: VerifyException) {
            Log.w(TAG, "Update refused: ${e.message}")
            Result.failure()
        } catch (e: Exception) {
            Log.w(TAG, "Update download failed: ${e.message}")
            if (e.isRetryable() && runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val TAG = "UpdateDownloadWorker"
    }
}
