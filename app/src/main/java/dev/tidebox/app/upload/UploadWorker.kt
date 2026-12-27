package dev.tidebox.app.upload

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import dev.tidebox.app.MainActivity
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.BackgroundRun
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.NotPairedException
import dev.tidebox.app.core.Notifications
import dev.tidebox.app.core.ServerState
import dev.tidebox.app.core.isRetryable
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.db.UploadEntity
import dev.tidebox.app.data.db.UploadState
import dev.tidebox.app.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Works through the upload queue one file at a time. Unique work
 * ([UploadQueue.WORK_NAME], APPEND_OR_REPLACE): a row added while it runs is
 * picked up by this loop or by the appended run.
 */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val graph = context.graph
    private val dao get() = graph.db.uploads()
    private var lastNotify = 0L

    private enum class Outcome { DONE, FAILED, RETRY, CANCELLED }

    override suspend fun doWork(): Result {
        val sessions = graph.sessions
        if (!sessions.isPaired || sessions.revoked.value) return Result.success()
        // An admin disabled the account: wait, keep the queue (the app kicks it when calls work again).
        if (sessions.accountDisabled.value) return Result.retry()
        if (dao.pendingCount() == 0) {
            graph.uploads.releaseUnusedGrants()
            return Result.success()
        }

        // Feature gate: only a server that offers the upload API with the device token.
        var state = graph.server.state.value
        if (!state.has(Feature.UPLOADS)) state = graph.server.refresh()
        if (!state.has(Feature.UPLOADS)) {
            return if (serverTooOld(state)) {
                val text = applicationContext.getString(R.string.server_too_old_text)
                dao.pending().forEach {
                    dao.update(it.copy(state = UploadState.FAILED, errorCode = "server_too_old", errorMessage = text, updatedAt = now()))
                }
                Result.success()
            } else {
                Result.retry() // capabilities not reachable right now
            }
        }

        tryForeground(null, 0, 0)
        var uploaded = 0
        var failed = 0
        try {
            while (!isStopped) {
                val row = dao.nextPending() ?: break
                if (dao.markRunning(row.id, now()) == 0) continue
                when (process(row.copy(state = UploadState.RUNNING))) {
                    Outcome.DONE -> uploaded++
                    Outcome.FAILED -> failed++
                    Outcome.CANCELLED -> {}
                    Outcome.RETRY -> {
                        summary(uploaded, failed)
                        return Result.retry()
                    }
                }
            }
        } catch (_: NotPairedException) {
            return Result.success()
        } finally {
            // Stopped by the system with files left: say how to let it run with the screen off.
            if (isStopped) BackgroundRun.notifyLimited(applicationContext)
            UploadQueue.setProgress(null)
            runCatching { applicationContext.getSystemService(NotificationManager::class.java).cancel(Notifications.ID_UPLOADS) }
        }
        graph.uploads.releaseUnusedGrants()
        summary(uploaded, failed)
        return Result.success()
    }

    private fun serverTooOld(state: ServerState): Boolean =
        state.legacy || state.incompatible || (state.caps != null && state.caps.features[Feature.UPLOADS] != true)

    private suspend fun process(row: UploadEntity): Outcome {
        val total = row.size
        val listener = object : UploadListener {
            override suspend fun onSession(sessionId: String?, offset: Long) {
                val cur = dao.get(row.id) ?: return
                if (cur.state == UploadState.CANCELLED) return
                dao.update(cur.copy(sessionId = sessionId, offset = offset, updatedAt = now()))
            }

            override fun onProgress(sent: Long, total: Long) {
                UploadQueue.setProgress(UploadProgress(row.id, sent, total))
                val t = System.currentTimeMillis()
                if (t - lastNotify > 800) {
                    lastNotify = t
                    notifyProgress(row.name, sent, total)
                }
            }
        }
        UploadQueue.setProgress(UploadProgress(row.id, row.offset, total))
        notifyProgress(row.name, row.offset, total)
        val source = Uri.parse(row.sourceUri)
        // Photos and videos: read the original bytes (with their location) when allowed.
        // Resolved once per attempt so every chunk of this attempt comes from the same URI.
        val readFrom = if (graph.settings.keepPhotoLocation.first()) {
            withContext(Dispatchers.IO) { MediaLocation.readUri(applicationContext, source, row.mime) }
        } else {
            source
        }
        val request = UploadRequest(
            uri = readFrom,
            name = row.name,
            size = row.size,
            parentId = row.parentId,
            relativePath = row.relativePath,
            mime = row.mime,
            modifiedAt = row.modifiedAt,
            sha256 = row.sha256,
            onConflict = row.onConflict,
            replaceIfEtag = row.replaceIfEtag,
            sessionId = row.sessionId,
        )
        return try {
            val completion = coroutineScope {
                val job = async { graph.uploader.upload(request, listener) }
                val watcher = launch {
                    UploadQueue.cancelledIds.first { row.id in it }
                    job.cancel()
                }
                try {
                    job.await()
                } finally {
                    watcher.cancel()
                }
            }
            val cur = dao.get(row.id) ?: row
            dao.update(
                cur.copy(
                    state = UploadState.DONE,
                    outcome = completion.outcome,
                    resultItemId = completion.item?.id,
                    sessionId = null,
                    offset = row.size,
                    errorCode = null,
                    errorMessage = null,
                    updatedAt = now(),
                ),
            )
            graph.uploads.cleanupSource(cur)
            Outcome.DONE
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive) throw e // the worker itself is stopping
            UploadQueue.cancelledIds.value = UploadQueue.cancelledIds.value - row.id
            Outcome.CANCELLED
        } catch (e: NotPairedException) {
            throw e
        } catch (e: SourceException) {
            fail(row, "source", applicationContext.getString(R.string.upload_source_gone))
        } catch (e: SecurityException) {
            fail(row, "source", applicationContext.getString(R.string.upload_source_gone))
        } catch (e: java.io.FileNotFoundException) {
            fail(row, "source", applicationContext.getString(R.string.upload_source_gone))
        } catch (e: Exception) {
            val cur = dao.get(row.id) ?: row
            if (cur.state == UploadState.CANCELLED) return Outcome.CANCELLED
            if (e is ApiException && e.isAccountDisabled) {
                // Not the file's fault: back in the queue without using up an attempt.
                dao.update(cur.copy(state = UploadState.QUEUED, errorCode = e.code, errorMessage = e.userMessage(applicationContext), updatedAt = now()))
                return Outcome.RETRY
            }
            val attempts = cur.attempts + 1
            if (e.isRetryable() && attempts < MAX_ATTEMPTS) {
                dao.update(
                    cur.copy(
                        state = UploadState.QUEUED,
                        attempts = attempts,
                        errorCode = (e as? ApiException)?.code ?: "network",
                        errorMessage = e.userMessage(applicationContext),
                        updatedAt = now(),
                    ),
                )
                Outcome.RETRY
            } else {
                fail(row, (e as? ApiException)?.code ?: "error", e.userMessage(applicationContext))
            }
        }
    }

    private suspend fun fail(row: UploadEntity, code: String, message: String): Outcome {
        val cur = dao.get(row.id) ?: row
        if (cur.state == UploadState.CANCELLED) return Outcome.CANCELLED
        // A session that will not be resumed only holds one of the account's open slots.
        val sid = cur.sessionId
        val keepSession = code == "network"
        if (sid != null && !keepSession) {
            runCatching { dev.tidebox.app.core.apiCallUnit { graph.api().cancelUpload(sid) } }
        }
        dao.update(
            cur.copy(
                state = UploadState.FAILED,
                errorCode = code,
                errorMessage = message,
                sessionId = if (keepSession) sid else null,
                offset = if (keepSession) cur.offset else 0,
                attempts = cur.attempts + 1,
                updatedAt = now(),
            ),
        )
        return Outcome.FAILED
    }

    // ---- notifications ----

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        applicationContext,
        0,
        Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun progressNotification(name: String?, sent: Long, total: Long): Notification {
        val ctx = applicationContext
        val b = NotificationCompat.Builder(ctx, Notifications.CHANNEL_TRANSFERS)
            .setSmallIcon(R.drawable.ic_stat_tidebox)
            .setContentTitle(if (name != null) ctx.getString(R.string.upload_notification_title, name) else ctx.getString(R.string.upload_notification_preparing))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(contentIntent())
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (total > 0) {
            val pct = ((sent * 100) / total).toInt().coerceIn(0, 100)
            b.setProgress(100, pct, false).setContentText("$pct%")
        } else {
            b.setProgress(0, 0, true)
        }
        return b.build()
    }

    /** Needed for expedited runs on Android 11 and older, which start as a foreground service. */
    override suspend fun getForegroundInfo(): ForegroundInfo =
        ForegroundInfo(Notifications.ID_UPLOADS, progressNotification(null, 0, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private suspend fun tryForeground(name: String?, sent: Long, total: Long) {
        try {
            setForeground(ForegroundInfo(Notifications.ID_UPLOADS, progressNotification(name, sent, total), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            // Android 12+ may refuse a foreground service started from the background;
            // the work still runs, only without the ongoing notification.
        }
    }

    @SuppressLint("MissingPermission")
    private fun notifyProgress(name: String, sent: Long, total: Long) {
        if (!Notifications.canPost(applicationContext)) return
        try {
            applicationContext.getSystemService(NotificationManager::class.java)
                .notify(Notifications.ID_UPLOADS, progressNotification(name, sent, total))
        } catch (_: SecurityException) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun summary(uploaded: Int, failed: Int) {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (uploaded + failed == 0 || !Notifications.canPost(applicationContext)) return
        val ctx = applicationContext
        val text = if (failed == 0) ctx.resources.getQuantityString(R.plurals.upload_summary_done, uploaded, uploaded)
        else ctx.getString(R.string.upload_summary_mixed, uploaded, failed)
        val n = NotificationCompat.Builder(ctx, Notifications.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_tidebox)
            .setContentTitle(ctx.getString(R.string.upload_summary_title))
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(contentIntent())
            .build()
        try {
            nm.notify(Notifications.ID_UPLOADS_DONE, n)
        } catch (_: SecurityException) {
        }
    }

    private fun now() = System.currentTimeMillis()

    companion object {
        const val MAX_ATTEMPTS = 10
    }
}
