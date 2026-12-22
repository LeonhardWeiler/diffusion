package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.data.index.Entry
import io.github.leonhardweiler.diffusion.data.index.entryOf
import io.github.leonhardweiler.diffusion.data.index.merged
import io.github.leonhardweiler.diffusion.data.index.repointed
import io.github.leonhardweiler.diffusion.data.index.writtenIn
import io.github.leonhardweiler.diffusion.ui.model.NoteHeader
import kotlin.test.Test
import kotlin.test.assertEquals

class MergeTest {
    private fun entry(name: String, file: String): Entry =
        entryOf(NoteHeader(name, 0, 0, name), writtenIn("2026-12-22")!!, file)

    private fun merge(vararg files: Pair<String, String>, others: List<Entry> = emptyList()) = merged(
        files.map { (name, file) -> entry(name, file) to file },
        others.associateBy { it.fileName }::get,
    )

    @Test
    fun texts_follow_each_other_and_a_name_that_says_something_is_kept() = assertEquals(
        "first\n\n# shopping\n\nmilk\n\n# Own\n\nbread",
        merge("2026-12-22 10.00.00.md" to "first\n", "shopping.md" to "milk", "2026-12-22 11.00.00.md" to "", "b.md" to "# Own\n\nbread"),
    )

    @Test
    fun the_name_of_the_file_that_stays_is_not_repeated() =
        assertEquals("milk\n\nbread", merge("shopping.md" to "milk", "2026-12-22.md" to "bread"))

    @Test
    fun it_is_open_until_all_of_it_is_done() {
        fun task(head: String) = "---\n$head\n---\nx"
        val names = listOf("2026-12-22 1.md", "2026-12-22 2.md", "2026-12-22 3.md")

        mapOf(
            listOf("x", task("task: open\ndue: 2026-12-24"), task("task: open\ndue: 2026-12-23")) to
                    "---\ntask: open\ndue: 2026-12-23\n---\n",
            listOf(task("task: done"), task("task: open")) to "---\ntask: open\n---\n",
            listOf(task("task: done"), task("task: done")) to "---\ntask: done\n---\n",
            listOf(task("task: done"), "x") to "",
        ).forEach { (files, head) ->
            val result = merge(*names.zip(files).toTypedArray())
            assertEquals(head, result.substringBefore("x"), "$files")
        }
    }

    @Test
    fun a_reply_among_them_ends_and_further_ones_become_links() = assertEquals(
        "---\nre: far.md\n---\na\n\nb\n\nd\n\n[[other.md|other]]\nc",
        merge(
            "2026-12-22 10.00.00.md" to "a",
            "2026-12-22 11.00.00.md" to "---\nre: far.md\n---\nb",
            "2026-12-22 11.30.00.md" to "---\nre: 2026-12-22 10.00.00.md\n---\nd",
            "2026-12-22 12.00.00.md" to "---\nre: other.md\n---\nc",
            others = listOf(entry("other.md", "text")),
        ),
    )

    @Test
    fun the_files_of_all_belong_to_it() = assertEquals(
        "---\nfiles: a.jpg, b.jpg, c.pdf\n---\na\n\nb",
        merge(
            "2026-12-22 10.00.00.md" to "---\nfiles: a.jpg, b.jpg\n---\na",
            "2026-12-22 11.00.00.md" to "---\nfiles: b.jpg, c.pdf\n---\nb",
        ),
    )

    @Test
    fun a_head_of_another_app_stays() = assertEquals(
        "---\ntitle: x\ntask: open\n---\na\n\nb",
        merge("2026-12-22 10.00.00.md" to "---\ntitle: x\n---\na", "2026-12-22 11.00.00.md" to "---\ntask: open\n---\nb"),
    )

    @Test
    fun links_lead_to_what_was_merged() {
        val names = mapOf("b.md" to "a.md", "c.md" to "a.md")

        mapOf(
            "see [[b.md|B]], [[c.md|C]] and [[d.md|D]]" to "see [[a.md|B]], [[a.md|C]] and [[d.md|D]]",
            "---\nre: c.md\n---\n[[b.md|B]]" to "---\nre: a.md\n---\n[[a.md|B]]",
            "---\nre: d.md\n---\nb.md" to "---\nre: d.md\n---\nb.md",
        ).forEach { (text, moved) -> assertEquals(moved, repointed(text, names)) }
    }
}
