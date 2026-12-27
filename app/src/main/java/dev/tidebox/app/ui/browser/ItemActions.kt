package dev.tidebox.app.ui.browser

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.AppJson
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.core.apiCallUnit
import dev.tidebox.app.data.api.CopyResult
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.api.MoveConflict
import dev.tidebox.app.data.api.MoveResult
import dev.tidebox.app.data.api.PathEntry
import dev.tidebox.app.ui.common.ConfirmDialog
import dev.tidebox.app.ui.common.FolderPickerDialog
import dev.tidebox.app.ui.common.PickedFolder
import dev.tidebox.app.ui.common.TextInputDialog
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.DetailsRoute
import dev.tidebox.app.ui.nav.FileSharesRoute
import dev.tidebox.app.ui.viewer.SaveRequest
import dev.tidebox.app.ui.viewer.rememberSaveToDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A move or copy waiting for its conflicts to be resolved. */
data class PendingTransfer(
    val items: List<FileItem>,
    val target: PickedFolder,
    val copy: Boolean,
    val conflicts: List<MoveConflict>,
)

/**
 * Actions on files and folders shared by every list (browser, recent, starred,
 * search, details): rename, star, trash with undo, move/copy with the conflict
 * dialog, offline, links, save to device. [onChanged] reloads the caller's list.
 *
 * Items another account shared with this one (people sharing, [FileItem.isShared])
 * offer only what their `can` allows: no star, links or offline; rename,
 * move and delete when allowed; a move stays inside the shared folder
 * ([sharedRoot]) and a delete asks first (it goes to the owner's trash, no undo).
 * A `403 permission_denied` reloads the list: the share may have changed.
 */
