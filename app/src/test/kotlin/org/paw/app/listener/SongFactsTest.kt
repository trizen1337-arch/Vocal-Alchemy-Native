package org.paw.app.listener

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongFactsTest {
    private val rate = SongFacts.RATE

    /** [seconds] of a tone, by [level] dB full scale at each moment, [right] against the left. */
    private fun tone(seconds: Double, hz: Double = 1000.0, right: Float = 1f, level: (Double) -> Double): FloatArray {
        val n = (seconds * rate).toInt()
        val out = FloatArray(n * 2)
        for (i in 0 until n) {
            val t = i.toDouble() / rate; val db = level(t)
            val x = if (db <= -200) 0f else (10.0.pow(db / 20) * sin(2 * PI * hz * t)).toFloat()
            out[2 * i] = x; out[2 * i + 1] = x * right
        }
        return out
    }
    private fun facts(x: FloatArray, piece: Int = 4096): Facts? {
        val f = SongFacts(); var at = 0; val all = x.size / 2
        while (at < all) { val n = minOf(piece, all - at); f.add(x, n, at); at += n }
        return f.finish()
    }

    @Test fun `loudness is that of the standard`() {
        // EBU Tech 3341, case 1: this tone reads -23 LUFS.
        assertEquals(-23.0, facts(tone(20.0) { -23.0 })!!.lufs, 0.1)
        // Case 3: 10 s at -36, 60 s at -23, 10 s at -36 is still -23.
        assertEquals(-23.0, facts(tone(80.0) { t -> if (t < 10 || t >= 70) -36.0 else -23.0 })!!.lufs, 0.1)
    }

    @Test fun `the size of the pieces makes no difference`() {
        val x = tone(8.0) { t -> -20.0 + t }
        assertEquals(facts(x, 4096), facts(x, 777))
    }

    @Test fun `silence before, between and after`() {
        val f = facts(tone(20.0) { t -> if (t < 2.5 || t in 8.0..11.0 || t >= 14.0) -300.0 else -18.0 })!!
        assertEquals(2.5, f.silentStart, 0.11)
        assertEquals(6.0, f.silentEnd, 0.11)
        assertEquals(1, f.gaps.size)
        assertEquals(8.0, f.gaps[0].first, 0.11); assertEquals(11.0, f.gaps[0].second, 0.11)
    }

    @Test fun `cut off tops are found, a deep clean bass is not taken for them`() {
        val hot = tone(10.0, hz = 100.0) { 6.0 }.also { x -> for (i in x.indices) x[i] = x[i].coerceIn(-0.9f, 0.9f) }
        assertTrue(facts(hot)!!.clipped.size >= 9)
        assertTrue(facts(tone(10.0, hz = 40.0) { -1.0 })!!.clipped.isEmpty())
        assertTrue(facts(tone(10.0, hz = 55.0) { -0.1 })!!.clipped.isEmpty())
    }

    @Test fun `cut off at the end, or faded`() {
        assertTrue(facts(tone(10.0) { -12.0 })!!.endDb > -1)
        assertTrue(facts(tone(10.0) { t -> -12.0 - maxOf(0.0, t - 7) * 25 })!!.endDb < -40)
    }

    @Test fun `the two sides`() {
        val even = facts(tone(10.0) { -12.0 })!!
        assertEquals(1.0, even.corr, 0.001); assertEquals(0.0, even.leftRight, 0.01)
        assertEquals(6.0, facts(tone(10.0, right = 0.5f) { -12.0 })!!.leftRight, 0.1)
        assertEquals(-1.0, facts(tone(10.0, right = -1f) { -12.0 })!!.corr, 0.001)
    }

    @Test fun `where the sound sits`() {
        for ((hz, band) in listOf(40.0 to 0, 90.0 to 1, 200.0 to 2, 1000.0 to 3, 3000.0 to 4, 7000.0 to 5, 13000.0 to 6)) {
            val b = facts(tone(6.0, hz = hz) { -12.0 })!!.bands
            assertEquals("$hz Hz", band, b.indices.maxByOrNull { b[it] })
            assertTrue(abs(b[band]) < 0.3)
        }
    }

    @Test fun `nothing to say about nothing`() {
        assertNull(facts(tone(3.0) { -12.0 }))
        assertNull(facts(tone(20.0) { -300.0 }))
        assertNull(SongFacts().finish())
    }
}
