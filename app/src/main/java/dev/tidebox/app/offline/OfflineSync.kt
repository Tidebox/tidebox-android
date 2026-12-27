package dev.tidebox.app.offline

import android.util.Log
import dev.tidebox.app.AppGraph
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.db.OfflineFileEntity
import dev.tidebox.app.data.db.OfflinePinEntity
import dev.tidebox.app.data.files.LocalPaths
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/**
 * One offline sync pass (docs/mobile-api.md, "Changes feed"): incremental via
 * the changes feed when there is a cursor, full listing of the pins otherwise
 * (first run, `cursor_expired`, or a server without the changes feed).
 *
 * [onDownload] is called before each file download (progress notification).
 */
class OfflineSync(
    private val graph: AppGraph,
    private val onDownload: suspend (name: String) -> Unit,
) {
    private val dao = graph.db.offline()
    private val api = graph.api()
    private val settings = graph.settings
    private val pageSize = (graph.server.state.value.caps?.limits?.pageSizeMax ?: 1000).coerceIn(1, 1000)
    private val changesPage = (graph.server.state.value.caps?.limits?.changesPageMax ?: 1000).coerceIn(1, 1000)

    private var pins: List<OfflinePinEntity> = emptyList()
    private val pinIds get() = pins.map { it.id }.toSet()
    private val folderPinIds get() = pins.filter { it.isFolder }.map { it.id }.toSet()

    suspend fun run() {
        pins = dao.pins()
        if (pins.isEmpty()) return
        if (!graph.server.has(Feature.CHANGES)) {
            // The change log is off (or being rebuilt): reconcile by listing.
            fullReconcile()
            return
        }
        val cursor = settings.changesCursor()
        if (cursor == null) {
            fullResync()
            return
        }
        try {
            incremental(cursor)
        } catch (e: ApiException) {
            if (e.code == "cursor_expired" || e.code == "invalid_cursor") {
                settings.setChangesCursor(null)
                fullResync()
                return
            }
            throw e
        }
        // Pins added since the last pass (or restored from the trash) are listed in full.
        for (pin in pins) {
            val root = dao.file(pin.id)
            if (root == null || root.state in NEEDS_LISTING) reconcilePin(pin)
        }
        retryFailedDownloads()
    }

    /** The resynchronisation of the contract: cursor first, then list, then continue from that cursor. */
    private suspend fun fullResync() {
        val cursor = apiCall { api.changes() }.cursor
        fullReconcile()
        settings.setChangesCursor(cursor)
    }

    private suspend fun fullReconcile() {
        for (pin in pins) reconcilePin(pin)
        // Rows of pins that no longer exist.
        val ids = pinIds
        for (row in dao.allFiles()) {
            if (row.pinId !in ids) {
                graph.offline.deleteLocalCopy(row)
                dao.deleteFile(row.id)
            }
        }
    }

    private suspend fun incremental(start: String) {
        var cursor = start
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = apiCall { api.changes(since = cursor, limit = changesPage, withAncestors = true) }
            for (change in page.changes) {
                if (!LocalPaths.isSafeId(change.id)) {
                    Log.w(TAG, "Skipping change with an unexpected id")
                    continue
                }
                applyChange(change.id, change.op, change.item)
            }
            cursor = page.cursor
            settings.setChangesCursor(cursor)
            if (!page.hasMore) break
        }
    }

    private suspend fun applyChange(id: String, op: String, item: FileItem?) {
        val tracked = dao.file(id)
        if (item == null || op == "deleted") {
            if (id in pinIds) {
                dropPinContent(id, keepPin = false)
            } else if (tracked != null) {
                removeTracked(id, includeSelfPins = true)
            }
            return
        }
        if (item.isTrashed) {
            if (id in pinIds) {
                dropPinContent(id, keepPin = true)
            } else if (tracked != null) {
                removeTracked(id, includeSelfPins = true)
            }
            return
        }
        // A pinned root that comes back from the trash is listed again.
        if (id in pinIds && tracked?.state == "trashed") {
            dao.upsert(tracked.copy(state = "pending"))
            return
        }
        val pinId = pinFor(item)
        if (pinId == null) {
            // Moved out of every offline folder.
            if (tracked != null && tracked.pinId != tracked.id) removeTracked(id, includeSelfPins = false)
            return
        }
        val newlyTracked = tracked == null || tracked.pinId != pinId
        upsertTracked(item, pinId)
        if (item.isFolder && newlyTracked && id != pinId) {
            // Its content is not reported when only the folder moved: list it.
            walkFolder(item.id, pinId, null)
        }
    }

    /** The pin a live item belongs to, or null. */
    private suspend fun pinFor(item: FileItem): String? {
        if (item.id in pinIds) return item.id
        val folders = folderPinIds
        item.ancestorIds?.lastOrNull { it in folders }?.let { return it }
        if (item.ancestorIds == null) {
            // No ancestors in the answer: use the local tree.
            val parent = item.parentId?.let { dao.file(it) }
            if (parent != null && parent.isFolder && parent.state != "trashed") {
                return if (parent.id in folders) parent.id else parent.pinId.takeIf { it in pinIds }
            }
        }
        return null
    }

    /** Lists a pinned root again and reconciles every local row of it. */
    private suspend fun reconcilePin(pin: OfflinePinEntity) {
        val item = try {
            apiCall { api.file(pin.id) }.item
        } catch (e: ApiException) {
            if (e.status == 404) {
                dropPinContent(pin.id, keepPin = false)
                return
            }
            throw e
        }
        if (item.isTrashed) {
            dropPinContent(pin.id, keepPin = true)
            return
        }
        if (!item.isFolder) {
            upsertTracked(item, pin.id)
            return
        }
        val seen = mutableSetOf(pin.id)
        upsertTracked(item, pin.id, rootState = "listing")
        walkFolder(pin.id, pin.id, seen)
        for (row in dao.filesOfPin(pin.id)) {
            if (row.id !in seen) {
                graph.offline.deleteLocalCopy(row)
                dao.deleteFile(row.id)
            }
        }
        dao.file(pin.id)?.let { dao.upsert(it.copy(state = "ok", updatedAt = System.currentTimeMillis())) }
    }

    /** Lists [folderId] recursively and tracks everything below it under [pinId]. */
    private suspend fun walkFolder(folderId: String, pinId: String, seen: MutableSet<String>?) {
        val queue = ArrayDeque(listOf(folderId))
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            var cursor: String? = null
            do {
                currentCoroutineContext().ensureActive()
                val page = apiCall { api.children(current, sort = "name", limit = pageSize, cursor = cursor) }
                for (child in page.items) {
                    if (!LocalPaths.isSafeId(child.id)) continue
                    seen?.add(child.id)
                    upsertTracked(child, pinId)
                    if (child.isFolder) queue.addLast(child.id)
                }
                cursor = page.nextCursor
            } while (cursor != null)
        }
    }

    /** Stores the item's row and makes sure a file's local copy matches its content etag. */
    private suspend fun upsertTracked(item: FileItem, pinId: String, rootState: String? = null) {
        if (!LocalPaths.isSafeId(item.id)) return
        val existing = dao.file(item.id)
        // An item pinned on its own keeps its own pin.
        val owner = if (item.id in pinIds) item.id else pinId
        if (item.isFolder) {
            dao.upsert(
                OfflineFileEntity(
                    id = item.id,
                    parentId = item.parentId,
                    pinId = owner,
                    name = item.name,
                    isFolder = true,
                    rev = item.rev,
                    state = rootState ?: "ok",
                ),
            )
            return
        }
        val dest = LocalPaths.itemFile(graph.offlineDir(), item.id, item.name)
        val local = existing?.localPath?.let { File(it) }
        val upToDate = existing != null && local != null && local.isFile && existing.etag != null && existing.etag == item.etag
        var row = OfflineFileEntity(
            id = item.id,
            parentId = item.parentId,
            pinId = owner,
            name = item.name,
            isFolder = false,
            mime = item.mimeType,
            size = item.size ?: 0,
            etag = existing?.etag,
            rev = item.rev,
            localPath = existing?.localPath,
            state = if (upToDate) "ok" else "pending",
        )
        if (upToDate) {
            // Renamed on the server: rename the local copy too.
            if (local!!.canonicalPath != dest.canonicalPath) {
                dest.parentFile?.mkdirs()
                if (local.renameTo(dest)) row = row.copy(localPath = dest.path)
            }
            dao.upsert(row)
            return
        }
        dao.upsert(row)
        try {
            onDownload(item.name)
            graph.downloader.download(graph.downloader.contentPath(item), dest, item.etag)
            if (local != null && local.canonicalPath != dest.canonicalPath) {
                val base = graph.offlineDir().canonicalPath + File.separator
                if (local.canonicalPath.startsWith(base)) local.delete()
            }
            row = row.copy(etag = item.etag, localPath = dest.path, state = "ok", updatedAt = System.currentTimeMillis())
        } catch (e: ApiException) {
            if (e.isTransient) throw e
            // not_found (bytes missing on the server) and the like: keep going with the others.
            Log.w(TAG, "Offline download failed: ${e.code}")
            row = row.copy(state = "error", updatedAt = System.currentTimeMillis())
        }
        dao.upsert(row)
    }

    /** Files whose download failed earlier, retried with their current state. */
    private suspend fun retryFailedDownloads() {
        for (row in dao.filesNeedingDownload(100)) {
            currentCoroutineContext().ensureActive()
            val item = try {
                apiCall { api.file(row.id) }.item
            } catch (e: ApiException) {
                if (e.status == 404) {
                    removeTracked(row.id, includeSelfPins = true)
                    continue
                }
                if (e.isTransient) throw e
                continue
            }
            if (item.isTrashed) {
                applyChange(item.id, "trashed", item)
            } else {
                val pinId = pinFor(item) ?: row.pinId
                upsertTracked(item, pinId)
            }
        }
    }

    /** Removes the content of a pin; keeps the pin itself (state "trashed") when [keepPin]. */
    private suspend fun dropPinContent(pinId: String, keepPin: Boolean) {
        for (row in dao.filesOfPin(pinId)) {
            if (row.id != pinId && row.id in pinIds) continue
            graph.offline.deleteLocalCopy(row)
            dao.deleteFile(row.id)
        }
        if (keepPin) {
            val pin = pins.firstOrNull { it.id == pinId }
            dao.upsert(
                OfflineFileEntity(
                    id = pinId,
                    parentId = null,
                    pinId = pinId,
                    name = pin?.name ?: "",
                    isFolder = pin?.isFolder ?: false,
                    state = "trashed",
                ),
            )
        } else {
            dao.deletePin(pinId)
            pins = pins.filter { it.id != pinId }
        }
    }

    /** Removes a tracked item and, for a folder, everything tracked below it. */
    private suspend fun removeTracked(id: String, includeSelfPins: Boolean) {
        val row = dao.file(id) ?: return
        if (!includeSelfPins && row.pinId == row.id) return
        if (row.isFolder) {
            for (child in dao.children(id)) removeTracked(child.id, includeSelfPins = false)
        }
        graph.offline.deleteLocalCopy(row)
        dao.deleteFile(id)
    }

    private companion object {
        const val TAG = "OfflineSync"
        val NEEDS_LISTING = setOf("pending", "listing", "error")
    }
}
