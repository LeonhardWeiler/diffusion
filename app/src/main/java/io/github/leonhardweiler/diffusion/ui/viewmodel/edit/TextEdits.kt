package io.github.leonhardweiler.diffusion.ui.viewmodel.edit

fun CharSequence.lineStartAt(index: Int): Int =
    lastIndexOf('\n', startIndex = index).let { if (it == -1) 0 else it + 1 }

fun CharSequence.lineEndAt(index: Int): Int =
    indexOf('\n', startIndex = index).let { if (it == -1) length else it }

/** The one replacement that turns [before] into [after] and leaves alone what both start and end with. */
fun replacementBetween(before: CharSequence, after: CharSequence): TextEdit {
    val shorter = minOf(before.length, after.length)

    var start = 0
    while (start < shorter && before[start] == after[start]) start++

    var kept = 0
    while (kept < shorter - start &&
        before[before.length - 1 - kept] == after[after.length - 1 - kept]
    ) kept++

    return TextEdit(start, before.length - kept, after.substring(start, after.length - kept))
}
