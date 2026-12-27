package dev.tidebox.app.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.nav.Tab
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.graph
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.nav.AppNavigator

/** GET recent / GET starred. */
class FlatListViewModel(graph: AppGraph, private val kind: String) : FileListViewModel(graph) {
    override suspend fun fetch(cursor: String?): Page<FileItem> {
        val api = graph.api()
        val page = if (kind == "starred") {
            apiCall { api.starred(limit = 200, cursor = cursor) }
        } else {
            apiCall { api.recent(limit = 100, cursor = cursor) }
        }
        return Page(page.items, page.nextCursor)
    }
}

@Composable
fun RecentScreen(nav: AppNavigator) =
    FlatListScreen(nav, "recent", stringResource(R.string.nav_recent), Icons.Outlined.History, stringResource(R.string.browser_empty_recent), stringResource(R.string.empty_recent_hint))

@Composable
fun StarredScreen(nav: AppNavigator) =
    FlatListScreen(nav, "starred", stringResource(R.string.nav_starred), Icons.Outlined.StarOutline, stringResource(R.string.browser_empty_starred), stringResource(R.string.empty_starred_hint))

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FlatListScreen(nav: AppNavigator, kind: String, title: String, emptyIcon: ImageVector, emptyText: String, emptyHint: String) {
    val graph = LocalContext.current.graph
    val vm: FlatListViewModel = viewModel(key = "flat-$kind") { FlatListViewModel(graph, kind) }
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val viewMode by graph.settings.viewMode.collectAsStateWithLifecycle(initialValue = "list")
    val actions = rememberItemActions(nav) { vm.refresh() }
    val available = serverState.has(Feature.FILES)

    LaunchedEffect(available) { if (available && !vm.loaded) vm.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (vm.loaded && !vm.loading) vm.refresh(keepPlace = true) }
    LaunchedEffect(vm.errorEvent) { vm.errorEvent?.let { nav.showError(it); vm.errorEvent = null } }
    BackHandler(enabled = vm.selectionMode) { vm.clearSelection() }

    nav.ReportSelection(vm.selectionMode)
    val bar = rememberCollapsingBar()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            if (vm.selectionMode) {
                SelectionHeader(vm.selected.size, onClose = { vm.clearSelection() }, onSelectAll = { vm.selectAll() })
            } else {
                CollapsingTopBar(title, bar, navigationIcon = { NavIcon(onBack = { nav.back() }) })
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
                        showLocation = true,
                        emptyIcon = emptyIcon,
                        emptyText = emptyText,
                        emptyHint = emptyHint,
                        emptyActionLabel = stringResource(R.string.empty_browse_files),
                        onEmptyAction = { nav.selectTab(Tab.Files) },
                        onOpen = { item ->
                            if (item.isFolder) nav.openFolder(item) else nav.openFile(item, vm.items.filter { !it.isFolder })
                        },
                    )
                }
            }
            SelectionToolbar(vm.selectionMode, vm, actions, Modifier.align(Alignment.BottomCenter))
        }
    }
    actions.Dialogs()
}
