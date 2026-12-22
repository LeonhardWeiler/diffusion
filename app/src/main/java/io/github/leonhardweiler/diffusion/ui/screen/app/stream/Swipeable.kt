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
private val Furthest = 72.dp

/** Slides to the left with the finger and back. [content] gets the modifier of the part that slides. */
@Composable
internal fun Swipeable(
    icon: ImageVector,
    onSwiped: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val near = with(density) { Near.toPx() }
    val furthest = with(density) { Furthest.toPx() }

    var offset by remember { mutableFloatStateOf(0f) }
    val isMoved by remember { derivedStateOf { offset < 0f } }

    Box(
        modifier = modifier.draggable(
            state = rememberDraggableState { delta ->
                val wasFar = offset <= -near
                offset = (offset + delta).coerceIn(-furthest, 0f)
                if (!wasFar && offset <= -near) {
                    haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                }
            },
            orientation = Orientation.Horizontal,
            onDragStopped = {
                if (offset <= -near) onSwiped()
                animate(offset, 0f) { value, _ -> offset = value }
            },
        ),
    ) {
        if (isMoved) {
            Icon(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
                    .graphicsLayer { alpha = if (offset <= -near) 1f else 0.4f },
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }

        content(Modifier.graphicsLayer { translationX = offset })
    }
}
