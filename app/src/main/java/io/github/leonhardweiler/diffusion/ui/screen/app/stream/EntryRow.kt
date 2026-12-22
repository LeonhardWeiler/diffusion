package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.Due
import io.github.leonhardweiler.diffusion.data.index.Overdue
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.overdue
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val MESSAGE_LINES = 8
private const val TITLED_LINES = 3
private const val DONE_ALPHA = 0.5f

private val EntryShape = RoundedCornerShape(16.dp)

internal class EntryFormats(
    private val time: DateTimeFormatter,
    private val day: DateTimeFormatter,
    private val dayOfAnotherYear: DateTimeFormatter,
    private val clock: State<LocalDateTime>,
) {
    /** Changes every minute. */
    val now by clock

    private val today by derivedStateOf { now.toLocalDate() }

    fun time(written: Written): String? = if (written.exact) time.format(written.at) else null

    @Composable
    fun day(day: LocalDate): String {
        return when {
            day == today -> stringResource(R.string.today)
            day == today.plusDays(1) -> stringResource(R.string.tomorrow)
            day == today.minusDays(1) -> stringResource(R.string.yesterday)
            day.year == today.year -> this.day.format(day)
            else -> dayOfAnotherYear.format(day)
        }
    }

    @Composable
    fun due(due: Due): String =
        listOfNotNull(day(due.day), due.time?.let(time::format)).joinToString(", ")

    @Composable
    fun overdue(late: Overdue): String = when (late) {
        is Overdue.Days -> pluralStringResource(R.plurals.overdue_for_days, late.count, late.count)
        is Overdue.Hours ->
            if (late.count == 0) stringResource(R.string.due_now)
            else pluralStringResource(R.plurals.overdue_for_hours, late.count, late.count)
    }
}

@Composable
internal fun rememberEntryFormats(): EntryFormats {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale

    val clock = rememberClock()

    return remember(context, locale) {
        fun format(skeleton: String) =
            DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)

        EntryFormats(
            time = format(if (DateFormat.is24HourFormat(context)) "Hm" else "hm"),
            day = format("EEEdMMMM"),
            dayOfAnotherYear = format("EEEdMMMMyyyy"),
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
internal fun DayHeading(day: LocalDate, formats: EntryFormats) {
    Text(
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
        text = formats.day(day),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun EntryRow(
    entry: Entry,
    formats: EntryFormats,
    onClick: () -> Unit,
    onTag: () -> Unit,
    onDue: () -> Unit,
    onTask: (Task?) -> Unit,
) {
    val changeTag = stringResource(R.string.change_tag)
    val changeTask = stringResource(if (entry.task == null) R.string.make_task else R.string.no_longer_a_task)

    fun toggleTask() = onTask(
        if (entry.task != null) null
        else Task(
            due = dueIn(listOfNotNull(entry.title, entry.text).joinToString("\n"), entry.written.at)
                ?.takeUnless { it.isOver(formats.now) },
        )
    )

    Swipeable(
        startIcon = Icons.Rounded.Tag,
        onSwipedToStart = onTag,
        endIcon = when {
            !entry.isNote -> null
            entry.task == null -> Icons.Rounded.TaskAlt
            else -> Icons.Rounded.RemoveDone
        },
        onSwipedToEnd = ::toggleTask,
        modifier = Modifier
            .padding(bottom = 8.dp)
            .semantics {
                customActions = listOfNotNull(
                    CustomAccessibilityAction(changeTag) { onTag(); true },
                    if (entry.isNote) CustomAccessibilityAction(changeTask) { toggleTask(); true } else null,
                )
            },
    ) { swiped ->
        Row(
            modifier = swiped
                .fillMaxWidth()
                .clip(EntryShape)
                .background(entryColor(entry.tag))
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
                entry.title?.let { title ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!entry.isNote) Icon(Icons.Rounded.AttachFile, contentDescription = null)

                        Text(
                            text = title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                if (entry.text.isNotEmpty()) {
                    Text(
                        text = entry.text,
                        maxLines = if (entry.title == null) MESSAGE_LINES else TITLED_LINES,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }

                EntryMeta(formats.time(entry.written), entry.task, entry.tag, formats, onDue)
            }
        }
    }
}

/** Without [onTagClick] the tag is only shown if there is one. */
@Composable
internal fun EntryMeta(
    written: String?,
    task: Task?,
    tag: String?,
    formats: EntryFormats,
    onDueClick: () -> Unit,
    onTagClick: (() -> Unit)? = null,
) {
    val hasDue = task != null && (task.due != null || !task.isDone)
    if (written == null && !hasDue && tag == null && onTagClick == null) return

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
    }
}

@Composable
internal fun entryColor(tag: String?): Color =
    if (tag == null) MaterialTheme.colorScheme.surfaceContainerHigh
    else hue(tag, dark = 0.15f, light = 0.92f)

@Composable
internal fun hue(tag: String, dark: Float, light: Float): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    // neighbouring hashes get hues that are far apart
    return Color.hsl(
        hue = (tag.hashCode() * 137).mod(360).toFloat(),
        saturation = 0.35f,
        lightness = if (isDark) dark else light,
    )
}
