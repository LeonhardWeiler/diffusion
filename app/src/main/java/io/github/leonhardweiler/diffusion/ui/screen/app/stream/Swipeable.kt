package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private val SlotWidth = 58.dp
private val CircleSize = 36.dp
private val IconSize = 18.dp
private val EntryShift = 22.dp
private const val ENTRY_SCALE = 0.78f

/** So much further than the buttons a swipe has to go at least to run the first one. */
private val MinStretch = 44.dp
private const val FULL = 0.58f

private val RingWidth = 3.dp
private val FullRingWidth = 5.dp
private const val TRACK_ALPHA = 0.25f
private const val FULL_SCALE = 1.18f

private const val OPENS_FROM = 0.42f
private const val TOSS_SECONDS = 0.05f
private const val STIFFNESS = 470f
private const val DAMPING = 0.855f

/** A side without a swipe gives way only a little. */
private const val RESISTANCE = 0.15f
private const val AWAY_MS = 220
private const val FAILED_MS = 1_000L

/** So far up or down, and further than to the side, the finger chooses instead of swiping on. */
private val PullSlop = 16.dp

/** [isGone] if the row leaves with it. The first of a side is a ring in [color], the others are filled with it. */
internal class Swipe(
    val icon: ImageVector,
    val label: String,
    val color: Color,
    val iconColor: Color,
    val onSwiped: () -> Unit,
    val isGone: Boolean = false,
    val pull: Pull? = null,
)

/** For a swipe that chooses something with up and down while it is held. */
internal class Pull(val onStart: () -> Unit, val onPull: (dy: Float) -> Unit, val onLeave: () -> Unit)

/** Only 1 row at a time shows its buttons. */
internal class OpenSwipe {
    private var close: (() -> Unit)? = null

    fun take(by: () -> Unit) {
        if (close !== by) close?.invoke()
        close = by
    }

    fun close() {
        close?.invoke()
        close = null
    }
}

/** Where a row stays that was let go at [offset], having rested at [from]. The buttons are [start] and [end] wide. */
internal fun restOf(from: Float, offset: Float, velocity: Float, start: Float, end: Float): Float {
    val moved = offset - from + velocity * TOSS_SECONDS

    return when {
        from < 0f -> if (moved < start * OPENS_FROM) -start else 0f
        from > 0f -> if (-moved < end * OPENS_FROM) end else 0f
        offset < 0f && -moved > start * OPENS_FROM -> -start
        offset > 0f && moved > end * OPENS_FROM -> end
        else -> 0f
    }
}

/**
 * A short swipe uncovers the buttons of [toStart] or [toEnd], a long one runs the first of them.
 * [content] gets the modifier of the part that slides.
 */
@Composable
internal fun Swipeable(
    toStart: List<Swipe>,
    toEnd: List<Swipe>,
    open: OpenSwipe,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val slot = with(density) { SlotWidth.toPx() }
    val minStretch = with(density) { MinStretch.toPx() }
    val pullSlop = with(density) { PullSlop.toPx() }

    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    var shown by remember { mutableIntStateOf(0) }
    var isArmed by remember { mutableStateOf(false) }
    var isLeaving by remember { mutableStateOf(false) }
    var restedAt by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }

    var armedFrom by remember { mutableFloatStateOf(0f) }
    var pulled by remember { mutableFloatStateOf(0f) }
    var isPulling by remember { mutableStateOf(false) }

    fun side(at: Float) = if (at < 0f) toStart else toEnd
    fun fullAt(buttons: Int) = maxOf(buttons * slot + minStretch, width * FULL)

    fun move(to: Float) {
        offset = to
        shown = sign(to).toInt()
    }

    fun settle(at: Float, velocity: Float = 0f) {
        settling?.cancel()
        isLeaving = false
        val from = offset
        settling = scope.launch {
            AnimationState(from, velocity).animateTo(at, spring(DAMPING, STIFFNESS)) {
                val isThere = if (from < at) value >= at else value <= at
                move(if (isThere) at else value)
                if (isThere) cancelAnimation()
            }
        }
    }

    val close = remember { { settle(0f) } }

    fun run(swipe: Swipe) {
        if (!swipe.isGone) {
            swipe.onSwiped()
            return close()
        }
        settling?.cancel()
        isLeaving = true
        settling = scope.launch {
            animate(offset, sign(offset) * width, animationSpec = tween(AWAY_MS, easing = EaseOutCubic)) { value, _ -> move(value) }
            swipe.onSwiped()
            // back if it is still there
            delay(FAILED_MS)
            settle(0f)
        }
    }

    val currentPull by rememberUpdatedState { if (isArmed) side(offset).first().pull else null }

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
                        else isPulling = abs(pulled) > maxOf(pullSlop, abs(offset - armedFrom))
                    } while (change.pressed)
                }
            }
            .draggable(
                state = rememberDraggableState { delta ->
                    if (isPulling) return@rememberDraggableState

                    val next = offset + if (side(offset + delta).isEmpty()) delta * RESISTANCE else delta
                    move(next.coerceIn(if (restedAt > 0f) 0f else -width.toFloat(), if (restedAt < 0f) 0f else width.toFloat()))

                    val swipes = side(offset)
                    val isReached = swipes.isNotEmpty() && abs(offset) >= fullAt(swipes.size)
                    if (isReached == isArmed) return@rememberDraggableState

                    isArmed = isReached
                    armedFrom = offset
                    pulled = 0f
                    haptics.performHapticFeedback(
                        if (isReached) HapticFeedbackType.GestureThresholdActivate else HapticFeedbackType.SegmentTick
                    )
                    swipes.firstOrNull()?.pull?.let { if (isReached) it.onStart() else it.onLeave() }
                },
                orientation = Orientation.Horizontal,
                onDragStarted = {
                    settling?.cancel()
                    restedAt = when {
                        offset < 0f && offset <= -toStart.size * slot * OPENS_FROM -> offset
                        offset > 0f && offset >= toEnd.size * slot * OPENS_FROM -> offset
                        else -> 0f
                    }
                    open.take(close)
                },
                onDragStopped = { velocity ->
                    if (isArmed) {
                        isArmed = false
                        run(side(offset).first())
                    } else settle(restOf(restedAt, offset, velocity, toStart.size * slot, toEnd.size * slot), velocity)
                },
            ),
    ) {
        if (shown != 0 && !isLeaving) Buttons(
            swipes = if (shown < 0) toStart else toEnd,
            isAtEnd = shown < 0,
            uncovered = { abs(offset) },
            fullAt = ::fullAt,
            isFull = isArmed,
            onClick = ::run,
        )

        content(Modifier.graphicsLayer { translationX = offset })

        if (shown != 0) Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { translationX = offset }
                .pointerInput(Unit) { detectTapGestures { close() } }
        )
    }
}

