package io.github.leonhardweiler.diffusion

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.IndentSpan
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.NoteInk
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.Placed
import io.github.leonhardweiler.diffusion.ui.screen.app.edit.partsOf
import org.junit.Assert.assertEquals
import org.junit.Test

class PartsTest {
    private val ink = NoteInk(Color.Black, Color.Gray, Color.Blue, Color.White, Color.Yellow, Density(1f))

    private fun parts(text: String, vararg spans: IntRange) =
        partsOf(text, spans.map { Placed(it.first, it.last + 1, IndentSpan(0, 0, ink)) }, size = 4).map { part ->
            String(CharArray(part.length, part::get)) to
                part.getSpans(0, part.length, Any::class.java).map { part.getSpanStart(it) until part.getSpanEnd(it) }
        }

    @Test
    fun a_text_is_cut_after_lines_but_not_inside_of_a_span() {
        assertEquals(listOf("" to emptyList<IntRange>()), parts(""))
        assertEquals(listOf("one\ntwo\n" to listOf(4..6), "three" to listOf(0..1)), parts("one\ntwo\nthree", 4..6, 8..9))
        assertEquals(listOf("a\nbcd\ne\nf\n" to listOf(2..8), "g" to emptyList()), parts("a\nbcd\ne\nf\ng", 2..8))
    }
}
