package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.markdownOf
import io.github.leonhardweiler.diffusion.data.index.readable
import io.github.leonhardweiler.diffusion.data.index.readableOffset
import io.github.leonhardweiler.diffusion.data.index.refBeingTyped
import io.github.leonhardweiler.diffusion.data.index.refOffers
import io.github.leonhardweiler.diffusion.data.index.refTo
import io.github.leonhardweiler.diffusion.data.index.refsIn
import io.github.leonhardweiler.diffusion.data.index.webLinksIn
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RefsTest {
    private val noon = LocalDateTime.of(2026, 12, 23, 12, 0)

    private fun entry(name: String, text: String) = Entry(name, Written(noon, true), title = null, text, isNote = true)

    private val text = "see [[2026-12-01 10.00.00.md|Paint]] and [[gone.md|the old one]]."

    @Test
    fun a_link_is_read_as_its_label() {
        val (shown, refs) = readable(text)

        assertEquals("see Paint and the old one.", shown)
        assertEquals("[[plain]] and [[ b", readable("[[plain]] and [[ [[a.md|b]]").first)
        assertEquals(
            listOf("2026-12-01 10.00.00.md" to "Paint", "gone.md" to "the old one"),
            refs.map { it.fileName to shown.substring(it.range) },
        )

        listOf("[[ -f a|b ]]", "[[a]]", "[[a|]]", "[[a\n.md|b]]", "x[[a|b]]", "[[a.md| b]", "[[a]] b.md|c", "- [ ] a|b").forEach {
            assertEquals(it, readable(it).first)
        }
    }

    @Test
    fun the_caret_stays_at_the_letter_it_is_at() {
        val refs = refsIn(text)
        val (shown) = readable(text)

        assertEquals(0, refs.readableOffset(0))
        assertEquals(4, refs.readableOffset(text.indexOf("[[")))
        assertEquals(shown.indexOf(" and"), refs.readableOffset(text.indexOf(" and")))
        assertEquals(shown.length, refs.readableOffset(text.length))
    }

    @Test
    fun the_markdown_text_keeps_its_length() {
        val shown = markdownOf(text) { it != "gone.md" }

        assertEquals(text.length, shown.length)
        assertEquals("see [Paint](@0) and the old one.", shown.replace("\u200B", "").replace(Regex(" +\\)"), ")"))
    }

    @Test
    fun a_new_link_can_be_read_again() {
        val names = mapOf(
            "Buy milk\nand bread" to "Buy milk",
            "- [ ] a|b #home" to "-   ab home",
            "" to "…",
            "a rather long first line that goes on for a while" to "a rather long first line that goes on…",
            "x".repeat(39) + "\uD83D\uDE00" to "x".repeat(39) + "…",
        )

        names.forEach { (text, label) ->
            val (ref) = refsIn(refTo(entry("a [1].md", text)))
            assertEquals("a [1].md" to label, ref.fileName to ref.label)
        }
    }

    @Test
    fun an_at_sign_starts_a_link_only_after_a_space() {
        mapOf(
            "@" to "",
            "see @pai" to "pai",
            "a\n@two words" to "two words",
            "me@home" to null,
            "@a\n" to null,
            "@a @b" to "b",
            "[[a.md|b @c]] d" to null,
            "@" + "x".repeat(41) to null,
        ).forEach { (typed, word) -> assertEquals(word, refBeingTyped(typed), typed) }
    }

    @Test
    fun similar_entries_are_offered_first() {
        val entries = listOf(
            entry("new.md", "nothing of that"),
            entry("some.md", "with paint"),
            entry("other.md", "with chalk"),
            entry("both.md", "with paint for the kitchen"),
            entry("own.md", "paint kitchen"),
            entry("no|link.md", "paint kitchen"),
        )
        fun offered(text: String) = refOffers(text, entries, own = "own.md").map { it.fileName.removeSuffix(".md") }

        assertEquals(listOf("both", "some", "other", "new"), offered("paint the kitchen with @"))
        assertEquals(listOf("both", "some"), offered("the kitchen @PAI"))
        assertEquals(emptyList(), offered("the kitchen"))
    }

    @Test
    fun a_date_in_a_link_belongs_to_the_other_entry() {
        assertNull(dueIn("see [[2026-12-24 10.00.00.md|dentist tomorrow]]", noon))
    }

    @Test
    fun a_web_address_ends_where_the_sentence_goes_on() {
        mapOf(
            "see https://orf.at/stories/123, then" to "https://orf.at/stories/123",
            "(http://a.at/b_(c))." to "http://a.at/b_(c)",
            "[news](https://a.at/?q=1&x=ü#top)" to "https://a.at/?q=1&x=ü#top",
            "**https://a.at**" to "https://a.at",
            "Www.orf.at!" to "https://Www.orf.at",
            "HTTPS://a.at" to "https://a.at",
            "https:// www. awww.a.at a.at" to null,
        ).forEach { (text, url) -> assertEquals(listOfNotNull(url), webLinksIn(text).map { it.url }, text) }

        val (shown, refs) = readable("[[a.md|https://a.at/cut…]] https://b.at")
        assertEquals(listOf("https://b.at"), webLinksIn(shown, refs).map { shown.substring(it.range) })
    }
}
