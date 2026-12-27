package dev.tidebox.app.upload

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.ApiProvider
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.UploadSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit

/** What to upload and where. */
data class UploadRequest(
    val uri: Uri,
    val name: String,
    val size: Long,
    val parentId: String?,
    val relativePath: String? = null,
    val mime: String? = null,
    /** Epoch milliseconds, sent as `modified_at`. */
    val modifiedAt: Long? = null,
    val sha256: String? = null,
    val onConflict: String = "keep_both",
    val replaceIfEtag: String? = null,
    /** An open session to resume (from the queue's database row). */
    val sessionId: String? = null,
    /** When a replace finds the file changed on the server, store a conflict copy (keep_both) instead of failing. */
    val conflictCopyOnPrecondition: Boolean = true,
)

interface UploadListener {
    /** A session was opened or advanced: persist it to resume after a crash. */
    suspend fun onSession(sessionId: String?, offset: Long) {}

    /** Bytes confirmed or being sent, of [total]. Called often; keep it cheap. */
    fun onProgress(sent: Long, total: Long) {}
}

/**
 * The resumable upload protocol of docs/mobile-api.md (Uploads, rev 2):
 * open a session, PATCH chunks at the server's offset, resume after errors.
 * Returns the completion shape (`complete: true`, `outcome`, `item`).
 */
class Uploader(private val context: Context, private val apiProvider: ApiProvider) {

