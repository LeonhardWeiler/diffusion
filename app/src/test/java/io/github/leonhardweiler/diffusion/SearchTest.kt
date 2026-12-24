package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.Filter
import io.github.leonhardweiler.diffusion.data.index.Kind
import io.github.leonhardweiler.diffusion.data.index.NoteHeader
import io.github.leonhardweiler.diffusion.data.index.Sign
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.filtersFor
import io.github.leonhardweiler.diffusion.data.index.holds
import io.github.leonhardweiler.diffusion.data.index.named
import io.github.leonhardweiler.diffusion.data.index.nearest
import io.github.leonhardweiler.diffusion.data.index.nextToRecognise
import io.github.leonhardweiler.diffusion.data.index.passing
import io.github.leonhardweiler.diffusion.data.index.placesOf
import io.github.leonhardweiler.diffusion.data.index.search
import io.github.leonhardweiler.diffusion.data.index.signIn
import io.github.leonhardweiler.diffusion.data.index.speechLanguage
import io.github.leonhardweiler.diffusion.data.index.startingWith
import io.github.leonhardweiler.diffusion.data.index.withRecognised
import io.github.leonhardweiler.diffusion.data.index.wordsIn
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class SearchTest {
    private val today = LocalDate.of(2026, 12, 22)

    private fun entry(
        path: String,
        text: String = "",
        title: String? = null,
        daysAgo: Long = 0,
        isNote: Boolean = true,
        task: Task? = null,
        isCut: Boolean = false,
        files: List<Entry> = emptyList(),
    ) = Entry(
        path, Written(today.minusDays(daysAgo).atTime(12, 0), exact = true), title, text, isNote = isNote, task = task, isCut = isCut, files = files,
    )

    private val entries = listOf(
        entry("schule/a.md", "Referat", task = Task()),
        entry("b.md", "Milch", daysAgo = 1, task = Task(isDone = true)),
        entry("schule/c.md", "Kapitel", title = "Protokoll", daysAgo = 6),
        entry("garten/d.JPG", title = "d.JPG", daysAgo = 7, isNote = false),
        entry("e.m4a", title = "e.m4a", daysAgo = 30, isNote = false),
        entry("garten/f.md", "Rasen", daysAgo = 365),
    )

    @Test
    fun what_was_recognised_is_found_and_shown() = runTest {
        val spoken = "Wir treffen uns am Bahnhof und " + "dann ".repeat(20) + "holen wir die Theaterkarten ab"
        val media = listOf(
            entry("a.md", "Siehe Foto", files = listOf(entry("a.jpg", isNote = false), entry("b.jpg", isNote = false))),
            entry("schule/c.ogg", title = "c.ogg", isNote = false),
        )
        val recognised = withRecognised(media, mapOf("b.jpg" to (0L to "Summe\n12,40 Euro"), "schule/c.ogg" to (0L to spoken)))

        suspend fun find(vararg words: String) = search(recognised, words.toList(), mutableMapOf()) { null }.last().entries

        val photo = find("foto", "euro").single()
        assertEquals(listOf(null, "…12,40 Euro"), photo.files.map { it.excerpt })
        assertEquals("…" + "dann ".repeat(3) + "holen wir die Theaterkarten ab", find("theaterkarten").single().excerpt)
        assertEquals(
            listOf("Wir treffen"),
            nearest(recognised, listOf("trefen")) { null }.entries.map { it.excerpt?.take(11) },
        )
    }

    @Test
    fun the_newest_file_that_is_not_known_is_recognised_next() {
        fun file(path: String, changed: Long) = NoteHeader(path, changed)
        val old = file("2025-01-01 10.00.00 a.jpg", 9)
        val new = file("x/2026-01-01 10.00.00 b.ogg", 5)
        val files = listOf(old, file("2026-02-02 10.00.00.md", 7), new)

        assertEquals(new, nextToRecognise(files, emptyMap(), emptySet()))
        assertEquals(old, nextToRecognise(files, mapOf(new.relativePath to (5L to "")), emptySet()))
        assertEquals(new, nextToRecognise(files, mapOf(new.relativePath to (4L to "")), emptySet()))
        assertEquals(null, nextToRecognise(files, mapOf(new.relativePath to (5L to "")), setOf(old.relativePath)))
    }

    @Test
    fun speech_is_heard_in_the_closest_language() {
        val austria = Locale.forLanguageTag("de-AT")

        assertEquals("de-AT", speechLanguage(austria, listOf("en-US", "de-DE", "de-AT")))
        assertEquals("de-DE", speechLanguage(austria, listOf("en-US", "de-DE")))
        assertEquals(null, speechLanguage(austria, listOf("en-US")))
    }

    private fun names(found: List<Entry>) =
        found.joinToString("") { it.relativePath.substringAfterLast('/').take(1) }

    @Test
    fun the_same_sign_widens_and_another_one_narrows() {
        mapOf(
            emptyList<Filter>() to "abcdef",
            listOf(Filter.Tag("schule")) to "ac",
            listOf(Filter.Tag("schule"), Filter.Tag("garten")) to "acdf",
            listOf(Filter.Tag("schule"), Filter.Tag("garten"), Filter.Is(Kind.Long)) to "c",
            listOf(Filter.Is(Kind.Photo), Filter.Is(Kind.Audio)) to "de",
            listOf(Filter.Is(Kind.Short)) to "abf",
            listOf(Filter.Is(Kind.Open)) to "a",
            listOf(Filter.Is(Kind.Closed)) to "b",
            listOf(Filter.Today) to "a",
            listOf(Filter.Yesterday) to "b",
            listOf(Filter.LastWeek) to "abc",
            listOf(Filter.On(today.minusDays(7))) to "d",
            listOf(Filter.In(YearMonth.of(2026, 12))) to "abcd",
        ).forEach { (filters, expected) ->
            assertEquals(expected, names(entries.passing(filters, today)), "$filters")
        }
    }

    @Test
    fun only_a_sign_at_the_end_is_being_typed() {
        mapOf(
            "" to (null to emptyList()),
            "milch  kaufen " to (null to listOf("milch", "kaufen")),
            "#" to ((Sign.Tag to "") to emptyList()),
            "milch !fo" to ((Sign.Kind to "fo") to listOf("milch")),
            ":24.12" to ((Sign.Date to "24.12") to emptyList()),
            "um 10:30" to (null to listOf("um", "10:30")),
            "#schule heft" to (null to listOf("#schule", "heft")),
        ).forEach { (query, expected) -> assertEquals(expected, signIn(query) to wordsIn(query), query) }
    }

    @Test
    fun only_filters_that_leave_something_are_offered() {
        fun offered(sign: Sign, typed: String, vararg filters: Filter) =
            filtersFor(sign, entries, filters.toList(), today).startingWith(typed) { filter ->
                when (filter) {
                    is Filter.Tag -> filter.name
                    is Filter.Is -> filter.kind.name
                    is Filter.In -> filter.month.month.name
                    else -> filter.toString()
                }
            }

        assertEquals(listOf<Filter>(Filter.Tag("schule"), Filter.Tag("garten")), offered(Sign.Tag, ""))
        assertEquals(listOf<Filter>(Filter.Tag("schule")), offered(Sign.Tag, "SCH"))
        assertEquals(listOf<Filter>(Filter.Tag("garten")), offered(Sign.Tag, "", Filter.Tag("schule")))
        assertEquals(listOf<Filter>(Filter.Tag("schule")), offered(Sign.Tag, "", Filter.Is(Kind.Open)))
        assertEquals(listOf<Filter>(Filter.Is(Kind.Photo)), offered(Sign.Kind, "p"))
        assertEquals(
            listOf(Kind.Long, Kind.Short, Kind.Open).map(Filter::Is),
            offered(Sign.Kind, "", Filter.Tag("schule")),
        )
        assertEquals(
            listOf(Filter.In(YearMonth.of(2026, 12)), Filter.In(YearMonth.of(2025, 12))),
            offered(Sign.Date, "dec"),
        )

        val days = listOf(Filter.On(today), Filter.On(today.minusYears(1)))
        listOf("22.12", "22.12.").forEach { assertEquals(days, offered(Sign.Date, it), it) }
        assertEquals(listOf(12, 11, 12), offered(Sign.Date, "22.").map { (it as Filter.On).day.monthValue })
        assertEquals(emptyList(), offered(Sign.Date, "22.1"))
        assertEquals(days.drop(1), offered(Sign.Date, "22.12", days.first()))
    }

    @Test
    fun a_filter_is_named_by_its_whole_label_or_a_start_that_fits_no_other() {
        val tags = listOf("schule", "schulweg", "garten", "gartenhaus").map(Filter::Tag)

        listOf("g" to null, "" to null, "wald" to null, "Garten" to "garten", "gartenh" to "gartenhaus", "schulw" to "schulweg")
            .forEach { (typed, name) ->
                assertEquals(name?.let(Filter::Tag), tags.named(typed) { (it as Filter.Tag).name }, typed)
            }
    }

    @Test
    fun long_files_are_read_whole_after_the_rest_is_shown() = runTest {
        val long = entry("long.md", "Anfang", isCut = true)
        val other = entry("other.md", "Anfang", isCut = true)
        val short = entry("schule/short.md", "Zirkel kaufen")
        val whole = mapOf(long to "Anfang" + " x".repeat(200) + " dann der Zirkel im Kasten", other to "Anfang und Ende")
        val known = mutableMapOf<String, String?>()

        val found = search(listOf(long, short, other), listOf("zirkel"), known, whole::get).toList()

        assertEquals(listOf("s" to false, "ls" to true), found.map { names(it.entries) to it.isDone })
        assertEquals("…x x x x x x x x x x dann der Zirkel im Kasten", found.last().entries.first().excerpt)
        assertEquals(null, found.last().entries.last().excerpt)

        val again = search(listOf(long, short, other), listOf("zirkel"), known) { null }.toList()
        assertEquals(listOf("ls", "s"), again.map { names(it.entries) })
    }

    @Test
    fun every_word_has_to_be_there_also_as_title_or_tag() = runTest {
        suspend fun found(vararg words: String) =
            names(search(entries, words.toList(), mutableMapOf()) { null }.toList().last().entries)

        assertEquals("c", found("proto", "KAPITEL", "#schule"))
        assertEquals("", found("proto", "milch"))
        assertEquals("ac", found("schule"))
        assertEquals("abcdef", found())
    }

    @Test
    fun words_are_found_wherever_they_stand() {
        assertEquals(listOf(0..1, 5..6, 3..3), placesOf(listOf("ab", "x"), "ABcxdaB"))
        assertEquals(emptyList(), placesOf(listOf("ab"), ""))
    }

    @Test
    fun an_entry_is_found_by_its_files() = runTest {
        val file = entry("2026-12-22 12.00.00 Rechnung.png", isNote = false)
        val message = entry("a.md", "Strom", files = listOf(file))

        assertEquals(listOf(message), listOf(message).passing(listOf(Filter.Is(Kind.Photo)), today))
        assertEquals(emptyList(), listOf(message).passing(listOf(Filter.Is(Kind.Audio)), today))
        assertEquals(true, message.holds(listOf("rechnung"), message.text))
    }

    @Test
    fun what_fits_best_is_found_despite_a_typo_or_a_missing_word() = runTest {
        val long = entry("long.md", "Anfang", isCut = true)
        val notes = listOf(
            entry("a.md", "Milch und Brot"),
            entry("b.md", "Die milchige Suppe"),
            entry("schule/c.md", "Kapitel 3", title = "Protokoll"),
            long,
        )

        mapOf(
            "milhc" to ("ab" to listOf("Milch", "milch")),
            "mlch" to ("ab" to listOf("Milch", "milch")),
            "miilch" to ("ab" to listOf("Milch", "milch")),
            "nilch" to ("ab" to listOf("Milch", "milch")),
            "milcg" to ("ab" to listOf("Milch", "milch")),
            "nilhc" to ("" to emptyList()),
            "botr" to ("" to emptyList()),
            "brt" to ("" to emptyList()),
            "nilchige" to ("b" to listOf("milchige")),
            "milch btot" to ("a" to listOf("milch", "Brot")),
            "suppe fehlt" to ("b" to listOf("suppe")),
            "protokol3 #schlue" to ("c" to listOf("Protokoll", "#schule")),
            "zirkle" to ("l" to listOf("Zirkel")),
        ).forEach { (query, expected) ->
            val near = nearest(notes, query.split(" ")) { "Anfang" + " x".repeat(200) + " dann der Zirkel" }

            assertEquals(expected, names(near.entries) to near.words, query)
        }

        val excerpt = nearest(notes, listOf("zirkle")) { "Anfang" + " x".repeat(200) + " dann der Zirkel" }
            .entries.single().excerpt
        assertEquals(true, excerpt?.endsWith("dann der Zirkel"), excerpt)
    }
}
