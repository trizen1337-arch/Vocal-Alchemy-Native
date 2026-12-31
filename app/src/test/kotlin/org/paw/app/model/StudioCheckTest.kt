package org.paw.app.model

import org.junit.Assert.*
import org.junit.Test

class StudioCheckTest {
    private val rate = 48000
    private fun w(db: Float, peak: Float = -3f) = StudioWindow(db, peak)
    @Test fun sustainedDipAndMasterRiskHaveFrameRanges() {
        val vocals = List(12) { w(if (it in 5..7) -26f else -14f) }
        val rest = List(12) { w(-15f) }
        val master = List(12) { w(-10f, if (it == 2) 1f else -3f) }
        val hits = studioFindings(rate, 12L * rate, vocals, rest, master)
        assertEquals(2, hits.size)
        assertEquals(StudioFindingKind.FullScaleRisk, hits[0].kind)
        assertEquals(2L * rate, hits[0].from)
        assertEquals(-2f, hits[0].changeDb, 0.001f)
        assertEquals(StudioFindingKind.VocalLevelDip, hits[1].kind)
        assertEquals(5L * rate, hits[1].from)
        assertEquals(8L * rate, hits[1].to)
        assertEquals(-11f, hits[1].measuredDb, 0.01f)
    }
    @Test fun silenceAndSingleSecondDipAreIgnored() {
        val vocals = List(12) { w(if (it == 3) -30f else if (it in 5..7) -80f else -15f) }
        assertTrue(studioFindings(rate, 12L * rate, vocals, List(12) { w(-15f) }, List(12) { w(-15f) }).isEmpty())
    }
    @Test fun editUsesExistingGainLaneAndPreservesOtherTracks() {
        val clip = Clip(id = 1, take = "audio/a.wav", srcStart = 0, length = 12L * rate, start = 0)
        val v = Track(1, "Voice", clips = listOf(clip))
        val b = Track(2, "Beat", clips = listOf(clip.copy(id = 2)))
        val song = Song("check", tracks = listOf(v, b))
        val f = StudioFinding(StudioFindingKind.VocalLevelDip, 5L * rate, 8L * rate, -10f, 0f, 2f)
        val changed = requireNotNull(studioSuggestion(song, setOf(1), f))
        val lane = changed.track(1)!!.gainAutomation
        assertEquals(4, lane.size)
        assertEquals(1f, lane.valueAt(0, 1f), 0.001f)
        assertEquals(1.2589f, lane.valueAt(6L * rate, 1f), 0.001f)
        assertEquals(1f, lane.valueAt(9L * rate, 1f), 0.001f)
        assertEquals(b, changed.track(2))
        assertEquals(v, song.track(1))
        assertNull(studioSuggestion(changed, setOf(1), f))
    }
    @Test fun partialWindowNotUsedForVocalComparison() {
        val a = List(9) { w(if (it >= 7) -30f else -12f) }
        val hits = studioFindings(rate, 8L * rate + rate / 2, a, List(9) { w(-12f) }, List(9) { w(-12f) })
        assertTrue(hits.isEmpty())
    }
}
