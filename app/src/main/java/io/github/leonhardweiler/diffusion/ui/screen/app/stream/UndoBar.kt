package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.ui.viewmodel.Change
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val UNDO_MS = 3_000L
private const val FADE_MS = 120

/** The line at its lower edge is the time that is left. */
@Composable
internal fun UndoBar(change: Change?, onUndo: () -> Unit, onOver: (Change) -> Unit, modifier: Modifier = Modifier) {
    AnimatedContent(
        modifier = modifier,
        targetState = change,
        transitionSpec = { fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS)) using null },
    ) { shown ->
        if (shown == null) return@AnimatedContent

        val left = remember { Animatable(1f) }
        val accessibility = LocalAccessibilityManager.current
        LaunchedEffect(shown) {
            val millis = accessibility?.calculateRecommendedTimeoutMillis(UNDO_MS, containsText = true, containsControls = true)
                ?: UNDO_MS
            // without animations the line is gone at once, the time is not
            launch { left.animateTo(0f, tween(millis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), easing = LinearEasing)) }
            delay(millis)
            onOver(shown)
        }

        val line = MaterialTheme.colorScheme.primary
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .fillMaxWidth()
                .clip(ButtonShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .drawWithContent {
                    drawContent()
                    val height = 3.dp.toPx()
                    drawRect(line, Offset(0f, size.height - height), Size(size.width * left.value, height))
                }
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                modifier = Modifier.weight(1f),
                text = shown.detail?.let { stringResource(shown.text, it) } ?: stringResource(shown.text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            TextButton(onClick = onUndo) { Text(stringResource(R.string.undo)) }
        }
    }
}
