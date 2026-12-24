package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Due
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.overdue
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

private const val FAILED_MS = 3_000L

/** Changes at once, and back to [isDone] if the file could not be written. */
@Composable
internal fun rememberTick(isDone: Boolean): MutableState<Boolean> {
    val tick = remember(isDone) { mutableStateOf(isDone) }
    LaunchedEffect(tick, tick.value) {
        if (tick.value != isDone) {
            delay(FAILED_MS)
            tick.value = isDone
        }
    }
    return tick
}

@Composable
internal fun DoneBox(task: Task, onTask: (Task) -> Unit) {
    val done = stringResource(R.string.done)
    var isTicked by rememberTick(task.isDone)

    Checkbox(
        modifier = Modifier.semantics { contentDescription = done },
        checked = isTicked,
        onCheckedChange = {
            isTicked = it
            onTask(task.copy(isDone = it))
        },
    )
}

/** Without a date it is the button to set one. */
@Composable
internal fun DueChip(task: Task, formats: EntryFormats, onClick: () -> Unit) {
    val late = if (task.isDone) null else task.due?.let { overdue(it, formats.now) }

    Chip(
        text = late?.let { formats.overdue(it) }
            ?: task.due?.let { formats.due(it) }
            ?: stringResource(R.string.no_date_yet),
        background = if (late == null) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.errorContainer,
        color = when {
            late != null -> MaterialTheme.colorScheme.onErrorContainer
            task.due == null -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurface
        },
        clickLabel = stringResource(R.string.change_date),
        onClick = onClick,
    )
}

private enum class DueDialog { Day, Time }

@Composable
internal fun DuePicker(due: Due?, onPick: (Due?) -> Unit, modifier: Modifier = Modifier) {
    var dialog by rememberSaveable { mutableStateOf<DueDialog?>(null) }
    val today = LocalDate.now()

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ActionButton(stringResource(R.string.today)) { onPick(Due(today, due?.time)) }
        ActionButton(stringResource(R.string.tomorrow)) { onPick(Due(today.plusDays(1), due?.time)) }
        ActionButton(stringResource(R.string.in_a_week)) { onPick(Due(today.plusWeeks(1), due?.time)) }
        ActionButton(stringResource(R.string.another_day)) { dialog = DueDialog.Day }

        if (due != null) {
            ActionButton(stringResource(R.string.time)) { dialog = DueDialog.Time }
            if (due.time != null) ActionButton(stringResource(R.string.no_time)) { onPick(Due(due.day)) }
            ActionButton(stringResource(R.string.no_date)) { onPick(null) }
        }
    }

    when (dialog) {
        DueDialog.Day -> DayDialog(due?.day ?: today, onDismiss = { dialog = null }) { onPick(Due(it, due?.time)) }
        DueDialog.Time -> TimeDialog(due?.time, onDismiss = { dialog = null }) { onPick(Due(due?.day ?: today, it)) }
        null -> {}
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayDialog(day: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                state.selectedDateMillis?.let {
                    onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: LocalTime?, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(
        initialHour = time?.hour ?: 12,
        initialMinute = time?.minute ?: 0,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    )

    TimePickerDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.time)) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onPick(LocalTime.of(state.hour, state.minute))
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        TimePicker(state)
    }
}

@Composable
private fun ActionButton(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(ButtonShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun ToggleButton(
    label: String,
    icon: ImageVector?,
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(ButtonShape)
            .background(
                if (isOn) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh
            )
            .toggleable(value = isOn, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            modifier = Modifier.weight(1f, fill = false),
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
        )
        icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)) }
    }
}

/** The app finds a date in the text, but only a tap makes it a task. */
@Composable
internal fun DueOffer(due: Due, formats: EntryFormats, isAccepted: Boolean, onChange: (Boolean) -> Unit) {
    ToggleButton(
        label = stringResource(R.string.task_due, formats.due(due)),
        icon = if (isAccepted) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
        isOn = isAccepted,
        onChange = onChange,
    )
}

@Composable
internal fun OpenTasksButton(openTasks: List<StreamRow.Message>, isOn: Boolean, onChange: (Boolean) -> Unit) {
    val first = openTasks.firstOrNull()?.entry
    if (first == null && !isOn) return

    ToggleButton(
        label = when {
            first == null -> stringResource(R.string.nothing_to_do)
            isOn -> stringResource(R.string.to_do, openTasks.size)
            else -> stringResource(
                R.string.to_do_first,
                openTasks.size,
                first.firstLine,
            )
        },
        icon = if (isOn) Icons.Rounded.Close else null,
        isOn = isOn,
        onChange = onChange,
    )
}
