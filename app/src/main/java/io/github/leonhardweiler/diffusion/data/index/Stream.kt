package io.github.leonhardweiler.diffusion.data.index

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val READS_AT_ONCE = 64

private val nameFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")

private val datedName = Regex("""^(\d{4})-(\d{2})-(\d{2})(?: (\d{2})\.(\d{2})\.(\d{2}))?(.*)$""")

/** When an entry was first written. [exact] is false if only the day is known. */
data class Written(val at: LocalDateTime, val exact: Boolean)

/**
 * [title] and [text] are without the signs of Markdown, [looks] is what they stood for in [text].
 * [isCut] if the file goes on behind [text], [excerpt] is shown instead of it, [refs] are the links in it.
 * [replyTo], [linksTo] and [fileNames] are file names, [linksTo] of all links in the file.
 * [files] are those of [fileNames] that are there, once [holdingFiles] has put them in.
 * [recognised] is what is said in a recording or written in a photo.
 */
data class Entry(
    val relativePath: String,
    val written: Written,
    val title: String?,
    val text: String,
    val looks: Looks = Looks(),
    val isNote: Boolean,
    val task: Task? = null,
    val isCut: Boolean = false,
    val excerpt: String? = null,
    val replyTo: String? = null,
    val refs: List<Ref> = emptyList(),
    val webLinks: List<WebLink> = emptyList(),
    val linksTo: Set<String> = emptySet(),
    val fileNames: List<String> = emptyList(),
    val files: List<Entry> = emptyList(),
    val recognised: String? = null,
) {
    /** Links name it, as it stays the same when a new tag moves the file. */
    val fileName: String get() = relativePath.substringAfterLast("/")
    val tag: String? get() = tagOf(relativePath)
    val day: LocalDate get() = written.at.toLocalDate()

    /** Written under a title, unlike a message. */
    val isLong: Boolean get() = isNote && title != null
    val firstLine: String
        get() = title ?: text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty().ifEmpty { fileNames.firstOrNull()?.let(::fileTitle).orEmpty() }

    /** Without what the links are called, as those are words of other entries. */
    val ownText: String
        get() = refs.foldRight(text) { ref, rest -> rest.removeRange(ref.range) }
}

// The tag of an entry is its folder. Only these 2 know that.
fun tagOf(relativePath: String): String? =
    relativePath.substringBeforeLast("/", missingDelimiterValue = "").ifEmpty { null }

fun tagged(relativePath: String, tag: String?): String =
    listOfNotNull(tag, relativePath.substringAfterLast("/")).joinToString("/")

private const val TAG_CHARACTERS = """[\p{L}\d_-]"""

private val noTagCharacters = Regex("""[^\p{L}\d_-]""")
private val tagStart = Regex("""(?<!\S)#(?=$TAG_CHARACTERS)""")
private val tagWord = Regex("""$TAG_CHARACTERS+""")
private val tagAtCursor = Regex("""(?<!\S)#($TAG_CHARACTERS*)$""")

/** The one of [tags] that is meant by [typed], else a new one, or null if it names none. */
fun tagNamed(typed: String, tags: List<String>): String? {
    val name = typed.trim().removePrefix("#")

    return tags.find { it.equals(name, ignoreCase = true) }
        ?: name.lowercase().replace(Regex("""\s+"""), "-").replace(noTagCharacters, "")
            .takeIf { it.any(Char::isLetter) }
}

/** The text without its first tag, and that tag. A text that is nothing but a tag stays a text. */
fun splitTag(text: String, tags: List<String>): Pair<String, String?> {
    for (hash in tagStart.findAll(text)) {
        val from = hash.range.last + 1

        val known = tags
            .filter { text.startsWith(it, from, ignoreCase = true) }
            .filter { tagWord.matchAt(text, from + it.length) == null }
            .maxByOrNull { it.length }
        val typed = known ?: tagWord.matchAt(text, from)?.value ?: continue
        val tag = tagNamed(typed, tags) ?: continue

        val before = text.take(hash.range.first).trimEnd(' ')
        val after = text.drop(from + typed.length).trimStart(' ')
        val isInLine = before.isNotEmpty() && !before.endsWith('\n') && after.isNotEmpty() && !after.startsWith('\n')
        val rest = (before + (if (isInLine) " " else "") + after).trim()

        return if (rest.isEmpty()) text to null else rest to tag
    }

    return text to null
}

