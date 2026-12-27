package dev.tidebox.app.ui.photos

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.tidebox.app.R
import dev.tidebox.app.data.api.FileItem
import dev.tidebox.app.ui.design.DragSelectState
import dev.tidebox.app.ui.design.EntranceGate
import dev.tidebox.app.ui.design.RemoteImage
import dev.tidebox.app.ui.design.VideoChip
import dev.tidebox.app.ui.design.dragToSelect
import dev.tidebox.app.ui.design.entranceLayer
import dev.tidebox.app.ui.design.entranceProgress
import dev.tidebox.app.ui.design.rememberHaptics
import dev.tidebox.app.ui.nav.sharedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MIN_COLUMNS = 2
private const val MAX_COLUMNS = 7

/**
 * The photo timeline: a dense square grid grouped by month and day (sticky
 * day headers), pinch to change the number of columns, a fast-scroll
 * scrubber with the month, long press and drag to select.
 */
@Composable
fun MediaTimeline(
    items: List<FileItem>,
    selection: Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
    onOpen: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onNearEnd: () -> Unit = {},
    footer: (LazyGridScope.() -> Unit)? = null,
) {
    val labels = TimelineLabels(
        today = stringResource(R.string.photos_today),
        yesterday = stringResource(R.string.photos_yesterday),
        undated = stringResource(R.string.photos_undated),
    )
    // The first timeline is built at once: an empty first frame (only the
    // footer) would let the grid anchor on the footer and jump to the end,
    // and the photo coming back from the viewer would find no thumbnail.
    // Later changes (more pages, another language) are rebuilt off the main thread.
    val built = remember { BuiltTimeline(items, labels, buildTimeline(items, labels)) }
    var timeline by remember { mutableStateOf(built.timeline) }
    LaunchedEffect(items, labels) {
        if (built.items === items && built.labels == labels) return@LaunchedEffect
        val next = withContext(Dispatchers.Default) { buildTimeline(items, labels) }
        built.items = items
        built.labels = labels
        timeline = next
    }
    var columns by rememberSaveable { mutableIntStateOf(4) }
    val haptics = rememberHaptics()
    val dragState = remember { DragSelectState() }
    val gate = remember { EntranceGate() }
    if (timeline.rows.isNotEmpty()) gate.arm()
    val currentSelection by rememberUpdatedState(selection)
    val currentTimeline by rememberUpdatedState(timeline)
    val selectionMode = selection.isNotEmpty()

    // Paging: ask for more when the last rows come into view.
    val nearEnd by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 60
        }
    }
    LaunchedEffect(nearEnd) { if (nearEnd) onNearEnd() }

    // Live pinch: the grid follows the fingers a little, then snaps to a column count.
    val pinchScale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val snapSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

    Box(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = pinchScale.value
                    scaleX = s
                    scaleY = s
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var zoom = 1f
                        var pinching = false
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                pinching = true
                                zoom *= event.calculateZoom()
                                scope.launch { pinchScale.snapTo(zoom.coerceIn(0.85f, 1.15f)) }
                                // A step while the fingers are still down: the grid answers at once.
                                val target = when {
                                    zoom > 1.25f && columns > MIN_COLUMNS -> columns - 1
                                    zoom < 0.8f && columns < MAX_COLUMNS -> columns + 1
                                    else -> columns
                                }
                                if (target != columns) {
                                    columns = target
                                    haptics.tick()
                                    zoom = 1f
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (pinching) {
                            scope.launch { pinchScale.animateTo(1f, snapSpec) }
                        }
                    }
                }
                .dragToSelect(
                    contentPadding = contentPadding,
                    state = state,
                    dragState = dragState,
                    haptics = haptics,
                    orderedIds = { currentTimeline.mediaIds },
                    isSelectable = { key -> key is String && key in currentTimeline.mediaIdSet },
                    selected = { currentSelection },
                    onSelectionChange = onSelectionChange,
                ),
        ) {
            timeline.rows.forEachIndexed { index, row ->
                when (row) {
                    is MonthRow -> item(key = row.key, span = { GridItemSpan(maxLineSpan) }, contentType = "month") {
                        MonthHeader(row.label, Modifier.animateItem())
                    }
                    is DayRow -> stickyHeader(key = row.key, contentType = "day") {
                        val all = row.ids.isNotEmpty() && selection.containsAll(row.ids)
                        DayHeader(
                            label = row.label,
                            place = row.place,
                            selectionMode = selectionMode,
                            allSelected = all,
                            onToggleDay = {
                                haptics.tick()
                                onSelectionChange(if (all) selection - row.ids.toSet() else selection + row.ids)
                            },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                        )
                    }
                    is MediaRow -> item(key = row.key, contentType = "media") {
                        val progress = entranceProgress(index.coerceAtMost(40), gate)
                        MediaCell(
                            item = row.item,
                            selected = row.item.id in selection,
                            selectionMode = selectionMode,
                            onClick = {
                                if (dragState.active) return@MediaCell
                                if (selectionMode) {
                                    haptics.tick()
                                    val id = row.item.id
                                    onSelectionChange(if (id in selection) selection - id else selection + id)
                                } else {
                                    onOpen(row.item)
                                }
                            },
                            modifier = Modifier.animateItem().entranceLayer(progress, rise = 24f),
                        )
                    }
                }
            }
            if (timeline.rows.isNotEmpty()) footer?.invoke(this)
        }
        FastScroller(
            state = state,
            labelAt = { i -> currentTimeline.monthOfRow.getOrNull(i) },
            modifier = Modifier.align(Alignment.TopEnd).padding(
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding(),
            ),
        )
    }
}

