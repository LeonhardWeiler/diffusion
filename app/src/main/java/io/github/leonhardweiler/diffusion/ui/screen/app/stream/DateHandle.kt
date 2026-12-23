package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.data.index.Filter
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.monthsAlong
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

private const val STAYS_MS = 1_600L
private const val FADE_MS = 150
private const val DIM_ALPHA = 0.8f

private val ThumbSize = DpSize(36.dp, 56.dp)
private val ThumbShape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
private val MonthGap = 24.dp

/** Shows while the list moves. Dragging it goes through the days of [rows], which have to be in their order. */
@Composable
internal fun DateHandle(
    rows: List<StreamRow>,
    listState: LazyListState,
    formats: EntryFormats,
    modifier: Modifier = Modifier,
) {
    /** From 0 for the oldest entry to 1 for the newest one. */
    var dragged by remember { mutableStateOf<Float?>(null) }
    val isDragged by remember { derivedStateOf { dragged != null } }

    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress || isDragged }.collectLatest { isMoving ->
            if (!isMoving) delay(STAYS_MS)
            isShown = isMoving
        }
    }
    val isLong by remember(listState) {
        derivedStateOf { listState.layoutInfo.run { totalItemsCount > 2 * visibleItemsInfo.size } }
    }

    AnimatedVisibility(
        visible = isShown && (isLong || isDragged),
        modifier = modifier.clearAndSetSemantics { },
        enter = fadeIn(tween(FADE_MS)),
        exit = fadeOut(tween(FADE_MS)),
    ) {
        val thumbHeight = with(LocalDensity.current) { ThumbSize.height.roundToPx() }
        var way by remember { mutableIntStateOf(1) }
        var last by remember { mutableIntStateOf(1) }

        fun top(part: Float) = (part * way).roundToInt()

        Box(Modifier.fillMaxSize().onSizeChanged { way = (it.height - thumbHeight).coerceAtLeast(1) }) {
            if (isDragged) {
                val gap = with(LocalDensity.current) { MonthGap.toPx() } / way
                val months = remember(rows, gap) { monthsAlong(rows, gap) }

                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = DIM_ALPHA)))
                months.forEach { (month, part) ->
                    Text(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset { IntOffset(0, top(part)) }
                            .padding(end = 52.dp)
                            .size(width = 160.dp, height = ThumbSize.height)
                            .wrapContentHeight(),
                        text = formats.label(Filter.In(month)),
                        textAlign = TextAlign.End,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val shownRows by rememberUpdatedState(rows)
                val day by remember {
                    derivedStateOf {
                        shownRows.getOrNull(((1f - (dragged ?: 1f)) * shownRows.lastIndex).roundToInt())?.day
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(0, top(dragged ?: 1f)) }
                        .padding(end = 52.dp)
                        .size(width = 260.dp, height = ThumbSize.height),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.inverseSurface)
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        text = day?.let(formats::day).orEmpty(),
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, top(dragged ?: listState.part())) }
                    .size(ThumbSize)
                    .systemGestureExclusion()
                    .clip(ThumbShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .draggable(
                        state = rememberDraggableState { delta ->
                            val part = ((dragged ?: return@rememberDraggableState) + delta / way).coerceIn(0f, 1f)
                            dragged = part

                            val at = (1f - part) * last
                            val height = listState.layoutInfo.visibleItemsInfo.run { sumOf { it.size } / size.coerceAtLeast(1) }
                            listState.requestScrollToItem(at.toInt(), (at % 1f * height).toInt())
                        },
                        orientation = Orientation.Vertical,
                        startDragImmediately = true,
                        onDragStarted = {
                            last = listState.lastIndexBelow().coerceAtLeast(1)
                            dragged = listState.part()
                        },
                        onDragStopped = { dragged = null },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                SimpleIcon(
                    imageVector = Icons.Rounded.UnfoldMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The index at the lower edge once the list is all the way up. */
private fun LazyListState.lastIndexBelow() = layoutInfo.run { totalItemsCount - visibleItemsInfo.size }

private fun LazyListState.part(): Float {
    val height = layoutInfo.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: return 1f
    val index = firstVisibleItemIndex + firstVisibleItemScrollOffset / height.toFloat()

    return (1f - index / lastIndexBelow().coerceAtLeast(1)).coerceIn(0f, 1f)
}
