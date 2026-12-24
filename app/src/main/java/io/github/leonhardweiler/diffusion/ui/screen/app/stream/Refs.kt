package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.OFFER_CHARS
import io.github.leonhardweiler.diffusion.data.index.refBeingTyped
import io.github.leonhardweiler.diffusion.data.index.refOffers
import io.github.leonhardweiler.diffusion.data.index.refTo
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.NoteContent
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.TextEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

private const val HIT_ALPHA = 0.25f

@Composable
internal fun refStyle() =
    SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)

@Composable
internal fun hitStyle() = SpanStyle(
    background = MaterialTheme.colorScheme.primary.copy(alpha = HIT_ALPHA),
)

/** The names of the files that a link in the file [own] can lead to. */
@Composable
internal fun rememberRefTargets(entries: List<Entry>, own: String?): Set<String> = remember(entries, own) {
    entries.mapNotNullTo(HashSet()) { entry -> entry.fileName.takeIf { it != own } }
}

private fun textToCursor(text: CharSequence, selection: TextRange): String? {
    val end = selection.end
    return if (selection.collapsed) text.substring((end - OFFER_CHARS).coerceAtLeast(0), end) else null
}

/** The caret goes behind the new text. */
private fun refEdit(text: CharSequence, end: Int, entry: Entry): TextEdit? {
    val typed = refBeingTyped(text.subSequence(0, end)) ?: return null
    val space = text.getOrNull(end)?.takeIf { it.isWhitespace() }

    return TextEdit(end - typed.length - 1, if (space == null) end else end + 1, refTo(entry) + (space ?: ' '))
}

/** What an `@` that is being typed can lead to, the best one first. */
@Composable
internal fun rememberRefOffers(entries: List<Entry>, own: String?, textToCursor: () -> String?): List<Entry> {
    val offers by produceState(emptyList<Entry>(), entries, own) {
        snapshotFlow(textToCursor).collectLatest { text ->
            value = if (text == null) emptyList()
            else withContext(Dispatchers.Default) { refOffers(text, entries, own) }
        }
    }
    return offers
}

@Composable
internal fun rememberRefOffers(draft: TextFieldState, entries: List<Entry>): List<Entry> =
    rememberRefOffers(entries, own = null) { textToCursor(draft.text, draft.selection) }

/** The best one is next to the text. */
@Composable
internal fun RefButtons(offers: List<Entry>, modifier: Modifier = Modifier, onPick: (Entry) -> Unit) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        offers.asReversed().forEach { entry ->
            TagButton(entry.tag, entry.firstLine, isSet = false) { onPick(entry) }
        }
    }
}

internal fun TextFieldState.insertRef(entry: Entry) = edit {
    val edit = refEdit(asCharSequence(), selection.end, entry) ?: return@edit
    replace(edit.start, edit.end, edit.text)
    placeCursorBeforeCharAt(edit.start + edit.text.length)
}

@Composable
internal fun RefOffers(content: NoteContent, entries: List<Entry>, own: String) {
    val offers = rememberRefOffers(entries, own) { textToCursor(content.text, content.selection) }

    if (offers.isNotEmpty()) RefButtons(offers, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { entry ->
        refEdit(content.text, content.selection.end, entry)?.let { content.edit(it, movesCaret = true) }
    }
}
