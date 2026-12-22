package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.data.index.Note
import io.github.leonhardweiler.diffusion.data.index.NoteIndex
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals

class NoteIndexTest {
    @get:Rule
    val root = TemporaryFolder()

    @Test
    fun a_read_of_the_repository_is_counted_and_a_write_is_not() = runTest {
        root.newFile("a.md")
        val index = NoteIndex()

        index.rebuild(root.root.path)
        assertEquals(1, index.state.value.reads)

        index.putNote(Note(relativePath = "b.md", content = ""))
        assertEquals(1, index.state.value.reads)

        index.rebuild(root.root.path)
        assertEquals(2, index.state.value.reads)
        assertEquals(setOf("a.md"), index.state.value.notes.keys)
    }
}
