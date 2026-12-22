package io.github.leonhardweiler.diffusion.data.index

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private const val FENCE = "---"
private const val OPEN = "task: open"
private const val DONE = "task: done"
private const val DUE = "due: "
private const val REPLY = "re: "
private const val FILES = "files: "

private val headLine = Regex("""[\w-]+:.*|[ \t#-].*|""")

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

fun parseDue(text: String): Due? = try {
    val (day, time) = text.trim().split(' ', limit = 2) + listOf("")
    Due(LocalDate.parse(day), if (time.isEmpty()) null else LocalTime.parse(time, timeFormat))
} catch (_: DateTimeException) {
    null
}

fun textOf(due: Due): String =
    listOfNotNull(due.day, due.time?.let(timeFormat::format)).joinToString(" ")

private fun dueOf(head: List<String>): Due? =
    head.firstNotNullOfOrNull { if (it.startsWith(DUE)) parseDue(it.removePrefix(DUE)) else null }

private fun taskIn(head: List<String>): Task? =
    if (OPEN in head || DONE in head) Task(isDone = DONE in head, due = dueOf(head)) else null

private fun replyIn(head: List<String>): String? =
    head.find { it.startsWith(REPLY) }?.removePrefix(REPLY)?.trim()?.ifEmpty { null }

private fun filesIn(head: List<String>): List<String> =
    head.find { it.startsWith(FILES) }?.removePrefix(FILES).orEmpty()
        .split(',').map { it.trim() }.filter { it.isNotEmpty() }

private fun isOurs(head: List<String>): Boolean {
    val hasTask = taskIn(head) != null

    return (hasTask || replyIn(head) != null || filesIn(head).isNotEmpty()) && head.all { line ->
        line == OPEN || line == DONE || line.startsWith(REPLY) || line.startsWith(FILES) ||
                hasTask && line.startsWith(DUE) && parseDue(line.removePrefix(DUE)) != null
    }
}

/** The lines between the fences at the start of [text], and what comes after. */
private fun headOf(text: String): Pair<List<String>, String> {
    val none = emptyList<String>() to text
    val lines = mutableListOf<String>()
    var start = 0

    while (start < text.length) {
        val end = text.indexOf('\n', start).let { if (it == -1) text.length else it }
        val line = text.substring(start, end).trimEnd()
        val isFence = line == FENCE

        when {
            start == 0 -> if (!isFence) return none
            isFence -> return if (lines.isEmpty()) none else lines to text.drop(end + 1)
            headLine.matches(line) -> lines += line
            else -> return none
        }
        start = end + 1
    }

    return none
}

private fun withHead(head: List<String>, body: String): String =
    if (head.isEmpty()) body
    else (listOf(FENCE) + head + FENCE).joinToString("\n", postfix = "\n") + body

fun taskOf(text: String): Task? = taskIn(headOf(text).first)

/** The file name of the entry that [text] belongs to. */
fun replyOf(text: String): String? = replyIn(headOf(text).first)

/** The names of the files that belong to [text]. */
fun filesOf(text: String): List<String> = filesIn(headOf(text).first)

/** Whether [start], the start of a longer file, may end within a head. */
fun endsInHead(start: String): Boolean = start.startsWith(FENCE) && headOf(start).first.isEmpty()

/** [text] as (head, body). The head is empty if it holds a line the app does not know, so nothing gets hidden. */
fun splitHead(text: String): Pair<String, String> {
    val (lines, body) = headOf(text)

    return if (isOurs(lines)) text.dropLast(body.length) to body else "" to text
}

fun withTask(text: String, task: Task?): String {
    val (head, body) = headOf(text)

    return withHead(
        head.filterNot { it.startsWith("task:") || it.startsWith("due:") } + listOfNotNull(
            task?.let { if (it.isDone) DONE else OPEN },
            task?.due?.let { DUE + textOf(it) },
        ),
        body,
    )
}

fun withReply(text: String, fileName: String?): String {
    val (head, body) = headOf(text)

    return withHead(head.filterNot { it.startsWith("re:") } + listOfNotNull(fileName?.let { REPLY + it }), body)
}

fun withFiles(text: String, fileNames: List<String>): String {
    val (head, body) = headOf(text)
    val line = if (fileNames.isEmpty()) null else FILES + fileNames.joinToString(", ")

    return withHead(head.filterNot { it.startsWith("files:") } + listOfNotNull(line), body)
}

/** One text out of several. It is a task or a reply if one of them was. */
fun joined(texts: List<String>): String = withReply(
    withTask(
        texts.map { splitHead(it).second }.filter { it.isNotBlank() }.joinToString("\n\n"),
        texts.firstNotNullOfOrNull(::taskOf),
    ),
    texts.firstNotNullOfOrNull(::replyOf),
)
