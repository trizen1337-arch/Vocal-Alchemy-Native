package org.paw.app.listener

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hard cases: whatever comes in, nothing is thrown, and what came of it is said in a word. */
class SongMeasureTest {
    private val rate = SongFacts.RATE
    private class Got(val json: String?, val why: String?) { val rows get() = json?.substringAfter("\"rows\":[[", "")?.split("],[")?.filter { it.isNotEmpty() }?.size ?: 0 }

    /** [seconds] of whatever [at] says for a moment (seconds, right side?), made piece by piece so that a long one needs no memory. */
    private fun hear(seconds: Double, m: SongMeasure = SongMeasure { 0.0 }, piece: Int = 12_000, at: (Double, Boolean) -> Float): Got {
        val all = (seconds * rate).toInt(); val buf = FloatArray(piece * 2); var from = 0
        while (from < all) {
            val n = minOf(piece, all - from)
            for (i in 0 until n) { val t = (from + i).toDouble() / rate; buf[2 * i] = at(t, false); buf[2 * i + 1] = at(t, true) }
            m.add(buf, n); from += n
        }
        return Got(m.finish(), m.why)
    }
    private fun tone(t: Double, hz: Double = 220.0, high: Double = 0.3) = (high * sin(2 * PI * hz * t)).toFloat()

    @Test fun `an ordinary song`() { val g = hear(30.0) { t, _ -> tone(t) }; assertNull(g.why); assertEquals(30, g.rows) }

    @Test fun `too short, or silent, is no failure and has a word`() {
        for (s in listOf(0.0, 0.05, 1.0, 4.9)) hear(s) { t, _ -> tone(t) }.let { assertNull(it.json); assertEquals(SongMeasure.SHORT, it.why) }
        assertNull(hear(5.0) { t, _ -> tone(t) }.why)
        hear(60.0) { _, _ -> 0f }.let { assertNull(it.json); assertEquals(SongMeasure.SILENT, it.why) }
        hear(60.0) { t, _ -> tone(t, high = 1e-5) }.let { assertEquals(SongMeasure.SILENT, it.why) }
    }

    @Test fun `the longest song there may be`() {
        // Fifteen minutes. A tone every sample of which is cheap to make.
        val wave = FloatArray(480) { tone(it.toDouble() / rate, 100.0) }
        val m = SongMeasure { 0.0 }; val buf = FloatArray(96_000) { wave[(it / 2) % 480] }
        repeat(15 * 60) { m.add(buf.copyOf(), 48_000) }
        val g = Got(m.finish(), m.why)
        assertNull(g.why); assertEquals(900, g.rows); assertTrue("${g.json!!.length}", g.json.length < 40_000)
    }

    @Test fun `a long quiet way in, and silence in the middle`() {
        val g = hear(90.0) { t, _ -> if (t < 45) tone(t, high = 0.002) else if (t in 60.0..63.0) 0f else tone(t) }
        assertNull(g.why); assertEquals(90, g.rows)
    }

    @Test fun `one side, both the same, and against each other`() {
        for (f in listOf<(Double, Boolean) -> Float>({ t, r -> if (r) 0f else tone(t) }, { t, _ -> tone(t) }, { t, r -> if (r) -tone(t) else tone(t) })) hear(12.0, at = f).let { assertNull(it.why); assertEquals(12, it.rows) }
    }

    @Test fun `cut off all the way keeps next to nothing in memory and still finds it`() {
        val g = hear(60.0) { t, _ -> (sin(2 * PI * 900.0 * t) * 20).toFloat().coerceIn(-0.98f, 0.98f) }
        assertNull(g.why); assertEquals(60, g.json!!.substringAfter("\"clipped\":[").substringBefore("]").split(",").size)
    }

    @Test fun `samples that are no sound`() {
        // A few in a file: they are made silent and the rest is measured.
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 1e30f)) hear(20.0) { t, _ -> if (t * 10 % 50 < 0.01) bad else tone(t) }.let { assertNull("$bad", it.why); assertEquals(20, it.rows); assertFalse("NaN" in it.json!!) }
        // Many: that is no song, and it is said.
        hear(20.0) { t, _ -> if (t % 1 < 0.3) Float.NaN else tone(t) }.let { assertNull(it.json); assertEquals(SongMeasure.DAMAGED, it.why) }
    }

    @Test fun `noise from a file that isn't what it says`() {
        val dice = java.util.Random(3); val g = hear(20.0) { _, _ -> dice.nextFloat() * 2 - 1 }
        assertNull(g.why); assertEquals(20, g.rows)
    }

    @Test fun `it gives up when it takes too long, and stays quiet after that`() {
        var now = 0.0
        val g = hear(60.0, SongMeasure(1_000.0) { now += 30.0; now }) { t, _ -> tone(t) }
        assertNull(g.json); assertEquals(SongMeasure.TIME, g.why)
    }

    @Test fun `no memory, or anything else that goes wrong inside, never gets out`() {
        for ((e, why) in listOf(OutOfMemoryError("Failed to allocate 32 bytes") to SongMeasure.MEMORY, IllegalStateException("x") to SongMeasure.CODE)) {
            var n = 0
            val g = hear(20.0, SongMeasure { if (++n == 9) throw e; 0.0 }) { t, _ -> tone(t) }
            assertNull(g.json); assertEquals(why, g.why)
        }
    }

    @Test fun `a clock that really runs out, and memory that really does`() {
        hear(20.0, SongMeasure(0.0) { System.nanoTime() / 1e6 }) { t, _ -> tone(t) }.let { assertNull(it.json); assertEquals(SongMeasure.TIME, it.why) }
        // The machine's own error, not one made up here.
        var n = 0; val hog = ArrayList<LongArray>()
        val g = try { hear(20.0, SongMeasure { if (++n == 9) while (true) hog += LongArray(Int.MAX_VALUE - 8); 0.0 }) { t, _ -> tone(t) } } finally { hog.clear() }
        assertNull(g.json); assertEquals(SongMeasure.MEMORY, g.why)
    }

    @Test fun `asked twice it says nothing twice`() { val m = SongMeasure { 0.0 }; assertNull(m.finish()); assertNull(m.finish()); assertNotNull(m.why) }
}
