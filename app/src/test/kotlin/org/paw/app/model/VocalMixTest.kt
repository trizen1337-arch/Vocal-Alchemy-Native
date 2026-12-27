package org.paw.app.model

import org.junit.Assert.*
import org.junit.Test
import org.paw.app.ui.MixLane
import org.paw.app.ui.MixWindow
import org.paw.app.ui.putPoint

class VocalMixTest {
    private val phrase = VocalPhrase(48_000, 96_000)
    private val first = Clip(1, "audio/loop.wav", 0, 48_000, 48_000, fadeIn = 960, fadeOut = 960)
    private val last = first.copy(id = 2, srcStart = 48_000, length = 32_000)
    private val lead = Track(1, "Lead", clips = listOf(first, last))
    private val bus = Track(2, "Vocals", TRACK_BUS, inputDevice = InputDevice.None, inputMode = INPUT_NONE)
    private val fx = bus.copy(id = 3, name = "Echo")
    private val song = Song("Demo", tracks = listOf(lead, bus, fx), nextClipId = 3, nextTrackId = 4,
        lyrics = "one\n\ntwo\nthree", lyricCues = listOf(LyricCue(0, 0), LyricCue(2, 48_000, 96_000), LyricCue(3, 105_000)))

    @Test fun markedLinesFollowEditsAndStayOnTheSameAudio() {
        assertTrue(song.validLyricCues())
        assertEquals(VocalPhrase(0, 48_000), song.lyricPhrases()[0])
        assertEquals(phrase, song.copy(tempoBpm = 90f).lyricPhrases()[2])
        assertEquals(201_000L, song.lyricPhrases()[3]!!.end)
        assertEquals(song.lyricCues, song.cuesFor(song.lyrics.replace("two", "second")))
        assertEquals(listOf(1, 3, 4), song.cuesFor("intro\n" + song.lyrics).map { it.line })
        assertEquals(listOf(0, 2), song.cuesFor("one\n\nthree").map { it.line })
        assertFalse(song.copy(lyricCues = listOf(LyricCue(1, 0))).validLyricCues())
        assertFalse(song.copy(lyricCues = listOf(LyricCue(0, 0, 50_000), LyricCue(2, 48_000))).validLyricCues())
    }

    @Test fun aCompPreservesSourcesAndKeepsPassesInTheSameRecordingDistinct() {
        val words = VocalPhrase(60_000, 72_000)
        assertNull(song.compPhrase(1, 2, phrase))
        assertNull(song.compPhrase(2, 1, words))
        assertNull(song.compPhrase(1, 1, words.copy(end = 60_010)))
        val kept = song.compPhrase(1, 1, words)!!
        assertEquals(lead.clips, kept.clips.take(2))
        assertEquals(first.copy(id = 3, start = 60_000, srcStart = 12_000, length = 12_000,
            fadeIn = 0, fadeOut = 0), kept.clips.last())
        assertEquals(lead.clips, kept.phraseTakes(phrase))
        val split = listOf(first.copy(length = 24_000), first.copy(id = 4, start = 72_000, srcStart = 24_000, length = 24_000))
        assertEquals(split, lead.copy(clips = split).phraseTakes(phrase))
        assertEquals(kept, song.withTrack(kept).copy(nextClipId = 4).compPhrase(1, 1, words))
        val again = song.withTrack(kept).copy(nextClipId = 4).compPhrase(1, 2, words)!!
        assertEquals(60_000L, again.clips.last().srcStart)
        assertEquals(80_000L, last.overlapWith(phrase).end)
        assertEquals(Pass(2100, 48_000, 48_000), Pass(100, 51_000, 46_000).inPhrase(phrase))
        assertNull(Pass(0, 12_000, 95_900).inPhrase(phrase))
    }

    @Test fun shortPickupKeepsOnlyTheMarkedAudioInEveryLoop() {
        val word = VocalPhrase(48_000, 60_000)
        val loop = word.loopRange(48_000)
        assertEquals(VocalPhrase(30_000, 78_000), loop)
        assertEquals(VocalPhrase(0, 48_000), VocalPhrase(0, 10_000).loopRange(48_000))
        assertEquals(phrase, phrase.loopRange(48_000))
        val placed = cutTake(loop.start, 97_000, 1000, loop.start, loop.end).mapNotNull { it.inPhrase(word) }
        assertEquals(listOf(Pass(19_000, 12_000, 48_000), Pass(67_000, 12_000, 48_000)), placed)
    }

