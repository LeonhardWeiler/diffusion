package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextVM
import kotlinx.coroutines.flow.filterNotNull

// Android copies the whole text for every line it draws if the text is long and pure ASCII
private val NonAsciiEnd = OutputTransformation { append("\u200B") }

/** Without [hasCaret] the field can have the focus, and so the keyboard, but takes no input. */
@Composable
fun GenericTextField(
    vm: TextVM,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    hasCaret: Boolean = true,
) {
    BoxWithConstraints(modifier = modifier) {
        val fieldMinHeight = minHeight

        val takesInput by rememberUpdatedState(hasCaret)

        val inputTransformation = remember(vm) {
            val gate = InputTransformation {
                if (!takesInput && !originalText.contentEquals(asCharSequence())) revertAllChanges()
            }
            vm.inputTransformation?.let(gate::then) ?: gate
        }

        val caretScroller = remember(scrollState) { CaretScroller(scrollState) }

        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }

        var isFocused by remember { mutableStateOf(false) }

        val textTop = with(LocalDensity.current) {
            TextFieldDefaults.contentPaddingWithoutLabel().calculateTopPadding().toPx()
        }

        fun caretRect() = caretRectOf(
            // the text changes one layout pass before its layout does
            layout?.takeIf { it.layoutInput.text.length == vm.content.text.length + 1 },
            vm.content.selection,
            textTop,
        )

        LaunchedEffect(caretScroller) {
            snapshotFlow {
                caretRect()?.takeIf { isFocused && takesInput }?.let { vm.content.selection.start to it }
            }.filterNotNull().collect { (offset, caret) -> caretScroller.caretMoved(offset, caret) }
        }

        LaunchedEffect(scrollState.viewportSize) {
            withFrameNanos { }
            if (!isFocused || !takesInput) return@LaunchedEffect
            caretScroller.keepCaretVisible(caretRect() ?: return@LaunchedEffect)
        }

        // a TextField that scrolls itself jumps to the first line when the keyboard opens
        Column(modifier = Modifier.verticalScroll(scrollState)) {
            BasicTextField(
                modifier = fieldModifier
                    .fillMaxWidth()
                    .heightIn(min = fieldMinHeight)
                    .onFocusChanged { state ->
                        isFocused = state.isFocused
                        if (state.isFocused) {
                            caretScroller.focusGained(vm.content.selection.start)
                        } else {
                            caretScroller.focusLost()
                        }
                    }
                    .caretIntoView(),
                state = vm.content,
                inputTransformation = inputTransformation,
                outputTransformation = NonAsciiEnd,
                onTextLayout = { getResult -> layout = getResult() },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = LocalContentColor.current
                ),
                cursorBrush = SolidColor(
                    if (hasCaret) MaterialTheme.colorScheme.primary else Color.Transparent
                ),
                decorator = { text ->
                    Box(Modifier.padding(TextFieldDefaults.contentPaddingWithoutLabel())) { text() }
                },
            )
        }
    }
}
