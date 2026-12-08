package com.adabala.naada.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.zIndex

/**
 * Drag-to-reorder for a LazyColumn. Rows move in a local copy while you drag;
 * a single [onCommit] (from → to) fires when you let go, so the real list
 * (the player queue, a synced playlist) changes once, not on every frame.
 *
 * [firstIndex] is the LazyColumn index of list element 0 (headers before it).
 */
class ReorderState<T>(
    val items: SnapshotStateList<T>,
    private val listState: LazyListState,
    private val firstIndex: Int,
    private val onCommit: (from: Int, to: Int) -> Unit,
) {
    var dragging by mutableStateOf<Int?>(null); private set
    var offset by mutableFloatStateOf(0f); private set
    private var origin = -1

    fun start(index: Int) { dragging = index; origin = index; offset = 0f }

    fun drag(dy: Float) {
        val cur = dragging ?: return
        offset += dy
        val visible = listState.layoutInfo.visibleItemsInfo
        val me = visible.firstOrNull { it.index == cur + firstIndex } ?: return
        val center = me.offset + offset + me.size / 2f
        val target = visible.firstOrNull {
            it.index != me.index && it.index - firstIndex in items.indices &&
                center > it.offset && center < it.offset + it.size
        } ?: return
        val to = target.index - firstIndex
        items.add(to, items.removeAt(cur))
        offset += me.offset - target.offset
        dragging = to
    }

    fun end() {
        val to = dragging
        dragging = null; offset = 0f
        if (to != null && origin >= 0 && to != origin) onCommit(origin, to)
        origin = -1
    }

    /** Apply to each row so the dragged one follows the finger and floats above the rest. */
    fun rowModifier(index: Int): Modifier =
        if (dragging == index) Modifier.zIndex(1f).graphicsLayer { translationY = offset; shadowElevation = 12f }
        else Modifier
}

/** The ≡ grip. Drag it to move the row. */
@Composable
fun DragGrip(state: ReorderState<*>, index: Int, tint: Color, modifier: Modifier = Modifier) {
    Icon(
        Icons.Rounded.DragHandle, "Drag to reorder", tint = tint,
        modifier = modifier.padding(8.dp).size(24.dp).pointerInput(state, index) {
            detectDragGestures(
                onDragStart = { state.start(index) },
                onDragEnd = { state.end() },
                onDragCancel = { state.end() },
            ) { change, amount -> change.consume(); state.drag(amount.y) }
        }
    )
}
