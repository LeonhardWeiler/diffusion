package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.ui.theme.TagTone
import io.github.leonhardweiler.diffusion.ui.theme.tagColor
import io.github.leonhardweiler.diffusion.ui.viewmodel.StreamViewModel
import kotlinx.coroutines.flow.drop
import kotlin.math.abs

private val RowHeight = 44.dp

/** The finger covers less than a row for the next one. */
private const val PULL_GAIN = 44f / 36f
private const val ROWS_AROUND = 2
private const val FADE_PER_ROW = 0.3f
private const val SHRINK_PER_ROW = 0.06f
private const val WHEEL_MS = 100
private const val DIM = 0.4f

/** No tag is the first row and a new one the last. */
@Stable
internal class TagWheel(
    val paths: List<String>,
    val tags: List<String>,
    current: String?,
    val centerY: Float?,
    isHeld: Boolean,
) {
    val start = tags.indexOf(current) + 1
    val list = LazyListState(start)
    var isHeld by mutableStateOf(isHeld)
    var isMoved = false

    val centered by derivedStateOf {
        val height = list.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
        list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset * 2 > height) 1 else 0
    }
}

/** The sheet for [tag], or for a new one that [paths] get. */
internal class TagEdit(val tag: String?, val paths: List<String> = emptyList())

/** Where tags are changed: the wheel gives one to entries, the sheet changes the tag itself. */
@Stable
internal class TagChanger(private val vm: StreamViewModel, private val onMove: (Map<String, String>) -> Unit) {
    var wheel by mutableStateOf<TagWheel?>(null)
    var edit by mutableStateOf<TagEdit?>(null)

    /** [centerY] is where the entry is, so that the wheel lies next to it. */
    fun open(paths: List<String>, current: String?, centerY: Float? = null, isHeld: Boolean = false) {
        wheel = TagWheel(paths, vm.tags.value, current, centerY, isHeld)
    }

    fun pull(dy: Float) {
        wheel?.isMoved = true
        wheel?.list?.dispatchRawDelta(-dy * PULL_GAIN)
    }

    /** False if no wheel was held. One that was not moved stays open. */
    fun release(): Boolean {
        val held = wheel?.takeIf { it.isHeld } ?: return false
        held.isHeld = false

        if (held.isMoved) {
            if (held.centered == held.start) wheel = null else pick(held, held.centered)
        }
        return true
    }

    fun pick(from: TagWheel, index: Int) {
        wheel = null
        if (index > from.tags.size) edit = TagEdit(null, from.paths)
        else onMove(vm.retagging(from.paths, from.tags.getOrNull(index - 1)))
    }

    fun create(tag: String, hue: Int, paths: List<String>) {
        edit = null
        if (tag !in vm.tags.value) vm.setTagHue(tag, hue)
        onMove(vm.retagging(paths, tag))
    }

    /** Merges if [newTag] is there already, and takes [tag] off if it is null. */
    fun rename(tag: String, newTag: String?) {
        edit = null
        if (newTag != null) vm.follow(tag, newTag)
        onMove(vm.renaming(tag, newTag))
    }
}

/** Fills the room that the wheel may take. */
@Composable
internal fun TagChanging(changer: TagChanger, vm: StreamViewModel, modifier: Modifier = Modifier) {
    changer.wheel?.let { Wheel(it, changer, modifier) }

    changer.edit?.let { edit ->
        TagSheet(
            tag = edit.tag,
            tags = vm.tags.collectAsState().value,
            onHue = { tag, hue -> vm.setTagHue(tag, hue) },
            onSave = { name, hue ->
                if (edit.tag == null) changer.create(name, hue, edit.paths) else changer.rename(edit.tag, name)
            },
            onRemove = { changer.rename(it, null) },
            onClose = { changer.edit = null },
        )
    }
}

@Composable
private fun Wheel(wheel: TagWheel, changer: TagChanger, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val alpha = remember { Animatable(0f) }

    BackHandler { changer.wheel = null }

    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(WHEEL_MS)) }
    LaunchedEffect(wheel) {
        snapshotFlow { wheel.centered }.drop(1).collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }

    Box(
        modifier = modifier
            .graphicsLayer { this.alpha = alpha.value }
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = DIM))
            .pointerInput(Unit) { detectTapGestures { changer.wheel = null } },
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .layout { measurable, room ->
                    val placed = measurable.measure(room.copy(minWidth = 0, minHeight = 0))
                    val y = (wheel.centerY ?: (room.maxHeight / 2f)) - placed.height / 2f

                    layout(room.maxWidth, room.maxHeight) {
                        placed.placeRelative(
                            x = room.maxWidth - placed.width,
                            y = y.toInt().coerceAtMost(room.maxHeight - placed.height).coerceAtLeast(0),
                        )
                    }
                }
                .padding(end = 12.dp)
                .width(220.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .padding(horizontal = 6.dp)
                        .fillMaxWidth()
                        .height(RowHeight)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, ButtonShape)
                )
                LazyColumn(
                    modifier = Modifier.height(RowHeight * (2 * ROWS_AROUND + 1)),
                    state = wheel.list,
                    contentPadding = PaddingValues(vertical = RowHeight * ROWS_AROUND),
                    flingBehavior = rememberSnapFlingBehavior(wheel.list),
                ) {
                    items(wheel.tags.size + 2) { index ->
                        WheelRow(
                            wheel = wheel,
                            index = index,
                            onPick = { changer.pick(wheel, index) },
                            onEdit = {
                                changer.wheel = null
                                changer.edit = TagEdit(it)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WheelRow(wheel: TagWheel, index: Int, onPick: () -> Unit, onEdit: (String) -> Unit) {
    val tag = wheel.tags.getOrNull(index - 1)
    val color = tagColor(tag, TagTone.Text)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(RowHeight)
            .graphicsLayer {
                val row = wheel.list.layoutInfo.visibleItemsInfo.find { it.index == index } ?: return@graphicsLayer
                val away = abs(row.offset) / size.height
                alpha = (1f - away * FADE_PER_ROW).coerceAtLeast(0f)
                scaleX = 1f - away * SHRINK_PER_ROW
                scaleY = scaleX
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clickable(onClick = onPick)
            .padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (tag == null) Icon(
            modifier = Modifier.size(18.dp),
            imageVector = if (index == 0) Icons.Rounded.Close else Icons.Rounded.Add,
            contentDescription = null,
            tint = color,
        )
        else Box(Modifier.padding(3.dp).size(12.dp).background(tagColor(tag, TagTone.Swipe), CircleShape))

        Text(
            modifier = Modifier.weight(1f),
            text = when {
                tag != null -> tag
                index == 0 -> stringResource(R.string.no_tag)
                else -> stringResource(R.string.new_tag)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            color = color,
        )

        if (tag != null && !wheel.isHeld && index == wheel.centered) IconButton(onClick = { onEdit(tag) }) {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = Icons.Rounded.Edit,
                contentDescription = stringResource(R.string.edit_tag),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
