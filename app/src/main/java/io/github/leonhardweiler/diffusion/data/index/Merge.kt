package io.github.leonhardweiler.diffusion.data.index

/** All that [file], the file of [entry], says to a reader, with its name if that is a title. */
fun fullText(entry: Entry, file: String): String {
    val text = splitHead(file).second.trim()
    val title = entry.title?.takeUnless { text.startsWith("# ") }?.let { "# $it" }

    return listOfNotNull(title, text.ifEmpty { null }).joinToString("\n\n")
}

/**
 * One file out of [parts], entries with their files, the first one being the one that stays.
 * It is an open task if one of them was. A file has 1 reply at most, so further ones become links in the text.
 */
fun merged(parts: List<Pair<Entry, String>>, named: (fileName: String) -> Entry?): String {
    val names = parts.mapTo(HashSet()) { (entry, _) -> entry.fileName }
    val replies = parts.map { (_, file) -> replyOf(file)?.takeIf { it !in names } }
    val reply = replies.firstNotNullOfOrNull { it }

    val texts = parts.mapIndexed { i, (entry, file) ->
        val link = replies[i]?.takeIf { it != reply && canBeLinked(it) }?.let(named)?.let(::refTo)
        val text = if (i == 0) splitHead(file).second.trim() else fullText(entry, file)

        listOfNotNull(link, text.ifEmpty { null }).joinToString("\n")
    }

    val tasks = parts.map { (_, file) -> taskOf(file) }
    val open = tasks.filter { it?.isDone == false }
    val task = when {
        open.isNotEmpty() -> Task(due = open.mapNotNull { it?.due }.minOrNull())
        null in tasks -> null
        else -> tasks.first()
    }

    return withFiles(
        withReply(withTask(texts.filter { it.isNotEmpty() }.joinToString("\n\n"), task), reply),
        parts.flatMap { (_, file) -> filesOf(file) }.distinct(),
    )
}

/** [text] with its reply and its links leading to the new file name of what they led to. */
fun repointed(text: String, newNames: Map<String, String>): String {
    val linked = refsIn(text).foldRight(text) { ref, rest ->
        val name = newNames[ref.fileName]?.takeIf(::canBeLinked)

        if (name == null) rest else rest.replaceRange(ref.range, "[[$name|${ref.label}]]")
    }

    return newNames[replyOf(text)]?.let { withReply(linked, it) } ?: linked
}