@Composable
private fun MonthHeader(label: String, modifier: Modifier = Modifier) {
    Text(
        label,
        style = MaterialTheme.typography.headlineSmall,
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun DayHeader(
    label: String,
    place: String?,
    selectionMode: Boolean,
    allSelected: Boolean,
    onToggleDay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(enabled = selectionMode, onClick = onToggleDay)
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place != null) {
                Text(
                    place,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        AnimatedVisibility(selectionMode, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
            Icon(
                if (allSelected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = stringResource(R.string.photos_select_day),
                tint = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp).size(24.dp),
            )
        }
    }
}

/**
 * A square photo or video. Selected: it shrinks inside a tinted frame with
 * rounded corners and a check, like a gallery.
 */
@Composable
fun MediaCell(
    item: FileItem,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shared: Boolean = true,
) {
    val scale by animateFloatAsState(
        if (selected) 0.84f else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "cell-scale",
    )
    val corner by animateDpAsState(
        if (selected) 16.dp else 2.dp,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "cell-corner",
    )
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .aspectRatio(1f)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick),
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
            RemoteImage(
                path = item.thumbnailUrl,
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize().sharedMedia(item.id, enabled = shared),
            ) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (item.isVideo) VideoChip(item.duration, Modifier.align(Alignment.BottomEnd).padding(4.dp))
            if (item.isStarred) {
                Icon(
                    Icons.Filled.Star,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).padding(5.dp).size(16.dp),
                )
            }
        }
        AnimatedVisibility(
            selectionMode,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
        ) {
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
                )
            } else {
                Icon(Icons.Outlined.Circle, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
    }
}

/**
 * The scrubber on the right edge: appears while scrolling, can be dragged
 * to jump through the timeline and shows the month it is on.
 */
@Composable
fun FastScroller(state: LazyGridState, labelAt: (Int) -> String?, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var trackHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val thumbHeight = with(density) { 44.dp.toPx() }

    val fraction by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            val total = info.totalItemsCount
            val visibleCount = info.visibleItemsInfo.size
            if (total <= visibleCount || total == 0) 0f
            else (state.firstVisibleItemIndex.toFloat() / (total - visibleCount)).coerceIn(0f, 1f)
        }
    }
    val canScroll by remember(state) { derivedStateOf { state.canScrollForward || state.canScrollBackward } }
    val big by remember(state) { derivedStateOf { state.layoutInfo.totalItemsCount > 60 } }

    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collectLatest { scrolling ->
            if (scrolling) visible = true
            else if (!dragging) {
                delay(1500)
                visible = false
            }
        }
    }
    LaunchedEffect(dragging) {
        if (!dragging && !state.isScrollInProgress) {
            delay(1500)
            visible = false
        }
    }

    if (!canScroll || !big) return
    Box(modifier.fillMaxHeight().onSizeChanged { trackHeight = it.height }) {
        AnimatedVisibility(
            visible || dragging,
            enter = fadeIn() + scaleIn(initialScale = 0.6f),
            exit = fadeOut() + scaleOut(targetScale = 0.6f),
            modifier = Modifier.offset { IntOffset(0, ((trackHeight - thumbHeight) * fraction).roundToInt().coerceAtLeast(0)) },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dragging) {
                    val label = labelAt(state.firstVisibleItemIndex)
                    if (label != null) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                        LaunchedEffect(label) { haptics.tick() }
                    }
                }
                Box(
                    Modifier
                        .padding(start = 8.dp, end = 4.dp)
                        .size(width = 32.dp, height = 44.dp)
                        .clip(RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp, topEnd = 8.dp, bottomEnd = 8.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .pointerInput(state) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragging = true
                                    visible = true
                                },
                                onDragEnd = { dragging = false },
                                onDragCancel = { dragging = false },
                            ) { change, _ ->
                                change.consume()
                                val track = (trackHeight - thumbHeight).coerceAtLeast(1f)
                                // The thumb's own position plus the movement inside it.
                                val y = (fraction * track + change.position.y - thumbHeight / 2).coerceIn(0f, track)
                                val f = y / track
                                val info = state.layoutInfo
                                val target = (f * (info.totalItemsCount - info.visibleItemsInfo.size).coerceAtLeast(0)).roundToInt()
                                scope.launch { state.scrollToItem(target) }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.UnfoldMore,
                        contentDescription = stringResource(R.string.photos_fast_scroll),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/** What the current timeline was built from, so an unchanged list is not rebuilt. */
private class BuiltTimeline(var items: List<FileItem>, var labels: TimelineLabels, val timeline: Timeline)
