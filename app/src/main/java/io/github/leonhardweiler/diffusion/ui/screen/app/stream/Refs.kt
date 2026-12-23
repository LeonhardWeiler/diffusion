package io.github.leonhardweiler.diffusion.ui.screen.app.stream

import io.github.leonhardweiler.diffusion.data.index.webLinksIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.OFFER_CHARS
import io.github.leonhardweiler.diffusion.data.index.placesOf
import io.github.leonhardweiler.diffusion.data.index.readable
import io.github.leonhardweiler.diffusion.data.index.refBeingTyped
import io.github.leonhardweiler.diffusion.data.index.refOffers
import io.github.leonhardweiler.diffusion.data.index.refTo
import io.github.leonhardweiler.diffusion.data.index.refsIn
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

/** Shows the links as their labels, and marks [words]. */
@Composable
internal fun rememberRefLabels(targets: Set<String>, words: List<String> = emptyList()): OutputTransformation {
    val style = refStyle()
    val hitStyle = hitStyle()
    // a new transformation would restart the keyboard
    val known by rememberUpdatedState(targets)
    val marked by rememberUpdatedState(words)

    return remember(style, hitStyle) {
        OutputTransformation {
            val refs = refsIn(asCharSequence())
            val labels = readable(asCharSequence(), refs).second

            refs.asReversed().forEach { replace(it.range.first, it.range.last + 1, it.label) }
            (labels.filter { it.fileName in known } + webLinksIn(asCharSequence(), labels)).forEach { addStyle(style, it.range.first, it.range.last + 1) }
            placesOf(marked, asCharSequence().toString()).forEach { addStyle(hitStyle, it.first, it.last + 1) }

            // Android copies the whole text for every line it draws if the text is long and pure ASCII
            append("\u200B")
        }
    }
}

private fun TextFieldState.textToCursor(): String? {
    val end = selection.end
    return if (selection.collapsed) text.substring((end - OFFER_CHARS).coerceAtLeast(0), end) else null
}

private fun TextFieldBuffer.insertRef(entry: Entry) {
    val end = selection.end
    val typed = refBeingTyped(asCharSequence().subSequence(0, end)) ?: return
    val start = end - typed.length - 1
    val ref = refTo(entry)

    val hasSpace = asCharSequence().getOrNull(end)?.isWhitespace() == true
    replace(start, end, if (hasSpace) ref else "$ref ")
    placeCursorBeforeCharAt(start + ref.length + 1)
}

/** What an `@` that is being typed can lead to, the best one first. */
@Composable
internal fun rememberRefOffers(field: TextFieldState, entries: List<Entry>, own: String?): List<Entry> {
    val offers by produceState(emptyList<Entry>(), field, entries, own) {
        snapshotFlow { field.textToCursor() }.collectLatest { text ->
            value = if (text == null) emptyList()
            else withContext(Dispatchers.Default) { refOffers(text, entries, own) }
        }
    }
    return offers
}

/** The best one is next to the text. */
@Composable
internal fun RefButtons(field: TextFieldState, offers: List<Entry>, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        offers.asReversed().forEach { entry ->
            TagButton(entry.tag, entry.firstLine, isSet = false) { field.edit { insertRef(entry) } }
        }
    }
}

@Composable
internal fun RefOffers(field: TextFieldState, entries: List<Entry>, own: String?) {
    val offers = rememberRefOffers(field, entries, own)

    if (offers.isNotEmpty()) RefButtons(field, offers, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
}
