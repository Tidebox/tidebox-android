package dev.tidebox.app.ui.viewer

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import dev.tidebox.app.BuildConfig
import dev.tidebox.app.R
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.files.LocalPaths
import dev.tidebox.app.ui.common.ProgressDialog
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.ImageViewerRoute
import dev.tidebox.app.ui.nav.PdfRoute
import dev.tidebox.app.ui.nav.PlayerRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Decides how to open a file (viewers, player, PDF, other apps) and shows download progress. */
class FileOpener(private val nav: AppNavigator) {
    private val graph get() = nav.graph

    private data class Opening(val name: String, val progress: Float?)

    private var opening by mutableStateOf<Opening?>(null)
    private var job: Job? = null
    private var saveLauncher: ((SaveRequest) -> Unit)? = null

    fun open(item: FileItem, siblings: List<FileItem>) {
        known[item.id] = item
        when {
            item.isFolder -> nav.openFolder(item)
            item.isImage -> openMedia(item, if (siblings.any { it.id == item.id }) siblings else listOf(item))
            item.isVideo || item.isAudio -> nav.navigate(PlayerRoute(item.id))
            item.isPdf -> nav.navigate(PdfRoute(item.id))
            else -> openWith(item)
        }
    }

    /** Opens a photo or video full screen, swiping through [list] (a gallery or album). */
    fun openMedia(item: FileItem, list: List<FileItem>) {
        known[item.id] = item
        // Pager keys are the ids: they must be unique.
        graph.viewerItems.value = list.filter { it.isImage || it.isVideo }.distinctBy { it.id }.ifEmpty { listOf(item) }
        nav.navigate(ImageViewerRoute(item.id))
    }

    /** Downloads the file and hands it to another app (ACTION_VIEW). */
    fun openWith(item: FileItem) = downloadThen(item) { file -> view(item, file) }

    /** Downloads the file and offers it to the Android share sheet. */
    fun share(item: FileItem) = downloadThen(item) { file -> send(item, file) }

    /** Asks where to save the file on the device and downloads it there. */
    fun saveToDevice(item: FileItem) {
        val launcher = saveLauncher ?: return
        launcher(SaveRequest(item.name, item.mime, graph.downloader.contentPath(item)))
    }

    private fun downloadThen(item: FileItem, action: suspend (File) -> Unit) {
        job?.cancel()
        job = nav.scope.launch {
            opening = Opening(item.name, null)
            try {
                var last = 0L
                val file = graph.downloader.localCopy(item) { done, total ->
                    val now = SystemClock.uptimeMillis()
                    if (now - last > 150) {
                        last = now
                        opening = Opening(item.name, if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null)
                    }
                }
                opening = null
                action(file)
            } catch (e: CancellationException) {
                opening = null
                throw e
            } catch (e: Exception) {
                opening = null
                nav.showError(e)
            }
        }
    }

    private suspend fun contentUri(item: FileItem, file: File): Uri = withContext(Dispatchers.IO) {
        val authority = "${BuildConfig.APPLICATION_ID}.files"
        try {
            FileProvider.getUriForFile(nav.context, authority, file)
        } catch (_: IllegalArgumentException) {
            // Not under a shared path: copy it into the "open" cache first.
            val base = graph.downloader.openCacheDir().apply { mkdirs() }
            val dest = LocalPaths.itemFile(base, item.id, item.name)
            dest.parentFile?.mkdirs()
            file.copyTo(dest, overwrite = true)
            FileProvider.getUriForFile(nav.context, authority, dest)
        }
    }

    private suspend fun view(item: FileItem, file: File) {
        val uri = contentUri(item, file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, item.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            nav.context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            nav.showMessage(nav.string(R.string.viewer_no_app), nav.string(R.string.action_download)) { saveToDevice(item) }
        }
    }

    private suspend fun send(item: FileItem, file: File) {
        val uri = contentUri(item, file)
        val intent = Intent(Intent.ACTION_SEND)
            .setType(item.mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(item.name, uri)
        try {
            nav.context.startActivity(Intent.createChooser(intent, nav.string(R.string.action_share)))
        } catch (_: ActivityNotFoundException) {
            nav.showMessage(nav.string(R.string.viewer_no_app))
        }
    }

    @Composable
    fun Host() {
        saveLauncher = rememberSaveToDevice(nav)
        opening?.let { o ->
            ProgressDialog(
                title = stringResource(R.string.viewer_downloading, o.name),
                progress = o.progress,
                onCancel = {
                    job?.cancel()
                    opening = null
                },
            )
        }
    }

    companion object {
        /** Items recently opened, so viewers do not need to fetch them again. */
        val known = ConcurrentHashMap<String, FileItem>()
    }
}
