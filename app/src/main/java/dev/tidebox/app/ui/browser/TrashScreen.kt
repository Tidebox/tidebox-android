package dev.tidebox.app.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.Format
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.graph
import dev.tidebox.app.ui.common.ConfirmDialog
import dev.tidebox.app.ui.common.EmptyBox
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.LoadingBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.nav.AppNavigator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

class TrashViewModel(graph: AppGraph) : FileListViewModel(graph) {
    var retentionDays by mutableStateOf<Int?>(null)
        private set

    override suspend fun fetch(cursor: String?): Page<FileItem> {
        val page = apiCall { graph.api().trashList(limit = 200, cursor = cursor) }
        if (cursor == null) retentionDays = page.retentionDays
        return Page(page.items, page.nextCursor)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TrashScreen(nav: AppNavigator) {
    val context = LocalContext.current
    val contextRes = LocalResources.current
    val graph = context.graph
    val vm: TrashViewModel = viewModel(key = "trash") { TrashViewModel(graph) }
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<List<String>?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    val available = serverState.has(Feature.FILES)

    LaunchedEffect(available) { if (available && !vm.loaded) vm.refresh() }
    LaunchedEffect(vm.errorEvent) { vm.errorEvent?.let { nav.showError(it); vm.errorEvent = null } }
    BackHandler(enabled = vm.selectionMode) { vm.clearSelection() }

    fun idsBody(ids: List<String>) = buildJsonObject { putJsonArray("ids") { ids.forEach { add(it) } } }

    fun restore(ids: List<String>) {
        busy = true
        scope.launch {
            try {
                val r = apiCall { graph.api().restore(idsBody(ids)) }
                vm.clearSelection()
                val restored = r.restored
                val single = restored.singleOrNull()
                val msg = if (single != null) {
                    val where = single.parentPath?.ifEmpty { null } ?: contextRes.getString(R.string.root_folder)
                    contextRes.getString(R.string.browser_restored_one, single.name, where)
                } else {
                    context.resources.getQuantityString(R.plurals.browser_restored_many, restored.size, restored.size)
                }
                nav.showMessage(msg, long = true)
                vm.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
            } finally {
                busy = false
            }
        }
    }

    fun deleteForever(ids: List<String>) {
        busy = true
        scope.launch {
            try {
                val r = apiCall { graph.api().deleteForever(idsBody(ids)) }
                vm.clearSelection()
                nav.showMessage(context.resources.getQuantityString(R.plurals.browser_deleted_forever, r.deleted.size, r.deleted.size))
                vm.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
                vm.refresh()
            } finally {
                busy = false
            }
        }
    }

    fun emptyTrash() {
        busy = true
        scope.launch {
            try {
                val r = apiCall { graph.api().emptyTrash() }
                vm.clearSelection()
                nav.showMessage(context.resources.getQuantityString(R.plurals.browser_deleted_forever, r.deleted, r.deleted))
                vm.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nav.showError(e)
            } finally {
                busy = false
            }
        }
    }

    val bar = dev.tidebox.app.ui.design.rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            if (vm.selectionMode) {
                SelectionHeader(vm.selected.size, onClose = { vm.clearSelection() }, onSelectAll = { vm.selectAll() })
            } else {
                // The retention sentence is too long for the bar: it is a note at the top of the list.
                dev.tidebox.app.ui.design.CollapsingTopBar(
                    title = stringResource(R.string.nav_trash),
                    scrollBehavior = bar,
                    navigationIcon = { NavIcon(onBack = { nav.back() }) },
                    actions = {
                        if (available && vm.items.isNotEmpty()) {
                            IconButton(onClick = { confirmEmpty = true }) {
                                Icon(Icons.Outlined.DeleteSweep, stringResource(R.string.browser_empty_trash))
                            }
                        }
                    },
                )
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                RequireFeature(Feature.FILES) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    dev.tidebox.app.ui.design.RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
                        when {
                            vm.loading || (!vm.loaded && vm.error == null) -> LoadingBox()
                            vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
                            vm.items.isEmpty() -> EmptyBox(
                                Icons.Outlined.DeleteOutline,
                                stringResource(R.string.browser_trash_empty),
                                hint = stringResource(R.string.empty_trash_hint),
                            )
                            else -> LazyColumn(
                                Modifier.fillMaxSize(),
                                // Room for the floating toolbar of selection mode.
                                contentPadding = PaddingValues(bottom = if (vm.selectionMode) 112.dp else 24.dp),
                            ) {
                                vm.retentionDays?.let { days ->
                                    item(key = "retention") {
                                        Row(
                                            Modifier
                                                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(Icons.Outlined.Schedule, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(
                                                pluralStringResource(R.plurals.browser_trash_retention, days, days),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                items(vm.items, key = { it.id }) { item ->
                                    val where = item.parentPath?.ifEmpty { null } ?: stringResource(R.string.root_folder)
                                    FileRow(
                                        item = item,
                                        subtitle = stringResource(R.string.browser_trashed_from, Format.relative(item.trashedAt), where),
                                        selected = item.id in vm.selected,
                                        selectionMode = vm.selectionMode,
                                        offline = false,
                                        onClick = { vm.toggle(item.id) },
                                        onLongClick = { vm.toggle(item.id) },
                                        menu = { dismiss ->
                                            MenuEntry(R.string.action_restore, Icons.Outlined.RestoreFromTrash, dismiss) { restore(listOf(item.id)) }
                                            MenuEntry(R.string.browser_delete_forever, Icons.Outlined.DeleteForever, dismiss) {
                                                confirmDelete = listOf(item.id)
                                            }
                                        },
                                    )
                                }
                                item { LoadMoreFooter(vm) }
                            }
                        }
                    }
                }
            }
            // Selection mode: restore or delete for good, on the floating toolbar like the other lists.
            AnimatedVisibility(
                visible = vm.selectionMode,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } + fadeIn() + scaleIn(initialScale = 0.8f),
                exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it } + fadeOut(),
            ) {
                HorizontalFloatingToolbar(
                    expanded = true,
                    colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                    modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp),
                ) {
                    IconButton(enabled = !busy, onClick = { restore(vm.selected.toList()) }) {
                        Icon(Icons.Outlined.RestoreFromTrash, stringResource(R.string.action_restore))
                    }
                    IconButton(enabled = !busy, onClick = { confirmDelete = vm.selected.toList() }) {
                        Icon(Icons.Outlined.DeleteForever, stringResource(R.string.browser_delete_forever))
                    }
                }
            }
        }
    }

    confirmDelete?.let { ids ->
        ConfirmDialog(
            title = pluralStringResource(R.plurals.browser_delete_forever_title, ids.size, ids.size),
            text = stringResource(R.string.browser_delete_forever_text),
            confirmLabel = stringResource(R.string.browser_delete_forever),
            destructive = true,
            onConfirm = { deleteForever(ids) },
            onDismiss = { confirmDelete = null },
        )
    }
    if (confirmEmpty) {
        ConfirmDialog(
            title = stringResource(R.string.browser_empty_trash_title),
            text = stringResource(R.string.browser_empty_trash_text),
            confirmLabel = stringResource(R.string.browser_empty_trash),
            destructive = true,
            onConfirm = { emptyTrash() },
            onDismiss = { confirmEmpty = false },
        )
    }
}
