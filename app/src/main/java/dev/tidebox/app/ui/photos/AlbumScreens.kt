package dev.tidebox.app.ui.photos

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoAlbum
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tidebox.app.R
import dev.tidebox.app.core.Feature
import dev.tidebox.app.graph
import dev.tidebox.app.ui.browser.LoadMoreFooter
import dev.tidebox.app.ui.browser.SelectionHeader
import dev.tidebox.app.ui.browser.SelectionToolbar
import dev.tidebox.app.ui.browser.rememberItemActions
import dev.tidebox.app.ui.common.ErrorBox
import dev.tidebox.app.ui.common.NavIcon
import dev.tidebox.app.ui.common.RequireFeature
import dev.tidebox.app.ui.design.CollapsingTopBar
import dev.tidebox.app.ui.design.EmptyState
import dev.tidebox.app.ui.design.RefreshBox
import dev.tidebox.app.ui.design.rememberCollapsingBar
import dev.tidebox.app.ui.nav.AppNavigator

/** A manual album of the server. */
@Composable
fun AlbumScreen(nav: AppNavigator, albumId: String, name: String) {
    AlbumItemsScreen(nav, title = name, feature = Feature.ALBUMS, vmKey = "album-$albumId") { graph ->
        AlbumItemsViewModel(graph, albumId = albumId, autoKey = null)
    }
}

/** An automatic album (memory, trip, place, year...). */
@Composable
fun AutoAlbumScreen(nav: AppNavigator, key: String, title: String) {
    AlbumItemsScreen(nav, title = title, feature = Feature.PHOTO_METADATA, vmKey = "auto-$key") { graph ->
        AlbumItemsViewModel(graph, albumId = null, autoKey = key)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumItemsScreen(
    nav: AppNavigator,
    title: String,
    feature: String,
    vmKey: String,
    create: (dev.tidebox.app.AppGraph) -> AlbumItemsViewModel,
) {
    val graph = LocalContext.current.graph
    val vm: AlbumItemsViewModel = viewModel(key = vmKey) { create(graph) }
    val actions = rememberItemActions(nav) { vm.refresh() }
    val bar = rememberCollapsingBar()
    LaunchedEffect(Unit) { if (!vm.loaded) vm.refresh() }
    LaunchedEffect(vm.errorEvent) { vm.errorEvent?.let { nav.showError(it); vm.errorEvent = null } }
    BackHandler(enabled = vm.selectionMode) { vm.clearSelection() }
    nav.ReportSelection(vm.selectionMode)

    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            if (vm.selectionMode) {
                SelectionHeader(vm.selected.size, onClose = { vm.clearSelection() }, onSelectAll = { vm.selectAll() })
            } else {
                CollapsingTopBar(
                    title = title,
                    scrollBehavior = bar,
                    subtitle = if (vm.loaded && vm.items.isNotEmpty()) {
                        if (vm.cursor != null) stringResource(R.string.browser_item_count_more, vm.items.size) else pluralStringResource(R.plurals.photos_count, vm.items.size, vm.items.size)
                    } else null,
                    navigationIcon = { NavIcon(onBack = { nav.back() }) },
                )
            }
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            RequireFeature(feature) {
                RefreshBox(isRefreshing = vm.refreshing, onRefresh = { vm.refresh(pull = true) }, modifier = Modifier.fillMaxSize()) {
                    when {
                        vm.loading || (!vm.loaded && vm.error == null) -> SkeletonGrid()
                        vm.error != null -> ErrorBox(vm.error!!, onRetry = { vm.refresh() })
                        vm.items.isEmpty() -> EmptyState(icon = Icons.Outlined.PhotoAlbum, title = stringResource(R.string.album_empty))
                        else -> MediaTimeline(
                            items = vm.items,
                            selection = vm.selected,
                            onSelectionChange = { vm.selected = it },
                            onOpen = { item -> nav.opener.openMedia(item, vm.items) },
                            contentPadding = PaddingValues(bottom = 96.dp),
                            onNearEnd = { vm.loadMore() },
                            footer = {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadMoreFooter(vm) }
                                }
                            },
                        )
                    }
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
}
