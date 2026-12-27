package org.paw.app.model

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CypherTest {
    private val step = 256

    /** The loudness of a beat at [bpm], with drums that are never quite the same twice. */
    private fun beat(bpm: Double, bars: Int, seed: Int = 4): Pair<FloatArray, Long> {
        val rnd = Random(seed)
        val frames = (bars * 240.0 / bpm * SAMPLE_RATE).roundToLong()
        val out = FloatArray((frames / step).toInt() + 1) { 0.01f + 0.01f * rnd.nextFloat() }
        val where = listOf(0.0 to 1f, 2.5 to 0.7f, 4.0 to 0.9f, 7.0 to 0.35f, 10.0 to 0.8f, 11.5 to 0.4f, 12.0 to 0.9f, 15.0 to 0.3f)
        for (b in 0 until bars) for ((at, loud) in where) {
            val f = ((b * 16 + at) * 15.0 / bpm * SAMPLE_RATE / step).roundToInt()
            for (k in 0..12) if (f + k < out.size) out[f + k] += loud * (0.85f + 0.3f * rnd.nextFloat()) * Math.exp(-k / 4.0).toFloat()
        }
        return out to frames
    }
    private fun plan(bpm: Float, intro: Int, bars: Int) = CypherPlan("y", "Friday", bpm, intro, bars)

    @Test fun `a tempo that is written a little off is put right by the beat itself`() {
        for ((real, written) in listOf(90.4 to 90f, 87.0 to 87f, 143.35 to 143f, 74.6 to 75f)) for (bars in listOf(8, 16)) {
            val (shape, frames) = beat(real, 44)
            val loop = findCypherLoop(plan(written, 4, bars), shape, step, frames)
            val exact = bars * 240.0 / real * SAMPLE_RATE
            assertTrue("$real as $written, $bars bars: off by ${(loop.length - exact) / 48} ms", abs(loop.length - exact) < 144)
            assertTrue(abs(loop.start - exact / bars * 4) < 100)
        }
    }

    @Test fun `with nothing to hold it against, the written tempo stands, inside the beat`() {
        val (shape, frames) = beat(90.0, 20)
        val loop = findCypherLoop(plan(90f, 4, 16), shape, step, frames)
        assertEquals((16 * 240.0 / 90 * SAMPLE_RATE).roundToLong(), loop.length)
        assertTrue(loop.start + loop.length <= frames)
        val quiet = findCypherLoop(plan(90f, 0, 8), FloatArray(20_000), step, 20_000L * step)
        assertEquals(8 * 128_000L, quiet.length)
    }

    @Test fun `a verse comes in over the end of the stretch and goes out over its beginning`() {
        val loop = CypherLoop(400_000, 1_024_000, 8)
        val c = loop.under("audio/b.wav", 7)
        assertEquals(listOf(0L, 256_000L, 1_280_000L), c.map { it.start })
        assertEquals(listOf(400_000L + 768_000, 400_000L, 400_000L), c.map { it.srcStart })
        assertEquals(loop.verse, c.last().end)
        assertEquals(90f, loop.bpm, 0.001f)
        // Four bars have no more than four around them.
        assertEquals(256_000L, CypherLoop(0, 512_000, 4).around)
    }

    @Test fun `every verse lands on its own time round, in the order of the host`() {
        val loop = CypherLoop(512_000, 1_024_000, 8)
        val verses = listOf("Ann", "Bob", "Cat").map { CypherVerse(it, "audio/$it.wav", loop.verse) }
        val s = Song("Round").asCypher("audio/b.wav", loop, verses, 9_000_000)
        assertEquals(listOf("Beat", "Ann", "Bob", "Cat"), s.tracks.map { it.name })
        val beat = s.tracks[0].clips
        assertEquals(5, beat.size)
        assertEquals(0L, beat[0].srcStart)
        for (i in 1 until beat.size) assertEquals("the beat goes on without a gap", beat[i - 1].end, beat[i].start)
        // The first bar of a verse falls on the first bar of the stretch.
        for (i in 0..2) { val v = s.tracks[i + 1].clips.single(); assertEquals(beat[i + 1].start, v.start - v.srcStart + loop.around) }
        assertEquals(loop.start + loop.length, beat.last().srcStart)
        assertEquals(s.tracks.flatMap { it.clips }.size, s.tracks.flatMap { it.clips }.map { it.id }.distinct().size)
        // Another order is only another order.
        val other = Song("Round").asCypher("audio/b.wav", loop, verses.reversed(), 9_000_000)
        assertEquals(s.tracks[1].clips.single().start, other.tracks[1].clips.single().start)
        assertEquals("audio/Cat.wav", other.tracks[1].clips.single().take)
    }

    @Test fun `a beat that starts with the stretch cuts the first lead-in and nothing else`() {
        val loop = CypherLoop(0, 1_024_000, 8)
        val s = Song("Round").asCypher("audio/b.wav", loop, listOf("Ann", "Bob").map { CypherVerse(it, "audio/$it.wav", loop.verse) }, 1_024_000)
        val (ann, bob) = s.tracks.drop(1).map { it.clips.single() }
        assertEquals(0L, ann.start); assertEquals(loop.around, ann.srcStart)
        assertEquals(loop.length - loop.around, bob.start); assertEquals(0L, bob.srcStart)
        // Nothing follows: it goes out on the stretch itself.
        assertEquals(0L, s.tracks[0].clips.last().srcStart)
    }
}
