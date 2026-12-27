package dev.tidebox.app.ui.design

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * State of the long-press-and-drag selection of a grid. While [active] the
 * cells must ignore their own clicks: the finger that started the gesture is
 * lifted on one of them, and that would toggle it a second time.
 */
@Stable
class DragSelectState {
    var active = false
        internal set
}

/**
 * The item key (a selectable id) under [pointer], or null for headers and gaps.
 * Item offsets leave out the content padding (the grid adds it when placing),
 * so the pointer is moved into the same space first.
 */
private fun LazyGridState.keyAt(pointer: Offset, startPadding: Float, isSelectable: (Any) -> Boolean): String? {
    val info = layoutInfo
    val x = pointer.x - startPadding
    val y = pointer.y - info.beforeContentPadding
    return info.visibleItemsInfo.firstOrNull { item ->
        isSelectable(item.key) &&
            x >= item.offset.x && x < item.offset.x + item.size.width &&
            y >= item.offset.y && y < item.offset.y + item.size.height
    }?.key as? String
}

/**
 * Long press on an item selects it, then dragging over other items selects
 * (or, when the first one was already selected, deselects) the whole range in
 * display order, like a gallery. Near the top and bottom edges the grid
 * scrolls by itself. [orderedIds] are the selectable keys in display order.
 */
fun Modifier.dragToSelect(
    state: LazyGridState,
    dragState: DragSelectState,
    haptics: Haptics,
    orderedIds: () -> List<String>,
    isSelectable: (Any) -> Boolean,
    selected: () -> Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
): Modifier = pointerInput(state, contentPadding) {
    coroutineScope {
        var anchor: String? = null
        var initial: Set<String> = emptySet()
        var adding = true
        var lastKey: String? = null
        var pointer = Offset.Zero
        var speed = 0f
        var scrollJob: Job? = null
        val edge = 72.dp.toPx()
        val maxStep = 28.dp.toPx()
        val startPadding = contentPadding.calculateLeftPadding(LayoutDirection.Ltr).toPx()

        fun update() {
            val start = anchor ?: return
            val key = state.keyAt(pointer, startPadding, isSelectable) ?: return
            if (key == lastKey) return
            lastKey = key
            val ids = orderedIds()
            val a = ids.indexOf(start)
            val b = ids.indexOf(key)
            if (a < 0 || b < 0) return
            val range = ids.subList(minOf(a, b), maxOf(a, b) + 1)
            val next = if (adding) initial + range else initial - range.toSet()
            if (next != selected()) {
                haptics.tick()
                onSelectionChange(next)
            }
        }

        fun stop() {
            anchor = null
            lastKey = null
            speed = 0f
            scrollJob?.cancel()
            dragState.active = false
        }

        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                val key = state.keyAt(offset, startPadding, isSelectable) ?: return@detectDragGesturesAfterLongPress
                dragState.active = true
                haptics.longPress()
                anchor = key
                lastKey = key
                pointer = offset
                initial = selected()
                adding = key !in initial
                onSelectionChange(if (adding) initial + key else initial - key)
            },
            onDrag = { change, _ ->
                if (anchor == null) return@detectDragGesturesAfterLongPress
                change.consume()
                pointer = change.position
                update()
                val h = size.height.toFloat()
                speed = when {
                    pointer.y < edge -> -maxStep * ((edge - pointer.y) / edge).coerceIn(0f, 1f)
                    pointer.y > h - edge -> maxStep * ((pointer.y - (h - edge)) / edge).coerceIn(0f, 1f)
                    else -> 0f
                }
                if (speed != 0f && scrollJob?.isActive != true) {
                    scrollJob = launch {
                        while (isActive && speed != 0f) {
                            state.scrollBy(speed)
                            lastKey = null
                            update()
                            delay(16)
                        }
                    }
                }
            },
            onDragEnd = { stop() },
            onDragCancel = { stop() },
        )
    }
}
