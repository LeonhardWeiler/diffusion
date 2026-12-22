package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.tagBeingTyped
import io.github.leonhardweiler.diffusion.data.index.tagNamed
import io.github.leonhardweiler.diffusion.ui.component.GetStringDialog
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon

private val ChipShape = RoundedCornerShape(6.dp)
internal val ButtonShape = RoundedCornerShape(12.dp)

/** Without a [tag] it is the button to set one. */
@Composable
internal fun TagChip(tag: String?, onClick: (() -> Unit)? = null) {
    val background =
        if (tag == null) MaterialTheme.colorScheme.surfaceContainerHighest
        else hue(tag, dark = 0.27f, light = 0.82f)

    Chip(
        text = tag?.let { "#$it" } ?: stringResource(R.string.tag),
        background = background,
        color = if (tag == null) MaterialTheme.colorScheme.onSurfaceVariant
        else hue(tag, dark = 0.88f, light = 0.22f),
        clickLabel = stringResource(R.string.change_tag),
        onClick = onClick,
    )
}

@Composable
internal fun Chip(text: String, background: Color, color: Color, clickLabel: String, onClick: (() -> Unit)?) {
    Text(
        modifier = Modifier
            .clip(ChipShape)
            .background(background)
            .then(
                if (onClick == null) Modifier
                else Modifier.clickable(onClickLabel = clickLabel, onClick = onClick)
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
        text = text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelLarge,
        color = color,
    )
}

/** In the colour of [tag], if it stands for one. */
@Composable
internal fun TagButton(tag: String?, label: String, isSet: Boolean, onClick: () -> Unit) {
    val color =
        if (tag == null) MaterialTheme.colorScheme.onSurface
        else hue(tag, dark = 0.88f, light = 0.22f)

    Row(
        modifier = Modifier
            .clip(ButtonShape)
            .background(
                if (tag == null) MaterialTheme.colorScheme.surfaceContainerHighest
                else hue(tag, dark = 0.27f, light = 0.82f)
            )
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            color = color,
        )
        if (isSet) SimpleIcon(
            modifier = Modifier.size(16.dp),
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.remove),
            tint = color,
        )
    }
}

/** [onPick] gets null for no tag. */
@Composable
internal fun TagPicker(
    current: String?,
    tags: List<String>,
    onPick: (String?) -> Unit,
    onRename: (tag: String, newTag: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val renaming = rememberSaveable { mutableStateOf(false) }

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 240.dp)
            .verticalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        tags.forEach { tag ->
            TagButton(tag, "#$tag", isSet = tag == current) { onPick(tag.takeIf { it != current }) }
        }

        NewTagField(onDone = { typed -> tagNamed(typed, tags)?.let(onPick) })

        if (current != null) {
            TextButton(onClick = { renaming.value = true }) {
                Text(stringResource(R.string.rename_tag, current))
            }
        }
    }

    if (current != null) {
        GetStringDialog(
            expanded = renaming,
            label = stringResource(R.string.new_name_of_tag),
            actionText = stringResource(R.string.save),
            defaultString = current,
        ) { typed ->
            tagNamed(typed, tags)?.takeIf { it != current }?.let { onRename(current, it) }
        }
    }
}

@Composable
private fun NewTagField(onDone: (String) -> Unit) {
    val name = rememberTextFieldState()

    BasicTextField(
        modifier = Modifier.widthIn(min = 96.dp, max = 200.dp),
        state = name,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        onKeyboardAction = { onDone(name.text.toString()) },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorator = { field ->
            Box(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, ButtonShape)
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (name.text.isEmpty()) {
                    Text(
                        text = stringResource(R.string.new_tag),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                field()
            }
        },
    )
}

/** Shown while a `#` is being typed. */
@Composable
internal fun TagSuggestions(draft: TextFieldState, tags: List<String>) {
    val typed by remember(draft) {
        derivedStateOf {
            tagBeingTyped(draft.text.substring(0, draft.selection.min)).takeIf { draft.selection.collapsed }
        }
    }
    val word = typed ?: return

    val known = tags.filter { it.startsWith(word, ignoreCase = true) }
    val new = tagNamed(word, tags)?.takeIf { it !in tags }

    fun insert(tag: String) = draft.edit {
        replace(selection.min - word.length - 1, selection.min, "#$tag ")
    }

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(known) { tag -> TagButton(tag, "#$tag", isSet = false) { insert(tag) } }
        if (new != null) item {
            TagButton(new, stringResource(R.string.new_tag_named, new), isSet = false) { insert(new) }
        }
    }
}
