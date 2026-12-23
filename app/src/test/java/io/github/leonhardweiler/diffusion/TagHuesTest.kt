package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.data.repo.TagHues
import io.github.leonhardweiler.diffusion.data.repo.freeHue
import io.github.leonhardweiler.diffusion.data.repo.huesIn
import io.github.leonhardweiler.diffusion.data.repo.storedHues
import io.github.leonhardweiler.diffusion.data.repo.withHues
import kotlin.test.Test
import kotlin.test.assertEquals

class TagHuesTest {
    @Test
    fun new_tags_get_a_hue_of_their_own_and_known_ones_keep_theirs() {
        val known = mapOf("work" to TagHues[1], "gone" to TagHues[0])
        val hues = withHues(known, listOf("work", "b", "a"))

        assertEquals(known + mapOf("a" to TagHues[2], "b" to TagHues[3]), hues)
    }

    @Test
    fun the_least_used_hue_is_free_once_all_are_taken() {
        assertEquals(TagHues[2], freeHue(TagHues + TagHues.take(2)))
    }

    @Test
    fun hues_come_back_as_they_were_stored() {
        listOf(emptyMap(), mapOf("work" to 25, "two words/deeper" to 145)).forEach { assertEquals(it, huesIn(storedHues(it))) }
    }
}
