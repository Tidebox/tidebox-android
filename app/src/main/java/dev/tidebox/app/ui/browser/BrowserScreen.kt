package dev.tidebox.app.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DriveFolderUpload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.ApiException
import dev.tidebox.app.core.AppJson
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.data.api.PathEntry
import dev.tidebox.app.graph
import dev.tidebox.app.ui.common.EmptyBox
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.common.TextInputDialog
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.DragSelectState
import dev.tidebox.app.ui.design.EntranceGate
import dev.tidebox.app.ui.design.RefreshBox
import dev.tidebox.app.ui.design.ShimmerBox
import dev.tidebox.app.ui.design.dragToSelect
import dev.tidebox.app.ui.design.entranceLayer
import dev.tidebox.app.ui.design.entranceProgress
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.nav.AppNavigator
import dev.tidebox.app.ui.nav.FolderRoute
import dev.tidebox.app.ui.nav.SearchRoute
import dev.tidebox.app.ui.nav.SharedFolderRoute
import dev.tidebox.app.ui.nav.SharedWithMeRoute
import dev.tidebox.app.ui.nav.Tab
import dev.tidebox.app.ui.uploads.rememberUploadPickers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class BrowserViewModel(graph: AppGraph, val folderId: String?) : FileListViewModel(graph) {
    var folder by mutableStateOf<FileItem?>(null)
        private set
    var path by mutableStateOf<List<PathEntry>>(emptyList())
        private set
    var sort: String? = null
        private set

    /**
     * A folder another account shared with this one (people sharing): its path
     * starts at the topmost shared folder, and its photos and videos are listed
     * here (they are not in this account's Photos tab).
     */
    var shared by mutableStateOf(false)
        private set

    override suspend fun fetch(cursor: String?): Page<FileItem> {
        val api = graph.api()
        if (cursor == null && folderId != null) {
            try {
                val answer = apiCall { api.path(folderId) }
                path = answer.path
                shared = answer.shared
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // breadcrumbs are optional; the listing reports the real error
            }
        }
        // Photos and videos live in the Photos tab, not here (as on the web);
        // a shared folder's are not in this account's Photos, so they stay.
        val media = if (!shared && graph.server.has(Feature.FILES_WITHOUT_MEDIA)) "hide" else null
        var page = apiCall { api.children(folderId ?: "root", sort = sort ?: "name", limit = 200, cursor = cursor, media = media) }
        if (page.folder?.isShared == true) {
            shared = true
            // The path could not tell (it failed): ask again with the media.
            if (media != null) page = apiCall { api.children(folderId ?: "root", sort = sort ?: "name", limit = 200, cursor = cursor) }
        }
        if (cursor == null) folder = page.folder
        return Page(page.items, page.nextCursor)
    }

    fun applySort(newSort: String) {
        if (newSort != sort || !loaded) {
            sort = newSort
            refresh()
        }
    }
}

/**
 * Shows a paged file list as list or grid, with pull-to-refresh, skeletons,
 * empty and error states, paging, long press and drag selection.
 */
