package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import io.github.leonhardweiler.diffusion.helper.openUrlInBrowser
import io.github.leonhardweiler.diffusion.data.index.WebLink
import io.github.leonhardweiler.diffusion.data.index.Link
import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.Due
import io.github.leonhardweiler.diffusion.data.index.Filter
import io.github.leonhardweiler.diffusion.data.index.Kind
import io.github.leonhardweiler.diffusion.data.index.Overdue
import io.github.leonhardweiler.diffusion.data.index.Ref
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.fileTitle
import io.github.leonhardweiler.diffusion.data.index.isPhoto
import io.github.leonhardweiler.diffusion.data.index.isRecording
import io.github.leonhardweiler.diffusion.data.index.overdue
import io.github.leonhardweiler.diffusion.data.index.placesOf
import io.github.leonhardweiler.diffusion.data.index.taskFrom
import io.github.leonhardweiler.diffusion.helper.dateFormatOf
import io.github.leonhardweiler.diffusion.helper.timeFormatOf
import io.github.leonhardweiler.diffusion.manager.Player
import io.github.leonhardweiler.diffusion.manager.VOICE
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon
import io.github.leonhardweiler.diffusion.ui.theme.TagTone
import io.github.leonhardweiler.diffusion.ui.theme.tagColor
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val MESSAGE_LINES = 8
private const val TITLED_LINES = 3
private const val RECOGNISED_LINES = 2
private val PHOTO_HEIGHT = 150.dp
private const val DONE_ALPHA = 0.5f
private const val GLOW_ALPHA = 0.3f

internal val EntryShape = RoundedCornerShape(16.dp)

internal class EntryFormats(
    private val time: DateTimeFormatter,
    private val day: DateTimeFormatter,
    private val dayOfAnotherYear: DateTimeFormatter,
    private val month: DateTimeFormatter,
    private val monthOfAnotherYear: DateTimeFormatter,
    private val resources: Resources,
    private val clock: State<LocalDateTime>,
) {
    /** Changes every minute. */
    val now by clock

    private val today by derivedStateOf { now.toLocalDate() }

    fun time(written: Written): String? = if (written.exact) time.format(written.at) else null

    fun moment(written: Written): String =
        listOfNotNull(day(written.at.toLocalDate()), time(written)).joinToString(", ")

    fun day(day: LocalDate): String {
        return when {
            day == today -> resources.getString(R.string.today)
            day == today.plusDays(1) -> resources.getString(R.string.tomorrow)
            day == today.minusDays(1) -> resources.getString(R.string.yesterday)
            day.year == today.year -> this.day.format(day)
            else -> dayOfAnotherYear.format(day)
        }
    }

    fun label(filter: Filter): String = when (filter) {
        is Filter.Tag -> filter.name
        is Filter.Is -> resources.getString(
            when (filter.kind) {
                Kind.Photo -> R.string.kind_photo
                Kind.Audio -> R.string.kind_audio
                Kind.Long -> R.string.kind_long
                Kind.Short -> R.string.kind_short
                Kind.Open -> R.string.kind_open
                Kind.Closed -> R.string.kind_closed
            }
        )
        Filter.Today -> resources.getString(R.string.today)
        Filter.Yesterday -> resources.getString(R.string.yesterday)
        Filter.LastWeek -> resources.getString(R.string.last_7_days)
        is Filter.On -> day(filter.day)
        is Filter.In -> (if (filter.month.year == today.year) month else monthOfAnotherYear).format(filter.month)
    }

    fun due(due: Due): String =
        listOfNotNull(day(due.day), due.time?.let(time::format)).joinToString(", ")

    fun overdue(late: Overdue): String = when (late) {
        is Overdue.Days -> resources.getQuantityString(R.plurals.overdue_for_days, late.count, late.count)
        is Overdue.Hours ->
            if (late.count == 0) resources.getString(R.string.due_now)
            else resources.getQuantityString(R.plurals.overdue_for_hours, late.count, late.count)
    }
}