/** The first one stays next to the row and fills its ring, the second one disappears meanwhile. */
@Composable
private fun BoxScope.Buttons(
    swipes: List<Swipe>,
    isAtEnd: Boolean,
    uncovered: () -> Float,
    fullAt: (buttons: Int) -> Float,
    isFull: Boolean,
    onClick: (Swipe) -> Unit,
) {
    val towardsRow = if (isAtEnd) -1 else 1
    val fullness = animateFloatAsState(if (isFull) 1f else 0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))

    Box(Modifier.matchParentSize()) {
        swipes.asReversed().forEachIndexed { fromEdge, swipe ->
            val isFirst = fromEdge == swipes.lastIndex

            Column(
                modifier = Modifier
                    .align(if (isAtEnd) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = SlotWidth * fromEdge)
                    .width(SlotWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val slot = SlotWidth.toPx()
                        val all = swipes.size * slot
                        val entered = if (fromEdge == 0) part(uncovered(), 8.dp.toPx(), slot * 0.72f)
                        else part(uncovered(), slot * 0.55f, all * 0.85f)
                        val pulledOn = if (isFirst) (uncovered() - all).coerceAtLeast(0f) else 0f

                        alpha = if (isFirst) entered else entered * (1f - part(uncovered(), all, (all + fullAt(swipes.size)) / 2))
                        translationX = towardsRow * (pulledOn - (1f - entered) * EntryShift.toPx())
                        scaleX = ENTRY_SCALE + (1f - ENTRY_SCALE) * entered
                        scaleY = scaleX
                    }
                    .clickable(interactionSource = null, indication = null, role = Role.Button) { onClick(swipe) },
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(CircleSize)
                        .graphicsLayer {
                            if (!isFirst) return@graphicsLayer
                            scaleX = 1f + (FULL_SCALE - 1f) * fullness.value
                            scaleY = scaleX
                        }
                        .drawBehind {
                            if (!isFirst) return@drawBehind drawCircle(swipe.color)

                            val filled = part(uncovered(), swipes.size * SlotWidth.toPx(), fullAt(swipes.size))
                            val stroke = Stroke(lerp(RingWidth, FullRingWidth, fullness.value).toPx(), cap = StrokeCap.Round)
                            inset(stroke.width / 2) {
                                drawCircle(swipe.color.copy(alpha = TRACK_ALPHA), style = stroke)
                                if (filled > 0f) drawArc(swipe.color, startAngle = -90f, sweepAngle = 360f * filled, useCenter = false, style = stroke)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        modifier = Modifier.size(IconSize),
                        imageVector = swipe.icon,
                        contentDescription = null,
                        tint = swipe.iconColor,
                    )
                }
                Text(
                    text = swipe.label,
                    maxLines = 1,
                    softWrap = false,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** How far [at] is on the way [from]..[to]. */
private fun part(at: Float, from: Float, to: Float) = ((at - from) / (to - from)).coerceIn(0f, 1f)