@Composable
fun FileListBody(
    vm: FileListViewModel,
    actions: ItemActions,
    grid: Boolean,
    showLocation: Boolean,
    emptyIcon: ImageVector,
    emptyText: String,
    modifier: Modifier = Modifier,
    menuMoveTrash: Boolean = true,
    emptyHint: String? = null,
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    onOpen: (FileItem) -> Unit,
) {
    val graph = LocalContext.current.graph
    val offlineIds by remember { graph.offline.offlineIds() }.collectAsState(initial = emptySet())
    val pinned by remember { graph.offline.pinnedIds() }.collectAsState(initial = emptySet())
    val haptics = rememberHaptics()
    val click: (FileItem) -> Unit = { item ->
        if (vm.selectionMode) {
            haptics.tick()
            vm.toggle(item.id)
        } else onOpen(item)
    }
    val gate = remember { EntranceGate() }
    if (vm.items.isNotEmpty()) gate.arm()
    RefreshBox(
        isRefreshing = vm.refreshing,
        onRefresh = { vm.refresh(pull = true) },
        modifier = modifier.fillMaxSize(),
    ) {
        when {
            vm.loading || (!vm.loaded && vm.error == null) -> FileSkeleton(grid)
            vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
            vm.items.isEmpty() -> EmptyBox(emptyIcon, emptyText, hint = emptyHint, actionLabel = emptyActionLabel, onAction = onEmptyAction)
            else -> AnimatedContent(
                targetState = grid,
                transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.97f)) togetherWith fadeOut() },
                label = "list-grid",
            ) { asGrid ->
                if (asGrid) {
                    FileGrid(vm, offlineIds, gate, click)
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp)) {
                        itemsIndexed(vm.items, key = { _, it -> it.id }) { index, item ->
                            val progress = entranceProgress(index, gate)
                            FileRow(
                                item = item,
                                subtitle = itemSubtitle(item, showLocation),
                                selected = item.id in vm.selected,
                                selectionMode = vm.selectionMode,
                                offline = item.id in offlineIds,
                                onClick = { click(item) },
                                onLongClick = { vm.toggle(item.id) },
                                menu = { dismiss ->
                                    actions.MenuEntries(listOf(item), pinned, dismiss, showOpen = false, includeMoveTrash = menuMoveTrash)
                                },
                                modifier = Modifier.animateItem().entranceLayer(progress),
                            )
                        }
                        item(key = "footer") { LoadMoreFooter(vm) }
                    }
                }
            }
        }
    }
}

/** Grid mode: a compact section of folder tiles, then the files as cards. */
@Composable
private fun FileGrid(vm: FileListViewModel, offlineIds: Set<String>, gate: EntranceGate, click: (FileItem) -> Unit) {
    val haptics = rememberHaptics()
    val state = rememberLazyGridState()
    val dragState = remember { DragSelectState() }
    val folders = remember(vm.items) { vm.items.filter { it.isFolder } }
    val files = remember(vm.items) { vm.items.filter { !it.isFolder } }
    val order = remember(folders, files) { (folders + files).map { it.id } }
    val currentOrder by rememberUpdatedState(order)
    val gridPadding = remember { PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 120.dp) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fileColumns = (maxWidth / 118.dp).toInt().coerceIn(2, 8)
        val columns = fileColumns * 2
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            contentPadding = gridPadding,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize().dragToSelect(
                contentPadding = gridPadding,
                state = state,
                dragState = dragState,
                haptics = haptics,
                orderedIds = { currentOrder },
                isSelectable = { key -> key is String && !key.startsWith("hdr-") && key != "footer" },
                selected = { vm.selected },
                onSelectionChange = { vm.selected = it },
            ),
        ) {
            if (folders.isNotEmpty() && files.isNotEmpty()) {
                item(key = "hdr-folders", span = { GridItemSpan(maxLineSpan) }) { SectionLabel(pluralStringResource(R.plurals.browser_section_folders, folders.size, folders.size)) }
            }
            itemsIndexed(folders, key = { _, it -> it.id }, span = { _, _ -> GridItemSpan(fileColumns) }) { index, item ->
                val progress = entranceProgress(index, gate)
                FolderTile(
                    item = item,
                    selected = item.id in vm.selected,
                    offline = item.id in offlineIds,
                    onClick = { if (!dragState.active) click(item) },
                    modifier = Modifier.animateItem().entranceLayer(progress),
                )
            }
            if (folders.isNotEmpty() && files.isNotEmpty()) {
                item(key = "hdr-files", span = { GridItemSpan(maxLineSpan) }) { SectionLabel(pluralStringResource(R.plurals.browser_section_files, files.size, files.size)) }
            }
            itemsIndexed(files, key = { _, it -> it.id }, span = { _, _ -> GridItemSpan(2) }) { index, item ->
                val progress = entranceProgress(folders.size / 2 + index, gate)
                FileCard(
                    item = item,
                    selected = item.id in vm.selected,
                    selectionMode = vm.selectionMode,
                    offline = item.id in offlineIds,
                    onClick = { if (!dragState.active) click(item) },
                    modifier = Modifier.animateItem().entranceLayer(progress),
                )
            }
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }) { LoadMoreFooter(vm) }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 0.dp),
    )
}

