package dev.tidebox.app.upload

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import dev.tidebox.app.AppGraph
import dev.tidebox.app.core.apiCallUnit
import dev.tidebox.app.data.db.UploadEntity
import dev.tidebox.app.data.db.UploadState
import dev.tidebox.app.data.files.LocalPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Progress of the row being uploaded right now. */
data class UploadProgress(val id: Long, val sent: Long, val total: Long)

/** The persistent upload queue (Room + WorkManager). */
class UploadQueue(private val graph: AppGraph) {
    private val context get() = graph.context
    private val dao get() = graph.db.uploads()

    /** Adds content URIs; [copyToStaging] copies them first (shares from other apps). Returns how many were queued. */
    suspend fun enqueueUris(
        uris: List<Uri>,
        parentId: String?,
        parentLabel: String?,
        origin: String = "manual",
        copyToStaging: Boolean = false,
        onConflict: String? = null,
    ): Int = withContext(Dispatchers.IO) {
        val policy = onConflict ?: graph.settings.uploadConflict.first()
        val keepLocation = graph.settings.keepPhotoLocation.first()
        val resolver = context.contentResolver
        val rows = mutableListOf<UploadEntity>()
        for (rawUri in uris) {
            // Only other apps' content: never file:// or our own providers (private files).
            val uri = dev.tidebox.app.core.UriSafety.sanitize(context, rawUri) ?: continue
            try {
                val meta = queryMeta(resolver, uri)
                if (copyToStaging) {
                    val dir = LocalPaths.inside(graph.stagingDir(), UUID.randomUUID().toString())
                    dir.mkdirs()
                    val dest = LocalPaths.inside(dir, LocalPaths.safeName(meta.name))
                    // The original bytes (with the photo's location) when allowed; copied as they are.
                    val readFrom = if (keepLocation) MediaLocation.readUri(context, uri, meta.mime) else uri
                    (resolver.openInputStream(readFrom) ?: throw IOException("Cannot read $uri")).use { input ->
                        dest.outputStream().use { out -> input.copyTo(out, 256 * 1024) }
                    }
                    meta.modified?.let { dest.setLastModified(it) }
                    rows += UploadEntity(
                        sourceUri = Uri.fromFile(dest).toString(),
                        name = meta.name,
                        size = dest.length(),
                        mime = meta.mime,
                        modifiedAt = meta.modified,
                        parentId = parentId,
                        parentLabel = parentLabel,
                        onConflict = policy,
                        deleteSourceAfter = true,
                        origin = origin,
                    )
                } else {
                    var grant: String? = null
                    try {
                        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        grant = uri.toString()
                    } catch (_: SecurityException) {
                        // Not a persistable grant (e.g. a plain content URI): upload while it lasts.
                    }
                    val size = if (meta.size >= 0) meta.size else measure(resolver, uri)
                    rows += UploadEntity(
                        sourceUri = uri.toString(),
                        name = meta.name,
                        size = size,
                        mime = meta.mime,
                        modifiedAt = meta.modified,
                        parentId = parentId,
                        parentLabel = parentLabel,
                        onConflict = policy,
                        grantUri = grant,
                        origin = origin,
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // One unreadable item must not stop the others.
            }
        }
        if (rows.isNotEmpty()) {
            dao.insertAll(rows)
            kick()
        }
        rows.size
    }

    /** The files below a tree URI, listed by [prepareTree] and not queued yet. */
    class PreparedTree internal constructor(internal val treeUri: Uri?, internal val rows: List<UploadEntity>) {
        val count: Int get() = rows.size
        /** Whether there are photos or videos (whose location may need a permission). */
        val hasVisualMedia: Boolean get() = rows.any { MediaLocation.isVisualMedia(it.mime) }
    }

    /** Adds every file below a tree URI (ACTION_OPEN_DOCUMENT_TREE) with its relative path. */
    suspend fun enqueueTree(rawTreeUri: Uri, parentId: String?, parentLabel: String?): Int =
        commitTree(prepareTree(rawTreeUri, parentId, parentLabel))

    /** Lists every file below a tree URI (takes the persistable grant); [commitTree] queues them. */
    suspend fun prepareTree(rawTreeUri: Uri, parentId: String?, parentLabel: String?): PreparedTree = withContext(Dispatchers.IO) {
        val treeUri = dev.tidebox.app.core.UriSafety.sanitize(context, rawTreeUri)
            ?: return@withContext PreparedTree(null, emptyList())
        val resolver = context.contentResolver
        try {
            resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
        val policy = graph.settings.uploadConflict.first()
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootName = queryMeta(resolver, DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)).name
            .let { LocalPaths.safeName(it) }
        val rows = mutableListOf<UploadEntity>()
        walk(resolver, treeUri, rootId, rootName, 1, rows, parentId, parentLabel, policy)
        PreparedTree(treeUri, rows)
    }

    /** Queues what [prepareTree] listed (or gives the grant back when it is empty). */
    suspend fun commitTree(prepared: PreparedTree): Int = withContext(Dispatchers.IO) {
        val treeUri = prepared.treeUri ?: return@withContext 0
        val rows = prepared.rows
        if (rows.isNotEmpty()) {
            rows.chunked(500).forEach { dao.insertAll(it) }
            kick()
        } else {
            runCatching { context.contentResolver.releasePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        rows.size
    }

    /** Whether any of [uris] (other apps' content) is a photo or a video. */
    suspend fun hasVisualMedia(uris: List<Uri>): Boolean = withContext(Dispatchers.IO) {
        uris.any { raw ->
            val uri = dev.tidebox.app.core.UriSafety.sanitize(context, raw) ?: return@any false
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                ?: mimeOf(uri.lastPathSegment?.substringAfterLast('/') ?: "")
            MediaLocation.isVisualMedia(mime)
        }
    }

    private fun walk(
        resolver: ContentResolver,
        treeUri: Uri,
        docId: String,
        relPath: String,
        depth: Int,
        out: MutableList<UploadEntity>,
        parentId: String?,
        parentLabel: String?,
        policy: String,
    ) {
        if (depth > MAX_DEPTH) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val children = mutableListOf<Array<Any?>>()
        resolver.query(childrenUri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                children += arrayOf(
                    c.getString(0),
                    c.getString(1),
                    c.getString(2),
                    if (c.isNull(3)) -1L else c.getLong(3),
                    if (c.isNull(4)) null else c.getLong(4),
                )
            }
        }
        for (child in children) {
            val id = child[0] as String? ?: continue
            val name = LocalPaths.safeName(child[1] as String?)
            val mime = child[2] as String?
            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                walk(resolver, treeUri, id, "$relPath/$name", depth + 1, out, parentId, parentLabel, policy)
            } else {
                val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                val size = (child[3] as Long).takeIf { it >= 0 } ?: measure(resolver, uri)
                out += UploadEntity(
                    sourceUri = uri.toString(),
                    name = name,
                    size = size,
                    mime = mime,
                    modifiedAt = (child[4] as Long?)?.takeIf { it > 0 },
                    parentId = parentId,
                    parentLabel = parentLabel,
                    relativePath = relPath,
                    onConflict = policy,
                    grantUri = treeUri.toString(),
                    origin = "manual",
                )
            }
        }
    }

    /**
     * Queues a private local file (DocumentsProvider writes). The file is
     * deleted when the upload finishes.
     */
    suspend fun enqueueLocalFile(
        file: File,
        name: String,
        parentId: String?,
        onConflict: String,
        replaceIfEtag: String?,
        origin: String = "provider",
    ): Long {
        val id = dao.insert(
            UploadEntity(
                sourceUri = Uri.fromFile(file).toString(),
                name = name,
                size = file.length(),
                mime = mimeOf(name),
                modifiedAt = file.lastModified().takeIf { it > 0 },
                parentId = parentId,
                onConflict = onConflict,
                replaceIfEtag = replaceIfEtag,
                deleteSourceAfter = true,
                origin = origin,
            ),
        )
        kick()
        return id
    }

    /** Makes sure the worker runs when there is pending work. */
    fun kick() {
        graph.appScope.launch {
            val wifiOnly = graph.settings.uploadWifiOnly.first()
            val request = OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                // Uploads the user just asked for: start at once, even with the screen off.
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(WORK_NAME)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }

    suspend fun retry(id: Long, onConflict: String? = null) {
        val row = dao.get(id) ?: return
        val policyChanged = onConflict != null && onConflict != row.onConflict
        val sid = row.sessionId
        if (policyChanged && sid != null) {
            // A session keeps the policy it was opened with: give it up and start over.
            runCatching { apiCallUnit { graph.api().cancelUpload(sid) } }
        }
        dao.update(
            row.copy(
                state = UploadState.QUEUED,
                attempts = 0,
                errorCode = null,
                errorMessage = null,
                onConflict = onConflict ?: row.onConflict,
                sessionId = if (policyChanged) null else row.sessionId,
                offset = if (policyChanged) 0 else row.offset,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        kick()
    }

    suspend fun cancel(id: Long) {
        val row = dao.get(id) ?: return
        if (row.state == UploadState.DONE) return
        cancelledIds.update { it + id }
        dao.update(row.copy(state = UploadState.CANCELLED, updatedAt = System.currentTimeMillis()))
        val session = row.sessionId
        if (session != null) {
            graph.appScope.launch { runCatching { apiCallUnit { graph.api().cancelUpload(session) } } }
        }
        cleanupSource(row)
        releaseUnusedGrants()
    }

    suspend fun clearFinished() {
        dao.clearFinished()
        releaseUnusedGrants()
    }

    /** Deletes the private copy of a finished/cancelled row. */
    fun cleanupSource(row: UploadEntity) {
        if (!row.deleteSourceAfter) return
        val uri = Uri.parse(row.sourceUri)
        if (uri.scheme != "file") return
        val path = uri.path ?: return
        val file = File(path)
        val allowed = listOf(graph.stagingDir(), File(context.cacheDir, PROVIDER_WRITES))
        for (base in allowed) {
            val baseCanon = base.canonicalPath + File.separator
            val canon = runCatching { file.canonicalPath }.getOrNull() ?: return
            if (canon.startsWith(baseCanon)) {
                file.delete()
                // Remove the per-upload directory when it is now empty.
                val parent = file.parentFile
                if (parent != null && parent.canonicalPath.startsWith(baseCanon) && parent.list()?.isEmpty() == true) parent.delete()
                return
            }
        }
    }

    /** Releases persisted read grants no unfinished row needs any more. */
    suspend fun releaseUnusedGrants() = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        for (grant in dao.grantUris()) {
            if (dao.activeWithGrant(grant) == 0) {
                runCatching { resolver.releasePersistableUriPermission(Uri.parse(grant), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
        }
    }

    data class SourceMeta(val name: String, val size: Long, val mime: String?, val modified: Long?)

    private fun queryMeta(resolver: ContentResolver, uri: Uri): SourceMeta {
        if (uri.scheme == "file") {
            val f = File(uri.path ?: throw IOException("Bad file URI"))
            return SourceMeta(f.name, f.length(), mimeOf(f.name), f.lastModified().takeIf { it > 0 })
        }
        var name: String? = null
        var size = -1L
        var modified: Long? = null
        try {
            resolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !c.isNull(it) }?.let { name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
                    c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).takeIf { it >= 0 && !c.isNull(it) }
                        ?.let { modified = c.getLong(it).takeIf { v -> v > 0 } }
                }
            }
        } catch (_: Exception) {
            // Some providers refuse a null projection; fall back to the URI.
        }
        val finalName = LocalPaths.safeName(name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file")
        val mime = resolver.getType(uri) ?: mimeOf(finalName)
        return SourceMeta(finalName, size, mime, modified)
    }

    private fun measure(resolver: ContentResolver, uri: Uri): Long {
        try {
            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length >= 0) return afd.length
            }
        } catch (_: Exception) {
        }
        var total = 0L
        (resolver.openInputStream(uri) ?: throw IOException("Cannot read $uri")).use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
            }
        }
        return total
    }

    companion object {
        const val WORK_NAME = "upload-queue"
        const val PROVIDER_WRITES = "provider-writes"
        private const val MAX_DEPTH = 48

        private val _progress = MutableStateFlow<UploadProgress?>(null)
        /** The row being uploaded and its bytes (in memory, for the queue screen). */
        val progress: StateFlow<UploadProgress?> = _progress.asStateFlow()
        internal fun setProgress(p: UploadProgress?) {
            _progress.value = p
        }

        /** Rows the user cancelled while the worker may be uploading them. */
        internal val cancelledIds = MutableStateFlow<Set<Long>>(emptySet())

        fun mimeOf(name: String): String? =
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
    }
}
