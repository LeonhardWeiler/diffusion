package io.github.leonhardweiler.diffusion.data.index

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Without a [time] it is due some time that day. */
data class Due(val day: LocalDate, val time: LocalTime? = null) : Comparable<Due> {
    override fun compareTo(other: Due) =
        compareValuesBy(this, other, { it.day }, { it.time ?: LocalTime.MAX })

    fun isOver(now: LocalDateTime) =
        if (time == null) day < now.toLocalDate() else day.atTime(time) < now
}

data class Task(val isDone: Boolean = false, val due: Due? = null)

sealed interface Overdue {
    data class Days(val count: Int) : Overdue
    data class Hours(val count: Int) : Overdue
}

fun overdue(due: Due, now: LocalDateTime): Overdue? {
    if (!due.isOver(now)) return null
    val time = due.time ?: return Overdue.Days(ChronoUnit.DAYS.between(due.day, now.toLocalDate()).toInt())

    val hours = ChronoUnit.HOURS.between(due.day.atTime(time), now).toInt()
    return if (hours < 24) Overdue.Hours(hours) else Overdue.Days(hours / 24)
}

/** The open tasks of [rows], the most urgent one first. */
fun openTasksOf(rows: List<StreamRow>): List<StreamRow.Message> = rows
    .filterIsInstance<StreamRow.Message>()
    .filter { it.entry.task?.isDone == false }
    .sortedWith(compareBy(nullsLast()) { it.entry.task?.due })

private const val FENCE = "---"
private const val OPEN = "task: open"
private const val DONE = "task: done"
private const val DUE = "due: "

private val headLine = Regex("""[\w-]+:.*|[ \t#-].*|""")
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

private fun parseDue(text: String): Due? = try {
    val (day, time) = text.trim().split(' ', limit = 2) + listOf("")
    Due(LocalDate.parse(day), if (time.isEmpty()) null else LocalTime.parse(time, timeFormat))
} catch (_: DateTimeException) {
    null
}

private fun isOurs(line: String) =
    line == OPEN || line == DONE || line.startsWith(DUE) && parseDue(line.removePrefix(DUE)) != null

private fun taskIn(head: List<String>): Task? {
    if (OPEN !in head && DONE !in head) return null

    return Task(
        isDone = DONE in head,
        due = head.firstNotNullOfOrNull { if (it.startsWith(DUE)) parseDue(it.removePrefix(DUE)) else null },
    )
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

fun taskOf(text: String): Task? = taskIn(headOf(text).first)

/** [text] as (head, body). The head is empty if it holds anything but the task, so nothing unknown gets hidden. */
fun splitHead(text: String): Pair<String, String> {
    val (lines, body) = headOf(text)

    return if (taskIn(lines) != null && lines.all(::isOurs)) text.dropLast(body.length) to body
    else "" to text
}

fun withTask(text: String, task: Task?): String {
    val (head, body) = headOf(text)

    val lines = head.filterNot { it.startsWith("task:") || it.startsWith("due:") } + listOfNotNull(
        task?.let { if (it.isDone) DONE else OPEN },
        task?.due?.let { due -> DUE + listOfNotNull(due.day, due.time?.let(timeFormat::format)).joinToString(" ") },
    )

    return if (lines.isEmpty()) body
    else (listOf(FENCE) + lines + FENCE).joinToString("\n", postfix = "\n") + body
}

/** One text out of several. It is a task if one of them was. */
fun joined(texts: List<String>): String = withTask(
    texts.map { splitHead(it).second }.filter { it.isNotBlank() }.joinToString("\n\n"),
    texts.firstNotNullOfOrNull(::taskOf),
)

private const val SEARCHED_CHARS = 2_000

private val dayNames: Map<String, (LocalDate) -> LocalDate> = buildMap {
    listOf("heute", "today").forEach { put(it) { today -> today } }
    listOf("morgen", "tomorrow").forEach { put(it) { today -> today.plusDays(1) } }
    put("übermorgen") { today -> today.plusDays(2) }

    listOf(
        listOf("montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag", "sonntag"),
        listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"),
    ).forEach { week ->
        week.forEachIndexed { i, name ->
            put(name) { today -> today.with(TemporalAdjusters.next(DayOfWeek.of(i + 1))) }
        }
    }
}

private val dayName = Regex("""(?<!\p{L})(?:${dayNames.keys.joinToString("|")})(?!\p{L})""")
private val dayAndMonth = Regex("""(?<![\d.])(\d{1,2})\.(\d{1,2})\.(\d{4}|\d{2})?(?!\d)""")
private val isoDay = Regex("""(?<![\d-])\d{4}-\d{2}-\d{2}(?![\d-])""")

private val times = listOf(
    Regex("""(?<![\d.:])(\d{1,2})(?:[:.](\d{2}))?\s*uhr(?!\p{L})"""),
    // "3 am Freitag" is german
    Regex("""(?<![\d.:])(\d{1,2})(?::(\d{2}))?(am|\s?pm)(?!\p{L})"""),
    Regex("""(?<![\d.:])(\d{1,2}):(\d{2})(?![\d:])"""),
)

private fun dayIn(text: String, today: LocalDate): LocalDate? = listOfNotNull(
    dayName.find(text)?.let { it to dayNames.getValue(it.value)(today) },
    isoDay.find(text)?.let { match -> parseDue(match.value)?.let { match to it.day } },
    dayAndMonth.find(text)?.let { match ->
        val (day, month, year) = match.destructured

        try {
            val date = LocalDate.of(
                if (year.isEmpty()) today.year else year.toInt() % 100 + today.year / 100 * 100,
                month.toInt(),
                day.toInt(),
            )
            match to if (year.isEmpty() && date < today) date.plusYears(1) else date
        } catch (_: DateTimeException) {
            null
        }
    },
).minByOrNull { (match, _) -> match.range.first }?.second

private fun timeIn(text: String): LocalTime? {
    val match = times.firstNotNullOfOrNull { it.find(text) } ?: return null
    val (hour, minute) = match.destructured
    val half = match.groupValues.getOrNull(3)?.trim()

    return try {
        LocalTime.of(
            if (half.isNullOrEmpty()) hour.toInt() else hour.toInt() % 12 + (if (half == "pm") 12 else 0),
            minute.ifEmpty { "0" }.toInt(),
        )
    } catch (_: DateTimeException) {
        null
    }
}

/** The day or time that [text] names, if it is still to come. */
fun dueIn(text: CharSequence, now: LocalDateTime): Due? {
    val searched = text.take(SEARCHED_CHARS).toString().lowercase()
    val today = now.toLocalDate()

    val day = dayIn(searched, today)
    val time = timeIn(searched)

    val due = when {
        day != null -> Due(day, time)
        time == null -> return null
        else -> Due(if (time > now.toLocalTime()) today else today.plusDays(1), time)
    }
    return due.takeUnless { it.isOver(now) }
}

/** The day or time that [after] names, if [before] did not name the same. */
fun newDueIn(before: CharSequence, after: CharSequence, now: LocalDateTime): Due? =
    dueIn(after, now)?.takeIf { it != dueIn(before, now) }
