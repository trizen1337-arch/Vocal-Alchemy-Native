package org.paw.app.model

import org.junit.Assert.*
import org.junit.Test

class VocalStackTest {
    private val range = VocalPhrase(0, 48_000)
    private val clips = List(3) { Clip(it + 1, "audio/loop.wav", it * 48_000L, 48_000, 0) }
    private val song = Song("Session", tracks = listOf(Track(1, "Lead", clips = clips), Track(2, "Beat", backing = true)),
        nextClipId = 4, nextTrackId = 3)

    private fun read(i: Int, delay: Int = 0): VocalRead {
        val shape = FloatArray(200)
        for (j in listOf(18, 35, 101, 169)) shape[j + delay] = .25f
        return VocalRead(clips[i], -26f, .25f, shape)
    }

    @Test fun profileAndFourBarsFollowProject() {
        val p = VocalProfile(false, false, true, false, true)
        assertEquals(p, VocalProfile.decode(p.encode()))
        assertEquals(VocalProfile(), VocalProfile.decode("bad"))
        assertEquals(VocalPhrase(120, 384_120), song.fourBarsFrom(120))
        assertEquals(288_000L, song.copy(beatsPerBar = 3).fourBarsFrom(0)!!.length)
        assertNull(song.fourBarsFrom(12L * 3600 * SAMPLE_RATE - 100))
    }

    @Test fun levelHasHeadroomAndBounds() {
        val r = read(0)
        assertEquals(1.995f, r.gain(), .001f)
        assertEquals(.92f, r.copy(peak = 1f).gain(), .001f)
        assertEquals(2.82f, r.copy(levelDb = -60f).gain(), .001f)
        assertEquals(1f, r.copy(levelDb = Float.NaN).gain(), 0f)
        assertEquals(1f, r.copy(peak = 0f).gain(), 0f)
    }

    @Test fun rejectSilenceRepeatedEventsAndLargeOffsets() {
        val lead = read(0).envelope
        assertEquals(0L, alignVocal(lead, FloatArray(200)))
        assertEquals(0L, alignVocal(lead, read(1, 20).envelope))
        val regular = FloatArray(200) { if (it % 5 == 0) 1f else 0f }
        assertEquals(0L, alignVocal(regular, FloatArray(200) { if (it % 5 == 2) 1f else 0f }))
    }

    @Test fun independentPassesTrimToTheirOwnSourceAndKeepOriginals() {
        val result = song.buildVocalStack(1, range, listOf(read(0), read(1, 5), read(2, -3)), VocalProfile(room = true))!!
        assertEquals(clips, result.track(1)!!.clips.dropLast(1))
        assertEquals(clips, song.track(1)!!.clips)
        assertEquals(7, result.nextClipId)
        assertEquals(5, result.nextTrackId)
        val left = result.track(3)!!
        val right = result.track(4)!!
        assertEquals(-left.pan, right.pan, .001f)
        assertEquals(.64f, right.pan, .001f)
        val l = left.clips.single()
        val r = right.clips.single()
        assertEquals(49_200L, l.srcStart)
        assertEquals(96_000L, l.srcStart + l.length)
        assertEquals(720L, r.start)
        assertEquals(96_000L, r.srcStart)
        assertEquals(48_000L, r.end)
        assertTrue(result.track(2)!!.effects.any { it.pluginId == MAKE_ROOM_ID })
        assertNull(song.buildVocalStack(1, range, listOf(read(0), read(0)), VocalProfile()))
        assertNull(song.buildVocalStack(1, VocalPhrase(0, 48_001), listOf(read(0)), VocalProfile()))
    }

    @Test fun automationProtectsManualMoves() {
        val r = read(0)
        val points = quietGaps(emptyList(), r, range, 0)
        assertTrue(points.size >= 4)
        assertTrue(points.zipWithNext().all { (a, b) -> a.frame < b.frame })
        assertEquals(.355f, points.valueAt(16_000, 1f), .001f)
        val hand = listOf(MixPoint(10_000, .8f))
        assertEquals(hand, quietGaps(hand, r, range, 0))
    }
}
