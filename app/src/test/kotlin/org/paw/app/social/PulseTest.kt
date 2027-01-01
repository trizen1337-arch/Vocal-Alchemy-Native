package org.paw.app.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseTest {
    @Test fun `the ring is the song's own shape`() {
        assertEquals(listOf(0f, 1f), ring("0000zzzz", 2).toList())
        // No shape, no story: the same all the way round.
        assertEquals(1, ring("", 64).toSet().size)
        assertEquals(64, ring("0123456789abcdefghijklmnopqrstuvwxyz", 64).size)
    }

    @Test fun `it fills clockwise and stays where the song is`() {
        assertEquals(listOf(1f, 1f, 0f, 0f), (0 until 4).map { lit(it, 4, 0.5f) })
        assertEquals(0.5f, lit(2, 4, 0.625f), 0.001f)
        assertTrue((0 until 64).all { lit(it, 64, 0f) == 0f } && (0 until 64).all { lit(it, 64, 1f) == 1f })
    }

    @Test fun `every reaction answers, and shortly`() {
        assertEquals(REACTIONS.map { it.first }.toSet() + "like", ANSWERS.keys)
        for ((kind, a) in ANSWERS) assertTrue(kind, a.ms in 200..450)
    }
}
