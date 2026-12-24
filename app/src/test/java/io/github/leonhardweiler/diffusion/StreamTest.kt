package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.data.index.Drawn
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.Links
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.attachmentName
import io.github.leonhardweiler.diffusion.data.index.entryOf
import io.github.leonhardweiler.diffusion.data.index.freeName
import io.github.leonhardweiler.diffusion.data.index.holdingFiles
import io.github.leonhardweiler.diffusion.data.index.linkedTo
import io.github.leonhardweiler.diffusion.data.index.rowsWith
import io.github.leonhardweiler.diffusion.data.index.messageNamed
import io.github.leonhardweiler.diffusion.data.index.monthsAlong
import io.github.leonhardweiler.diffusion.data.index.nameAt
import io.github.leonhardweiler.diffusion.data.index.rowsOf
import io.github.leonhardweiler.diffusion.data.index.splitTag
import io.github.leonhardweiler.diffusion.data.index.streamOf
import io.github.leonhardweiler.diffusion.data.index.tagNamed
import io.github.leonhardweiler.diffusion.data.index.titled
import io.github.leonhardweiler.diffusion.data.index.withBox
import io.github.leonhardweiler.diffusion.data.index.withReply
import io.github.leonhardweiler.diffusion.data.index.writtenIn
import io.github.leonhardweiler.diffusion.data.index.NoteHeader
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class StreamTest {
    private val noon = LocalDateTime.of(2026, 12, 22, 12, 0)

    private fun header(path: String, changed: Long = 0) = NoteHeader(relativePath = path, lastModifiedTimeMillis = changed)

    @Test
    fun the_name_of_a_file_says_when_it_was_written() {
        val day = LocalDateTime.of(2026, 12, 22, 0, 0)

        mapOf(
            "2026-12-22 18.05.12.md" to Written(day.withHour(18).withMinute(5).withSecond(12), exact = true),
            "2026-12-22 18.05.12 2.md" to Written(day.withHour(18).withMinute(5).withSecond(12), exact = true),
            "2026-12-22.md" to Written(day, exact = false),
            "2026-12-22" to Written(day, exact = false),
            "2026-12-22 flying.md" to Written(day, exact = false),
            "2026-02-30.md" to null,
            "2026-12-22 25.00.00.md" to null,
            "todos.md" to null,
        ).forEach { (name, written) -> assertEquals(written, writtenIn(name), name) }
    }

    @Test
    fun a_second_message_in_the_same_second_gets_a_name_of_its_own() {
        val taken = mutableSetOf<String>()

        val names = List(3) { freeName(nameAt(noon), taken::contains).also(taken::add) }

        assertEquals(
            listOf("2026-12-22 12.00.00.md", "2026-12-22 12.00.00 2.md", "2026-12-22 12.00.00 3.md"),
            names,
        )
        assertEquals(setOf(Written(noon, exact = true)), names.map(::writtenIn).toSet())
    }

    @Test
    fun an_entry_has_a_title_only_if_somebody_gave_it_one() {
        fun shown(path: String, head: String?) =
            entryOf(header(path), Written(noon, true), head).let { it.title to it.text }

        assertEquals(null to "milk", shown("2026-12-22 12.00.00.md", "milk\n"))
        assertEquals(null to "milk", shown("2026-12-22 12.00.00 2.md", "milk"))
        assertEquals(null to "a day", shown("journal/2026-12-22.md", "a day"))
        assertEquals("flying" to "high", shown("dreams/2026-12-22 flying.md", "high"))
        assertEquals("todos" to "\u2003one", shown("todos.md", "- one"))
        assertEquals("Room" to "Desk", shown("2026-12-22 12.00.00.md", "# Room\n\nDesk"))
        assertEquals("Desk" to "Wood", shown("2026-12-22 12.00.00.md", "# **Desk**\n\nWood"))
        assertEquals("todos" to "", shown("todos.md", ""))
        assertEquals("cat.png" to "", shown("cat.png", null))
    }

    @Test
    fun the_stream_shows_the_text_without_its_markdown_signs() {
        fun shown(text: String) = entryOf(header("2026-12-22 12.00.00.md"), Written(noon, true), text)

        assertEquals("Plants\nbeans\nlate", shown("# Garden\n\n## Plants\n\n \n**beans**\n\nlate").text)
        assertEquals("a\n\nb", shown("a\n\nb").text)

        listOf("** a **", "#tag", "a # b", "**open").forEach { assertEquals(it, shown(it).text) }

        assertEquals("**a**", entryOf(header("a.txt"), Written(noon, true), "**a**").text)

        val entry = shown("## Wall\n**dry** [[a.md|white paint]] then [[b.md|grey]], https://a.at/x")
        assertEquals("Wall\ndry white paint then grey, https://a.at/x", entry.text)
        assertEquals(listOf("white paint", "grey"), entry.refs.map { entry.text.substring(it.range) })
        assertEquals(listOf("https://a.at/x"), entry.webLinks.map { entry.text.substring(it.range) })
    }

    @Test
    fun a_box_in_the_stream_is_ticked_in_its_file() {
        val before = "---\ntask: open\n---\n\n# - [ ] title\n\n  - [ ] a ]\n```\n- [ ] code\n```\n1. [X] b\n\n* [ ] c [ ]\n"
        val shown = entryOf(header("2026-12-22 12.00.00.md"), Written(noon, true), before)

        assertEquals(listOf(Drawn.Open, Drawn.Done, Drawn.Open), shown.looks.drawn.map { it.drawn })
        assertEquals(before.replace("- [ ] a", "- [x] a"), withBox(before, 0, isTicked = true))
        assertEquals(before.replace("[X]", "[ ]"), withBox(before, 1, isTicked = false))
        assertEquals(before.replace("* [ ] c", "* [x] c"), withBox(before, 2, isTicked = true))
        assertEquals(before, withBox(before, 0, isTicked = false))
        assertEquals(before, withBox(before, 3, isTicked = true))
    }

    @Test
    fun the_stream_shows_the_newest_first_and_never_loses_what_it_showed() = runTest {
        val dated = (0L until 100).map { header("n$it.md") to Written(noon.plusMinutes(it), true) }
        val shown = mutableListOf<List<Entry>>()
        val known = mutableMapOf<String, Pair<Long, Entry>>()

        suspend fun show(dated: List<Pair<NoteHeader, Written>>, text: String) = streamOf(
            dated = dated,
            known = known.toMap(),
            read = { chunk ->
                chunk.associate { (header, written) ->
                    header.relativePath to (header.lastModifiedTimeMillis to entryOf(header, written, text))
                }.also(known::putAll)
            },
            emit = shown::add,
        )

        show(dated, "one")
        assertEquals(listOf(64, 100), shown.map { it.size })
        assertEquals("n99.md", shown.first().first().relativePath)

        shown.clear()
        show(dated.map { (header, at) -> header.copy(lastModifiedTimeMillis = 1) to at }, "two")
        assertEquals(listOf(100, 100), shown.map { it.size })
        assertEquals(setOf("two"), shown.last().map { it.text }.toSet())
        assertEquals("n99.md", shown.last().first().relativePath)

        shown.clear()
        show(dated.drop(1).map { (header, at) -> header.copy(lastModifiedTimeMillis = 1) to at }, "three")
        assertEquals(listOf(99), shown.map { it.size })
    }

    @Test
    fun messages_of_the_same_second_stay_in_the_order_they_were_sent() = runTest {
        val sent = listOf("2026-12-22 12.00.00.md", "2026-12-22 12.00.00 2.md", "2026-12-22 12.00.00 3.md")

        streamOf(
            dated = sent.map { header(it) to Written(noon, true) },
            known = emptyMap(),
            read = { chunk -> chunk.associate { (header, at) -> header.relativePath to (0L to entryOf(header, at, "")) } },
            emit = { entries -> assertEquals(sent.reversed(), entries.map { it.relativePath }) },
        )
    }

    @Test
    fun a_day_has_1_heading_above_its_oldest_entry() {
        val entries = listOf(0L, 1, 24, 72).map {
            entryOf(header("n$it.md"), Written(noon.minusHours(it), true), "")
        }
        val messages = entries.map { StreamRow.Message(it) }
        val (now, before, yesterday, earlier) = messages

        assertEquals(
            listOf(
                now, before, StreamRow.Day(noon.toLocalDate()),
                yesterday, StreamRow.Day(yesterday.entry.day),
                earlier, StreamRow.Day(earlier.entry.day),
            ),
            rowsOf(messages),
        )
    }

    @Test
    fun a_link_works_both_ways_and_survives_a_new_tag() {
        fun entry(path: String, hoursAgo: Long, replyTo: String? = null, text: String = "text") =
            entryOf(header(path), Written(noon.minusHours(hoursAgo), true), withReply(text, replyTo))

        val entries = listOf(
            entry("x/late.md", 0, replyTo = "reply.md"),
            entry("lost.md", 1, replyTo = "gone.md"),
            entry("self.md", 2, replyTo = "self.md"),
            entry("reply.md", 3, replyTo = "first.md"),
            entry("moved/first.md", 48),
            entry("ref.md", 49, text = "# [[lost.md|a]]\n[[target.md|b]] [[gone.md|c]] [[ref.md|d]]"),
            entry("target.md", 50),
        )
        val rows = rowsOf(entries.map(Links(entries)::messageOf))

        assertEquals(
            listOf("reply.md", null, null, "first.md", null, null, null),
            entries.map { rows.messageNamed(it.fileName)?.repliesTo?.fileName },
        )

        assertEquals(listOf("target.md"), rows.messageNamed("ref.md")?.refs?.map { it.fileName })

        mapOf(
            "first.md" to listOf("reply.md", "moved/first.md"),
            "reply.md" to listOf("x/late.md", "reply.md", "moved/first.md"),
            "lost.md" to listOf("lost.md", "ref.md"),
            "target.md" to listOf("ref.md", "target.md"),
            "self.md" to listOf("self.md"),
            "gone.md" to emptyList(),
        ).forEach { (name, linked) ->
            val shown = rows.linkedTo(name)

            assertEquals(linked, shown.mapNotNull { (it as? StreamRow.Message)?.entry?.relativePath }, name)
            assertEquals(shown.lastOrNull() is StreamRow.Day, linked.isNotEmpty())
        }
    }

    @Test
    fun a_note_with_a_title_is_a_long_one() {
        val at = LocalDateTime.of(2026, 7, 1, 12, 0)
        fun row(name: String, text: String) =
            StreamRow.Message(entryOf(header(name), Written(at, exact = true), text))

        val rows = rowsOf(listOf(row("2026-07-01 12.00.00.md", titled("Trip\nby train")), row("2026-07-01 11.00.00.md", "milk")))
        assertEquals(listOf("Trip"), rowsWith(rows) { it.isLong }.mapNotNull { (it as? StreamRow.Message)?.entry?.title })

        mapOf("# Trip" to "# Trip", "Trip" to "# Trip", "" to "").forEach { (text, long) -> assertEquals(long, titled(text)) }
    }

    @Test
    fun a_month_stands_where_it_begins_unless_there_is_no_room() {
        val rows = listOf("2026-07-02", "2026-07-01", "2026-06-30", "2026-05-31", "2026-05-01").map { StreamRow.Day(LocalDate.parse(it)) }
        val (may, june, july) = (5..7).map { YearMonth.of(2026, it) }

        assertEquals(listOf(july to 0.75f, june to 0.5f, may to 0f), monthsAlong(rows, gap = 0.2f))
        assertEquals(listOf(july to 0.75f, may to 0f), monthsAlong(rows, gap = 0.3f))
        assertEquals(listOf(july to 1f), monthsAlong(rows.take(1), gap = 0.2f))
        assertEquals(emptyList(), monthsAlong(emptyList(), gap = 0.2f))
    }

    @Test
    fun the_first_tag_is_taken_out_of_the_text() {
        val tags = listOf("schule", "Haus Garten", "Haus", "haushalt")

        mapOf(
            "milk #einkauf" to ("milk" to "einkauf"),
            "#Schule learn" to ("learn" to "schule"),
            "read #schule tomorrow #Haus" to ("read tomorrow #Haus" to "schule"),
            "hedge #haus garten soon" to ("hedge soon" to "Haus Garten"),
            "washing #haushalt" to ("washing" to "haushalt"),
            "one\n#schule\ntwo" to ("one\n\ntwo" to "schule"),
            "#schule" to ("#schule" to null),
            "issue #12, then #bug" to ("issue #12, then" to "bug"),
            "# Heading" to ("# Heading" to null),
            "https://a.b/#part" to ("https://a.b/#part" to null),
        ).forEach { (text, parts) -> assertEquals(parts, splitTag(text, tags), text) }
    }

    @Test
    fun a_typed_name_becomes_a_folder_that_git_and_android_can_hold() {
        mapOf(
            "#Neue Idee" to "neue-idee",
            "../weg" to "weg",
            "SCHULE" to "schule",
            " 12 " to null,
            "" to null,
        ).forEach { (typed, tag) -> assertEquals(tag, tagNamed(typed, listOf("schule")), typed) }
    }

    @Test
    fun a_file_is_shown_in_the_entry_that_has_it() {
        fun of(path: String, head: String?) = entryOf(header(path), Written(noon, true), head)
        val entries = listOf(
            of("2026-12-22.md", "---\nfiles: 2026-12-22 12.00.00 b.jpg, gone.pdf, c.md\n---\n"),
            of("2026-12-22 12.00.00 b.jpg", null),
            of("c.md", "---\nfiles: 2026-12-22.md\n---\nc"),
            of("d.jpg", null),
        )

        val held = holdingFiles(entries)

        assertEquals(listOf("2026-12-22.md", "c.md", "d.jpg"), held.map { it.fileName })
        assertEquals(listOf("b.jpg"), held.first().files.map { it.title })
        assertEquals("b.jpg", held.first().firstLine)
    }

    @Test
    fun a_shared_file_gets_a_name_that_every_file_system_takes() {
        mapOf(
            ("IMG_1.jpg" to "jpg") to "IMG_1.jpg",
            ("../../.git/config" to null) to "git config",
            ("a,  b:c?.pdf" to null) to "a b c.pdf",
            ("scan" to "pdf") to "scan.pdf",
            (null to "png") to "file.png",
            ("..." to null) to "file",
        ).forEach { (shown, name) -> assertEquals(name, attachmentName(shown.first, shown.second)) }

        val long = attachmentName("😀".repeat(100) + ".jpg", null)
        assertEquals("😀".repeat(44) + ".jpg", long)
    }
}