    @Test fun curveEditsAreBoundedAndInterpolateInFrames() {
        val line = listOf(MixPoint(100, 1f), MixPoint(200, 0f))
        assertEquals(1f, line.valueAt(20, .2f), 0f)
        assertEquals(.5f, line.valueAt(150, .2f), 0f)
        assertEquals(0f, line.valueAt(999, .2f), 0f)
        assertEquals(MixPoint(199, 2f), MixLane.Volume.move(line, 0, 300, 3f))
        assertEquals(2, line.putPoint(MixPoint(100, .5f))!!.size)
        assertEquals(150L, line.putPoint(MixPoint(150, .4f))!![1].frame)
        val full = List(MAX_MIX_POINTS) { MixPoint(it.toLong(), 0f) }
        assertNull(full.putPoint(MixPoint(10_000, 0f)))
        assertEquals(MAX_MIX_POINTS, full.putPoint(MixPoint(5, 1f))!!.size)
        assertEquals(MixWindow(250, 500), MixWindow(0, 1000).zoom(500, 500, 1000))
        assertEquals(MixWindow(500, 500), MixWindow(0, 500).showing(900, 1000))
    }

    @Test fun onlyAcyclicDestinationsAndValidCurvesReachTheBridge() {
        val s = Send(3, .3f, true, listOf(MixPoint(21_000_001, .2f)))
        val t = lead.copy(output = 2, sends = listOf(s))
        assertTrue(song.withTrack(t).validMixRouting())
        assertFalse(song.withTrack(t.copy(output = 3)).validMixRouting())
        assertFalse(song.withTrack(t.copy(output = 1)).validMixRouting())
        assertFalse(song.withTrack(t.copy(sends = listOf(s, s))).validMixRouting())
        assertFalse(song.withTrack(bus.copy(output = 3)).validMixRouting())
        assertFalse(song.withTrack(bus.copy(armed = true)).validMixRouting())
        assertFalse(song.withTrack(t.copy(gainAutomation = listOf(MixPoint(0, Float.NaN)))).validMixRouting())
        assertFalse(song.withTrack(t.copy(panAutomation = listOf(MixPoint(0, 0f), MixPoint(0, .2f)))).validMixRouting())
        assertArrayEquals(intArrayOf(0, 2, 0, 0, 1, 3, .3f.toBits(), 1, 1, 21_000_001, .2f.toBits()), t.routingWords())
        assertEquals(lead, song.withTrack(t).withoutMixTrack(2).withoutMixTrack(3).track(1))
    }

    @Test fun stemPlanKeepsSharedProcessingIntactAndDoesNotDoubleCount() {
        val t = lead.copy(output = 2, sends = listOf(Send(3, .5f)), gainAutomation = listOf(MixPoint(0, .5f)))
        val other = lead.copy(id = 4, name = "Double", sends = t.sends)
        val mix = song.copy(tracks = listOf(t, other, bus, fx))
        val wet = mix.stemPlan(false)
        assertEquals(listOf("Double", "Vocals", "Echo"), wet.map { it.name })
        assertTrue(wet.first().tracks.single().sends.isEmpty())
        assertEquals(listOf(1, 4, 3), wet.last().tracks.map { it.id })
        assertTrue(wet.last().tracks.last().solo)
        val dry = mix.stemPlan(true)
        assertEquals(listOf("Lead", "Double"), dry.map { it.name })
        assertTrue(dry.all { !it.tracks.single().hasMixRouting })
        assertEquals("Echo", mix.withTrack(fx.copy(solo = true)).stemPlan(false).single().name)
        assertEquals(listOf("Vocals", "Echo"), mix.withTrack(t.copy(solo = true)).stemPlan(false).map { it.name })
        assertEquals("Double", mix.withTrack(bus.copy(mute = true)).withTrack(fx.copy(mute = true)).stemPlan(true).single().name)
    }
}
