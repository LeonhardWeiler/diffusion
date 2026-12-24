package io.github.leonhardweiler.diffusion

import io.github.leonhardweiler.diffusion.ui.screen.app.stream.restOf
import org.junit.Assert.assertEquals
import org.junit.Test

class SwipeTest {

    private fun rest(from: Float, offset: Float, velocity: Float = 0f) = restOf(from, offset, velocity, start = 200f, end = 100f)

    @Test
    fun `a swipe opens the side it uncovered far enough`() {
        assertEquals(0f, rest(from = 0f, offset = -80f))
        assertEquals(-200f, rest(from = 0f, offset = -90f))
        assertEquals(100f, rest(from = 0f, offset = 50f))
    }

    @Test
    fun `a flick opens early and one back closes`() {
        assertEquals(-200f, rest(from = 0f, offset = -30f, velocity = -2000f))
        assertEquals(0f, rest(from = 0f, offset = -90f, velocity = 2000f))
        assertEquals(0f, rest(from = 0f, offset = -30f, velocity = 4000f))
    }

    @Test
    fun `an open row stays open until it is pushed back far enough`() {
        assertEquals(-200f, rest(from = -200f, offset = -150f))
        assertEquals(0f, rest(from = -200f, offset = -100f))
        assertEquals(100f, rest(from = 100f, offset = 180f))
        assertEquals(0f, rest(from = 100f, offset = 50f))
    }
}
