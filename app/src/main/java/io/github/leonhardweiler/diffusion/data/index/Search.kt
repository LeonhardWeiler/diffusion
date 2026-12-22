package io.github.leonhardweiler.diffusion.data.index

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.Serializable
import java.time.LocalDate
import java.time.YearMonth

private const val READS_AT_ONCE = 64

/** What starts a filter in the search field. */
enum class Sign(val char: Char) { Tag('#'), Kind('!'), Date(':') }

enum class Kind { Photo, Audio, Long, Short, Open, Closed }

sealed interface Filter : Serializable {
    val sign: Sign

    data class Tag(val name: String) : Filter {
        override val sign get() = Sign.Tag
    }

    data class Is(val kind: Kind) : Filter {
        override val sign get() = Sign.Kind
    }

    sealed interface Date : Filter {
        override val sign get() = Sign.Date
    }

    data object Today : Date
    data object Yesterday : Date
    data object LastWeek : Date
    data class On(val day: LocalDate) : Date
    data class In(val month: YearMonth) : Date
}

private val photos = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif", "bmp", "svg")
private val recordings = setOf("m4a", "mp3", "ogg", "oga", "opus", "wav", "flac", "aac", "amr")

private fun extensionOf(fileName: String) = fileName.substringAfterLast('.', "").lowercase()

fun isPhoto(fileName: String): Boolean = extensionOf(fileName) in photos

fun isRecording(fileName: String): Boolean = extensionOf(fileName) in recordings

private fun Entry.matches(filter: Filter, today: LocalDate): Boolean = when (filter) {
    is Filter.Tag -> tag == filter.name
    is Filter.Is -> when (filter.kind) {
        Kind.Photo -> (files + this).any { isPhoto(it.fileName) }
        Kind.Audio -> (files + this).any { isRecording(it.fileName) }
        Kind.Long -> isNote && title != null
        Kind.Short -> isNote && title == null
        Kind.Open -> task?.isDone == false
        Kind.Closed -> task?.isDone == true
    }
    Filter.Today -> day == today
    Filter.Yesterday -> day == today.minusDays(1)
    Filter.LastWeek -> day > today.minusDays(7) && day <= today
    is Filter.On -> day == filter.day
    is Filter.In -> YearMonth.from(day) == filter.month
}

/** Filters with the same sign widen the search, others narrow it. */
fun List<Entry>.passing(filters: List<Filter>, today: LocalDate): List<Entry> {
    val groups = filters.groupBy { it.sign }.values

    return if (groups.isEmpty()) this
    else filter { entry -> groups.all { same -> same.any { entry.matches(it, today) } } }
}

private val signAtEnd = Regex("""(?<!\S)([#!:])(\S*)$""")

/** The filter being typed at the end of [query], and what was typed of it so far. */
fun signIn(query: CharSequence): Pair<Sign, String>? = signAtEnd.find(query)?.let { match ->
    Sign.entries.first { it.char == match.value.first() } to match.groupValues[2]
}

fun withoutSign(query: CharSequence): String = query.replace(signAtEnd, "")

fun wordsIn(query: CharSequence): List<String> =
    withoutSign(query).split(Regex("""\s+""")).filter { it.isNotEmpty() }.distinct()

private val typedDay = Regex("""0?(\d{1,2})(?:\.(?:0?(\d{1,2})\.?)?)?""")

/** The filters of [sign] that leave something of [found], without those already in [filters]. */
fun filtersFor(sign: Sign, found: List<Entry>, filters: List<Filter>, today: LocalDate): List<Filter> {
    val pool = found.passing(filters.filter { it.sign != sign }, today)

    val all = when (sign) {
        Sign.Tag -> pool.mapNotNull { it.tag }.distinct().map(Filter::Tag)
        Sign.Kind -> Kind.entries.map(Filter::Is)
        Sign.Date -> {
            val days = pool.map { it.day }.distinct()

            listOf(Filter.Today, Filter.Yesterday, Filter.LastWeek) +
                days.map { YearMonth.from(it) }.distinct().map(Filter::In) +
                days.map(Filter::On)
        }
    }
    return all.filter { filter -> filter !in filters && pool.any { it.matches(filter, today) } }
}

