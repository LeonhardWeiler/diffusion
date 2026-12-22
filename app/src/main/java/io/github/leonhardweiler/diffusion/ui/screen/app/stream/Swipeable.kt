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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp

private val Near = 48.dp
private val Far = 112.dp
private val Overshoot = 24.dp

/** Slides with the finger and back. To the right only with an [endIcon], and further. [content] gets the modifier of the part that slides. */
@Composable
internal fun Swipeable(
    startIcon: ImageVector,
    onSwipedToStart: () -> Unit,
    endIcon: ImageVector?,
    onSwipedToEnd: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val near = with(density) { Near.toPx() }
    val far = with(density) { Far.toPx() }
    val overshoot = with(density) { Overshoot.toPx() }

    var offset by remember { mutableFloatStateOf(0f) }
    val icon = remember(startIcon, endIcon) {
        derivedStateOf { if (offset < 0f) startIcon else if (offset > 0f) endIcon else null }
    }.value

    fun isFarEnough() = offset <= -near || offset >= far

    Box(
        modifier = modifier.draggable(
            state = rememberDraggableState { delta ->
                val wasFarEnough = isFarEnough()
                offset = (offset + delta).coerceIn(-near - overshoot, if (endIcon == null) 0f else far + overshoot)
                if (!wasFarEnough && isFarEnough()) {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                }
            },
            orientation = Orientation.Horizontal,
            onDragStopped = {
                if (offset <= -near) onSwipedToStart()
                if (offset >= far) onSwipedToEnd()
                animate(offset, 0f) { value, _ -> offset = value }
            },
        ),
    ) {
        if (icon != null) {
            Icon(
                modifier = Modifier
                    .align(if (icon == startIcon) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 16.dp)
                    .graphicsLayer { alpha = if (isFarEnough()) 1f else 0.4f },
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }

        content(Modifier.graphicsLayer { translationX = offset })
    }
}
