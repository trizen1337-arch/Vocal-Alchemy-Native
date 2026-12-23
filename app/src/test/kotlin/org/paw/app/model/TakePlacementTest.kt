package org.paw.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The loop is [2 s, 4 s) at 48 kHz throughout; latency 1000 frames.
class TakePlacementTest {
    private val ls = 96_000L
    private val le = 192_000L
    private val loop = le - ls
    private val lat = 1_000L

    @Test
    fun aLinearTakeShiftsLeftByTheLatency() {
        assertEquals(listOf(Pass(0, 50_000, 47_000)), cutTake(48_000, 50_000, lat))
        // At the top of the song there is nothing to shift into: the front is trimmed.
        assertEquals(listOf(Pass(1_000, 49_000, 0)), cutTake(0, 50_000, lat))
    }

    @Test
    fun everyPassShowsTheSoundHeardAtItsPlace() {
        // The defining property: the frame at timeline position p of pass k is
        // the one captured when the playhead was there, plus the latency.
        val start = 60_000L
        val frames = 700_000L
        val heard = HashMap<Long, MutableList<Long>>()
        var p = start
        for (i in 0 until frames) {
            if (p % 24_000 == 0L) heard.getOrPut(p) { mutableListOf() } += i
            if (++p == le) p = ls
        }
        for (pass in cutTake(start, frames, lat, ls, le)) {
            var t = (pass.start + 23_999) / 24_000 * 24_000
            while (t < pass.start + pass.length) {
                val src = pass.srcStart + (t - pass.start)
                assertTrue("frame $src at $t", src - lat in heard[t].orEmpty())
                t += 24_000
            }
        }
    }

    @Test
    fun passesStackNewestOnTop() {
        val passes = cutTake(ls, lat + 3 * loop, lat, ls, le)
        assertEquals(3, passes.size)
        assertEquals(listOf(0L, lat + loop, lat + 2 * loop), passes.map { it.srcStart })
        assertEquals(listOf(loop, loop), passes.drop(1).map { it.length })
        assertTrue(passes.drop(1).all { it.start == ls })
    }

    @Test
    fun aPassBrokenOffEarlyGoesUnderTheFinishedOnes() {
        val passes = cutTake(ls, lat + 2 * loop + loop / 2, lat, ls, le)
        assertEquals(loop / 2, passes.first().length)
        assertEquals(loop, passes.last().length)
        // Nearly whole counts as sung.
        assertEquals(loop * 9 / 10, cutTake(ls, lat + 2 * loop + loop * 9 / 10, lat, ls, le).last().length)
        // The moment it took to hit stop is no take at all.
        assertEquals(2, cutTake(ls, lat + 2 * loop + 10_000, lat, ls, le).size)
    }

    @Test
    fun aTakeThatNeverWrappedIsLinear() {
        assertEquals(1, cutTake(ls, loop, lat, ls, le).size)
        assertEquals(1, cutTake(le + 10, 500_000, lat, ls, le).size)
    }
}
