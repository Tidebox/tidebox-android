package dev.tidebox.app.ui.viewer

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.core.app.NotificationCompat
import dev.tidebox.app.R
import dev.tidebox.app.core.Notifications
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.ui.nav.AppNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/** A file to save with the Storage Access Framework. */
data class SaveRequest(val name: String, val mime: String, val pathOrUrl: String)

/** ACTION_CREATE_DOCUMENT with the MIME type and suggested name of each request. */
private class CreateDocumentFor : ActivityResultContract<SaveRequest, Uri?>() {
    override fun createIntent(context: Context, input: SaveRequest): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.mime.ifBlank { "application/octet-stream" })
            .putExtra(Intent.EXTRA_TITLE, input.name)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

/** Returns a launcher: asks where to save (ACTION_CREATE_DOCUMENT) and downloads there with progress. */
@Composable
fun rememberSaveToDevice(nav: AppNavigator): (SaveRequest) -> Unit {
    val pending = remember { arrayOfNulls<SaveRequest>(1) }
    val launcher = rememberLauncherForActivityResult(CreateDocumentFor()) { uri ->
        val request = pending[0]
        pending[0] = null
        if (uri != null && request != null) SaveJobs.start(nav, request, uri)
    }
    return remember(launcher) {
        { request ->
            pending[0] = request
            try {
                launcher.launch(request)
            } catch (_: ActivityNotFoundException) {
                pending[0] = null
                nav.showMessage(nav.string(R.string.viewer_no_saf))
            }
        }
    }
}

/**
 * Runs "save to device" downloads in the app scope, so they continue when the
 * user leaves the screen, with a progress notification.
 */
private object SaveJobs {
    private val ids = AtomicInteger(3000)

    fun start(nav: AppNavigator, request: SaveRequest, target: Uri) {
        val graph = nav.graph
        val context = graph.context
        val notificationId = ids.incrementAndGet()
        graph.appScope.launch {
            var last = 0L
            notify(context, notificationId, request.name, 0, 0, ongoing = true, text = null)
            try {
                graph.downloader.downloadToUri(request.pathOrUrl, target) { done, total ->
                    val now = SystemClock.uptimeMillis()
                    if (now - last > 700) {
                        last = now
                        notify(context, notificationId, request.name, done, total, ongoing = true, text = null)
                    }
                }
                cancel(context, notificationId)
                nav.showMessage(context.getString(R.string.viewer_saved, request.name))
            } catch (e: CancellationException) {
                cancel(context, notificationId)
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
                throw e
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) }
                val message = e.userMessage(context)
                notify(context, notificationId, request.name, 0, 0, ongoing = false, text = message)
                nav.showMessage(context.getString(R.string.viewer_save_failed, request.name) + " " + message, long = true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun notify(context: Context, id: Int, name: String, done: Long, total: Long, ongoing: Boolean, text: String?) {
        if (!Notifications.canPost(context)) return
        val b = NotificationCompat.Builder(context, if (ongoing) Notifications.CHANNEL_TRANSFERS else Notifications.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_tidebox)
            .setContentTitle(
                if (ongoing) context.getString(R.string.viewer_saving, name) else context.getString(R.string.viewer_save_failed, name),
            )
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing)
        if (text != null) b.setContentText(text)
        if (ongoing) {
            if (total > 0) b.setProgress(100, ((done * 100) / total).toInt().coerceIn(0, 100), false)
            else b.setProgress(0, 0, true)
        }
        try {
            context.getSystemService(NotificationManager::class.java).notify(id, b.build())
        } catch (_: SecurityException) {
        }
    }

    private fun cancel(context: Context, id: Int) {
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(id) }
    }
}