class ItemActions(
    val nav: AppNavigator,
    private val onChangedState: State<() -> Unit>,
    private val saveState: State<(SaveRequest) -> Unit>,
) {
    private val graph get() = nav.graph
    private fun changed() = onChangedState.value()

    var renameTarget by mutableStateOf<FileItem?>(null)
    var transferPick by mutableStateOf<Pair<List<FileItem>, Boolean>?>(null)
    var pendingTransfer by mutableStateOf<PendingTransfer?>(null)
    var busy by mutableStateOf(false)
        private set

    /** The topmost shared folder of the listing (set by the browser): moves of shared items stay below it. */
    var sharedRoot by mutableStateOf<PathEntry?>(null)

    /** Shared items waiting for the "goes to the owner's trash" confirmation. */
    var sharedTrash by mutableStateOf<List<FileItem>?>(null)

    /** Shows the error; a permission that changed meanwhile also reloads the list. */
    private fun failed(e: Exception) {
        nav.showError(e)
        if (e is ApiException && e.code == "permission_denied") changed()
    }

    fun details(item: FileItem) = nav.navigate(DetailsRoute(item.id))

    fun shareLinks(item: FileItem) = nav.navigate(FileSharesRoute(item.id))

    fun save(item: FileItem) {
        if (item.isFolder) return
        saveState.value(SaveRequest(item.name, item.mime, item.contentUrl ?: "/api/v1/files/${item.id}/content"))
    }

    fun rename(item: FileItem) {
        renameTarget = item
    }

    private fun doRename(item: FileItem, name: String) {
        if (name == item.name) return
        nav.scope.launch {
            try {
                apiCall {
                    graph.api().updateFile(item.id, buildJsonObject { put("name", name) }, ifMatch = "\"r${item.rev}\"")
                }
                changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                failed(e)
                if (e.code == "precondition_failed") changed()
            } catch (e: Exception) {
                nav.showError(e)
            }
        }
    }

    /** Stars all [items], or unstars them when all are starred already. */
    fun toggleStar(items: List<FileItem>) {
        if (items.isEmpty()) return
        val star = !items.all { it.isStarred }
        nav.scope.launch {
            try {
                val api = graph.api()
                items.filter { it.isStarred != star }.forEach { item ->
                    apiCallUnit { api.updateFile(item.id, buildJsonObject { put("is_starred", star) }) }
                }
                nav.showMessage(nav.string(if (star) R.string.browser_starred_done else R.string.browser_unstarred_done))
                changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
                changed()
            }
        }
    }

    /**
     * Moves to the trash, with an "Undo" that restores. Shared items ask first:
     * they go to the owner's trash, which only the owner can restore from.
     */
    fun trash(items: List<FileItem>) {
        if (items.isEmpty()) return
        // A mix (search results): the account's own items go at once, with undo;
        // the shared ones after the confirmation.
        val (shared, own) = items.partition { it.isShared }
        if (own.isNotEmpty()) doTrash(own, undo = true)
        if (shared.isNotEmpty()) sharedTrash = shared
    }

    private fun doTrash(items: List<FileItem>, undo: Boolean) {
        nav.scope.launch {
            try {
                val ids = items.map { it.id }
                val result = apiCall {
                    graph.api().trash(buildJsonObject { putJsonArray("ids") { ids.forEach { add(it) } } })
                }
                changed()
                val trashed = result.trashed
                if (trashed.isNotEmpty() && !undo) {
                    nav.showMessage(nav.context.resources.getQuantityString(R.plurals.browser_trashed, trashed.size, trashed.size))
                } else if (trashed.isNotEmpty()) {
                    nav.showMessage(
                        nav.context.resources.getQuantityString(R.plurals.browser_trashed, trashed.size, trashed.size),
                        nav.string(R.string.browser_undo),
                    ) { restore(trashed) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    private fun restore(ids: List<String>) {
        nav.scope.launch {
            try {
                apiCall { graph.api().restore(buildJsonObject { putJsonArray("ids") { ids.forEach { add(it) } } }) }
                changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
            }
        }
    }

    /** Pins items for offline use, or unpins them when all are pinned. */
    fun toggleOffline(items: List<FileItem>, pinned: Set<String>) {
        if (items.isEmpty()) return
        val unpin = items.all { it.id in pinned }
        nav.scope.launch {
            try {
                if (unpin) {
                    items.forEach { graph.offline.unpin(it.id) }
                    nav.showMessage(nav.string(R.string.browser_offline_removed))
                } else {
                    items.filter { it.id !in pinned }.forEach { graph.offline.pin(it) }
                    nav.showMessage(nav.string(R.string.browser_offline_added))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
            }
        }
    }

    fun move(items: List<FileItem>) {
        if (items.isNotEmpty()) transferPick = items to false
    }

    /** One copy takes items of one account only (the server refuses a mix of owners). */
    fun canCopy(items: List<FileItem>): Boolean = items.map { it.owner?.id }.distinct().size <= 1

    /**
     * Whether [items] may be moved: the account's own, or shared items the share
     * lets this account move, inside a listing that knows its shared folder.
     */
    fun canMove(items: List<FileItem>): Boolean {
        if (items.none { it.isShared }) return true
        return items.all { it.isShared && it.canMove } && sharedRoot != null
    }

    fun copy(items: List<FileItem>) {
        if (items.isNotEmpty()) transferPick = items to true
    }

    /**
     * Runs a move/copy. The first attempt uses `on_conflict: fail`, so that the
     * user decides about every clash in the conflict dialog.
     */
    private fun runTransfer(
        items: List<FileItem>,
        target: PickedFolder,
        copy: Boolean,
        resolutions: Map<String, String>? = null,
        onFileConflict: String = "keep_both",
    ) {
        busy = true
        nav.scope.launch {
            try {
                val body = buildJsonObject {
                    putJsonArray("ids") { items.forEach { add(it.id) } }
                    put("target_id", target.folderId)
                    put("on_conflict", if (resolutions == null) "fail" else "keep_both")
                    put("on_file_conflict", onFileConflict)
                    if (!resolutions.isNullOrEmpty()) {
                        putJsonObject("resolutions") { resolutions.forEach { (k, v) -> put(k, v) } }
                    }
                    if (!copy) putJsonObject("expected_revs") { items.forEach { put(it.id, it.rev) } }
                }
                val where = target.label.ifEmpty { nav.string(R.string.root_folder) }
                if (copy) {
                    val r: CopyResult = apiCall { graph.api().copy(body) }
                    if (r.queued) {
                        nav.showMessage(nav.string(R.string.browser_copy_queued, where), long = true)
                        r.job?.let { watchCopyJob(it) }
                    } else {
                        nav.showMessage(summary(true, r.copied, r.renamed, r.replaced, r.merged, r.skipped, where))
                    }
                } else {
                    val r: MoveResult = apiCall { graph.api().move(body) }
                    nav.showMessage(summary(false, r.moved + r.unchanged, r.renamed, r.replaced, r.merged, r.skipped, where))
                }
                changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                val conflicts = if (e.code == "name_conflict") parseConflicts(e) else emptyList()
                if (conflicts.isNotEmpty() && resolutions == null) {
                    pendingTransfer = PendingTransfer(items, target, copy, conflicts)
                } else {
                    failed(e)
                    if (e.code == "precondition_failed") changed()
                }
            } catch (e: Exception) {
                nav.showError(e)
            } finally {
                busy = false
            }
        }
    }

    private fun parseConflicts(e: ApiException): List<MoveConflict> {
        val arr = e.body?.get("conflicts") as? JsonArray ?: return emptyList()
        return runCatching { AppJson.decodeFromJsonElement(ListSerializer(MoveConflict.serializer()), arr) }.getOrDefault(emptyList())
    }

    private fun summary(copy: Boolean, done: Int, renamed: Int, replaced: Int, merged: Int, skipped: Int, where: String): String {
        val res = nav.context.resources
        val parts = mutableListOf(
            res.getQuantityString(if (copy) R.plurals.browser_copied else R.plurals.browser_moved, done + renamed + replaced + merged, done + renamed + replaced + merged, where),
        )
        if (renamed > 0) parts += res.getQuantityString(R.plurals.browser_renamed_count, renamed, renamed)
        if (skipped > 0) parts += res.getQuantityString(R.plurals.browser_skipped_count, skipped, skipped)
        return parts.joinToString(" · ")
    }

    /** Polls a queued copy until it finishes (at most ~15 minutes). */
    private fun watchCopyJob(jobId: String) {
        nav.scope.launch {
            repeat(180) {
                delay(5000)
                val jobs = try {
                    apiCall { graph.api().copyJobs() }.jobs
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@repeat
                }
                val job = jobs.firstOrNull { it.id == jobId } ?: return@launch
                when (job.state) {
                    "done" -> {
                        nav.showMessage(nav.string(R.string.browser_copy_job_done, job.targetName ?: nav.string(R.string.root_folder)))
                        runCatching { apiCall { graph.api().dismissCopyJob(jobId) } }
                        changed()
                        return@launch
                    }
                    "failed" -> {
                        nav.showMessage(nav.string(R.string.browser_copy_job_failed), long = true)
                        runCatching { apiCall { graph.api().dismissCopyJob(jobId) } }
                        return@launch
                    }
                }
            }
        }
    }

    /** Dialogs owned by the actions (rename, folder picker, conflicts). Place once per screen. */
    @Composable
    fun Dialogs() {
        renameTarget?.let { item ->
            TextInputDialog(
                title = stringResource(R.string.action_rename),
                label = stringResource(R.string.field_name),
                initial = item.name,
                confirmLabel = stringResource(R.string.action_rename),
                selectBaseName = !item.isFolder,
                onConfirm = { doRename(item, it) },
                onDismiss = { renameTarget = null },
            )
        }
        transferPick?.let { (items, copy) ->
            // A move of shared items stays inside the shared folder; a copy goes to
            // the account's own files.
            val root = if (!copy && items.any { it.isShared }) sharedRoot else null
            FolderPickerDialog(
                title = stringResource(if (copy) R.string.browser_copy_to else R.string.browser_move_to),
                confirmLabel = stringResource(if (copy) R.string.action_copy_here else R.string.action_move_here),
                excludeIds = if (copy) emptySet() else items.filter { it.isFolder }.map { it.id }.toSet(),
                rootId = root?.id,
                rootName = root?.name,
                onPicked = { target ->
                    transferPick = null
                    runTransfer(items, target, copy)
                },
                onDismiss = { transferPick = null },
            )
        }
        sharedTrash?.let { items ->
            ConfirmDialog(
                title = stringResource(R.string.shared_trash_title),
                text = items.mapNotNull { it.owner }.distinctBy { it.id }.singleOrNull()
                    ?.let { pluralStringResource(R.plurals.shared_trash_text, items.size, items.size, it.name) }
                    ?: stringResource(R.string.shared_trash_text_owners),
                confirmLabel = stringResource(R.string.action_delete),
                destructive = true,
                onConfirm = { doTrash(items, undo = false) },
                onDismiss = { sharedTrash = null },
            )
        }
        pendingTransfer?.let { pending ->
            ConflictDialog(
                pending = pending,
                onConfirm = { resolutions, onFile ->
                    pendingTransfer = null
                    runTransfer(pending.items, pending.target, pending.copy, resolutions, onFile)
                },
                onDismiss = { pendingTransfer = null },
            )
        }
    }

    /**
     * Menu entries for [items] (one for the overflow menu of a row, several in
     * selection mode). [dismiss] closes the menu.
     */
    @Composable
    fun MenuEntries(
        items: List<FileItem>,
        pinned: Set<String>,
        dismiss: () -> Unit,
        showOpen: Boolean = false,
        includeMoveTrash: Boolean = true,
    ) {
        val serverState by graph.server.state.collectAsState()
        val single = items.singleOrNull()
        if (showOpen && single != null) {
            MenuEntry(R.string.action_open, Icons.AutoMirrored.Outlined.OpenInNew, dismiss) { nav.openFile(single) }
        }
        // Items of another account: only what the share allows (see the class comment).
        val anyShared = items.any { it.isShared }
        if (single != null) {
            MenuEntry(R.string.action_details, Icons.Outlined.Info, dismiss) { details(single) }
        }
        if (single != null && single.canRename) {
            MenuEntry(R.string.action_rename, Icons.Outlined.DriveFileRenameOutline, dismiss) { rename(single) }
        }
        if (!anyShared) {
            val allStarred = items.isNotEmpty() && items.all { it.isStarred }
            MenuEntry(
                if (allStarred) R.string.action_unstar else R.string.action_star,
                if (allStarred) Icons.Outlined.StarOutline else Icons.Outlined.Star,
                dismiss,
            ) { toggleStar(items) }
        }
        if (single != null && !single.isShared && serverState.has(Feature.SHARES)) {
            MenuEntry(R.string.browser_share_link, Icons.Outlined.Link, dismiss) { shareLinks(single) }
        }
        if (single != null && !single.isFolder) {
            MenuEntry(R.string.action_download, Icons.Outlined.FileDownload, dismiss) { save(single) }
            if (single.isShared) {
                MenuEntry(R.string.action_share, Icons.Outlined.Share, dismiss) { nav.opener.share(single) }
            }
        }
        if (!anyShared) {
            val allPinned = items.isNotEmpty() && items.all { it.id in pinned }
            MenuEntry(
                if (allPinned) R.string.action_remove_offline else R.string.action_make_offline,
                Icons.Outlined.OfflinePin,
                dismiss,
            ) { toggleOffline(items, pinned) }
        }
        if (includeMoveTrash && canMove(items)) {
            MenuEntry(R.string.action_move, Icons.AutoMirrored.Outlined.DriveFileMove, dismiss) { move(items) }
        }
        if (canCopy(items)) {
            MenuEntry(R.string.action_copy, Icons.Outlined.ContentCopy, dismiss) { copy(items) }
        }
        if (includeMoveTrash && items.all { it.canDelete }) {
            MenuEntry(R.string.action_delete, Icons.Outlined.Delete, dismiss) { trash(items) }
        }
    }
}

@Composable
fun MenuEntry(@StringRes label: Int, icon: ImageVector, dismiss: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(icon, null) },
        onClick = { dismiss(); action() },
    )
}

@Composable
fun rememberItemActions(nav: AppNavigator, onChanged: () -> Unit): ItemActions {
    val save = rememberSaveToDevice(nav)
    val saveState = rememberUpdatedState(save)
    val changedState = rememberUpdatedState(onChanged)
    return remember(nav) { ItemActions(nav, changedState, saveState) }
}
