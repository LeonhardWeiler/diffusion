package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.manager.git.mergeTexts
import io.github.leonhardweiler.diffusion.ui.viewmodel.edit.replacementBetween
import kotlin.test.Test
import kotlin.test.assertEquals

class MergeTextsTest {
    private val base = "one\ntwo\nthree\nfour\n"

    @Test
    fun bothSidesAreKept() {
        listOf(
            Triple(base, "one\ntwo\nthree\nfour\nfive\n", "one\ntwo\nthree\nfour\nfive\n"),
            Triple("ONE\ntwo\nthree\nfour\n", base, "ONE\ntwo\nthree\nfour\n"),
            Triple("ONE\ntwo\nthree\nfour\n", "ONE\ntwo\nthree\nfour\n", "ONE\ntwo\nthree\nfour\n"),
            Triple("öne 🙂\ntwo\nthree\nfour\n", "one\ntwo\nthree\nfour", "öne 🙂\ntwo\nthree\nfour"),
            Triple(
                "one\nmine\nthree\nfour\n",
                "one\ntheirs\nthree\nfour\n",
                "one\n<<<<<<< typed\nmine\n=======\ntheirs\n>>>>>>> synced\nthree\nfour\n",
            ),
        ).forEach { (ours, theirs, merged) -> assertEquals(merged, mergeTexts(base, ours, theirs)) }
    }

    @Test
    fun onlyTheMiddleIsReplaced() {
        listOf(
            "" to "", "same" to "same", "" to "new", "old" to "",
            "aa" to "a", "a" to "aa", "abc" to "axc", "head tail" to "head and tail",
        ).forEach { (before, after) ->
            val edit = replacementBetween(before, after)
            assertEquals(after, before.replaceRange(edit.start, edit.end, edit.text))
        }

        assertEquals(4, replacementBetween("one\ntwo", "one\nnew\ntwo").start)
    }
}
