package org.paw.app.ui

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where bar 1 and the line stand: 1000 px of lanes, 10 px of gap, 100 frames to a pixel. */
class TimelineStateTest {
    private fun state(at: Long = 0) = TimelineState().apply { framesPerPx = 100f; gapPx = 10f; laneWidthPx = 1000f; lineFrame = at }
    private fun near(want: Float, got: Float) = assertTrue("$got, wanted $want", abs(want - got) < 0.6f)

    @Test fun `bar 1 stands beside the names and the whole width is ahead of it`() {
        val t = state()
        near(10f, t.pxOf(0)); near(10f, t.lineX)
        assertEquals(99_000L, t.frameAt(1000f))
        // Whatever the zoom.
        for (f in listOf(6f, 300f, 60_000f)) { t.framesPerPx = f; near(10f, t.pxOf(0)); near(10f, t.lineX) }
    }

    @Test fun `playing, the line walks to the middle and then the song moves`() {
        val t = state()
        var shown = t.pxOf(0)
        for (f in 0L..200_000L step 800) {
            t.follow(f, 0)
            assertEquals(f, t.lineFrame)
            near(minOf(500f, 10f + f / 100f), t.lineX)
            // Bar 1 only ever goes out to the left, and evenly.
            assertTrue(t.pxOf(0) <= shown + 0.6f && t.pxOf(0) >= shown - 8.6f)
            shown = t.pxOf(0)
        }
        near(500f, t.lineX)
        near(500f - 2000f, t.pxOf(0))
    }

    @Test fun `there is never room before bar 1, wherever the line is put`() {
        val t = state()
        for (f in listOf(500_000L, 3_000L, 0L, 49_000L, 48_000L, 10_000_000L, 20L)) {
            t.lineFrame = f
            assertTrue(t.pxOf(0) <= 10.6f)
            assertTrue(t.lineX in 9.4f..500.6f)
            near(t.lineX, t.pxOf(f))
        }
        t.lineFrame = 0
        near(10f, t.pxOf(0))
    }

    @Test fun `opened further in, the line is in the middle, also when the width is known last`() {
        val t = TimelineState().apply { lineFrame = 300_000; framesPerPx = 100f; gapPx = 10f; laneWidthPx = 1000f }
        near(500f, t.lineX)
        val early = TimelineState().apply { lineFrame = 20_000; framesPerPx = 100f; gapPx = 10f; laneWidthPx = 1000f }
        near(210f, early.lineX); near(10f, early.pxOf(0))
    }

    @Test fun `a finger keeps the song under it, from the very start`() {
        val t = state()
        val under = t.frameAt(700f)
        var x = 700f
        repeat(60) { t.slide(-5f); x -= 5f; assertTrue(abs(t.pxOf(under) - x) < 1.5f) }
        // The line went to the middle as fast, and no further.
        near(310f, t.lineX)
        repeat(100) { t.slide(-5f) }
        near(500f, t.lineX)
        near(10f - 800f, t.pxOf(0))
        // Back again: first the song, then, with bar 1 there, the line.
        repeat(160) { t.slide(5f) }
        near(10f, t.pxOf(0)); near(500f, t.lineX)
        repeat(200) { t.slide(5f) }
        assertEquals(0L, t.lineFrame)
        near(10f, t.lineX)
    }

    @Test fun `zooming leaves the line where it stands`() {
        val t = state(300_000)
        t.zoom(2f); near(500f, t.lineX); assertEquals(300_000L, t.lineFrame)
        // So far out that bar 1 comes in: it stops beside the names, and in again the line is back.
        t.zoom(0.05f); near(10f, t.pxOf(0)); assertTrue(t.lineX < 500f)
        t.zoom(20f); near(500f, t.lineX)
        val early = state(20_000)
        val x = early.lineX
        early.zoom(2f)
        near(x, early.lineX)
    }

    @Test fun `the whole song uses the whole width`() {
        val t = state()
        t.fitTo(990_000)
        near(10f, t.pxOf(0)); assertTrue(t.pxOf(990_000) in 900f..1000f)
        t.lineFrame = 300_000; t.fitTo(990_000)
        near(10f, t.pxOf(0)); assertTrue(t.pxOf(990_000) in 900f..1000f)
        // With the line at the end it stands in the middle at most, and all of it is still there.
        t.lineFrame = 990_000; t.fitTo(990_000)
        near(10f, t.pxOf(0)); assertTrue(t.pxOf(990_000) in 450f..501f)
    }

    @Test fun `a seek is not undone by a report from before it`() {
        val t = state(300_000)
        t.held = true; t.lineFrame = 0; t.letGoAt(0, 1000)
        t.follow(300_500, 1100); assertEquals(0L, t.lineFrame); near(10f, t.lineX)
        t.follow(400, 1200); assertEquals(400L, t.lineFrame)
    }
}
