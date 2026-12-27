package dev.tidebox.app.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.AppGraph
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.core.apiCall
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.graph
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.nav.AppNavigator

/** GET shared: the files and folders other accounts of the server shared with this one. */
class SharedWithMeViewModel(graph: AppGraph) : FileListViewModel(graph) {
    override suspend fun fetch(cursor: String?): Page<FileItem> {
        val page = apiCall { graph.api().shared(limit = 200, cursor = cursor) }
        return Page(page.items, page.nextCursor)
    }
}

/**
 * "Shared with me" (people_sharing): each item says whose it is and with which
 * permission. A folder opens in the normal browser, whose trail starts here.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SharedWithMeScreen(nav: AppNavigator) {
    val graph = LocalContext.current.graph
    val vm: SharedWithMeViewModel = viewModel(key = "shared-with-me") { SharedWithMeViewModel(graph) }
    val serverState by graph.server.state.collectAsStateWithLifecycle()
    val viewMode by graph.settings.viewMode.collectAsStateWithLifecycle(initialValue = "list")
    val actions = rememberItemActions(nav) { vm.refresh() }
    val available = serverState.has(Feature.PEOPLE_SHARING)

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
                CollapsingTopBar(stringResource(R.string.nav_shared_with_me), bar, navigationIcon = { NavIcon(onBack = null) })
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                RequireFeature(Feature.PEOPLE_SHARING) {
                    AnimatedVisibility(actions.busy) { LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
                    FileListBody(
                        vm = vm,
                        actions = actions,
                        grid = viewMode == "grid",
                        showLocation = false,
                        emptyIcon = Icons.Outlined.FolderShared,
                        emptyText = stringResource(R.string.shared_empty),
                        emptyHint = stringResource(R.string.shared_empty_hint),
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
