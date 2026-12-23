package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private val Near = 88.dp
private const val FAR = 0.6f

/** A side without a swipe gives way only a little. */
private const val RESISTANCE = 0.15f

/** A flick is enough from this part of the short way on. */
private const val FLUNG_FROM = 0.35f
private val FlungAt = 200.dp

private const val ARMED_SCALE = 0.8f
private const val ARM_MS = 220
private const val AWAY_MS = 180
private const val FAILED_MS = 1_000L

/** So far up or down, and further than to the side, the finger chooses instead of swiping on. */
private val PullSlop = 16.dp

private val PillGap = 6.dp
private val PillInset = 4.dp
private val PillRadius = 28.dp
private val IconSize = 24.dp

private val Overshoot = CubicBezierEasing(0.34f, 1.8f, 0.64f, 1f)

/** [isGone] if the row leaves with it. */
internal class Swipe(
    val icon: ImageVector,
    val onSwiped: () -> Unit,
    val isGone: Boolean = false,
    val pull: Pull? = null,
)

/** For a swipe that chooses something with up and down while it is held. */
internal class Pull(val onStart: () -> Unit, val onPull: (dy: Float) -> Unit, val onLeave: () -> Unit)

/**
 * Follows the finger, and a pill in [color] fills the room that this leaves.
 * The first of [toStart] and [toEnd] is for a short way, the second for a long one.
 * [content] gets the modifier of the part that slides.
 */
@Composable
internal fun Swipeable(
    toStart: List<Swipe>,
    toEnd: List<Swipe>,
    color: Color,
    iconColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    var armed by remember { mutableStateOf<Int?>(null) }
    val scale = remember { Animatable(1f) }

    // since the armed swipe was reached
    var reachedFrom by remember { mutableFloatStateOf(0f) }
    var pulled by remember { mutableFloatStateOf(0f) }
    var isPulling by remember { mutableStateOf(false) }

    val near = with(density) { Near.toPx() }
    val flungAt = with(density) { FlungAt.toPx() }

    fun side(at: Float) = if (at < 0f) toStart else toEnd

    fun reachedAt(at: Float): Int? =
        side(at).indices.lastOrNull { abs(at) >= if (it == 0) near else maxOf(near, width * FAR) }

    fun pullOf(at: Float, index: Int?) = index?.let(side(at)::getOrNull)?.pull
    val currentPull by rememberUpdatedState { pullOf(offset, armed) }
    val pullSlop = with(density) { PullSlop.toPx() }

    val icons = (toStart + toEnd).map { rememberVectorPainter(it.icon) }

    Box(
        modifier = modifier
            .onSizeChanged { width = it.width }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    isPulling = false

                    do {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.first()
                        val pull = currentPull() ?: continue
                        val dy = change.positionChange().y

                        pulled += dy
                        if (isPulling) pull.onPull(dy)
                        else isPulling = abs(pulled) > maxOf(pullSlop, abs(offset - reachedFrom))
                    } while (change.pressed)
                }
            }
            .draggable(
                state = rememberDraggableState { delta ->
                    if (isPulling) return@rememberDraggableState
                    val before = pullOf(offset, armed)
                    offset = (offset + if (side(offset + delta).isEmpty()) delta * RESISTANCE else delta)
                        .coerceIn(-width.toFloat(), width.toFloat())

                    val reached = reachedAt(offset)
                    if (reached != armed) {
                        haptics.performHapticFeedback(
                            if (reached == null) HapticFeedbackType.SegmentTick
                            else HapticFeedbackType.GestureThresholdActivate
                        )
                        armed = reached
                        reachedFrom = offset
                        pulled = 0f

                        before?.onLeave()
                        pullOf(offset, reached)?.onStart()
                        scope.launch {
                            if (reached != null) scale.snapTo(1f)
                            scale.animateTo(if (reached == null) 1f else ARMED_SCALE, tween(ARM_MS, easing = Overshoot))
                        }
                    }
                },
                orientation = Orientation.Horizontal,
                onDragStopped = { velocity ->
                    val isFlung = abs(velocity) > flungAt && velocity * offset > 0f && abs(offset) > near * FLUNG_FROM
                    val swipe = side(offset).getOrNull(armed ?: if (isFlung) 0 else -1)

                    if (swipe?.isGone == true) {
                        animate(offset, if (offset < 0f) -width.toFloat() else width.toFloat(), animationSpec = tween(AWAY_MS)) { value, _ ->
                            offset = value
                        }
                        swipe.onSwiped()
                        // back if it is still there
                        delay(FAILED_MS)
                    } else swipe?.onSwiped?.invoke()

                    animate(offset, 0f, animationSpec = spring(stiffness = Spring.StiffnessMedium)) { value, _ -> offset = value }
                    armed = null
                    scale.snapTo(1f)
                },
            )
            .drawBehind {
                val shown = armed ?: 0
                val index = if (offset < 0f) shown else toStart.size + shown
                if (offset != 0f) icons.getOrNull(index)?.let { drawPill(offset, color, iconColor, it, IconSize * scale.value) }
            },
    ) {
        content(Modifier.graphicsLayer { translationX = offset })
    }
}

private fun DrawScope.drawPill(offset: Float, color: Color, iconColor: Color, icon: Painter, iconSize: Dp) {
    val pill = Size(abs(offset) - PillGap.toPx(), size.height - 2 * PillInset.toPx())
    if (pill.width <= 0f || pill.height <= 0f) return

    val left = if (offset > 0f) 0f else size.width - pill.width
    val top = PillInset.toPx()
    drawRoundRect(color, Offset(left, top), pill, CornerRadius(minOf(pill.height / 2, PillRadius.toPx())))

    val side = iconSize.toPx()
    clipRect(left, top, left + pill.width, top + pill.height) {
        translate(left + (pill.width - side) / 2, top + (pill.height - side) / 2) {
            with(icon) { draw(Size(side, side), colorFilter = ColorFilter.tint(iconColor)) }
        }
    }
}
