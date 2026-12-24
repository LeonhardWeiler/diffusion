package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.data.index.Drawn
import io.github.leonhardweiler.diffusion.data.index.Look
import io.github.leonhardweiler.diffusion.data.index.Marked
import io.github.leonhardweiler.diffusion.data.index.Ref
import io.github.leonhardweiler.diffusion.data.index.WebLink
import io.github.leonhardweiler.diffusion.data.index.changedBlocks
import io.github.leonhardweiler.diffusion.data.index.linesAround
import io.github.leonhardweiler.diffusion.data.index.linksMarked
import io.github.leonhardweiler.diffusion.data.index.markdownMarked
import io.github.leonhardweiler.diffusion.data.index.rendered
import io.github.leonhardweiler.diffusion.data.index.shown
import io.github.leonhardweiler.diffusion.data.index.signsOnLetters
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class MarkedTest {
    private fun shown(text: String) = markdownMarked(text).shown()

    private fun looks(text: String) =
        markdownMarked(text).styled.map { it.look to text.substring(it.range) }

    @Test
    fun signs_are_not_shown() {
        mapOf(
            "# Title" to "Title",
            "#tag" to "#tag",
            "a **b** c" to "a b c",
            "***b***" to "b",
            "**a *b* c**" to "a b c",
            "~~b~~ __c__ _d_" to "b c d",
            "snake_case_name and 2 * 3 * 4" to "snake_case_name and 2 * 3 * 4",
            "** no ** and a ** b" to "** no ** and a ** b",
            "`a **b**` ``c`d``" to "a **b** c`d",
            "\\*a\\*" to "*a*",
            "[Page](https://a.org/b_(c)_d) end" to "Page end",
            "[x](notes/a.md)" to "[x](notes/a.md)",
            "https://a.org/_b_/*c" to "https://a.org/_b_/*c",
            "**https://a.org**" to "https://a.org",
            "[[a_b.md|the _one_]] *c*" to "the _one_ c",
            "- one\n* two" to "\u2003one\n\u2003two",
            "- [ ] one\n  - [x] two" to "\u2003\u2002one\n\u2003\u2003\u2002two",
            "12. one" to "12. one",
            "> a *b*" to "\u2003a b",
            "---" to "\u2003",
            "- - -" to "\u2003",
            "```kotlin\nval *a* = 1\n```\n*b*" to "\nval *a* = 1\n\nb",
            "```\n**open" to "\n**open",
            "" to "",
            "\n\n" to "\n\n",
        ).forEach { (text, expected) -> assertEquals(expected, shown(text).text, text) }
    }

    @Test
    fun a_table_is_in_line() {
        val table = "| a | **bc** |\n|---|:--|\n| defg | [[x.md|y]] |\n| 1 | |\nend"

        assertEquals("a    | bc\n\u2003\ndefg | y\n1    | \nend", shown(table).text)
        assertEquals(" a | b", shown(" a | b").text)
        assertEquals("${"a".repeat(50)} | b\n\u2003\nc | d", shown("${"a".repeat(50)}|b\n-|-\nc|d").text)
    }

    @Test
    fun a_sign_without_letters_lies_on_the_next_one() {
        val marked = markdownMarked("|a|b|\n|-|-|\n|cde| f|")

        assertEquals(
            listOf("|" to "", "|" to "   | ", "|" to "", "|-|-|" to "\u2003", "|" to "", "|" to " |", " " to " ", "|" to ""),
            marked.signsOnLetters().map { marked.text.substring(it.range) to it.shown },
        )
        assertEquals(4..9, linesAround("# a\n**b**\n- c", 4, 9))
    }

    @Test
    fun only_the_blocks_of_a_change_are_read_again() {
        val random = Random(1)
        val pieces = listOf("a", "|", "-", "```", "~~~", "`", "\n", "\n", "\n", " ", "**", "# ", "|-|\n", "a|b\n", "- [ ] ", "[[x.md|y]]")
        fun some(max: Int) = List(random.nextInt(max)) { pieces.random(random) }.joinToString("")
        fun Marked.all(from: Int) = signs.map { Triple(it.range.first + from, it.range.last + from, it.shown to it.drawn) } +
            styled.map { Triple(it.range.first + from, it.range.last + from, it.look) } +
            lines.map { Triple(it.range.first + from, it.range.last + from, it.look to it.indent) }

        repeat(20_000) {
            val before = some(30)
            val start = random.nextInt(before.length + 1)
            val end = minOf(before.length, start + random.nextInt(4))
            val typed = some(3)
            val after = before.replaceRange(start, end, typed)
            val again = changedBlocks(before, after, start, end, start + typed.length)

            val old = markdownMarked(before)
            val kept = old.all(0).filter { it.first < again.first } +
                old.all(after.length - before.length).filter { it.first > again.last }
            val read = markdownMarked(after.substring(again.first, again.last)).all(again.first)

            assertEquals(markdownMarked(after).all(0).toSet(), (kept + read).toSet(), "$before -> $after")
        }
    }

    @Test
    fun every_offset_has_its_place() {
        val text = "# a\n- [x] **b** [[x.md|y]]"
        val shown = shown(text)

        assertEquals("a\n\u2003\u2002b y", shown.text)
        listOf("a", "b").forEach {
            val at = text.indexOf(it)
            assertEquals(it, shown.text.substring(shown.range(at..at)))
        }
        assertEquals(shown.text.length, shown.offset(text.length))
        assertEquals("y", shown.text.substring(shown.range(shown.marked.links.single().range)))

        assertEquals("\u2003", shown.text.substring(shown.looks.drawn.single().range))
    }

    @Test
    fun styles_lie_on_the_text() {
        assertEquals(listOf(Look.Title to "# a *b*", Look.Italic to "b"), looks("# a *b*"))
        assertEquals(listOf(Look.Bold to "a *b*", Look.Italic to "b"), looks("**a *b***"))
        assertEquals(listOf(Look.CodeBlock to "```\na\n```"), looks("```\na\n```\nb"))
    }

    @Test
    fun the_stream_shows_no_lines_that_only_hold_signs() {
        fun rendered(text: String, dense: Boolean = false) = markdownMarked(text).rendered(dense)

        mapOf(
            "a\n```kt\nb\n\nc\n```\nd" to "a\nb\n\nc\nd",
            "```\na" to "a",
            "```\n```\na" to "\na",
            "a\n```" to "a\n",
            "```" to "```",
            "---" to "\u2003",
        ).forEach { (text, expected) -> assertEquals(expected, rendered(text).text, text) }

        assertEquals("a\nb\nc", rendered("a\n\n```\nb\n```\n \nc", dense = true).text)
        assertEquals("a\n\nb", rendered("```\na\n\n```\nb", dense = true).text)
    }

    @Test
    fun looks_and_links_lie_on_what_the_stream_shows() {
        val (text, looks, links) = markdownMarked("## a\n\n- [x] **b**\n> [c](https://c.org)\n```\nd\n```\n[[e.md|f]]").rendered(dense = true)

        assertEquals("a\n\u2003\u2002b\n\u2003c\nd\nf", text)
        assertEquals(
            listOf(Look.Heading to "a", Look.Bold to "b", Look.CodeBlock to "d"),
            looks.styled.map { it.look to text.substring(it.range) },
        )
        assertEquals(listOf(Drawn.Done to 2, Drawn.Quote to 6), looks.drawn.map { it.drawn to it.range.first })
        assertEquals(listOf("a", "\u2003\u2002b", "\u2003c"), looks.lines.map { text.substring(it.range) })
        assertEquals(setOf("c", "f"), links.map { text.substring(it.range) }.toSet())
    }

    @Test
    fun links_lead_somewhere_once() {
        val text = "[a](www.a.org) https://b.org, `https://c.org` [[d.md|https://d.org]]\n```\nhttps://e.org\n```"

        assertEquals(
            listOf("d.md", "https://www.a.org", "https://b.org"),
            markdownMarked(text).links.map { if (it is Ref) it.fileName else (it as WebLink).url },
        )
        assertEquals("**a** b", linksMarked("**a** [[x.md|b]]").shown().text)
    }
}
