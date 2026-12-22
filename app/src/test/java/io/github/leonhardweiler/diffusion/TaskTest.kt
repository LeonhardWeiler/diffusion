package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.data.index.Due
import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.Overdue
import io.github.leonhardweiler.diffusion.data.index.RemindAt
import io.github.leonhardweiler.diffusion.data.index.Reminder
import io.github.leonhardweiler.diffusion.data.index.StreamRow
import io.github.leonhardweiler.diffusion.data.index.Task
import io.github.leonhardweiler.diffusion.data.index.Written
import io.github.leonhardweiler.diffusion.data.index.between
import io.github.leonhardweiler.diffusion.data.index.dueIn
import io.github.leonhardweiler.diffusion.data.index.joined
import io.github.leonhardweiler.diffusion.data.index.newDueIn
import io.github.leonhardweiler.diffusion.data.index.nextAfter
import io.github.leonhardweiler.diffusion.data.index.openTasksOf
import io.github.leonhardweiler.diffusion.data.index.overdue
import io.github.leonhardweiler.diffusion.data.index.remindersOf
import io.github.leonhardweiler.diffusion.data.index.replyOf
import io.github.leonhardweiler.diffusion.data.index.splitHead
import io.github.leonhardweiler.diffusion.data.index.taskOf
import io.github.leonhardweiler.diffusion.data.index.toText
import io.github.leonhardweiler.diffusion.data.index.withReply
import io.github.leonhardweiler.diffusion.data.index.withTask
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class TaskTest {
    // a tuesday
    private val today = LocalDate.of(2026, 12, 22)
    private val noon = today.atTime(12, 0)

    private fun due(days: Long, time: String? = null) = Due(today.plusDays(days), time?.let(LocalTime::parse))

    @Test
    fun a_task_is_written_in_front_of_the_text_and_leaves_no_trace() {
        val tasks = listOf(Task(), Task(isDone = true), Task(due = due(1)), Task(isDone = true, due = due(1, "09:05")))
        val texts = listOf("", "milk", "# Title\n\ntext\n", "---\n\nafter a line", "---\ntags: [a]\n---\ntext", "---\n---\nx")

        texts.forEach { text ->
            tasks.forEach { task ->
                val written = withTask(text, task)

                assertEquals(task, taskOf(written), written)
                assertEquals(task.copy(due = null), taskOf(withTask(written, task.copy(due = null))), written)
                assertEquals(text, withTask(written, null))

                val reply = withReply(written, "2026-12-22 12.00.00 2.md")
                assertEquals("2026-12-22 12.00.00 2.md", replyOf(reply), reply)
                assertEquals(task, taskOf(reply), reply)
                assertEquals(replyOf(reply), replyOf(withTask(reply, null)), reply)
                assertEquals(written, withReply(reply, null))
            }
            assertEquals(null, taskOf(text))
            assertEquals(null, replyOf(text))
        }

        assertEquals("---\ntask: open\ndue: 2026-12-23 09:05\n---\nmilk", withTask("milk", Task(due = due(1, "09:05"))))
    }

    @Test
    fun only_a_head_that_the_app_understands_is_hidden() {
        mapOf(
            "---\ntask: open\n---\nmilk" to "milk",
            "---\r\ntask: done\r\ndue: 2026-12-23\r\n---\r\nmilk" to "milk",
            "---\ntask: open\n---" to "",
            "---\nre: a.md\n---\nmilk" to "milk",
            "---\ntask: open\nre: a.md\n---\nmilk" to "milk",
            "---\nre: a.md\nfiles: a.jpg, b.pdf\n---\nmilk" to "milk",
            "---\nfiles: ,\n---\nmilk" to null,
            "---\nre: a.md\ndue: 2026-12-23\n---\nmilk" to null,
            "---\nre:\n---\nmilk" to null,
            "---\ntask: open\ntags: [a]\n---\nmilk" to null,
            "---\ntask: maybe\n---\nmilk" to null,
            "---\ntask: open\ndue: 2026-02-30\n---\nmilk" to null,
            "---\ntask: open\ndue: 2026-12-23 at ten\n---\nmilk" to null,
            "---\ntask: open\nno end" to null,
            "---\n<<<<<<< ours\ntask: open\n---\nmilk" to null,
            "text\n---\ntask: open\n---\n" to null,
        ).forEach { (text, body) ->
            val (head, shown) = splitHead(text)

            assertEquals(body ?: text, shown)
            assertEquals(text, head + shown)
        }
    }

    @Test
    fun a_text_put_back_stays_a_task() {
        assertEquals("a\n\nb", joined(listOf("a", " ", "b")))
        assertEquals(withTask("a\n\nb", Task()), joined(listOf("a", withTask("b", Task()))))
        assertEquals(withReply("a\n\nb", "c.md"), joined(listOf("a", withReply("b", "c.md"))))
        assertEquals("", joined(listOf("")))
    }

    @Test
    fun a_text_names_when_it_is_due() {
        mapOf(
            "Referat morgen um 10 Uhr üben" to due(1, "10:00"),
            "Übermorgen Müll" to due(2),
            "call mum tomorrow 3pm" to due(1, "15:00"),
            "tomorrow 12am" to due(1, "00:00"),
            "heute noch" to due(0),
            "heute 18:30" to due(0, "18:30"),
            "um 18.30 Uhr" to due(0, "18:30"),
            "um 9:15" to due(1, "09:15"),
            "Dienstag" to due(7),
            "Kapitel 3 am Freitag" to due(3),
            "Zahnarzt 23.12. 8 Uhr" to due(1, "08:00"),
            "bis 1.1." to due(10),
            "bis 1.1.27" to due(10),
            "am 1.1.2027 oder morgen" to due(10),
            "2026-12-24" to due(2),
            "heute um 10:00" to null,
            "gestern, 21.12.2026" to null,
            "31.2. gibt es nicht" to null,
            "version 1.2.3.4" to null,
            "25:00" to null,
            "das Morgenbuch" to null,
            "10 Eier" to null,
            "" to null,
        ).forEach { (text, due) -> assertEquals(due, dueIn(text, noon), text) }
    }

    @Test
    fun only_another_date_in_the_text_counts_as_new() {
        assertEquals(null, newDueIn("Milch morgen", "Milch und Brot morgen", noon))
        assertEquals(null, newDueIn("Milch morgen", "Milch", noon))
        assertEquals(due(2), newDueIn("Milch morgen", "Milch übermorgen", noon))
        assertEquals(due(1), newDueIn("Milch", "Milch morgen", noon))
    }

    @Test
    fun a_task_says_how_long_it_is_overdue() {
        mapOf(
            due(0) to null,
            due(0, "12:00") to null,
            due(0, "11:30") to Overdue.Hours(0),
            due(-1, "13:00") to Overdue.Hours(23),
            due(-1, "12:00") to Overdue.Days(1),
            due(-2) to Overdue.Days(2),
        ).forEach { (due, late) -> assertEquals(late, overdue(due, noon), "$due") }
    }

    @Test
    fun the_most_urgent_open_task_comes_first() {
        fun row(name: String, task: Task?) = StreamRow.Message(
            Entry(name, Written(LocalDateTime.MIN, exact = true), title = null, text = "", isNote = true, task = task)
        )

        val rows = listOf(
            StreamRow.Day(today),
            row("whenever, newer", Task()),
            row("no task", null),
            row("today", Task(due = due(0))),
            row("whenever", Task()),
            row("today at 6", Task(due = due(0, "18:00"))),
            row("done", Task(isDone = true, due = due(-5))),
            row("late", Task(due = due(-1))),
        )

        assertEquals(
            listOf("late", "today at 6", "today", "whenever, newer", "whenever"),
            openTasksOf(rows).map { it.entry.relativePath },
        )
    }

    @Test
    fun a_task_is_remembered_with_its_folder() {
        val reminders = listOf(Reminder(due(0), "a.md"), Reminder(due(-1, "09:05"), "home/a | b.md"))

        assertEquals(reminders, remindersOf(reminders.toText()))
        assertEquals(emptyList(), remindersOf(""))
    }

    @Test
    fun a_task_reminds_the_day_before_and_the_hour_before() {
        val both = RemindAt(onDayBefore = LocalTime.of(18, 0), before = Duration.ofHours(1))
        val none = RemindAt(onDayBefore = null, before = null)
        fun reminds(due: Due, since: LocalDateTime, now: LocalDateTime, at: RemindAt = both) =
            listOf(Reminder(due, "a.md")).between(since, now, at).isNotEmpty()

        val six = today.atTime(18, 0)
        assertEquals(true, reminds(due(1), noon, six))
        assertEquals(false, reminds(due(1), six, six.plusHours(1)), "once")
        assertEquals(false, reminds(due(1), noon, six.minusMinutes(1)))
        assertEquals(false, reminds(due(1), noon, six, none))
        assertEquals(true, reminds(due(1), noon, today.plusDays(1).atTime(20, 0)), "late, but still that day")
        assertEquals(false, reminds(due(1), noon, today.plusDays(2).atTime(0, 0)), "too late")

        assertEquals(true, reminds(due(0, "14:00"), noon, today.atTime(13, 0)))
        assertEquals(true, reminds(due(0, "00:30"), noon.minusDays(1), today.minusDays(1).atTime(23, 30)))
        assertEquals(false, reminds(due(0, "14:00"), noon, today.atTime(14, 1)), "over")

        fun next(vararg dues: Due, at: RemindAt = both) = dues.map { Reminder(it, "a.md") }.nextAfter(noon, at)
        assertEquals(six, next(due(3), due(1, "09:00"), due(-1)))
        assertEquals(today.atTime(13, 0), next(due(1), due(0, "14:00")))
        assertEquals(today.plusDays(1).atTime(8, 0), next(due(1, "09:00"), at = both.copy(onDayBefore = null)))
        assertEquals(null, next(due(0), due(0, "12:30")))
        assertEquals(null, next(due(3), at = none))
    }
}
