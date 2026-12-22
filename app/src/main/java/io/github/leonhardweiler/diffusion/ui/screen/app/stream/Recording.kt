package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import android.media.MediaMetadataRetriever
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.manager.Player
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "Recording"

private const val POSITION_MS = 100L

private val THUMB = 16.dp

/** [ms] is null if the file can not be played. */
private class Length(val ms: Int?, val changed: Long)

private val lengths = LruCache<String, Length>(500)

private val reading = Dispatchers.IO.limitedParallelism(2)

private fun readLength(path: String, before: Length?): Length {
    val changed = File(path).lastModified()
    if (before?.changed == changed) return before

    val ms = runCatching {
        MediaMetadataRetriever().use {
            it.setDataSource(path)
            it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toInt()
        }
    }.onFailure { Log.w(TAG, "could not read a recording", it) }.getOrNull()

    return Length(ms, changed).also { lengths.put(path, it) }
}

private fun shownTime(ms: Float) = DateUtils.formatElapsedTime((ms / 1000).toLong())

/** A file that can not be played is shown as its [name], or not at all if that is null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Recording(
    path: String,
    name: String?,
    player: Player,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    var length by remember(path) { mutableStateOf(lengths[path]) }
    LaunchedEffect(path) { length = withContext(reading) { readLength(path, length) } }

    if (length != null && length?.ms == null) {
        if (name != null) FileChip(name, modifier, onClick = onOpen)
        return
    }

    val isOpen = player.fileName == path.substringAfterLast('/')
    val isPlaying = isOpen && player.isPlaying
    val end = (length?.ms ?: 0).toFloat()

    var position by remember(path) { mutableFloatStateOf(if (isOpen) player.position.toFloat() else 0f) }
    var isDragged by remember(path) { mutableStateOf(false) }

    LaunchedEffect(path, isOpen, isPlaying, isDragged) {
        if (isDragged) return@LaunchedEffect
        position = if (isOpen) player.position.toFloat() else 0f
        while (isPlaying) {
            delay(POSITION_MS)
            position = player.position.toFloat()
        }
    }

    Row(
        modifier = modifier
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
            .padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { player.toggle(path) }) {
            SimpleIcon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (isPlaying) R.string.pause else R.string.play),
            )
        }

        val color = MaterialTheme.colorScheme.onSurface
        Slider(
            modifier = Modifier.weight(1f),
            value = position.coerceAtMost(end),
            valueRange = 0f..end.coerceAtLeast(1f),
            // while it is closed, a swipe that starts here moves the entry
            enabled = isOpen,
            onValueChange = {
                isDragged = true
                position = it
            },
            onValueChangeFinished = {
                player.seekTo(position.toInt())
                isDragged = false
            },
            thumb = { Box(Modifier.size(THUMB).background(color, CircleShape)) },
            track = { state ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(THUMB)
                        .drawBehind {
                            val played = size.width * state.value / state.valueRange.endInclusive
                            drawLine(color.copy(alpha = 0.2f), Offset(played, center.y), Offset(size.width, center.y), 4.dp.toPx())
                            drawLine(color, Offset(0f, center.y), Offset(played, center.y), 4.dp.toPx())
                        }
                )
            },
        )
        Text(
            modifier = Modifier.padding(start = 12.dp),
            text = shownTime(if (isOpen) position else end),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** Shows that the microphone is on. */
@Composable
internal fun RunningRecording(since: Long, modifier: Modifier = Modifier) {
    val elapsed by produceState(0L, since) {
        while (true) {
            value = SystemClock.elapsedRealtime() - since
            delay(1_000 - value % 1_000)
        }
    }

    Row(
        modifier = modifier.keepScreenOn(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
        Text(stringResource(R.string.recording_for, shownTime(elapsed.toFloat())))
    }
}
