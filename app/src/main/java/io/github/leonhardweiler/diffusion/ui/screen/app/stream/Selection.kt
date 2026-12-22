package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.RemoveDone
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectionTopBar(count: Int, onClose: () -> Unit) {
    TopAppBar(
        title = { Text(stringResource(R.string.selected_count, count)) },
        navigationIcon = {
            IconButton(onClick = onClose) {
                SimpleIcon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.clear_selection),
                )
            }
        },
    )
}

/** Lies on top of an entry, so that a tap anywhere on it selects. */
@Composable
internal fun SelectionCover(entry: Entry, isSelected: Boolean, onChange: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(EntryShape)
            .toggleable(value = isSelected, role = Role.Checkbox) { onChange() }
            .semantics { contentDescription = entry.firstLine }
            .then(
                if (isSelected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, EntryShape)
                else Modifier
            ),
    ) {}
}

/** Only notes can be merged, copied or be a task. */
@Composable
internal fun SelectionBar(
    entries: List<Entry>,
    onMerge: () -> Unit,
    onTag: () -> Unit,
    onTask: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val areNotes = entries.all { it.isNote }
    val areTasks = entries.all { it.task != null }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(modifier = Modifier.weight(1f), enabled = areNotes && entries.size > 1, onClick = onMerge) {
            Text(stringResource(R.string.merge), maxLines = 1)
        }
        Action(Icons.Rounded.Tag, R.string.change_tag, onClick = onTag)
        Action(
            icon = if (areTasks) Icons.Rounded.RemoveDone else Icons.Rounded.TaskAlt,
            label = if (areTasks) R.string.no_longer_a_task else R.string.make_task,
            enabled = areNotes,
            onClick = onTask,
        )
        Action(Icons.Rounded.ContentCopy, R.string.copy, enabled = areNotes, onClick = onCopy)
        Action(Icons.Rounded.Share, R.string.share, onClick = onShare)
        Action(Icons.Rounded.Delete, R.string.delete, onClick = onDelete)
    }
}

@Composable
private fun Action(icon: ImageVector, @StringRes label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        SimpleIcon(imageVector = icon, contentDescription = stringResource(label))
    }
}
