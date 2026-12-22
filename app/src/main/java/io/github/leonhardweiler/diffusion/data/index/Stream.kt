package io.github.leonhardweiler.diffusion.data.index

import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val READS_AT_ONCE = 64

private val nameFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")

private val datedName = Regex("""^(\d{4})-(\d{2})-(\d{2})(?: (\d{2})\.(\d{2})\.(\d{2}))?(.*)$""")

/** When an entry was first written. [exact] is false if only the day is known. */
data class Written(val at: LocalDateTime, val exact: Boolean)

data class Entry(
    val relativePath: String,
    val written: Written,
    val title: String?,
    val text: String,
    val isNote: Boolean,
) {
    val tag: String? get() = tagOf(relativePath)
    val day: LocalDate get() = written.at.toLocalDate()
}

/** The only place that knows where the tag of an entry is kept. */
fun tagOf(relativePath: String): String? =
    relativePath.substringBeforeLast("/", missingDelimiterValue = "").ifEmpty { null }

fun messageName(now: LocalDateTime, isTaken: (String) -> Boolean): String {
    val name = nameFormat.format(now)

    return generateSequence(1) { it + 1 }
        .map { if (it == 1) "$name.md" else "$name $it.md" }
        .first { !isTaken(it) }
}

fun writtenIn(fileName: String): Written? {
    val parts = datedName.matchEntire(fileName)?.groupValues ?: return null
    val (year, month, day) = parts.subList(1, 4).map { it.toInt() }
    val time = parts.subList(4, 7).map { it.toIntOrNull() ?: 0 }

    return try {
        Written(
            at = LocalDateTime.of(year, month, day, time[0], time[1], time[2]),
            exact = parts[4].isNotEmpty(),
        )
    } catch (_: DateTimeException) {
        null
    }
}

fun writtenAt(millis: Long, zone: ZoneId = ZoneId.systemDefault()) =
    Written(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone), exact = true)

/** [head] is the start of the file, or null if it is no text. */
fun entryOf(header: NoteHeader, written: Written, head: String?): Entry {
    if (head == null) return Entry(header.relativePath, written, title = header.fileName, text = "", isNote = false)

    val text = head.trim()
    val firstLine = text.lineSequence().first()

    if (firstLine.startsWith("# ")) return Entry(
        relativePath = header.relativePath,
        written = written,
        title = firstLine.removePrefix("# ").trim(),
        text = text.removePrefix(firstLine).trim(),
        isNote = true,
    )

    val ownName = datedName.matchEntire(header.nameWithoutExtension())
        ?.groupValues?.last()?.trim()
        ?: header.nameWithoutExtension()

    return Entry(
        relativePath = header.relativePath,
        written = written,
        title = ownName.takeUnless { it.isEmpty() || it.all(Char::isDigit) },
        text = text,
        isNote = true,
    )
}

/**
 * The newest entry first. Emits again as [read] gets through the files, the newest ones first.
 * An entry in [known] is shown as it was until its file is read again.
 */
suspend fun streamOf(
    dated: List<Pair<NoteHeader, Written>>,
    known: Map<String, Pair<Long, Entry>>,
    read: suspend (List<Pair<NoteHeader, Written>>) -> Map<String, Pair<Long, Entry>>,
    emit: suspend (List<Entry>) -> Unit,
) {
    val sorted = dated.sortedWith(
        compareByDescending<Pair<NoteHeader, Written>> { it.second.at }
            .thenByDescending { it.first.relativePath.substringBeforeLast('.') }
    )
    val entries = known.toMutableMap()

    val (fresh, changed) = sorted
        .filter { (header, _) -> known[header.relativePath]?.first != header.lastModifiedTimeMillis }
        .partition { (header, _) -> header.relativePath !in known }

    suspend fun emitRead() = emit(
        sorted.mapNotNull { (header, _) -> entries[header.relativePath]?.second }
    )

    (fresh.chunked(READS_AT_ONCE) + changed.chunked(READS_AT_ONCE)).forEach { chunk ->
        entries += read(chunk)
        emitRead()
    }

    if (fresh.isEmpty() && changed.isEmpty()) emitRead()
}

sealed interface StreamRow {
    data class Day(val day: LocalDate) : StreamRow
    data class Message(val entry: Entry) : StreamRow
}

/** The heading of a day comes after its [entries], as the list is drawn from the bottom up. */
fun rowsOf(entries: List<Entry>): List<StreamRow> = buildList {
    entries.forEachIndexed { i, entry ->
        add(StreamRow.Message(entry))
        if (entries.getOrNull(i + 1)?.day != entry.day) add(StreamRow.Day(entry.day))
    }
}