/** What was typed behind a `#` so far, or null if the cursor is not in a tag. */
fun tagBeingTyped(textToCursor: String): String? =
    tagAtCursor.find(textToCursor)?.groupValues?.get(1)

/** The tags of [rows], the one used last first. */
fun tagsOf(rows: List<StreamRow>): List<String> =
    rows.mapNotNull { (it as? StreamRow.Message)?.entry?.tag }.distinct()

/** [fileName], with a number if there is one already. */
fun freeName(fileName: String, isTaken: (String) -> Boolean): String {
    val name = fileName.substringBeforeLast('.')
    val extension = fileName.removePrefix(name)

    return generateSequence(1) { it + 1 }
        .map { if (it == 1) fileName else "$name $it$extension" }
        .first { !isTaken(it) }
}

private const val NAME_BYTES = 180

private val notInNames = Regex("""[/\\:,*?"<>|\p{Cntrl}\s]+""")

/** What another app called its file, as a name that every file system and the `files:` line can hold. */
fun attachmentName(shownName: String?, extension: String?): String {
    val name = shownName.orEmpty().replace(notInNames, " ").trim(' ', '.').ifEmpty { "file" }
    val full = if ('.' in name || extension == null) name else "$name.$extension"
    val ending = full.substringAfterLast('.', "").takeIf { it.length in 1..10 }?.let { ".$it" }.orEmpty()

    var stem = full.removeSuffix(ending)
    while ((stem + ending).toByteArray().size > NAME_BYTES) stem = stem.dropLast(if (stem.last().isLowSurrogate()) 2 else 1)
    return stem.trimEnd() + ending
}

/** [name] is null for the message itself. */
fun nameAt(now: LocalDateTime, name: String? = null): String =
    nameFormat.format(now) + (name?.let { " $it" } ?: ".md")

/** [fileName] without what [nameAt] put before it. */
fun fileTitle(fileName: String): String =
    datedName.matchEntire(fileName)?.groupValues?.last()?.takeIf { it.startsWith(" ") }?.trim() ?: fileName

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

/** What the stream shows of the [text] of a note. A titled one is [dense]. */
fun renderedIn(fileName: String, text: String, dense: Boolean): Rendered {
    val marked = if (fileName.endsWith(".md", ignoreCase = true)) markdownMarked(text) else linksMarked(text)
    return marked.rendered(dense)
}

/** The heading of [text], which is the title, and what the stream renders of the rest. */
private fun headingAndRest(text: String): Pair<String?, String> {
    val heading = text.lineSequence().first().takeIf { it.startsWith("# ") }
    return heading to text.removePrefix(heading.orEmpty()).trim()
}

/** The box number [box] of those that the stream shows of [file], a Markdown file, is ticked or not. */
fun withBox(file: String, box: Int, isTicked: Boolean): String {
    val rest = headingAndRest(splitHead(file).second.trim()).second
    val sign = markdownMarked(rest).signs.filter { it.drawn?.isBox == true }.getOrNull(box) ?: return file
    val at = file.trimEnd().length - rest.length + rest.indexOf(']', sign.range.first) - 1

    return file.replaceRange(at, at + 1, if (isTicked) "x" else " ")
}

