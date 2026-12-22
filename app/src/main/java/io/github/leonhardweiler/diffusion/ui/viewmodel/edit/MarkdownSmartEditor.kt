package io.github.leonhardweiler.diffusion.ui.viewmodel.edit

data class TextEdit(val start: Int, val end: Int, val text: String)

/** What to change after typing turned [before] into [after]. The caret goes behind the new text. */
fun markdownSmartEdit(before: CharSequence, after: CharSequence, caret: Int): TextEdit? {
    if (caret !in 1..after.length) return null

    return if (after[caret - 1] == '\n') continueList(before, after, caret)
    else unindentBlankLine(before, after, caret)
}

private fun continueList(before: CharSequence, after: CharSequence, caret: Int): TextEdit? {
    if (before.length >= after.length) return null

    val lineStart = after.lineStartAt(caret - 2)
    val lineBefore = after.substring(lineStart, caret - 1)
    val restOfLine = after.substring(caret, after.lineEndAt(caret))

    val item = ListItemInfo.parseSafely(lineBefore)

    if (restOfLine.isBlank() && item?.shouldRemove() == true) return TextEdit(lineStart, caret, "")

    val continuation = when {
        item != null -> item.padding + item.prefix(numberOp = { it + 1 })
        else -> getPadding(lineBefore) ?: return null
    }

    return TextEdit(caret, caret, continuation)
}

private fun unindentBlankLine(before: CharSequence, after: CharSequence, caret: Int): TextEdit? {
    if (before.length != after.length + 1) return null
    if (before[caret] != ' ' && before[caret] != '\t') return null

    val lineStart = after.lineStartAt(caret - 1)
    if (after.substring(lineStart, caret).isNotBlank()) return null

    return TextEdit(lineStart, caret, "")
}