@Composable
internal fun rememberEntryFormats(): EntryFormats {
    val context = LocalContext.current

    val resources = LocalResources.current
    val clock = rememberClock()

    return remember(context, resources) {
        EntryFormats(
            time = timeFormatOf(context),
            day = dateFormatOf("EEEdMMMM"),
            dayOfAnotherYear = dateFormatOf("EEEdMMMMyyyy"),
            month = dateFormatOf("LLLL"),
            monthOfAnotherYear = dateFormatOf("LLLLyyyy"),
            resources = resources,
            clock = clock,
        )
    }
}

@Composable
private fun rememberClock(): State<LocalDateTime> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    return produceState(LocalDateTime.now(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = LocalDateTime.now()
                delay((60 - value.second) * 1_000L)
            }
        }
    }
}

@Composable
internal fun DayHeading(day: LocalDate, formats: EntryFormats, modifier: Modifier = Modifier) {
    Text(
        modifier = modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
        text = formats.day(day),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun EntryRow(
    message: StreamRow.Message,
    formats: EntryFormats,
    hasTime: Boolean,
    words: List<String>,
    onClick: () -> Unit,
    onSelect: () -> Unit,
    onReply: () -> Unit,
    onTag: () -> Unit,
    tagPull: Pull,
    openSwipe: OpenSwipe,
    onDelete: () -> Unit,
    onDue: () -> Unit,
    onTask: (Task?) -> Unit,
    onGoTo: (fileName: String) -> Unit,
    onFile: (Entry) -> Unit,
    pathOf: (Entry) -> String,
    player: Player,
    onLinked: () -> Unit,
    glow: () -> Float,
) {
    val entry = message.entry
    val reply = stringResource(R.string.reply)
    val changeTag = stringResource(R.string.change_tag)
    val changeTask = stringResource(if (entry.task == null) R.string.make_task else R.string.no_longer_a_task)
    val delete = stringResource(R.string.delete)

    fun toggleTask() = onTask(if (entry.task != null) null else taskFrom(entry, formats.now))

    val tagged = tagColor(entry.tag, TagTone.Swipe)
    val grey = MaterialTheme.colorScheme.secondaryContainer
    val onGrey = MaterialTheme.colorScheme.onSecondaryContainer
    val onTagged = if (entry.tag == null) onGrey else Color.White

    Swipeable(
        toStart = listOf(
            Swipe(Icons.Rounded.Tag, stringResource(R.string.tag), tagged, onTagged, onTag, pull = tagPull),
            Swipe(
                icon = Icons.Rounded.Delete,
                label = delete,
                color = MaterialTheme.colorScheme.error,
                iconColor = MaterialTheme.colorScheme.onError,
                onSwiped = onDelete,
                isGone = true,
            ),
        ),
        toEnd = listOfNotNull(
            Swipe(Icons.AutoMirrored.Rounded.Reply, reply, tagged, onTagged, onReply),
            if (entry.isNote) Swipe(
                icon = if (entry.task == null) Icons.Rounded.TaskAlt else Icons.Rounded.RemoveDone,
                label = stringResource(if (entry.task == null) R.string.task else R.string.no_task),
                color = grey,
                iconColor = onGrey,
                onSwiped = ::toggleTask,
            ) else null,
        ),
        open = openSwipe,
        modifier = Modifier
            .padding(bottom = 8.dp)
            .semantics {
                customActions = listOfNotNull(
                    CustomAccessibilityAction(reply) { onReply(); true },
                    CustomAccessibilityAction(changeTag) { onTag(); true },
                    CustomAccessibilityAction(delete) { onDelete(); true },
                    if (entry.isNote) CustomAccessibilityAction(changeTask) { toggleTask(); true } else null,
                )
            },
    ) { swiped ->
        val glowColor = MaterialTheme.colorScheme.primary

        Row(
            modifier = swiped
                .fillMaxWidth()
                .clip(EntryShape)
                .background(tagColor(entry.tag, TagTone.Card))
                .drawWithContent {
                    drawContent()
                    glow().let { if (it > 0f) drawRect(glowColor, alpha = it * GLOW_ALPHA) }
                }
                .onLongPress(stringResource(R.string.select), onSelect)
                .clickable(onClick = onClick),
        ) {
            entry.task?.let { DoneBox(it, onTask) }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = if (entry.task?.isDone == true) DONE_ALPHA else 1f }
                    .padding(start = if (entry.task == null) 14.dp else 0.dp, top = 10.dp, end = 14.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                message.repliesTo?.let { Quote(it) { onGoTo(it.fileName) } }

                val held = if (entry.isNote) entry.files else listOf(entry)
                val photos = held.filter { isPhoto(it.fileName) }
                val recordings = held.filter { isRecording(it.fileName) }

                // a name that says nothing is only shown if it is searched for
                fun isNamed(file: Entry): Boolean {
                    val name = fileTitle(file.fileName)
                    val saysNothing = file in photos || file in recordings && name.startsWith(VOICE)
                    return !saysNothing || placesOf(words, name).isNotEmpty()
                }

                entry.title?.takeIf { entry.isNote || isNamed(entry) }?.let { title ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!entry.isNote) Icon(Icons.Rounded.AttachFile, contentDescription = null)

                        Text(
                            text = marked(title, words),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                val text = entry.excerpt?.takeIf { entry.isNote } ?: entry.text
                if (text.isNotEmpty()) {
                    Text(
                        text = marked(text, words, if (entry.excerpt == null) message.refs + entry.webLinks else emptyList(), onGoTo),
                        maxLines = if (entry.title == null) MESSAGE_LINES else TITLED_LINES,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }

                if (photos.isNotEmpty()) PhotoGrid(photos, pathOf, onFile)

                recordings.forEach { recording ->
                    Recording(
                        path = pathOf(recording),
                        name = fileTitle(recording.fileName).takeUnless { isNamed(recording) },
                        player = player,
                        onOpen = { onFile(recording) },
                    )
                }

                held.mapNotNull { it.excerpt }.forEach {
                    Text(
                        text = marked(it, words),
                        maxLines = RECOGNISED_LINES,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (entry.isNote) held.filter(::isNamed).forEach {
                    FileChip(fileTitle(it.fileName), words = words) { onFile(it) }
                }

                EntryMeta(message, if (hasTime) formats.time(entry.written) else null, entry.task, entry.tag, formats, onDue, onLinked)
            }
        }
    }
}

@Composable
private fun PhotoGrid(photos: List<Entry>, pathOf: (Entry) -> String, onClick: (Entry) -> Unit) {
    val streamWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

    photos.chunked(if (photos.size == 4) 2 else 3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            row.forEach { photo ->
                Photo(
                    path = pathOf(photo),
                    name = fileTitle(photo.fileName),
                    size = DpSize(streamWidth / row.size, PHOTO_HEIGHT),
                    modifier = Modifier.weight(1f).height(PHOTO_HEIGHT).clickable { onClick(photo) },
                )
            }
        }
    }
}

/** Also on a link or a button inside, which then does nothing. */
@Composable
private fun Modifier.onLongPress(label: String, onLongPress: () -> Unit): Modifier {
    val current by rememberUpdatedState(onLongPress)
    val haptics = LocalHapticFeedback.current

    return semantics { onLongClick(label) { current(); true } }
        .pointerInput(haptics) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (awaitLongPressOrCancellation(down.id) == null) return@awaitEachGesture

                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                current()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
}

@Composable
private fun marked(
    text: String,
    words: List<String>,
    links: List<Link> = emptyList(),
    onGoTo: (fileName: String) -> Unit = {},
): AnnotatedString {
    val linkStyle = refStyle()
    val style = hitStyle()
    val context = LocalContext.current

    return remember(text, words, links, onGoTo, style, linkStyle, context) {
        buildAnnotatedString {
            append(text)
            links.forEach { link ->
                val end = link.range.last + 1
                val clickable = when (link) {
                    is Ref -> LinkAnnotation.Clickable(link.fileName) { onGoTo(link.fileName) }
                    is WebLink -> LinkAnnotation.Clickable(link.url) { openUrlInBrowser(context, link.url) }
                }
                addStyle(linkStyle, link.range.first, end)
                addLink(clickable, link.range.first, end)
            }
            placesOf(words, text).forEach { addStyle(style, it.first, it.last + 1) }
        }
    }
}

/** Without [name] while the file is still on its way. */
@Composable
internal fun FileChip(
    name: String?,
    modifier: Modifier = Modifier,
    words: List<String> = emptyList(),
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(
            text = marked(name ?: stringResource(R.string.loading), words),
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Without [name] while the file is still on its way. */
internal class HeldFile(
    val name: String?,
    val path: String,
    val onRemove: () -> Unit,
    val onClick: (() -> Unit)? = null,
)

/** So high that a file that is out of sight still peeks out. */
private val HELD_HEIGHT = 168.dp
private val HELD_PHOTO = DpSize(112.dp, 112.dp)

@Composable
internal fun HeldFiles(held: List<HeldFile>, player: Player, modifier: Modifier = Modifier) {
    val (photos, files) = held.partition { it.name != null && isPhoto(it.name) }

    Column(
        modifier = modifier.heightIn(max = HELD_HEIGHT).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (photos.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(photos, key = { it.path }) { photo ->
                Box {
                    Photo(
                        path = photo.path,
                        name = photo.name.orEmpty(),
                        size = HELD_PHOTO,
                        modifier = Modifier
                            .size(HELD_PHOTO)
                            .then(photo.onClick?.let { Modifier.clickable(onClick = it) } ?: Modifier),
                    )
                    RemoveButton(
                        onClick = photo.onRemove,
                        modifier = Modifier.align(Alignment.TopEnd),
                        background = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    )
                }
            }
        }

        files.forEach { file ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (file.name != null && isRecording(file.name)) Recording(file.path, file.name, player, onOpen = file.onClick)
                    else FileChip(file.name, onClick = file.onClick)
                }
                RemoveButton(file.onRemove)
            }
        }
    }
}

@Composable
private fun RemoveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = Color.Transparent,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        SimpleIcon(
            modifier = Modifier.background(background, CircleShape).padding(4.dp),
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.remove),
        )
    }
}

@Composable
internal fun Quote(of: Entry, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
            .clickable(onClickLabel = stringResource(R.string.go_to_entry), onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(
            text = of.firstLine,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
internal fun QuoteBar(of: Entry, onClick: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Quote(of, Modifier.weight(1f), onClick)
        RemoveButton(onRemove)
    }
}

/** Without [onTagClick] the tag is only shown if there is one. */
@Composable
internal fun EntryMeta(
    message: StreamRow.Message?,
    written: String?,
    task: Task?,
    tag: String?,
    formats: EntryFormats,
    onDueClick: () -> Unit,
    onLinkedClick: () -> Unit,
    onTagClick: (() -> Unit)? = null,
) {
    val hasDue = task != null && (task.due != null || !task.isDone)
    val linked = message?.run {
        val shown = refs.mapTo(hashSetOf(repliesTo?.fileName)) { it.fileName }
        linked.size.takeUnless { shown.containsAll(linked) }
    }
    if (written == null && !hasDue && tag == null && onTagClick == null && linked == null) return

    FlowRow(
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        written?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (hasDue) DueChip(task, formats, onDueClick)
        if (tag != null || onTagClick != null) TagChip(tag, onTagClick)
        linked?.let {
            Chip(
                text = pluralStringResource(R.plurals.linked_count, it, it),
                background = MaterialTheme.colorScheme.surfaceContainerHighest,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                clickLabel = stringResource(R.string.show_linked),
                onClick = onLinkedClick,
            )
        }
    }
}
