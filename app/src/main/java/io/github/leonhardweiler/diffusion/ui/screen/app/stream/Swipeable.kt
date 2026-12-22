package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private val Near = 48.dp
private val Far = 112.dp
private val Overshoot = 24.dp

internal class Swipe(val icon: ImageVector, val onSwiped: () -> Unit)

/**
 * Slides with the finger and back. The first of [toStart] and [toEnd] is for a short way, the second for a long one.
 * [content] gets the modifier of the part that slides.
 */
@Composable
internal fun Swipeable(
    toStart: List<Swipe>,
    toEnd: List<Swipe>,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val steps = remember(density) { with(density) { listOf(Near.toPx(), Far.toPx()) } }
    val overshoot = with(density) { Overshoot.toPx() }

    var offset by remember { mutableFloatStateOf(0f) }
    val swipes by rememberUpdatedState(toStart to toEnd)

    /** The swipe a finger here would make, and whether it is far enough for it. */
    val reached by remember {
        derivedStateOf {
            val possible = if (offset < 0f) swipes.first else if (offset > 0f) swipes.second else emptyList()
            val step = possible.indices.lastOrNull { abs(offset) >= steps[it] }

            possible.getOrNull(step ?: 0)?.let { it to (step != null) }
        }
    }

    Box(
        modifier = modifier.draggable(
            state = rememberDraggableState { delta ->
                val before = reached
                offset = (offset + delta).coerceIn(
                    -(steps[toStart.lastIndex] + overshoot),
                    steps[toEnd.lastIndex] + overshoot,
                )
                if (reached != before && reached?.second == true) {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                }
            },
            orientation = Orientation.Horizontal,
            onDragStopped = {
                reached?.let { (swipe, isFarEnough) -> if (isFarEnough) swipe.onSwiped() }
                animate(offset, 0f) { value, _ -> offset = value }
            },
        ),
    ) {
        reached?.let { (swipe, isFarEnough) ->
            Icon(
                modifier = Modifier
                    .align(if (swipe in toStart) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 16.dp),
                imageVector = swipe.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isFarEnough) 1f else 0.4f),
            )
        }

        content(Modifier.graphicsLayer { translationX = offset })
    }
}
