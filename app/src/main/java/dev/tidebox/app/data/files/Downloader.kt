package dev.tidebox.app.data.files

import android.content.Context
import android.net.Uri
import dev.tidebox.app.core.ApiProvider
import dev.tidebox.app.core.NotPairedException
import dev.tidebox.app.core.SessionManager
import dev.tidebox.app.core.parseApiError
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.db.OfflineDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Downloads file bytes with the device token (OkHttp, off the main thread),
 * resuming partial downloads with `Range` + `If-Range`.
 */
class Downloader(
    private val context: Context,
    private val api: ApiProvider,
    private val sessions: SessionManager,
    private val offline: OfflineDao,
) {
    /** `/api/v1/files/{id}/content` of an item. */
    fun contentPath(item: FileItem): String = item.contentUrl ?: "/api/v1/files/${item.id}/content"

    fun absolute(pathOrUrl: String): String =
        (sessions.current ?: throw NotPairedException()).absolute(pathOrUrl)

    /**
     * Downloads [pathOrUrl] into [dest] (atomically, via `dest.part`). When
     * [etag] is given and a partial file exists, the download resumes.
     */
    suspend fun download(
        pathOrUrl: String,
        dest: File,
        etag: String? = null,
        progress: (done: Long, total: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        dest.parentFile?.mkdirs()
        val part = File(dest.path + ".part")
        val existing = if (etag != null && part.isFile) part.length() else 0L
        if (etag == null && part.exists()) part.delete()
        val builder = Request.Builder().url(absolute(pathOrUrl)).get()
        if (existing > 0) {
            builder.header("Range", "bytes=$existing-")
            builder.header("If-Range", etag!!)
        }
        api.okHttp.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 416) part.delete()
                throw parseApiError(response.code, runCatching { response.body.string() }.getOrNull(), response.header("Retry-After"))
            }
            val append = response.code == 206 && existing > 0
            val body = response.body
            val total = if (append) existing + body.contentLength() else body.contentLength()
            var done = if (append) existing else 0L
            java.io.FileOutputStream(part, append).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        progress(done, total)
                    }
                }
            }
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) throw IOException("Cannot move download into place")
        dest
    }

    /** Streams [pathOrUrl] into a content URI (Storage Access Framework "save to device"). */
    suspend fun downloadToUri(
        pathOrUrl: String,
        target: Uri,
        progress: (done: Long, total: Long) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(absolute(pathOrUrl)).get().build()
        api.okHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw parseApiError(response.code, runCatching { response.body.string() }.getOrNull(), response.header("Retry-After"))
            }
            val body = response.body
            val total = body.contentLength()
            val out: OutputStream = context.contentResolver.openOutputStream(target, "wt")
                ?: throw IOException("Cannot write to $target")
            out.use { o ->
                body.byteStream().use { input ->
                    val buf = ByteArray(128 * 1024)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        progress(done, total)
                    }
                }
            }
        }
    }

    /** Directory of temporary copies for "open with" and the PDF viewer. */
    fun openCacheDir(): File = File(context.cacheDir, "open")

    /**
     * A local copy of [item] for opening: the offline copy when it is current,
     * else a cached download (re-downloaded when the content etag changed).
     */
    suspend fun localCopy(item: FileItem, progress: (Long, Long) -> Unit = { _, _ -> }): File =
        lockFor(item.id).withLock { withContext(Dispatchers.IO) { localCopyLocked(item, progress) } }

    private val locks = HashMap<String, Mutex>()

    /** One mutex per item: two readers of the same file must not share one `.part`. */
    private fun lockFor(id: String): Mutex = synchronized(locks) {
        if (locks.size > 256) locks.entries.removeAll { !it.value.isLocked }
        locks.getOrPut(id) { Mutex() }
    }

    private suspend fun localCopyLocked(item: FileItem, progress: (Long, Long) -> Unit): File {
        offline.file(item.id)?.let { off ->
            val path = off.localPath
            if (path != null && (item.etag == null || off.etag == item.etag)) {
                val f = File(path)
                val offlineBase = File(context.filesDir, "offline").canonicalPath + File.separator
                if (f.isFile && f.canonicalPath.startsWith(offlineBase)) return f
            }
        }
        val base = openCacheDir().apply { mkdirs() }
        val dir = LocalPaths.itemDir(base, item.id)
        val dest = LocalPaths.itemFile(base, item.id, item.name)
        val tag = File(dir, ".etag")
        if (dest.isFile && item.etag != null && tag.isFile && tag.readText() == item.etag) return dest
        // Only plain files directly inside this item's own validated directory are removed.
        dir.listFiles()?.forEach { if (it.isFile && it.name != dest.name + ".part") it.delete() }
        download(contentPath(item), dest, item.etag, progress)
        if (item.etag != null) tag.writeText(item.etag)
        return dest
    }

    companion object {
        /** A file name that is safe on the local file system (see [LocalPaths.safeName]). */
        fun safeName(name: String): String = LocalPaths.safeName(name)
    }
}
