package io.github.leonhardweiler.diffusion.ui.screen.app.edit

import io.github.leonhardweiler.diffusion.data.index.webLinksIn
import io.github.leonhardweiler.diffusion.data.index.Link
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import io.github.leonhardweiler.diffusion.data.index.placesOf
import io.github.leonhardweiler.diffusion.data.index.readable
import io.github.leonhardweiler.diffusion.data.index.readableOffset
import io.github.leonhardweiler.diffusion.data.index.refsIn
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.rememberRefLabels
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.rememberRefTargets
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextVM
import kotlinx.coroutines.flow.filterNotNull

/**
 * Marks [words], and shows the first of them until it is scrolled.
 * Without [hasCaret] the field can have the focus, and so the keyboard, but takes no input.
 * [onTap] gets the link that was tapped, and returns whether the caret stays where it is.
 */
@Composable
fun GenericTextField(
    vm: TextVM,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    words: List<String> = emptyList(),
    hasCaret: Boolean = true,
    onTap: ((Link?) -> Boolean)? = null,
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

        val textStart = with(LocalDensity.current) {
            val padding = TextFieldDefaults.contentPaddingWithoutLabel()
            Offset(padding.calculateStartPadding(LocalLayoutDirection.current).toPx(), padding.calculateTopPadding().toPx())
        }

        val targets = rememberRefTargets(vm.entries.collectAsState().value, vm.fileName)
        val refs by remember(vm) { derivedStateOf { refsIn(vm.content.text) } }

        fun linkAt(position: Offset): Link? {
            val shown = layout ?: return null
            val at = position - textStart
            val offset = shown.getOffsetForPosition(at)
            val letter = listOf(offset - 1, offset).find {
                it in shown.layoutInput.text.indices && shown.getBoundingBox(it).contains(at)
            } ?: return null

            val (text, labels) = readable(vm.content.text, refs)
            return labels.find { letter in it.range && it.fileName in targets }
                ?: webLinksIn(text, labels).find { letter in it.range }
        }
        val currentOnTap by rememberUpdatedState { position: Offset -> onTap?.invoke(linkAt(position)) == true }

        fun caretRect() = caretRectOf(
            // the text changes one layout pass before its layout does
            layout?.takeIf { it.layoutInput.text.length == refs.readableOffset(vm.content.text.length) + 1 },
            refs.readableOffset(vm.content.selection.start),
            textStart.y,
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

        var hitAt by rememberSaveable { mutableIntStateOf(0) }

        LaunchedEffect(words, layout != null, scrollState.viewportSize) {
            withFrameNanos { }
            if (takesInput || scrollState.value != hitAt) return@LaunchedEffect
            val text = layout?.layoutInput?.text ?: return@LaunchedEffect
            val hit = placesOf(words, text.text).minOfOrNull { it.first } ?: return@LaunchedEffect

            caretScroller.keepCaretVisible(caretRectOf(layout, hit, textStart.y) ?: return@LaunchedEffect)
            hitAt = scrollState.value
        }

        // a TextField that scrolls itself jumps to the first line when the keyboard opens
        Column(modifier = Modifier.verticalScroll(scrollState)) {
            BasicTextField(
                modifier = fieldModifier
                    .fillMaxWidth()
                    .heightIn(min = fieldMinHeight)
                    .pointerInput(vm) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
                            if (currentOnTap(up.position)) up.consume()
                        }
                    }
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
                outputTransformation = rememberRefLabels(targets, words),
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
