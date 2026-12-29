package org.paw.app.model

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What AutoChop makes of a song. What that sounds like is tools/autochop_sanity.cpp. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoChopTest {
    private val clip = Clip(id = 5, take = "audio/lead.wav", srcStart = 1_000, length = 480_000, start = 96_000, fadeIn = 4_800, fadeOut = 9_600, gain = 1.5f, uid = "u5")
    private val old = Clip(id = 2, take = "audio/first.wav", srcStart = 0, length = 700_000, start = 0, uid = "u2")
    private val over = Clip(id = 7, take = "audio/punch.wav", srcStart = 0, length = 24_000, start = 200_000, uid = "u7")
    private fun song(vararg clips: Clip) = Song(name = "S", tracks = listOf(Track(id = 1, name = "Lead", clips = clips.toList()), Track(id = 2, name = "Other")), nextTrackId = 3, nextClipId = 10)
    private fun Song.clips() = track(1)!!.clips

    @Test fun cutsAloneAreOneClipForTheEar() {
        val s = song(old, clip, over); val cuts = listOf(144_000L, 200_000L, 400_000L)
        val c = s.chopped(1, 5, cuts)!!
        val top = c.song.clips()
        assertEquals(listOf(5, 10, 11, 12), c.pieces)
        assertEquals(listOf(2, 5, 10, 11, 12, 7), top.map { it.id })
        val pieces = top.subList(1, 5)
        assertEquals(listOf(96_000L) + cuts, pieces.map { it.start }); assertEquals(576_000L, pieces.last().end)
        for (p in pieces) { assertEquals(p.start - 96_000 + 1_000, p.srcStart); assertEquals(1.5f, p.gain); assertEquals("audio/lead.wav", p.take) }
        // The rule the engine has too: fades and all, as if nobody had cut.
        assertEquals(List(4) { Run(96_000, 576_000, 4_800, 9_600) }, top.runs().subList(1, 5))
        assertEquals("u5", pieces[0].uid); assertTrue(pieces.drop(1).all { it.uid.isEmpty() })
        assertEquals(13, c.song.nextClipId)
        assertEquals(old, top.first()); assertEquals(over, top.last())
        assertEquals(s.track(2), c.song.track(2))
    }

    @Test fun nothingToDoIsTheSongAsItWas() { val s = song(clip); assertSame(s, s.chopped(1, 5, emptyList())!!.song); assertSame(s, s.chopped(1, 5, listOf(96_100L, 575_900L))!!.song) }

    @Test fun whatIsTakenOutLeavesItsPlaceEmpty() {
        val c = song(clip).chopped(1, 5, listOf(144_000, 192_000, 400_000), listOf(PieceEdit(), PieceEdit(out = true), PieceEdit(), PieceEdit()), fade = 480)!!
        val p = c.song.clips()
        assertEquals(listOf(5, null, 10, 11), c.pieces)
        assertEquals(listOf(96_000L to 144_000L, 192_000L to 400_000L, 400_000L to 576_000L), p.map { it.start to it.end })
        // Fades where it is empty beside it, none at the cut nobody hears.
        assertEquals(listOf(4_800L to 480L, 480L to 0L, 0L to 9_600L), p.map { it.fadeIn to it.fadeOut })
        // The first piece gone: the next one is what is left of the clip.
        val d = song(clip).chopped(1, 5, listOf(144_000), listOf(PieceEdit(out = true)))!!
        assertEquals(listOf(null, 5), d.pieces); assertEquals("u5", d.song.clips().single().uid)
        val none = song(clip).chopped(1, 5, listOf(144_000), List(2) { PieceEdit(out = true) })!!
        assertTrue(none.song.clips().isEmpty())
    }

    /** Taking a pause out of the top take must not let the one under it speak up there. */
    @Test fun overAnOlderTakeAPauseIsSilentAndNotGone() {
        val c = song(old, clip).chopped(1, 5, listOf(144_000, 192_000), listOf(PieceEdit(), PieceEdit(out = true), PieceEdit()), fade = 480)!!
        val p = c.song.clips()
        assertEquals(c.pieces, p.takeLast(3).map { it.id }); assertEquals(3, c.pieces.filterNotNull().toSet().size)
        assertEquals(listOf(1.5f, 0f, 1.5f), p.takeLast(3).map { it.gain })
        // The older take is whole, with an edge at both ends of the pause, so that no crossfade lets it through.
        val under = p.filter { it.take == old.take }
        assertEquals(listOf(0L, 144_000L, 192_000L), under.map { it.start })
        assertEquals(700_000L, under.sumOf { it.length }); assertTrue(under.all { it.gain == 1f && it.srcStart == it.start })
        assertTrue(p.takeLast(3).drop(1).dropLast(1).all { it.fadeIn == 0L && it.fadeOut == 0L })
    }

    @Test fun theTakesUnderItAreCutAlongAndAllThere() {
        val third = Clip(id = 3, take = "audio/second.wav", srcStart = 500, length = 200_000, start = 300_000, uid = "u3")
        val s = song(old, third, clip, over)
        val c = s.chopped(1, 5, listOf(144_000, 350_000, 499_800), under = true)!!
        val by = c.song.clips().groupBy { it.take }
        assertEquals(listOf(0L, 144_000L, 350_000L, 499_800L), by.getValue(old.take).map { it.start })
        // A cut a hair from its end would leave a splinter; it stays whole there.
        assertEquals(listOf(300_000L, 350_000L), by.getValue(third.take).map { it.start })
        assertEquals(listOf(over), by.getValue(over.take))
        for (was in listOf(old, third, clip)) { val now = by.getValue(was.take); assertEquals(was.length, now.sumOf { it.length }); assertEquals(1, now.let { c.song.clips().runs().filterIndexed { i, _ -> c.song.clips()[i] in it } }.toSet().size) }
        assertEquals(c.song.clips().size, c.song.clips().map { it.id }.toSet().size)
        // Phrase by phrase any of them can go on top, as the take picker does it.
        val part = VocalPhrase(144_000, 350_000)
        val pick = c.song.compPhrase(1, by.getValue(old.take)[1].id, part)!!
        assertEquals(old.take, pick.clips.last().take); assertEquals(part, VocalPhrase(pick.clips.last().start, pick.clips.last().end))
    }

    @Test fun aLittleLouderAndBack() {
        val c = song(clip).chopped(1, 5, listOf(144_000, 192_000), listOf(PieceEdit(), PieceEdit(gainDb = 6f)))!!
        assertEquals(1.5f * 1.9953f, c.song.clips()[1].gain, 0.001f); assertEquals(1.5f, c.song.clips()[2].gain)
        assertEquals(MAX_CLIP_GAIN, song(clip.copy(gain = 400f)).chopped(1, 5, listOf(144_000), listOf(PieceEdit(gainDb = 6f)))!!.song.clips()[0].gain)
    }

    @Test fun fadesAtEveryCutWhenAskedAndNeverOverAnAttack() {
        val p = song(clip).chopped(1, 5, listOf(144_000, 144_600, 192_000), fade = 960, fadeAll = true, attacks = setOf(192_000))!!.song.clips()
        assertEquals(960L, p[0].fadeOut); assertEquals(300L to 300L, p[1].fadeIn to p[1].fadeOut); assertEquals(48L, p[3].fadeIn)
        assertTrue(p.all { it.fadeIn + it.fadeOut <= it.length })
    }

    @Test fun whatItIsNotFor() {
        val beat = Clip(id = 1, take = "", srcStart = 0, length = 96_000, start = 0, pattern = 1)
        assertNull(song(beat).chopped(1, 1, listOf(48_000))); assertNull(song(clip).chopped(1, 6, listOf(144_000))); assertNull(song(clip).chopped(9, 5, listOf(144_000)))
        // A cut that can't be made would put every setting on the wrong piece.
        assertNull(song(clip).chopped(1, 5, listOf(96_010, 144_000), listOf(PieceEdit(gainDb = 3f))))
    }

    @Test fun itIsSavedAndOpenedAsAnySong() {
        val c = song(old, clip).chopped(1, 5, listOf(144_000, 192_000), listOf(PieceEdit(gainDb = -3f), PieceEdit(out = true)), under = true, fade = 480)!!.song.withUids()
        assertEquals(c, songFromJson(c.toJson()))
        assertEquals(setOf("id", "take", "srcStart", "length", "start", "fadeIn", "fadeOut", "gain", "uid"), c.toJson().getJSONArray("tracks").getJSONObject(0).getJSONArray("clips").let { a -> (0 until a.length()).flatMap { a.getJSONObject(it).keys().asSequence().toList() }.toSet() })
    }

    /** Any clip, any cuts: all of it is there, in its place, once. */
    @Test fun whateverIsAskedNothingIsLostOrMoved() {
        val r = Random(4)
        repeat(400) {
            val c = Clip(id = 1, take = "audio/a.wav", srcStart = r.nextLong(5_000), length = 480 + r.nextLong(400_000), start = r.nextLong(90_000), fadeIn = 0, fadeOut = 0, gain = 2f)
            val u = Clip(id = 2, take = "audio/b.wav", srcStart = r.nextLong(5_000), length = 480 + r.nextLong(400_000), start = r.nextLong(90_000))
            val cuts = List(r.nextInt(30)) { c.start - 1_000 + r.nextLong(c.length + 2_000) }
            val out = song(u, c).chopped(1, 1, cuts, under = r.nextBoolean())!!.song.clips()
            for (was in listOf(c, u)) {
                val now = out.filter { it.take == was.take }.sortedBy { it.start }
                assertEquals(was.start, now.first().start); assertEquals(was.end, now.last().end)
                assertTrue(now.zipWithNext().all { (a, b) -> a.end == b.start }); assertTrue(now.all { it.srcStart - it.start == was.srcStart - was.start && it.length >= MIN_CLIP_FRAMES })
            }
            assertEquals(out.size, out.map { it.id }.toSet().size)
        }
    }

    private fun flat(vararg loud: ClosedFloatingPointRange<Double>, seconds: Double = 10.0): SoundRead {
        val n = (seconds * 100).toInt()
        return SoundRead(SoundMap(48000, 480, 0, FloatArray(n * MAP_VALUES) { i -> if (loud.any { (i / MAP_VALUES) / 100.0 in it }) -20f else if (i % 7 == 0) -78f else -80f }))
    }

    /** One take rests at 3.0, the other is in a word there and rests at 3.2: both can be cut at 3.2. */
    @Test fun aCutSuitsEveryTake() {
        val a = flat(0.5..2.9, 3.3..6.0); val b = flat(0.5..3.12, 3.32..6.0)
        val moved = sharedCuts(listOf(144_000L), listOf(a to 0L, b to 0L)).single()
        assertTrue("$moved", moved / 48000.0 in 3.13..3.3)
        // The same take a second later in the song.
        assertTrue(sharedCuts(listOf(144_000L), listOf(a to 0L, b to -48_000L)).single() / 48000.0 in 2.75..3.25)
        assertEquals(listOf(144_000L), sharedCuts(listOf(144_000L), listOf(a to 0L)))
        assertNotNull(sharedCuts(emptyList(), listOf(a to 0L, b to 0L)))
    }
}
