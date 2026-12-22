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
    val searched = withoutRefs(text.take(SEARCHED_CHARS).toString()).lowercase()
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

/** What [entry] becomes as a task: due when its text says, unless that is over. */
fun taskFrom(entry: Entry, now: LocalDateTime) = Task(
    due = dueIn(listOfNotNull(entry.title, entry.ownText).joinToString("\n"), entry.written.at)
        ?.takeUnless { it.isOver(now) },
)

/** The day or time that [after] names, if [before] did not name the same. */
fun newDueIn(before: CharSequence, after: CharSequence, now: LocalDateTime): Due? =
    dueIn(after, now)?.takeIf { it != dueIn(before, now) }
