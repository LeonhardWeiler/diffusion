package io.github.leonhardweiler.diffusion.data.index

private const val LABEL_CHARS = 40
private const val TYPED_CHARS = 40
private const val OFFERS = 4
private const val COMPARED_CHARS = 1_000

/** How much of the text in front of the cursor [refOffers] looks at. */
const val OFFER_CHARS = COMPARED_CHARS + TYPED_CHARS + 1

private const val COMPARED_WORDS = 20

sealed interface Link {
    val range: IntRange
}

data class WebLink(override val range: IntRange, val url: String) : Link

/** A link in a text, written as `[[file name|label]]`. The name needs an extension, so that code stays code. */
data class Ref(override val range: IntRange, val fileName: String, val label: String) : Link

private val refFormat = Regex("""\[\[(?!\s)((?:(?!\[\[|]])[^|\n])+\.\w+)\|([^\[\]|\n]+)]]""")
private val webAddress = Regex("""(?<![\p{L}\d])(https?://|www\.)[\p{L}\d][^\s<>"`]*""", RegexOption.IGNORE_CASE)
private val refAtCursor = Regex("""(?<!\S)@([^\n@\]]{0,$TYPED_CHARS})\z""")
private val tagSign = Regex("""(?<!\S)#""")
private val noLabelCharacters = Regex("""[\[\]|\n]""")
private val comparedWord = Regex("""[\p{L}\d]{4,}""")

fun refsIn(text: CharSequence): List<Ref> =
    if ("[[" !in text) emptyList()
    else refFormat.findAll(text).map { Ref(it.range, it.groupValues[1], it.groupValues[2]) }.toList()

/** The web addresses in [text], but not those in the labels of its [refs]. */
fun webLinksIn(text: CharSequence, refs: List<Ref> = emptyList()): List<WebLink> =
    webAddress.findAll(text).mapNotNull { match ->
        var address = match.value
        while (address.last() in ".,;:!?'*" || address.closesTooMuch('(', ')') || address.closesTooMuch('[', ']')) {
            address = address.dropLast(1)
        }
        val start = match.range.first
        val scheme = match.groupValues[1].lowercase()

        WebLink(
            range = start until start + address.length,
            url = if (scheme == "www.") "https://$address" else address.replaceRange(scheme.indices, scheme),
        ).takeIf { refs.none { ref -> start in ref.range } }
    }.toList()

private fun String.closesTooMuch(open: Char, close: Char) =
    last() == close && count { it == close } > count { it == open }

fun withoutRefs(text: String): String = if ("[[" in text) text.replace(refFormat, " ") else text

/** [text] with only the label of each of its [refs], and where those labels are. */
fun readable(text: CharSequence, refs: List<Ref> = refsIn(text)): Pair<String, List<Ref>> {
    if (refs.isEmpty()) return text.toString() to refs

    val shown = StringBuilder()
    var end = 0

    val labels = refs.map { ref ->
        shown.append(text, end, ref.range.first)
        end = ref.range.last + 1
        val start = shown.length
        shown.append(ref.label)
        ref.copy(range = start until shown.length)
    }
    return shown.append(text, end, text.length).toString() to labels
}

/** Where [offset] of a text with these links is once they are [readable]. */
fun List<Ref>.readableOffset(offset: Int): Int = offset - sumOf { ref ->
    if (offset <= ref.range.first) 0
    else minOf(offset, ref.range.last + 1) - ref.range.first - ref.label.length
}

/** For the Markdown parser. Of the same length as [text], so its offsets stay valid. `@1` is the second link. */
fun markdownOf(text: String, isThere: (fileName: String) -> Boolean): String =
    refsIn(text).foldIndexed(text) { i, shown, ref ->
        val link =
            if (isThere(ref.fileName)) "[${ref.label}](${"@$i".padEnd(ref.fileName.length + 1)})"
            else ref.label

        shown.replaceRange(ref.range, link.padEnd(ref.range.count(), '\u200B'))
    }

fun refTo(entry: Entry): String {
    val line = entry.firstLine.replace(noLabelCharacters, "").replace(tagSign, "").trim()
    val label =
        if (line.length <= LABEL_CHARS) line
        else line.take(LABEL_CHARS).substringBeforeLast(' ').trimEnd { it.isWhitespace() || it.isHighSurrogate() } + "…"

    return "[[${entry.fileName}|${label.ifEmpty { "…" }}]]"
}

internal fun canBeLinked(fileName: String) =
    refFormat.matches("[[$fileName|…]]") && !tagSign.containsMatchIn(fileName)

/** What was typed behind an `@` so far, or null if the cursor is not behind one. */
fun refBeingTyped(textToCursor: CharSequence): String? =
    refAtCursor.find(textToCursor.takeLast(TYPED_CHARS + 2))?.groupValues?.get(1)

/** The [entries] that hold what is typed behind the `@`. Those that share rare words with the text come first. */
fun refOffers(textToCursor: String, entries: List<Entry>, own: String?): List<Entry> {
    val typed = refBeingTyped(textToCursor) ?: return emptyList()
    val words = wordsIn(typed)
    val found = entries.filter { it.fileName != own && it.holds(words, it.text) }

    val text = withoutRefs(textToCursor.dropLast(typed.length + 1).takeLast(COMPARED_CHARS))
    val scores = HashMap<String, Double>()

    comparedWord.findAll(text).map { it.value.lowercase() }.distinct().toList().takeLast(COMPARED_WORDS).forEach { word ->
        val sharing = found.filter { it.holds(listOf(word), it.text) }
        sharing.forEach { scores.merge(it.fileName, 1.0 / sharing.size, Double::plus) }
    }
    return found.sortedByDescending { scores[it.fileName] ?: 0.0 }
        .asSequence()
        .filter { canBeLinked(it.fileName) }
        .take(OFFERS)
        .toList()
}
