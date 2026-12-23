package io.github.leonhardweiler.diffusion.data.index

import java.util.Locale

/** What was recognised in the files, and when they were changed last, by path. */
typealias Recognised = Map<String, Pair<Long, String>>

fun withRecognised(entries: List<Entry>, recognised: Recognised): List<Entry> {
    fun Entry.known() = recognised[relativePath]?.let { copy(recognised = it.second) } ?: this

    return entries.map { entry ->
        val known = entry.known()
        if (known.files.isEmpty()) known else known.copy(files = known.files.map { it.known() })
    }
}

/** The newest one that can hold text and was not looked at since it was changed. */
fun nextToRecognise(files: Collection<NoteHeader>, recognised: Recognised, skipped: Set<String>): NoteHeader? = files
    .filter { isPhoto(it.fileName) || isRecording(it.fileName) }
    .filter { recognised[it.relativePath]?.first != it.lastModifiedTimeMillis && it.relativePath !in skipped }
    .maxByOrNull { (writtenIn(it.fileName) ?: writtenAt(it.lastModifiedTimeMillis)).at }

/** The one of [available] that fits [wanted] best, another country rather than another language. */
fun speechLanguage(wanted: Locale, available: List<String>): String? =
    available.find { it.equals(wanted.toLanguageTag(), ignoreCase = true) }
        ?: available.find { Locale.forLanguageTag(it).language == wanted.language }
