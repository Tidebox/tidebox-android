package dev.tidebox.app.ui.browser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.MoreVert
import dev.tidebox.app.R
import dev.tidebox.app.graph
import dev.tidebox.app.ui.design.rememberHaptics

/** Top bar of selection mode: close, the animated count and "select all". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionHeader(count: Int, onClose: () -> Unit, onSelectAll: (() -> Unit)?) {
    TopAppBar(
        title = {
            AnimatedContent(
                targetState = count,
                transitionSpec = {
                    val up = targetState > initialState
                    (slideInVertically { if (up) it else -it } + fadeIn()) togetherWith
                        (slideOutVertically { if (up) -it else it } + fadeOut())
                },
                label = "selection-count",
            ) { n -> Text(pluralStringResource(R.plurals.browser_selected, n, n)) }
        },
        navigationIcon = {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.browser_clear_selection)) }
        },
        actions = {
            if (onSelectAll != null) {
                IconButton(onClick = onSelectAll) { Icon(Icons.Outlined.SelectAll, stringResource(R.string.action_select_all)) }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    )
}

/**
 * The floating toolbar of selection mode (it replaces the bottom bar):
 * star, share, move, delete and a menu with the rest.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SelectionToolbar(
    visible: Boolean,
    vm: FileListViewModel,
    actions: ItemActions,
    modifier: Modifier = Modifier,
    moveTrash: Boolean = true,
) {
    val graph = LocalContext.current.graph
    val pinned by remember { graph.offline.pinnedIds() }.collectAsState(initial = emptySet())
    val haptics = rememberHaptics()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } + fadeIn() + scaleIn(initialScale = 0.8f),
        exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it } + fadeOut(),
    ) {
        val selected = vm.selectedItems
        HorizontalFloatingToolbar(
            expanded = true,
            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
            modifier = Modifier.navigationBarsPadding().padding(bottom = 16.dp),
        ) {
            // Items another account shared with this one: no star, move and delete
            // only when the share allows them (ItemActions).
            if (selected.none { it.isShared }) {
                val allStarred = selected.isNotEmpty() && selected.all { it.isStarred }
                IconButton(onClick = { actions.toggleStar(selected); vm.clearSelection() }) {
                    Icon(
                        if (allStarred) Icons.Outlined.StarOutline else Icons.Outlined.Star,
                        stringResource(if (allStarred) R.string.action_unstar else R.string.action_star),
                    )
                }
            }
            val single = selected.singleOrNull()
            if (single != null && !single.isFolder) {
                IconButton(onClick = { actions.nav.opener.share(single); vm.clearSelection() }) {
                    Icon(Icons.Outlined.Share, stringResource(R.string.action_share))
                }
            }
            if (moveTrash && actions.canMove(selected)) {
                IconButton(onClick = { actions.move(selected); vm.clearSelection() }) {
                    Icon(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.action_move))
                }
            }
            if (moveTrash && selected.all { it.canDelete }) {
                IconButton(onClick = {
                    haptics.confirm()
                    actions.trash(selected)
                    vm.clearSelection()
                }) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete))
                }
            }
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.browser_more_actions)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    actions.MenuEntries(selected, pinned, { menu = false; vm.clearSelection() }, includeMoveTrash = false)
                }
            }
        }
    }
}