/** Placeholders shaped like the content while the first page loads. */
@Composable
private fun FileSkeleton(grid: Boolean) {
    if (grid) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxSize(),
        ) {
            items(18, key = { it }) {
                Column {
                    ShimmerBox(Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(20.dp))
                    Spacer(Modifier.height(8.dp))
                    ShimmerBox(Modifier.fillMaxWidth(0.8f).height(12.dp), RoundedCornerShape(6.dp))
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            repeat(9) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShimmerBox(Modifier.size(48.dp), RoundedCornerShape(14.dp))
                    Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShimmerBox(Modifier.width(180.dp).height(14.dp), RoundedCornerShape(7.dp))
                        ShimmerBox(Modifier.width(110.dp).height(10.dp), RoundedCornerShape(5.dp))
                    }
                }
            }
        }
    }
}

/**
 * The row under the top bar: sort order as a chip (its label animates) and
 * the list/grid switch as two connected toggle buttons.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ViewControls(
    sort: String,
    grid: Boolean,
    onSort: (String) -> Unit,
    onGrid: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = rememberHaptics()
    var open by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            AssistChip(
                onClick = { open = true },
                enabled = enabled,
                label = {
                    AnimatedContent(
                        targetState = sort,
                        transitionSpec = { (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut()) },
                        label = "sort-label",
                    ) { s -> Text(sortLabel(s)) }
                },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(AssistChipDefaults.IconSize)) },
                shape = RoundedCornerShape(12.dp),
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                SortOrders.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(sortLabel(s)) },
                        trailingIcon = if (s == sort) {
                            { Icon(Icons.Filled.Check, null) }
                        } else null,
                        onClick = {
                            open = false
                            if (s != sort) haptics.tick()
                            onSort(s)
                        },
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            ToggleButton(
                checked = !grid,
                onCheckedChange = { if (grid) { haptics.tick(); onGrid(false) } },
                enabled = enabled,
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            ) { Icon(Icons.AutoMirrored.Filled.ViewList, stringResource(R.string.browser_view_list), Modifier.size(20.dp)) }
            ToggleButton(
                checked = grid,
                onCheckedChange = { if (!grid) { haptics.tick(); onGrid(true) } },
                enabled = enabled,
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            ) { Icon(Icons.Filled.GridView, stringResource(R.string.browser_view_grid), Modifier.size(20.dp)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BrowserScreen(nav: AppNavigator, folderId: String?) {
    val graph = LocalContext.current.graph
    val vm: BrowserViewModel = viewModel(key = "browser-${folderId ?: "root"}") { BrowserViewModel(graph, folderId) }
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val sort by graph.settings.sort.collectAsState(initial = null)
    val viewMode by graph.settings.viewMode.collectAsState(initial = "list")
    val scope = rememberCoroutineScope()
    val actions = rememberItemActions(nav) { vm.refresh() }
    var newFolder by rememberSaveable { mutableStateOf(false) }
    var fabOpen by rememberSaveable { mutableStateOf(false) }
    val filesAvailable = serverState.has(Feature.FILES)
    val bar = rememberCollapsingBar()
    val haptics = rememberHaptics()

    LaunchedEffect(sort, filesAvailable) {
        val s = sort ?: return@LaunchedEffect
        if (filesAvailable) vm.applySort(s)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // Back from a viewer or another screen: reload as much as was shown, keeping the place.
        if (vm.loaded && !vm.loading) vm.refresh(keepPlace = true)
    }
    LaunchedEffect(vm.errorEvent) {
        vm.errorEvent?.let { nav.showError(it); vm.errorEvent = null }
    }
    BackHandler(enabled = vm.selectionMode) { vm.clearSelection() }
    BackHandler(enabled = fabOpen) { fabOpen = false }
    LaunchedEffect(vm.selectionMode) { if (vm.selectionMode) fabOpen = false }
    nav.ReportSelection(vm.selectionMode)

    val rootLabel = stringResource(R.string.root_folder)
    val title = when {
        folderId == null -> rootLabel
        vm.folder != null -> vm.folder!!.name
        else -> vm.path.lastOrNull()?.name ?: ""
    }
    // Destination label for uploads: the folder path without the root (a shared
    // folder's path has no root entry).
    val uploadLabel = if (folderId == null) "" else (if (vm.shared) vm.path else vm.path.drop(1)).mapNotNull { it.name }.joinToString(" / ").ifEmpty { title }
    // New files and folders: anywhere in the account's own files; in a shared
    // folder only with "Can edit". Unknown until the folder has loaded: hidden.
    val canAdd = folderId == null || vm.folder?.canEdit == true
    LaunchedEffect(vm.shared, vm.path) { actions.sharedRoot = if (vm.shared) vm.path.firstOrNull() else null }
    val sharedLabel = stringResource(R.string.nav_shared_with_me)
    val pickers = rememberUploadPickers(nav, folderId, uploadLabel)
    val subtitle = if (vm.loaded && vm.error == null && vm.items.isNotEmpty()) {
        // More pages to load: "200+ items", the plus on the number.
        if (vm.cursor != null) {
            stringResource(R.string.browser_item_count_more, vm.items.size)
        } else {
            pluralStringResource(R.plurals.browser_item_count, vm.items.size, vm.items.size)
        }
    } else null

    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            // In selection mode the header covers only the title bar: the
            // breadcrumbs and the sort row stay (dimmed), so the list does not jump.
            Column {
                Box {
                    CollapsingTopBar(
                        title = title,
                        scrollBehavior = bar,
                        subtitle = subtitle,
                        navigationIcon = { NavIcon(onBack = if (folderId != null) ({ nav.back() }) else null) },
                        actions = {
                            if (filesAvailable) {
                                IconButton(onClick = { nav.navigate(SearchRoute) }) {
                                    Icon(Icons.Filled.Search, stringResource(R.string.action_search))
                                }
                            }
                        },
                    )
                    if (vm.selectionMode) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .pointerInput(Unit) {},
                        ) {
                            SelectionHeader(vm.selected.size, onClose = { vm.clearSelection() }, onSelectAll = { vm.selectAll() })
                        }
                    }
                }
                // A shared folder's trail starts at "Shared with me".
                val crumbs = if (vm.shared) listOf(PathEntry(SHARED_CRUMB, sharedLabel)) + vm.path else vm.path
                if (folderId != null && crumbs.size > 1) {
                    Breadcrumbs(crumbs, rootLabel, enabled = !vm.selectionMode) { id ->
                        if (id == SHARED_CRUMB) {
                            if (!nav.navController.popBackStack(SharedWithMeRoute, inclusive = false)) nav.selectTab(Tab.SharedWithMe)
                        } else {
                            val target: Any = if (vm.shared && id != null) SharedFolderRoute(id) else FolderRoute(id)
                            if (!nav.navController.popBackStack(target, inclusive = false)) nav.navController.navigate(target)
                        }
                    }
                }
                if (filesAvailable) {
                    ViewControls(
                        sort = sort ?: "name",
                        grid = viewMode == "grid",
                        onSort = { s -> scope.launch { graph.settings.setSort(s) } },
                        onGrid = { g -> scope.launch { graph.settings.setViewMode(if (g) "grid" else "list") } },
                        enabled = !vm.selectionMode,
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = filesAvailable && !vm.selectionMode && vm.error == null && canAdd,
                enter = scaleIn() + fadeIn(),
                exit = fadeOut(),
            ) {
                FloatingActionButtonMenu(
                    expanded = fabOpen,
                    button = {
                        ToggleFloatingActionButton(
                            checked = fabOpen,
                            onCheckedChange = {
                                haptics.tick()
                                fabOpen = it
                            },
                        ) {
                            val icon = if (checkedProgress > 0.5f) Icons.Filled.Close else Icons.Filled.Add
                            Icon(
                                icon,
                                contentDescription = stringResource(R.string.browser_add),
                                modifier = Modifier.animateIcon({ checkedProgress }),
                            )
                        }
                    },
                ) {
                    FloatingActionButtonMenuItem(
                        onClick = { fabOpen = false; newFolder = true },
                        icon = { Icon(Icons.Outlined.CreateNewFolder, null) },
                        text = { Text(stringResource(R.string.action_new_folder)) },
                    )
                    if (serverState.has(Feature.UPLOADS)) {
                        FloatingActionButtonMenuItem(
                            onClick = { fabOpen = false; pickers.pickFiles() },
                            icon = { Icon(Icons.Outlined.UploadFile, null) },
                            text = { Text(stringResource(R.string.browser_upload_files)) },
                        )
                        FloatingActionButtonMenuItem(
                            onClick = { fabOpen = false; pickers.pickFolder() },
                            icon = { Icon(Icons.Outlined.DriveFolderUpload, null) },
                            text = { Text(stringResource(R.string.browser_upload_folder)) },
                        )
                    }
                }
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                RequireFeature(Feature.FILES) {
                    AnimatedVisibility(actions.busy) { LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
                    FileListBody(
                        vm = vm,
                        actions = actions,
                        grid = viewMode == "grid",
                        showLocation = false,
                        emptyIcon = Icons.Outlined.FolderOpen,
                        emptyText = stringResource(R.string.browser_empty_folder),
                        emptyHint = stringResource(R.string.browser_empty_folder_hint),
                        emptyActionLabel = if (canAdd && serverState.has(Feature.UPLOADS)) stringResource(R.string.browser_upload_files) else null,
                        onEmptyAction = if (canAdd && serverState.has(Feature.UPLOADS)) ({ pickers.pickFiles() }) else null,
                        onOpen = { item ->
                            if (item.isFolder) nav.openFolder(item) else nav.openFile(item, vm.items.filter { !it.isFolder })
                        },
                    )
                }
            }
            SelectionToolbar(
                visible = vm.selectionMode,
                vm = vm,
                actions = actions,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    actions.Dialogs()
    if (newFolder) {
        TextInputDialog(
            title = stringResource(R.string.action_new_folder),
            label = stringResource(R.string.field_name),
            confirmLabel = stringResource(R.string.action_create),
            onConfirm = { name ->
                scope.launch {
                    try {
                        val body = buildJsonObject {
                            put("parent_id", folderId)
                            put("name", name)
                        }
                        val created = try {
                            apiCall { graph.api().createFolder(body) }.item
                        } catch (e: ApiException) {
                            // A retry after a lost answer reports the folder of the first try.
                            val existing = e.body?.get("existing")
                                ?.let { runCatching { AppJson.decodeFromJsonElement(FileItem.serializer(), it) }.getOrNull() }
                            if (e.code == "name_conflict" && existing?.isFolder == true && existing.name == name) existing else throw e
                        }
                        vm.refresh()
                        nav.showMessage(nav.string(R.string.browser_folder_created, created.name))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        nav.showError(e)
                        // The share changed meanwhile (narrowed to view): show what is allowed now.
                        if (e is ApiException && e.code == "permission_denied") vm.refresh()
                    }
                }
            },
            onDismiss = { newFolder = false },
        )
    }
}

/** Id of the "Shared with me" crumb in front of a shared folder's trail. */
private const val SHARED_CRUMB = "shared-with-me"

/**
 * Root > Folder > Subfolder: the parents of the current folder (the current
 * one is the title, so no arrow after the last crumb). Scrolled, the cut
 * left edge fades out instead of ending sharply.
 */
@Composable
private fun Breadcrumbs(path: List<PathEntry>, rootLabel: String, enabled: Boolean = true, onOpen: (String?) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(path) { scroll.scrollTo(scroll.maxValue) }
    val crumbs = path.dropLast(1)
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (scroll.value > 0) {
                    val fade = 32.dp.toPx()
                    drawRect(
                        brush = Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = fade),
                        size = Size(fade, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
            .horizontalScroll(scroll)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        crumbs.forEachIndexed { i, entry ->
            TextButton(onClick = { onOpen(entry.id) }, enabled = enabled) {
                Text(entry.name ?: rootLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (i < crumbs.lastIndex) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
                )
            }
        }
    }
}
