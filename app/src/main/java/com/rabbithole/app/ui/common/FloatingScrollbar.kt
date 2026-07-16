package com.rabbithole.app.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A slim, auto-hiding scroll indicator floating near the trailing edge of scrollable
 * content. Appears while [activityTick] changes (scroll in progress) and fades out
 * shortly after motion stops. When [onDrag] is provided, the thumb can be grabbed and
 * dragged to scrub through the content (the touch target is wider than the thumb).
 */
@Composable
fun FloatingScrollbar(
    progress: Float,
    thumbFraction: Float,
    activityTick: Int,
    modifier: Modifier = Modifier,
    onDrag: ((Float) -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(activityTick, dragging) {
        visible = true
        if (!dragging) {
            delay(900)
            visible = false
        }
    }
    val alpha by animateFloatAsState(
        if (visible || dragging) 1f else 0f, tween(220), label = "scrollbarAlpha",
    )
    if (alpha <= 0.01f) return

    val density = LocalDensity.current
    BoxWithConstraints(modifier.width(28.dp)) {
        val trackPx = constraints.maxHeight.toFloat()
        if (trackPx <= 0f) return@BoxWithConstraints
        val thumbHeightPx = (trackPx * thumbFraction).coerceIn(trackPx * 0.08f, trackPx)
        val thumbOffsetPx = (trackPx - thumbHeightPx) * progress.coerceIn(0f, 1f)

        val dragModifier = if (onDrag != null) {
            Modifier.pointerInput(trackPx, thumbHeightPx) {
                fun toProgress(y: Float): Float {
                    val range = (trackPx - thumbHeightPx).coerceAtLeast(1f)
                    return ((y - thumbHeightPx / 2f) / range).coerceIn(0f, 1f)
                }
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onDrag(toProgress(offset.y))
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, _ ->
                    change.consume()
                    onDrag(toProgress(change.position.y))
                }
            }
        } else Modifier

        // Invisible full-height grab strip so the thumb is easy to catch.
        Box(Modifier.fillMaxHeight().width(28.dp).then(dragModifier)) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbOffsetPx.roundToInt()) }
                    .padding(end = 4.dp)
                    .width(if (dragging) 8.dp else 4.dp)
                    .height(with(density) { thumbHeightPx.toDp() })
                    .clip(RoundedCornerShape(50))
                    .background(
                        MaterialTheme.colorScheme.primary.copy(
                            alpha = (if (dragging) 0.95f else 0.6f) * alpha,
                        )
                    ),
            )
        }
    }
}

/** Overload driven by a [LazyListState]; approximates extents and supports drag-to-scrub. */
@Composable
fun FloatingScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    val tick = remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { tick.intValue++ }
    }
    val layoutInfo = state.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    val totalItems = layoutInfo.totalItemsCount
    if (totalItems == 0 || visibleItems.isEmpty()) return

    val avgItemHeight = visibleItems.sumOf { it.size } / visibleItems.size.toFloat()
    val estimatedContentHeight = (avgItemHeight * totalItems).coerceAtLeast(1f)
    val viewportHeight = layoutInfo.viewportSize.height.toFloat()
    if (estimatedContentHeight <= viewportHeight) return
    val first = visibleItems.first()
    val scrolledPx = first.index * avgItemHeight - first.offset
    val maxScroll = (estimatedContentHeight - viewportHeight).coerceAtLeast(1f)

    FloatingScrollbar(
        progress = (scrolledPx / maxScroll).coerceIn(0f, 1f),
        thumbFraction = (viewportHeight / estimatedContentHeight).coerceIn(0.08f, 1f),
        activityTick = tick.intValue,
        modifier = modifier,
        onDrag = { p ->
            scope.launch {
                val target = maxScroll * p
                val index = (target / avgItemHeight).toInt().coerceIn(0, totalItems - 1)
                val offset = (target - index * avgItemHeight).toInt().coerceAtLeast(0)
                state.scrollToItem(index, offset)
            }
        },
    )
}

/** Overload driven by a [ScrollState] (plain `Modifier.verticalScroll` columns). */
@Composable
fun FloatingScrollbar(state: ScrollState, modifier: Modifier = Modifier) {
    val tick = remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state) {
        snapshotFlow { state.value }.collect { tick.intValue++ }
    }
    val maxValue = state.maxValue
    if (maxValue <= 0) return
    val viewport = state.viewportSize.toFloat()
    val content = (viewport + maxValue).coerceAtLeast(1f)

    FloatingScrollbar(
        progress = state.value.toFloat() / maxValue.toFloat(),
        thumbFraction = (viewport / content).coerceIn(0.08f, 1f),
        activityTick = tick.intValue,
        modifier = modifier,
        onDrag = { p ->
            scope.launch { state.scrollTo((maxValue * p).roundToInt()) }
        },
    )
}
