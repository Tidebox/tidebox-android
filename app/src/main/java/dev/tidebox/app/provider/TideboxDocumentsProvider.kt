package dev.tidebox.app.provider

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.OperationCanceledException
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import dev.tidebox.app.AppGraph
import dev.tidebox.app.BuildConfig
import dev.tidebox.app.TideboxApp
import dev.tidebox.app.R
import dev.tidebox.app.ui.lock.AppLock
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.userMessage
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.files.LocalPaths
import dev.tidebox.app.upload.UploadQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.UUID

/**
 * Exposes Tidebox in the system Files app and in every app's file picker
 * (Storage Access Framework), with the device token. Document ids are the
 * server's item ids; the root folder is [ROOT_DOC].
 */
class TideboxDocumentsProvider : DocumentsProvider() {

    private val graph: AppGraph get() = (context!!.applicationContext as TideboxApp).graph
    private val authority = "${BuildConfig.APPLICATION_ID}.documents"

    override fun onCreate(): Boolean = true

    // ---- helpers ------------------------------------------------------------

    /** Runs [block] on IO, blocking this binder thread; cancellable through [signal]. */
    private fun <T> blocking(signal: CancellationSignal? = null, block: suspend CoroutineScope.() -> T): T {
        try {
            return runBlocking(Dispatchers.IO) {
                val job = async { block() }
                signal?.setOnCancelListener { job.cancel() }
                job.await()
            }
        } catch (e: CancellationException) {
            throw OperationCanceledException()
        } catch (e: OperationCanceledException) {
            throw e
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: Exception) {
            val ctx = context
            val message = if (ctx != null) runCatching { e.userMessage(ctx) }.getOrNull() else null
            throw FileNotFoundException(message ?: e.message ?: e.javaClass.simpleName)
        }
    }

    /** Validates a document id: [ROOT_DOC] or a server item id. */
    private fun checkId(documentId: String?): String {
        if (isLocked()) throw FileNotFoundException("Tidebox is locked: open the app to unlock it")
        if (documentId == ROOT_DOC) return ROOT_DOC
        if (!LocalPaths.isSafeId(documentId)) throw FileNotFoundException("Unknown document")
        return documentId!!
    }

    private fun serverId(documentId: String): String? = if (documentId == ROOT_DOC) null else documentId

    /** The app lock is on and engaged: the provider shows nothing and refuses every operation. */
    private fun isLocked(): Boolean {
        if (!AppLock.locked.value) return false
        return runCatching { runBlocking(Dispatchers.IO) { graph.settings.appLock.first() } }.getOrDefault(true)
    }

    private fun paired(): Boolean {
        val s = graph.sessions
        return s.isPaired && !s.revoked.value
    }

    private suspend fun fetch(id: String): FileItem = apiCall { graph.api().file(id) }.item

    private fun uploadsAvailable(): Boolean {
        val state = graph.server.state.value
        // Unknown yet (nothing cached): allow and let the queue report a too-old server.
        return !state.loaded || state.has(Feature.UPLOADS)
    }