/** Single days only once a number is typed. */
fun List<Filter>.startingWith(typed: String, labelOf: (Filter) -> String): List<Filter> {
    val date = typedDay.matchEntire(typed)?.destructured

    return filter { filter ->
        if (filter is Filter.On) date?.let { (day, month) ->
            filter.day.dayOfMonth == day.toInt() && (month.isEmpty() || filter.day.monthValue == month.toInt())
        } ?: false
        else labelOf(filter).startsWith(typed, ignoreCase = true)
    }
}

/** Where [words] stand in [text]. */
fun placesOf(words: List<String>, text: String): List<IntRange> = words.flatMap { word ->
    generateSequence(text.indexOf(word, ignoreCase = true)) { text.indexOf(word, it + word.length, ignoreCase = true) }
        .takeWhile { it >= 0 }
        .map { it until it + word.length }
}

private const val CHARS_PER_LINE = 40
private const val CHARS_BEFORE = 30
private const val EXCERPT_CHARS = 500

/** About what a row shows of the text. */
private val Entry.seenLines get() = if (title == null) 6 else 2

/** The part of [text] that shows the first of [words], or null if its start does. */
private fun Entry.excerptOf(text: String, words: List<String>): String? {
    val at = words.map { text.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull() ?: return null
    if (at < seenLines * CHARS_PER_LINE && text.take(at).count { it == '\n' } < seenLines) return null

    val from = maxOf(at - CHARS_BEFORE, text.lastIndexOf('\n', at) + 1)
    val start = if (from == 0 || text[from - 1].isWhitespace()) from
    else text.indexOf(' ', from).takeIf { it in from..<at }?.plus(1) ?: from

    return "…" + text.substring(start).take(EXCERPT_CHARS)
}

internal fun Entry.holds(words: List<String>, text: String): Boolean = words.all { word ->
    text.contains(word, ignoreCase = true) ||
        title?.contains(word, ignoreCase = true) == true ||
        files.any { fileTitle(it.fileName).contains(word, ignoreCase = true) } ||
        tag?.let { "#$it".contains(word, ignoreCase = true) } == true
}

data class Found(val entries: List<Entry>, val isDone: Boolean)

/**
 * The [entries] that hold all [words], in their order. Long ones are read whole after the rest is shown.
 * [known] keeps what was found in those, so they stay while they are read again.
 */
fun search(
    entries: List<Entry>,
    words: List<String>,
    known: MutableMap<String, String?>,
    readWhole: suspend (Entry) -> String?,
): Flow<Found> = flow {
    if (words.isEmpty()) return@flow emit(Found(entries, isDone = true))

    val (seen, others) = entries.partition { it.holds(words, it.text) }
    val cut = others.filter { it.isCut }
    val excerpts = seen.associateTo(HashMap()) { it.relativePath to it.excerptOf(it.text, words) }
    cut.forEach { if (it.relativePath in known) excerpts[it.relativePath] = known[it.relativePath] }

    suspend fun show(isDone: Boolean) = emit(
        Found(
            entries.filter { it.relativePath in excerpts }.map { it.copy(excerpt = excerpts[it.relativePath]) },
            isDone,
        )
    )

    show(isDone = cut.isEmpty())

    val chunks = cut.chunked(READS_AT_ONCE)
    chunks.forEachIndexed { i, chunk ->
        val texts = coroutineScope { chunk.map { async { readWhole(it) } }.awaitAll() }

        chunk.zip(texts) { entry, text ->
            val path = entry.relativePath

            if (text != null && entry.holds(words, text)) {
                known[path] = entry.excerptOf(text, words)
                excerpts[path] = known[path]
            } else {
                known -= path
                excerpts -= path
            }
        }
        show(isDone = i == chunks.lastIndex)
    }
}