    suspend fun upload(req: UploadRequest, listener: UploadListener = object : UploadListener {}): UploadSession =
        withContext(Dispatchers.IO) {
            val api = apiProvider.api()
            var sessionId = req.sessionId
            var restarts = 0
            var onConflict = req.onConflict
            var replaceIfEtag = req.replaceIfEtag
            while (true) {
                var session: UploadSession? = null
                if (sessionId != null) {
                    session = try {
                        apiCall { api.uploadStatus(sessionId!!) }
                    } catch (e: ApiException) {
                        if (e.code == "not_found" || e.code == "upload_lost" || e.status == 404 || e.status == 410) null else throw e
                    }
                    if (session == null) {
                        sessionId = null
                        listener.onSession(null, 0)
                    }
                }
                if (session == null) {
                    session = try {
                        apiCall { api.openUpload(openBody(req, onConflict, replaceIfEtag)) }
                    } catch (e: ApiException) {
                        if (e.code == "precondition_failed" && replaceIfEtag != null && req.conflictCopyOnPrecondition) {
                            // The file changed on the server since it was read: keep ours as a copy.
                            onConflict = "keep_both"
                            replaceIfEtag = null
                            continue
                        }
                        throw e
                    }
                }
                if (session.complete) return@withContext session
                sessionId = session.id ?: throw IOException("Upload session without id")
                listener.onSession(sessionId, session.offset)
                val chunkSize = (session.chunkSize ?: DEFAULT_CHUNK).coerceAtMost(session.maxChunk ?: Long.MAX_VALUE).coerceAtLeast(MIN_CHUNK)
                try {
                    return@withContext sendChunks(req, sessionId, session.offset, chunkSize, listener)
                } catch (e: ApiException) {
                    when (e.code) {
                        "not_found", "upload_lost" -> {
                            if (++restarts > MAX_RESTARTS) throw e
                            sessionId = null
                            listener.onSession(null, 0)
                        }
                        "checksum_mismatch" -> {
                            // The source changed while uploading; start over once.
                            if (++restarts > 1) throw e
                            sessionId = null
                            listener.onSession(null, 0)
                        }
                        "precondition_failed" -> {
                            if (replaceIfEtag != null && req.conflictCopyOnPrecondition) {
                                onConflict = "keep_both"
                                replaceIfEtag = null
                                sessionId = null
                                listener.onSession(null, 0)
                            } else {
                                throw e
                            }
                        }
                        else -> throw e
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }

    private suspend fun sendChunks(
        req: UploadRequest,
        sessionId: String,
        startOffset: Long,
        chunkSize: Long,
        listener: UploadListener,
    ): UploadSession {
        val api = apiProvider.api()
        var offset = startOffset
        var networkFailures = 0
        // Bounds for answers that do not move the upload forward (finalize, locked, offset fixes).
        var stalls = 0
        fun stalled() {
            if (++stalls > MAX_STALLS) throw IOException("The upload does not progress on the server")
        }
        while (true) {
            val len = minOf(chunkSize, req.size - offset)
            if (len <= 0) {
                // Everything is there but no completion was seen: ask the server to finish.
                stalled()
                if (stalls > 1) delay(1000L * stalls)
                val s = apiCall { api.finalizeUpload(sessionId) }
                if (s.complete) return s
                offset = s.offset
                continue
            }
            val body = ChunkBody(context.contentResolver, req.uri, offset, len) { sentInChunk ->
                listener.onProgress(offset + sentInChunk, req.size)
            }
            try {
                val s = apiCall { api.uploadChunk(sessionId, offset, body) }
                networkFailures = 0
                if (s.complete) {
                    listener.onProgress(req.size, req.size)
                    return s
                }
                if (s.offset > offset) stalls = 0 else stalled()
                offset = s.offset
                listener.onSession(sessionId, offset)
                listener.onProgress(offset, req.size)
            } catch (e: ApiException) {
                when (e.code) {
                    "offset_mismatch", "offset_required" -> {
                        stalled()
                        offset = e.longField("offset") ?: currentOffset(sessionId)
                    }
                    "locked" -> {
                        stalled()
                        delay(1500L * stalls)
                        val s = apiCall { api.uploadStatus(sessionId) }
                        if (s.complete) return s
                        offset = s.offset
                    }
                    else -> {
                        if (e.isTransient && ++networkFailures <= 3) {
                            delay(2000L * networkFailures)
                            val s = apiCall { api.uploadStatus(sessionId) }
                            if (s.complete) return s
                            offset = s.offset
                        } else {
                            throw e
                        }
                    }
                }
            } catch (e: IOException) {
                if (e is SourceException) throw e
                if (++networkFailures > 3) throw e
                delay(2000L * networkFailures)
                // The chunk may have arrived; HEAD/GET tells where to continue (and finishes).
                val s = try {
                    apiCall { api.uploadStatus(sessionId) }
                } catch (_: IOException) {
                    continue
                }
                if (s.complete) return s
                offset = s.offset
            }
        }
    }

    private suspend fun currentOffset(sessionId: String): Long =
        apiCall { apiProvider.api().uploadStatus(sessionId) }.offset

    private fun openBody(req: UploadRequest, onConflict: String, replaceIfEtag: String?) = buildJsonObject {
        put("name", req.name)
        put("parent_id", req.parentId)
        req.relativePath?.takeIf { it.isNotBlank() }?.let { put("relative_path", it) }
        put("size", req.size)
        req.modifiedAt?.let { put("modified_at", Instant.ofEpochMilli(it).truncatedTo(ChronoUnit.SECONDS).toString()) }
        req.mime?.let { put("mime", it) }
        req.sha256?.let { put("sha256", it) }
        put("on_conflict", onConflict)
        if (onConflict == "replace" && replaceIfEtag != null) put("replace_if_etag", replaceIfEtag)
    }

    companion object {
        const val DEFAULT_CHUNK = 16L * 1024 * 1024
        const val MIN_CHUNK = 256L * 1024
        const val MAX_RESTARTS = 2
        const val MAX_STALLS = 8

        /** Streaming lower-case hex SHA-256 of a content URI. */
        suspend fun sha256(resolver: ContentResolver, uri: Uri): String = withContext(Dispatchers.IO) {
            val md = MessageDigest.getInstance("SHA-256")
            (resolver.openInputStream(uri) ?: throw SourceException("Cannot read $uri")).use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }

        /** Opens [uri] positioned at [offset] (seeking when the descriptor allows it). */
        fun openAt(resolver: ContentResolver, uri: Uri, offset: Long): InputStream {
            if (offset > 0) {
                try {
                    val pfd = resolver.openFileDescriptor(uri, "r")
                    if (pfd != null) {
                        val fis = FileInputStream(pfd.fileDescriptor)
                        try {
                            fis.channel.position(offset)
                            return object : java.io.FilterInputStream(fis) {
                                override fun close() {
                                    try { super.close() } finally { pfd.close() }
                                }
                            }
                        } catch (_: Exception) {
                            fis.close()
                            pfd.close()
                        }
                    }
                } catch (_: Exception) {
                    // fall back to skipping
                }
            }
            val input = resolver.openInputStream(uri) ?: throw SourceException("Cannot read $uri")
            var toSkip = offset
            while (toSkip > 0) {
                val skipped = input.skip(toSkip)
                if (skipped <= 0) {
                    if (input.read() < 0) {
                        input.close()
                        throw SourceException("Source is shorter than expected")
                    }
                    toSkip--
                } else {
                    toSkip -= skipped
                }
            }
            return input
        }
    }
}

/** The local source cannot be read any more (deleted, permission revoked). Not retryable. */
class SourceException(message: String) : IOException(message)

/** Streams [length] bytes of [uri] from [offset]; can be written again on retry. */
private class ChunkBody(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val offset: Long,
    private val length: Long,
    private val progress: (Long) -> Unit,
) : RequestBody() {
    override fun contentType(): MediaType = OCTET
    override fun contentLength(): Long = length
    override fun isOneShot(): Boolean = false

    override fun writeTo(sink: BufferedSink) {
        val input = try {
            Uploader.openAt(resolver, uri, offset)
        } catch (e: SecurityException) {
            throw SourceException(e.message ?: "Permission denied")
        } catch (e: java.io.FileNotFoundException) {
            throw SourceException(e.message ?: "Not found")
        }
        input.use { stream ->
            val buf = ByteArray(64 * 1024)
            var remaining = length
            var sent = 0L
            var lastReport = 0L
            while (remaining > 0) {
                val n = stream.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) throw SourceException("Source ended early (changed while uploading?)")
                sink.write(buf, 0, n)
                remaining -= n
                sent += n
                if (sent - lastReport >= 256 * 1024 || remaining == 0L) {
                    lastReport = sent
                    progress(sent)
                }
            }
        }
    }

    private companion object {
        val OCTET = "application/octet-stream".toMediaType()
    }
}