/** [head] is the start of the file, or null if it is no text. */
fun entryOf(header: NoteHeader, written: Written, head: String?): Entry {
    if (head == null) return Entry(header.relativePath, written, title = fileTitle(header.fileName), text = "", isNote = false)

    val text = splitHead(head).second.trim()
    val (heading, rest) = headingAndRest(text)

    val ownName = datedName.matchEntire(header.nameWithoutExtension())
        ?.groupValues?.last()?.trim()
        ?: header.nameWithoutExtension()

    val title = heading?.let { renderedIn(header.fileName, it, dense = false).text.trim() }
        ?: ownName.takeUnless { it.isEmpty() || it.all(Char::isDigit) }

    val (shown, looks, links) = renderedIn(header.fileName, rest, dense = title != null)

    return Entry(
        relativePath = header.relativePath,
        written = written,
        title = title,
        text = shown,
        looks = looks,
        isNote = true,
        task = taskOf(head),
        replyTo = replyOf(head),
        refs = links.filterIsInstance<Ref>(),
        webLinks = links.filterIsInstance<WebLink>(),
        linksTo = refsIn(text).mapTo(HashSet()) { it.fileName },
        fileNames = filesOf(head),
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

/** With the files of an entry in it instead of on their own. What has files itself always stays. */
fun holdingFiles(entries: List<Entry>): List<Entry> {
    val held = entries.flatMapTo(HashSet()) { it.fileNames }
    if (held.isEmpty()) return entries

    val (files, others) = entries.partition { it.fileName in held && it.fileNames.isEmpty() }
    val named = files.associateBy { it.fileName }

    return others.map { entry ->
        if (entry.fileNames.isEmpty()) entry else entry.copy(files = entry.fileNames.mapNotNull(named::get))
    }
}

sealed interface StreamRow {
    val day: LocalDate

    data class Day(override val day: LocalDate) : StreamRow

    /**
     * [linked] are the file names of the entries that are linked to this one, in either direction.
     * [refs] are the links in its text that lead somewhere.
     */
    data class Message(
        val entry: Entry,
        val repliesTo: Entry? = null,
        val refs: List<Ref> = emptyList(),
        val linked: Set<String> = emptySet(),
    ) : StreamRow {
        override val day get() = entry.day
    }
}

class Links(entries: List<Entry>) {
    private val named = entries.associateBy { it.fileName }

    private val linked = buildMap<String, MutableSet<String>> {
        entries.forEach { entry ->
            (entry.linksTo + listOfNotNull(entry.replyTo)).filter { leads(entry, it) }.forEach { target ->
                getOrPut(entry.fileName, ::mutableSetOf) += target
                getOrPut(target, ::mutableSetOf) += entry.fileName
            }
        }
    }

    private fun leads(from: Entry, to: String) = to in named && to != from.fileName

    fun messageOf(entry: Entry) = StreamRow.Message(
        entry = entry,
        repliesTo = entry.replyTo?.takeIf { leads(entry, it) }?.let(named::get),
        refs = entry.refs.filter { leads(entry, it.fileName) },
        linked = linked[entry.fileName].orEmpty(),
    )
}

/** The heading of a day comes after its [messages], as the list is drawn from the bottom up. */
fun rowsOf(messages: List<StreamRow.Message>): List<StreamRow> = buildList {
    messages.forEachIndexed { i, message ->
        add(message)
        if (messages.getOrNull(i + 1)?.entry?.day != message.entry.day) add(StreamRow.Day(message.entry.day))
    }
}

fun rowsWith(rows: List<StreamRow>, keep: (Entry) -> Boolean): List<StreamRow> =
    rowsOf(rows.filterIsInstance<StreamRow.Message>().filter { keep(it.entry) })

/** The first line of [text] as the title that makes it a long note. */
fun titled(text: String): String = if (text.isEmpty() || text.startsWith("# ")) text else "# $text"

/**
 * The months of [rows] and where they begin, from 0 for the oldest row to 1 for the newest one.
 * One that comes nearer than [gap] to a newer one is left out.
 */
fun monthsAlong(rows: List<StreamRow>, gap: Float): List<Pair<YearMonth, Float>> = buildList {
    rows.forEachIndexed { i, row ->
        val month = YearMonth.from(row.day)
        if (rows.getOrNull(i + 1)?.let { YearMonth.from(it.day) } == month) return@forEachIndexed

        val part = 1f - i / rows.lastIndex.coerceAtLeast(1).toFloat()
        if (isEmpty() || last().second - part >= gap) add(month to part)
    }
}

fun List<StreamRow>.messageNamed(fileName: String): StreamRow.Message? =
    firstNotNullOfOrNull { row -> (row as? StreamRow.Message)?.takeIf { it.entry.fileName == fileName } }

/** The entry [fileName] and all that is linked to it. */
fun List<StreamRow>.linkedTo(fileName: String): List<StreamRow> {
    val names = messageNamed(fileName)?.linked.orEmpty() + fileName

    return rowsOf(filterIsInstance<StreamRow.Message>().filter { it.entry.fileName in names })
}
