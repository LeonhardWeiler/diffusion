package io.github.leonhardweiler.diffusion.ui.screen.app.edit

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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.data.index.Drawn
import io.github.leonhardweiler.diffusion.data.index.Mark
import io.github.leonhardweiler.diffusion.data.index.Ref
import io.github.leonhardweiler.diffusion.data.index.linesAround
import io.github.leonhardweiler.diffusion.data.index.shownIn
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
import io.github.leonhardweiler.diffusion.ui.screen.app.stream.rememberRefTargets
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextVM
import kotlinx.coroutines.flow.filterNotNull

/**
 * Marks [words], and shows the first of them until it is scrolled.
 * Without [hasCaret] the field can have the focus, and so the keyboard, but takes no input.
 * A link leads somewhere and a box can be ticked only where nobody writes. [onText] gets every other tap.
 */
@Composable
fun GenericTextField(
    vm: TextVM,
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    words: List<String> = emptyList(),
    hasCaret: Boolean = true,
    onLink: (Link) -> Unit,
    onText: () -> Unit,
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

        val boxEdge = with(LocalDensity.current) { 8.dp.toPx() }
        val textStart = with(LocalDensity.current) {
            val padding = TextFieldDefaults.contentPaddingWithoutLabel()
            Offset(padding.calculateStartPadding(LocalLayoutDirection.current).toPx(), padding.calculateTopPadding().toPx())
        }

        val targets = rememberRefTargets(vm.entries.collectAsState().value, vm.fileName)
        val marks = remember(vm) { Marks(vm.mark) }

        fun written() = vm.content.selection.takeIf { isFocused && takesInput }
            ?.let { linesAround(vm.content.text, it.min, it.max) }

        val shown by remember(vm) { derivedStateOf { marks.of(vm.content.text).shownIn(written()) } }

        // the text changes one layout pass before its layout does
        fun currentLayout() = layout?.takeIf { it.layoutInput.text.length == shown.text.length + 1 }

        fun linkAt(position: Offset): Link? {
            val current = currentLayout() ?: return null
            val offset = current.getOffsetForPosition(position)
            val letter = listOf(offset - 1, offset).find {
                it in shown.text.indices && current.getBoundingBox(it).contains(position)
            } ?: return null

            return shown.marked.links.find {
                letter in shown.range(it.range) && (it !is Ref || it.fileName in targets)
            }?.takeUnless { link -> written()?.let { link.range.first in it } == true }
        }

        fun boxAt(position: Offset): Mark? {
            val current = currentLayout() ?: return null
            val line = current.getLineForVerticalPosition(position.y)

            return (shown.signs + shown.veiled).find { sign ->
                if (sign.drawn != Drawn.Open && sign.drawn != Drawn.Done) return@find false
                val letter = shown.offset(sign.range.first)
                current.getLineForOffset(letter) == line &&
                    position.x < current.getBoundingBox(letter).right + boxEdge &&
                    position.y in current.getLineTop(line)..current.getLineBottom(line)
            }
        }

        fun onTap(at: Offset): Boolean {
            val position = at - textStart
            boxAt(position)?.let { vm.toggleBox(it.range) } ?: linkAt(position)?.let(onLink) ?: return false
            return true
        }

        /** Behind the last letter of a line that is a paragraph of its own, a tap reaches the start of the next one. */
        fun lineEndAt(position: Offset): () -> Unit {
            val current = currentLayout() ?: return {}
            val seen = shown
            return {
                val caret = vm.content.selection
                if (caret.collapsed && vm.content.text.getOrNull(caret.start - 1) == '\n') {
                    val line = current.getLineForOffset(seen.offset(caret.start))
                    if (position.y - textStart.y < current.getLineTop(line)) {
                        vm.content.edit { placeCursorBeforeCharAt(caret.start - 1) }
                    }
                }
            }
        }
        val currentLineEndAt by rememberUpdatedState(::lineEndAt)
        val currentOnTap by rememberUpdatedState(::onTap)
        val currentOnText by rememberUpdatedState(onText)

        fun caretRect() = caretRectOf(currentLayout(), shown.offset(vm.content.selection.start), textStart.y)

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

        val color = LocalContentColor.current
        val accent = MaterialTheme.colorScheme.primary
        val onAccent = MaterialTheme.colorScheme.onPrimary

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
                            else {
                                // the field places the caret in what is seen until then
                                val stayInLine = currentLineEndAt(up.position)
                                awaitPointerEvent(PointerEventPass.Final)
                                stayInLine()
                                currentOnText()
                            }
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
                outputTransformation = rememberMarkedText(marks, targets, words) { isFocused && takesInput },
                onTextLayout = { getResult -> layout = getResult() },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = color,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                ),
                cursorBrush = SolidColor(
                    if (hasCaret) MaterialTheme.colorScheme.primary else Color.Transparent
                ),
                decorator = { text ->
                    Box(
                        Modifier
                            .padding(TextFieldDefaults.contentPaddingWithoutLabel())
                            .drawBehind { currentLayout()?.let { 
                                    // a veiled sign takes no room
                                    drawSigns(shown.looks, it, color, accent, onAccent, quoteInset = if (shown.veiled.isEmpty()) 4.dp else (-8).dp)
                                } }
                    ) { text() }
                },
            )
        }
    }
}
