package org.paw.app.model

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What was played with nothing running, made into a pattern. */
class JamTest {
    private val rnd = java.util.Random(7)
    /** [steps] sixteenths at [bpm], by hands that are off by [ms]. */
    private fun played(bpm: Double, steps: List<Pair<Int, Int>>, ms: Double = 0.0) =
        steps.map { (what, step) -> Struck(what, 100, 5_000 + step * 15_000 / bpm + rnd.nextGaussian() * ms) }

    // kick 1, snare 2, hat 3
    private val boomBap = listOf(0, 7, 10).map { 1 to it } + listOf(4, 12).map { 2 to it } + (0 until 16 step 2).map { 3 to it }
    private val trap = listOf(0, 6, 11).map { 1 to it } + listOf(8).map { 2 to it } + (0 until 16).map { 3 to it }
    private val bare = listOf(0, 8).map { 1 to it } + listOf(4, 12).map { 2 to it }
    private fun twice(p: List<Pair<Int, Int>>) = p + p.map { it.first to it.second + 16 }

    @Test
    fun theSpeedIsHeardFromTheHands() {
        var wrong = 0; var all = 0
        for (beat in listOf(boomBap, trap, twice(boomBap), twice(bare))) for (bpm in listOf(76.0, 84.0, 90.0, 97.0, 108.0, 120.0, 132.0, 142.0)) repeat(6) {
            val heard = tempoPlayed(played(bpm, beat, 9.0).map { it.on })
            all++
            if (heard == null || abs(heard - bpm) / bpm > 0.02) { wrong++; if (System.getenv("SAY") != null) println("${beat.size} at $bpm: $heard") }
        }
        assertTrue("$wrong of $all", wrong <= all / 12)
        assertNull("too little", tempoPlayed(listOf(0.0, 500.0, 1000.0)))
        assertNull("no beat in it", tempoPlayed(listOf(0.0, 310.0, 470.0, 1010.0, 1130.0, 1690.0, 2210.0, 2290.0)))
    }

    @Test
    fun itComesOutAsItWasMeant() {
        for ((beat, bars) in listOf(boomBap to 1, trap to 1, twice(boomBap) to 2)) {
            val hits = played(92.0, beat, 8.0)
            val laid = layDown(hits, tempoPlayed(hits.map { it.on })!!, Pattern(1, "p"), tidy = true)
            assertEquals(bars, laid.bars)
            assertEquals(beat.map { it.first to it.second * 240 }.toSet(), laid.at.map { it.first.what to it.second }.toSet())
        }
        // The "one" it ends on is where the loop begins.
        val ended = played(100.0, bare + (1 to 16))
        layDown(ended, 100f, Pattern(1, "p"), tidy = true).let { assertEquals(1, it.bars); assertEquals(4, it.at.size) }
        // Three bars go round as four, and of twelve the last eight are kept.
        assertEquals(4, layDown(played(100.0, listOf(1 to 0, 1 to 40)), 100f, Pattern(1, "p"), true).bars)
        layDown(played(100.0, (0 until 12).map { 1 to it * 16 + 2 }), 100f, Pattern(1, "p"), true).let { assertEquals(8, it.bars); assertEquals(8, it.at.size) }
        // As played, when it isn't to be tidied.
        val loose = layDown(listOf(Struck(1, 100, 0.0), Struck(2, 100, 640.0)), 100f, Pattern(1, "p"), tidy = false)
        assertTrue("${loose.at.map { it.second }}", loose.at[1].second % 240 != 0)
        assertEquals(1, layDown(played(80.0, listOf(1 to 0)), 80f, Pattern(1, "p"), true).bars)
    }
}
