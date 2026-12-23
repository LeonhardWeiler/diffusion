package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.R
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.linksMarked
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.Marks
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.rememberMarkedText
import io.github.leonhardweiler.diffusion.manager.Attached
import io.github.leonhardweiler.diffusion.ui.component.CustomDropDown
import io.github.leonhardweiler.diffusion.ui.component.CustomDropDownModel
import io.github.leonhardweiler.diffusion.ui.component.SimpleIcon

private const val MAX_LINES = 6

@Composable
internal fun MessageInput(
    draft: TextFieldState,
    entries: List<Entry>,
    attached: List<Attached>,
    placeholder: String,
    wantsFocus: Boolean,
    onFocus: () -> Unit,
    onSend: () -> Unit,
    onExpand: () -> Unit,
    onPick: () -> Unit,
    onTakePhoto: () -> Unit,
    isRecording: Boolean,
    onRecord: () -> Unit,
    onStopRecording: () -> Unit,
) {
    val hasText by remember(draft) { derivedStateOf { draft.text.isNotBlank() } }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(wantsFocus) {
        if (wantsFocus) {
            focusRequester.requestFocus()
            keyboard?.show()
            onFocus()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(24.dp))
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Box {
            val isAdding = remember { mutableStateOf(false) }

            IconButton(onClick = { isAdding.value = true }) {
                SimpleIcon(
                    imageVector = Icons.Rounded.AddPhotoAlternate,
                    contentDescription = stringResource(R.string.add_photo),
                )
            }
            CustomDropDown(
                expanded = isAdding,
                options = listOf(
                    CustomDropDownModel(stringResource(R.string.from_the_gallery), onPick),
                    CustomDropDownModel(stringResource(R.string.take_a_photo), onTakePhoto),
                ),
            )
        }

        BasicTextField(
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) onFocus() }
                .padding(top = 12.dp, bottom = 12.dp),
            state = draft,
            outputTransformation = rememberMarkedText(remember { Marks(::linksMarked) }, rememberRefTargets(entries, own = null)),
            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = MAX_LINES),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorator = { field ->
                Box {
                    if (draft.text.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    field()
                }
            },
        )

        if (attached.any { it.name == null }) return@Row

        if (isRecording) {
            IconButton(onClick = onStopRecording) {
                SimpleIcon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = stringResource(R.string.stop_recording),
                )
            }
        } else if (hasText) {
            IconButton(onClick = onExpand) {
                SimpleIcon(
                    imageVector = Icons.Rounded.OpenInFull,
                    contentDescription = stringResource(R.string.open_large_editor),
                )
            }
        } else {
            IconButton(onClick = onRecord) {
                SimpleIcon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.record_voice_message),
                )
            }
        }
        if (hasText || attached.isNotEmpty() || isRecording) {
            IconButton(onClick = onSend) {
                SimpleIcon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = stringResource(R.string.send),
                )
            }
        }
    }
}
