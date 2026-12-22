package io.github.leonhardweiler.diffusion.data.index

import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

/** Null for a reminder that is switched off. */
data class RemindAt(val onDayBefore: LocalTime?, val before: Duration?) {
    fun timesOf(due: Due): List<LocalDateTime> = listOfNotNull(
        onDayBefore?.let { due.day.minusDays(1).atTime(it) },
        before?.let { due.time?.let(due.day::atTime)?.minus(it) },
    )
}

/** An open task that is due. */
data class Reminder(val due: Due, val relativePath: String)

fun remindersIn(entries: List<Entry>): List<Reminder> = entries.mapNotNull { entry ->
    entry.task?.takeIf { !it.isDone }?.due?.let { Reminder(it, entry.relativePath) }
}

fun List<Reminder>.toText(): String = joinToString("\n") { "${textOf(it.due)}|${it.relativePath}" }

fun remindersOf(text: String): List<Reminder> = text.lines().mapNotNull { line ->
    parseDue(line.substringBefore('|'))?.let { Reminder(it, line.substringAfter('|')) }
}

/** What to remind of at [now], if that was last done at [since]. */
fun List<Reminder>.between(since: LocalDateTime, now: LocalDateTime, at: RemindAt): List<Reminder> =
    filter { (due) -> !due.isOver(now) && at.timesOf(due).any { it > since && it <= now } }

fun List<Reminder>.nextAfter(now: LocalDateTime, at: RemindAt): LocalDateTime? =
    flatMap { at.timesOf(it.due) }.filter { it > now }.minOrNull()
