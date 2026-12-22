package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.helper.joinedDraft
import io.github.leonhardweiler.diffusion.helper.sharedText
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedTest {
    @Test
    fun the_title_of_a_page_comes_before_its_link() {
        mapOf(
            ("A page" to "https://a.at") to "A page\nhttps://a.at",
            ("A page" to "A page https://a.at") to "A page https://a.at",
            (null to " https://a.at\n") to "https://a.at",
            ("A page" to null) to "",
        ).forEach { (shared, text) -> assertEquals(text, sharedText(shared.first, shared.second)) }
    }

    @Test
    fun what_was_being_written_stays_in_front() {
        assertEquals("draft\n\nshared", joinedDraft("draft\n", "shared"))
        assertEquals("shared", joinedDraft(" ", "shared"))
        assertEquals("draft", joinedDraft("draft", ""))
    }
}
