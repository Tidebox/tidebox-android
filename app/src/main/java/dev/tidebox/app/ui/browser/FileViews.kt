package dev.tidebox.app.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tidebox.app.R
import dev.tidebox.app.core.Format
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.ui.common.FileThumb
import dev.tidebox.app.ui.design.FileName
import dev.tidebox.app.ui.design.TypeBadge
import dev.tidebox.app.ui.design.VideoChip
import dev.tidebox.app.ui.design.family
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.nav.sharedMedia

/**
 * Second line of a row: size and date, or (search, recent, starred) the date
 * and the name of the folder the item is in.
 */
@Composable
fun itemSubtitle(item: FileItem, showLocation: Boolean): String {
    val context = LocalContext.current
    val date = Format.relative(context, item.modifiedAt)
    // An entry of "Shared with me": whose it is and what this account may do.
    if (item.sharedAt != null && item.owner != null) {
        val permission = stringResource(if (item.permission == "edit") R.string.shared_permission_edit else R.string.shared_permission_view)
        return listOf(stringResource(R.string.shared_by, item.owner.name), permission).joinToString(" • ")
    }
    if (showLocation) {
        val p = item.parentPath
        // parent_path is "Documents / Invoices" ("" for the root): keep the last name.
        val folder = when {
            p == null -> null
            p.isBlank() -> stringResource(R.string.root_folder)
            else -> p.substringAfterLast(" / ").trim()
        }
        return listOfNotNull(date.ifEmpty { null }, folder).joinToString(" • ")
    }
    return if (item.isFolder) date else listOf(Format.size(context, item.size), date).filter { it.isNotEmpty() }.joinToString(" • ")
}

@Composable
private fun ItemBadges(item: FileItem, offline: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.isStarred) {
            Icon(Icons.Filled.Star, stringResource(R.string.nav_starred), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.tertiary)
        }
        if (offline) {
            Icon(Icons.Filled.OfflinePin, stringResource(R.string.nav_offline), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
        }
        if (item.sharesCount > 0) {
            Icon(Icons.Outlined.Link, stringResource(R.string.nav_shares), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
        }
        // The permission of an entry of "Shared with me".
        if (item.sharedAt != null) {
            val edit = item.permission == "edit"
            Icon(
                if (edit) Icons.Outlined.Edit else Icons.Outlined.Visibility,
                stringResource(if (edit) R.string.shared_permission_edit else R.string.shared_permission_view),
                Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
}

private fun FileItem.hasStatus(offline: Boolean) = isStarred || offline || sharesCount > 0 || sharedAt != null

/** The check that appears on a selected item. */
@Composable
private fun SelectedCheck(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible, modifier = modifier, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
        Icon(
            Icons.Filled.CheckCircle,
            null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
        )
    }
}

/** A list row: thumbnail or type tile, name keeping its extension, type badge, size and date, menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(
    item: FileItem,
    subtitle: String,
    selected: Boolean,
    selectionMode: Boolean,
    offline: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menu: (@Composable ColumnScope.(dismiss: () -> Unit) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val scale by animateFloatAsState(if (selected) 0.97f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "row-scale")
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.longPress()
                    onLongClick()
                },
            )
            .heightIn(min = 68.dp)
            .padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            FileThumb(item, 48.dp, shape = RoundedCornerShape(14.dp), modifier = if (item.isImage) Modifier.sharedMedia(item.id) else Modifier)
            if (item.isVideo && item.thumbnailUrl != null) {
                VideoChip(null, Modifier.align(Alignment.Center).graphicsLayer { scaleX = 0.8f; scaleY = 0.8f })
            }
            SelectedCheck(selected, Modifier.align(Alignment.BottomEnd).padding(0.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp)) {
            FileName(item.name, style = MaterialTheme.typography.bodyLarge)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                if (!item.isFolder && !item.family.isMedia) TypeBadge(item)
                if (item.hasStatus(offline)) ItemBadges(item, offline)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (menu != null && !selectionMode) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.browser_more_actions))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    menu { menuOpen = false }
                }
            }
        }
    }
}

/**
 * A folder of the grid: a compact horizontal tile. Selected, it tints and
 * shrinks a little.
 */
@Composable
fun FolderTile(
    item: FileItem,
    selected: Boolean,
    offline: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale by animateFloatAsState(if (selected) 0.94f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "folder-scale")
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(onClick = onClick)
            .height(60.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (selected) Icons.Filled.CheckCircle else Icons.Filled.Folder,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            item.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 12.dp, end = 4.dp),
        )
        if (item.hasStatus(offline)) ItemBadges(item, offline)
    }
}

/**
 * A file of the grid: the thumbnail fills the card edge to edge, a slim
 * caption below holds the name (extension kept) and the size. Documents
 * without a preview get a tinted tile with their big icon and a type badge.
 */
@Composable
fun FileCard(
    item: FileItem,
    selected: Boolean,
    selectionMode: Boolean,
    offline: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scale by animateFloatAsState(if (selected) 0.88f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "card-scale")
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, RoundedCornerShape(22.dp)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
                    .clip(shape),
            ) {
                FileThumb(
                    item,
                    96.dp,
                    Modifier.fillMaxSize().then(if (item.isImage) Modifier.sharedMedia(item.id) else Modifier),
                    fill = true,
                    shape = RoundedCornerShape(0.dp),
                )
                if (!item.family.isMedia) TypeBadge(item, Modifier.align(Alignment.TopStart).padding(8.dp))
                if (item.isVideo) VideoChip(item.duration, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
            SelectedCheck(selected, Modifier.align(Alignment.TopEnd).padding(8.dp))
            if (selectionMode && !selected) {
                // A soft dark halo keeps the white ring visible on light photos.
                Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(32.dp)
                        .background(
                            Brush.radialGradient(0.65f to Color.Black.copy(alpha = 0.35f), 1f to Color.Transparent),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(24.dp)
                            .background(Color.Black.copy(alpha = 0.25f), CircleShape)
                            .border(2.dp, Color.White.copy(alpha = 0.95f), CircleShape),
                    )
                }
            }
        }
        Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 4.dp)) {
            // Two lines: long camera names ("20261204_143512.jpg") stay readable.
            Text(item.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (item.hasStatus(offline)) ItemBadges(item, offline)
                Text(
                    Format.size(context, item.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Footer of a paged list: triggers loading the next page when it becomes visible. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoadMoreFooter(vm: PagedViewModel<*>) {
    if (vm.cursor == null) return
    val err = vm.moreError
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        if (err != null) {
            Button(onClick = { vm.loadMore() }) { Text(stringResource(R.string.browser_load_more)) }
        } else {
            LaunchedEffect(vm.cursor) { vm.loadMore() }
            LoadingIndicator(Modifier.size(40.dp))
        }
    }
}
