package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.tagNamed
import io.github.leonhardweiler.diffusion.data.repo.TagHues
import io.github.leonhardweiler.diffusion.data.repo.freeHue
import io.github.leonhardweiler.diffusion.ui.component.ConfirmRow
import io.github.leonhardweiler.diffusion.ui.component.SettingsRow
import io.github.leonhardweiler.diffusion.ui.theme.LocalTagHues
import io.github.leonhardweiler.diffusion.ui.theme.TagTone
import io.github.leonhardweiler.diffusion.ui.theme.hueColor

private val SheetPadding = 18.dp

/** Without a [tag] it is for a new one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TagSheet(
    tag: String?,
    tags: List<String>,
    onHue: (tag: String, hue: Int) -> Unit,
    onSave: (name: String, hue: Int) -> Unit,
    onRemove: (tag: String) -> Unit,
    onClose: () -> Unit,
) {
    val hues = LocalTagHues.current
    var hue by rememberSaveable { mutableIntStateOf(tag?.let(hues::get) ?: freeHue(hues.values)) }
    val typed = rememberTextFieldState(tag.orEmpty())
    val name = tagNamed(typed.text.toString(), tags)?.takeIf { it != tag }
    val focus = remember { FocusRequester() }

    fun save() {
        name?.let { onSave(it, hue) }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        if (tag == null) LaunchedEffect(Unit) { focus.requestFocus() }

        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth().padding(horizontal = SheetPadding).focusRequester(focus),
                state = typed,
                label = { Text(stringResource(if (tag == null) R.string.new_tag else R.string.tag_name)) },
                prefix = { Text("#") },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { save() },
            )

            FlowRow(
                modifier = Modifier.padding(horizontal = SheetPadding, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                maxItemsInEachRow = TagHues.size / 2,
            ) {
                TagHues.sorted().forEachIndexed { i, shown ->
                    HueDot(Modifier.weight(1f), shown, label = stringResource(R.string.colour, i + 1), isSet = shown == hue) {
                        hue = shown
                        if (tag != null) onHue(tag, shown)
                    }
                }
            }

            if (tag == null || name != null) Button(
                modifier = Modifier.fillMaxWidth().padding(horizontal = SheetPadding),
                enabled = name != null,
                onClick = ::save,
            ) {
                Text(if (tag != null && name in tags) stringResource(R.string.merge_into, name.orEmpty()) else stringResource(R.string.save))
            }

            if (tag != null) {
                val others = tags - tag
                if (others.isNotEmpty()) MergeRow(others) { onSave(it, hue) }

                ConfirmRow(
                    title = stringResource(R.string.remove_tag),
                    description = stringResource(R.string.remove_tag_about),
                    icon = Icons.Rounded.Delete,
                    question = stringResource(R.string.remove_tag_question, tag),
                    onConfirm = { onRemove(tag) },
                )
            }
        }
    }
}

@Composable
private fun HueDot(modifier: Modifier, hue: Int, label: String, isSet: Boolean, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(CircleShape)
            .background(hueColor(hue, TagTone.Swipe))
            .selectable(isSet, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (isSet) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White)
    }
}

@Composable
private fun MergeRow(others: List<String>, onMerge: (String) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }

    SettingsRow(
        title = stringResource(R.string.merge_with),
        icon = Icons.Rounded.Merge,
        onClick = { isOpen = !isOpen },
    )

    if (isOpen) FlowRow(
        modifier = Modifier.padding(horizontal = SheetPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        others.forEach { TagButton(it, "#$it", isSet = false) { onMerge(it) } }
    }
}