    private fun notifyChildren(parentDocId: String?) {
        val ctx = context ?: return
        ctx.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(authority, parentDocId ?: ROOT_DOC), null)
    }

    private fun notifyDocument(docId: String) {
        val ctx = context ?: return
        ctx.contentResolver.notifyChange(DocumentsContract.buildDocumentUri(authority, docId), null)
    }

    private fun addRow(cursor: MatrixCursor, item: FileItem) {
        val canUpload = uploadsAvailable()
        var flags = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or
            Document.FLAG_SUPPORTS_MOVE or Document.FLAG_SUPPORTS_COPY
        if (item.isFolder) {
            if (canUpload) flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
        } else {
            if (canUpload) flags = flags or Document.FLAG_SUPPORTS_WRITE
            if (item.thumbnailUrl != null) flags = flags or Document.FLAG_SUPPORTS_THUMBNAIL
        }
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, item.id)
            add(Document.COLUMN_DISPLAY_NAME, item.name)
            add(Document.COLUMN_MIME_TYPE, if (item.isFolder) Document.MIME_TYPE_DIR else item.mime)
            add(Document.COLUMN_SIZE, item.size)
            add(Document.COLUMN_LAST_MODIFIED, Format.parseMillis(item.modifiedAt ?: item.updatedAt))
            add(Document.COLUMN_FLAGS, flags)
        }
    }

    private fun addRootRow(cursor: MatrixCursor) {
        var flags = 0
        if (uploadsAvailable()) flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, ROOT_DOC)
            add(Document.COLUMN_DISPLAY_NAME, context!!.getString(R.string.app_name))
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_SIZE, null)
            add(Document.COLUMN_LAST_MODIFIED, null)
            add(Document.COLUMN_FLAGS, flags)
        }
    }

    // ---- roots & queries ----------------------------------------------------

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        cursor.setNotificationUri(context!!.contentResolver, DocumentsContract.buildRootsUri(authority))
        if (!paired() || isLocked()) return cursor
        runCatching { runBlocking(Dispatchers.IO) { graph.server.loadCached() } }
        val state = graph.server.state.value
        if (state.loaded && !state.has(Feature.FILES)) return cursor
        val session = graph.sessions.current ?: return cursor
        cursor.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_ID)
            add(Root.COLUMN_DOCUMENT_ID, ROOT_DOC)
            add(Root.COLUMN_TITLE, context!!.getString(R.string.app_name))
            add(Root.COLUMN_SUMMARY, session.userEmail.ifBlank { session.serverName ?: Uri.parse(session.baseUrl).host })
            add(
                Root.COLUMN_FLAGS,
                Root.FLAG_SUPPORTS_IS_CHILD or Root.FLAG_SUPPORTS_SEARCH or
                    (if (uploadsAvailable()) Root.FLAG_SUPPORTS_CREATE else 0),
            )
            add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            add(Root.COLUMN_MIME_TYPES, "*/*")
        }
        return cursor
    }

    override fun queryDocument(documentId: String?, projection: Array<out String>?): Cursor {
        val id = checkId(documentId)
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        if (!paired()) throw FileNotFoundException("Not paired")
        if (id == ROOT_DOC) {
            addRootRow(cursor)
        } else {
            addRow(cursor, blocking { fetch(id) })
        }
        cursor.setNotificationUri(context!!.contentResolver, DocumentsContract.buildDocumentUri(authority, id))
        return cursor
    }

    override fun queryChildDocuments(parentDocumentId: String?, projection: Array<out String>?, sortOrder: String?): Cursor {
        val id = checkId(parentDocumentId)
        if (!paired()) throw FileNotFoundException("Not paired")
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val items = blocking {
            val api = graph.api()
            val all = mutableListOf<FileItem>()
            var cursorToken: String? = null
            do {
                val page = apiCall { api.children(serverId(id) ?: "root", sort = "name", limit = 1000, cursor = cursorToken) }
                all += page.items
                cursorToken = page.nextCursor
            } while (cursorToken != null && all.size < MAX_CHILDREN)
            all.distinctBy { it.id }
        }
        items.forEach { addRow(cursor, it) }
        cursor.setNotificationUri(context!!.contentResolver, DocumentsContract.buildChildDocumentsUri(authority, id))
        return cursor
    }

    override fun querySearchDocuments(rootId: String?, query: String?, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val q = query?.trim().orEmpty()
        if (!paired() || isLocked() || q.isEmpty()) return cursor
        val items = blocking { apiCall { graph.api().search(q = q.take(200), limit = 100) }.items }
        items.forEach { addRow(cursor, it) }
        return cursor
    }

    override fun getDocumentType(documentId: String?): String {
        val id = checkId(documentId)
        if (id == ROOT_DOC) return Document.MIME_TYPE_DIR
        val item = blocking { fetch(id) }
        return if (item.isFolder) Document.MIME_TYPE_DIR else item.mime
    }

    override fun isChildDocument(parentDocumentId: String?, documentId: String?): Boolean {
        val parent = runCatching { checkId(parentDocumentId) }.getOrNull() ?: return false
        val child = runCatching { checkId(documentId) }.getOrNull() ?: return false
        if (child == ROOT_DOC || parent == child) return false
        if (!paired()) return false
        if (parent == ROOT_DOC) return true
        return try {
            blocking { apiCall { graph.api().path(child) }.path }
                .dropLast(1)
                .any { it.id == parent }
        } catch (_: FileNotFoundException) {
            false
        }
    }

    override fun findDocumentPath(parentDocumentId: String?, childDocumentId: String?): DocumentsContract.Path {
        val child = checkId(childDocumentId)
        val ids = if (child == ROOT_DOC) {
            listOf(ROOT_DOC)
        } else {
            val trail = blocking { apiCall { graph.api().path(child) }.path }
            listOf(ROOT_DOC) + trail.mapNotNull { it.id }
        }
        if (parentDocumentId == null) return DocumentsContract.Path(ROOT_ID, ids)
        val parent = checkId(parentDocumentId)
        val start = ids.indexOf(parent)
        if (start < 0) throw FileNotFoundException("Not a descendant")
        return DocumentsContract.Path(null, ids.drop(start))
    }

    // ---- bytes --------------------------------------------------------------

    override fun openDocument(documentId: String?, mode: String?, signal: CancellationSignal?): ParcelFileDescriptor {
        val id = checkId(documentId)
        if (id == ROOT_DOC) throw FileNotFoundException("A folder has no content")
        if (!paired()) throw FileNotFoundException("Not paired")
        val m = mode ?: "r"
        val item = blocking(signal) { fetch(id) }
        if (item.isFolder) throw FileNotFoundException("A folder has no content")
        val writes = m.contains('w') || m.contains('a')
        if (!writes) {
            val file = blocking(signal) { graph.downloader.localCopy(item) }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        if (!uploadsAvailable()) throw FileNotFoundException(context!!.getString(R.string.server_too_old_text))

        // Writes go to a private temp file and are uploaded when the caller closes it.
        // Only FileNotFoundException crosses Binder: convert every other I/O failure.
        val base = File(context!!.cacheDir, UploadQueue.PROVIDER_WRITES)
        val dir: File
        val temp: File
        try {
            base.mkdirs()
            dir = LocalPaths.inside(base, UUID.randomUUID().toString()).apply { mkdirs() }
            temp = LocalPaths.inside(dir, LocalPaths.safeName(item.name))
            val keepsContent = !m.contains('t') && (m.contains('r') || m.contains('a'))
            if (keepsContent) {
                val current = blocking(signal) { graph.downloader.localCopy(item) }
                current.copyTo(temp, overwrite = true)
            } else {
                temp.createNewFile()
            }
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: Exception) {
            throw FileNotFoundException(e.message ?: e.javaClass.simpleName)
        }
        val before = temp.lastModified() to temp.length()
        val modeBits = ParcelFileDescriptor.parseMode(m)
        val handler = Handler(Looper.getMainLooper())
        return ParcelFileDescriptor.open(temp, modeBits, handler) { error ->
            val changed = (temp.lastModified() to temp.length()) != before || m.contains('t')
            if (error != null || !changed) {
                temp.delete()
                dir.delete()
                return@open
            }
            graph.appScope.launch {
                graph.uploads.enqueueLocalFile(
                    file = temp,
                    name = item.name,
                    parentId = item.parentId,
                    onConflict = "replace",
                    replaceIfEtag = item.etag,
                    origin = "provider",
                )
                notifyDocument(id)
                notifyChildren(item.parentId)
            }
        }
    }

    override fun openDocumentThumbnail(documentId: String?, sizeHint: Point?, signal: CancellationSignal?): AssetFileDescriptor {
        val id = checkId(documentId)
        if (id == ROOT_DOC) throw FileNotFoundException("No thumbnail")
        val file = blocking(signal) {
            val item = fetch(id)
            val thumb = item.thumbnailUrl ?: throw FileNotFoundException("No thumbnail")
            val base = File(context!!.cacheDir, "provider-thumbs").apply { mkdirs() }
            val target = LocalPaths.inside(base, LocalPaths.safeId(id) + "-" + sha1(thumb).take(16))
            if (!target.isFile || target.length() == 0L) graph.downloader.download(thumb, target)
            target
        }
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    // ---- writes -------------------------------------------------------------

    override fun createDocument(parentDocumentId: String?, mimeType: String?, displayName: String?): String {
        val parent = checkId(parentDocumentId)
        if (!paired()) throw FileNotFoundException("Not paired")
        val name = displayName?.trim().orEmpty().ifEmpty { "file" }
        val parentId = serverId(parent)
        val newId = blocking {
            if (mimeType == Document.MIME_TYPE_DIR) {
                createFolder(parentId, name)
            } else {
                if (!uploadsAvailable()) throw FileNotFoundException(context!!.getString(R.string.server_too_old_text))
                // An empty upload creates the file at once; the caller then writes it ("w" -> replace).
                val body = buildJsonObject {
                    put("name", name)
                    put("parent_id", parentId)
                    put("size", 0)
                    mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }?.let { put("mime", it) }
                    put("on_conflict", "keep_both")
                }
                val done = apiCall { graph.api().openUpload(body) }
                done.item?.id ?: throw FileNotFoundException("The server did not create the file")
            }
        }
        notifyChildren(parent)
        return newId
    }

    private suspend fun createFolder(parentId: String?, name: String): String {
        var attempt = 1
        while (true) {
            val candidate = if (attempt == 1) name else "$name ($attempt)"
            try {
                val body = buildJsonObject {
                    put("parent_id", parentId)
                    put("name", candidate)
                }
                return apiCall { graph.api().createFolder(body) }.item.id
            } catch (e: ApiException) {
                if (e.code != "name_conflict" || attempt >= 50) throw e
                attempt++
            }
        }
    }

    override fun renameDocument(documentId: String?, displayName: String?): String? {
        val id = checkId(documentId)
        if (id == ROOT_DOC) throw FileNotFoundException("The root cannot be renamed")
        val name = displayName?.trim().orEmpty()
        if (name.isEmpty()) throw FileNotFoundException("Empty name")
        val item = blocking { apiCall { graph.api().updateFile(id, buildJsonObject { put("name", name) }) }.item }
        notifyDocument(id)
        notifyChildren(item.parentId)
        return null // ids never change on rename
    }

    override fun deleteDocument(documentId: String?) {
        val id = checkId(documentId)
        if (id == ROOT_DOC) throw FileNotFoundException("The root cannot be deleted")
        val parentId = blocking {
            val parent = runCatching { fetch(id).parentId }.getOrNull()
            apiCall { graph.api().trash(buildJsonObject { put("ids", buildJsonArray { add(id) }) }) }
            parent
        }
        revokeDocumentPermission(id)
        notifyChildren(parentId)
    }

    override fun removeDocument(documentId: String?, parentDocumentId: String?) = deleteDocument(documentId)

    override fun moveDocument(sourceDocumentId: String?, sourceParentDocumentId: String?, targetParentDocumentId: String?): String {
        val id = checkId(sourceDocumentId)
        val target = checkId(targetParentDocumentId)
        if (id == ROOT_DOC) throw FileNotFoundException("The root cannot be moved")
        blocking {
            apiCall { graph.api().move(moveBody(id, serverId(target))) }
        }
        notifyChildren(sourceParentDocumentId?.let { runCatching { checkId(it) }.getOrNull() })
        notifyChildren(target)
        return id
    }

    override fun copyDocument(sourceDocumentId: String?, targetParentDocumentId: String?): String {
        val id = checkId(sourceDocumentId)
        val target = checkId(targetParentDocumentId)
        if (id == ROOT_DOC) throw FileNotFoundException("The root cannot be copied")
        val result = blocking { apiCall { graph.api().copy(moveBody(id, serverId(target))) } }
        notifyChildren(target)
        return result.ids.firstOrNull()
            ?: throw FileNotFoundException(context!!.getString(R.string.provider_copy_queued))
    }

    private fun moveBody(id: String, targetId: String?) = buildJsonObject {
        put("ids", buildJsonArray { add(id) })
        put("target_id", targetId) // the key must be present; null = root
        put("on_conflict", "keep_both")
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val ROOT_ID = "tidebox"
        const val ROOT_DOC = "root"
        private const val MAX_CHILDREN = 20000

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_MIME_TYPES,
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
        )
    }
}
