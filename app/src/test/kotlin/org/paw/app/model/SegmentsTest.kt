package org.paw.app.model

import java.io.File
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AutoChop's ears, on the sounds of tools/autochop/sounds.cpp: what the engine read from them lies in resources/autochop. */
class SegmentsTest {
    private val all = File("src/test/resources/autochop").listFiles()!!.filter { it.extension == "map" }.sorted().map(::chopSound).associateBy { it.name }
    private fun of(name: String) = all.getValue(name)
    private fun ChopSound.cut(mode: ChopMode, change: (ChopSettings) -> ChopSettings = { it }, grid: BeatGrid? = null) = read.cuts(change(ChopSettings(mode)), grid)
    private fun ChopSound.pieces(mode: ChopMode) = read.segments("audio/a.wav", cut(mode), frames)

    /** In noise, far away, at 8 kHz, in stereo, some lines soft and some loud, spoken, sung with breaths, and with nothing at all between the words. */
    @Test fun everyPauseBetweenPhrasesIsFound() {
        for (n in listOf("rap-clean", "rap-noisy", "rap-far-phone", "rap-quiet-and-loud", "rap-one-soft-line", "rap-8k", "rap-stereo", "speech", "gated-voice", "singing", "another-room")) {
            val s = of(n).score(of(n).cut(ChopMode.Phrases), ChopMode.Phrases)
            assertEquals("$n: $s", 0, s.missed); assertEquals("$n: $s", 0, s.astray)
        }
    }

    @Test fun whereNothingPausesNothingIsCut() {
        for (n in listOf("held-pad", "only-the-room", "nothing-at-all", "guitar", "real-piano-and-bass")) for (m in listOf(ChopMode.Phrases, ChopMode.Silence))
            assertEquals("$n $m", 0, of(n).cut(m).size)
        assertEquals("It stays the same all the way", chopSummary(ChopMode.Auto, of("held-pad").pieces(ChopMode.Auto)))
        assertNull(of("held-pad").read.threshold(1f))
    }

    @Test fun hitsAreFoundAndNothingElse() {
        // A hat that rings under a snare is not heard as one, by nobody.
        for ((n, share) in listOf("drum-loop" to 1.0, "guitar" to 1.0, "real-piano-and-bass" to 1.0, "real-drums-live" to 0.75, "real-drums-studio" to 0.75, "instrumental" to 0.8, "soft-then-loud" to 1.0)) {
            val s = of(n).score(of(n).cut(ChopMode.Hits), ChopMode.Hits)
            assertTrue("$n: $s", s.found >= share * s.of); assertEquals("$n: $s", 0, s.astray)
        }
        for (n in listOf("held-pad", "only-the-room", "nothing-at-all")) assertEquals(n, 0, of(n).cut(ChopMode.Hits).size)
    }

    @Test fun itSaysWhereARecordingChanges() {
        for (n in listOf("instrumental", "soft-then-loud", "another-room")) {
            val at = of(n).changes.single()
            val cuts = of(n).cut(ChopMode.Auto).map { it.at.toDouble() / of(n).map.rate }
            assertTrue("$n: $cuts", cuts.any { abs(it - at) < 0.4 })
        }
        // A loop has neither pauses nor changes: then it is what stands out most.
        assertTrue(of("drum-loop").cut(ChopMode.Auto).size in 8..24)
    }

    /** What Barvis's "show me where the recording changes" puts beside the lines. */
    @Test fun itSaysInWordsWhatChanged() {
        fun words(n: String) = of(n).let { x -> segmentChanges(x.pieces(ChopMode.Auto)).map { it.words } }
        assertEquals(1, words("soft-then-loud").size); assertTrue("${words("soft-then-loud")}", words("soft-then-loud")[0].startsWith("louder"))
        assertTrue("${words("another-room")}", words("another-room").any { "noise behind it" in it || "darker" in it || "brighter" in it })
        // A take that stays as it is has nothing to be said about it.
        assertEquals(emptyList<String>(), words("rap-clean"))
    }

    @Test fun theSilentPartsAreTheRoomAndNotABreath() {
        val s = of("long-silence").pieces(ChopMode.Silence)
        assertEquals(listOf(SegmentKind.Silent, SegmentKind.Sound, SegmentKind.Silent), s.map { it.kind })
        assertTrue(s[1].start / 48000.0 in 21.8..22.0)
        assertEquals("2 silent parts", chopSummary(ChopMode.Silence, s))
        assertEquals(SegmentKind.Silent, of("nothing-at-all").pieces(ChopMode.Silence).single().kind)
        // What a singer does between two lines isn't thrown out with the silence.
        assertTrue(of("singing").pieces(ChopMode.Silence).filter { it.kind == SegmentKind.Silent }.all { p -> of("singing").pauses.none { (a, b) -> p.start / 48000.0 < b - 0.05 && p.end / 48000.0 > b - 0.25 } })
    }

    @Test fun moreSensitiveFindsMoreAndTheShortestPieceHolds() {
        for (x in all.values) for (m in ChopMode.entries) {
            val grid = BeatGrid(0.0, x.map.rate / 2.0)
            var last = 0
            for (s in listOf(0f, 0.5f, 1f)) for (least in listOf(20, 300, 2000)) {
                val cuts = x.cut(m, { it.copy(sensitivity = s, minMs = least) }, grid)
                val edges = listOf(0L) + cuts.map { it.at } + x.frames
                for ((a, b) in edges.zipWithNext()) assertTrue("${x.name} $m $s $least", b - a >= least * x.map.rate / 1000L || cuts.isEmpty())
                assertTrue(cuts.size < MAX_PIECES)
                if (least == 300) { if (m == ChopMode.Phrases && x.name.startsWith("rap")) assertTrue("${x.name} $s: ${cuts.size} after $last", cuts.size >= last - 1); last = cuts.size }
                val pieces = x.read.segments("a", cuts, x.frames, grid, s)
                assertEquals(cuts.size + 1, pieces.size)
                assertEquals(0L, pieces.first().start); assertEquals(x.frames, pieces.last().end)
                assertTrue(pieces.zipWithNext().all { (a, b) -> a.end == b.start })
                assertTrue("${x.name} $m", pieces.all { it.loudDb.isFinite() && it.peakDb.isFinite() && it.brightHz.isFinite() && it.color.size == MAP_BANDS && it.sounding in 0f..1f })
            }
        }
    }

    @Test fun theBeatIsTheSongsOrItsOwn() {
        val x = of("real-drums-studio")  // 120, starting 20 ms in
        val song = BeatGrid(0.02 * 48000, 24000.0)
        val cuts = x.cut(ChopMode.Beat, grid = song)
        assertEquals(15, cuts.size)
        // Ahead of what was played, not on the line through it.
        for (c in cuts) assertTrue("${c.at}", x.hits.any { h -> h * 48000 - c.at in -1500.0..1500.0 })
        val exact = x.cut(ChopMode.Beat, { it.copy(snap = true) }, song)
        assertEquals((1..15).map { 960L + it * 24000 }, exact.map { it.at })
        // Its own beat is found again, and another tempo fits worse.
        val own = x.read.lay(24000.0, 1.0)
        assertTrue("${own.first}", abs(own.first - 960) < 1500 || abs(own.first - 24960) < 1500)
        assertTrue(x.read.fits(own) > 2 * x.read.fits(x.read.lay(26400.0, 1.0)))
    }

    @Test fun onTheBeatMovesACutButNeverBehindAHit() {
        val x = of("rap-clean"); val grid = BeatGrid(0.0, 24000.0)
        val free = x.cut(ChopMode.Phrases); val on = x.cut(ChopMode.Phrases, { it.copy(snap = true) }, grid)
        assertEquals(free.size, on.size)
        for ((a, b) in free.zip(on)) assertTrue(a.at == b.at || b.at % 24000 == 0L && abs(a.at - b.at) <= 0.09 * 48000 + 1)
        val g = of("guitar"); val late = BeatGrid(0.05 * 48000 + 2000, 60 / 96.0 / 2 * 48000)
        for (c in g.cut(ChopMode.Hits, { it.copy(snap = true) }, late)) assertTrue(g.hits.none { h -> val f = h * 48000; c.at > f + 1100 && c.at < f + 2500 })
    }

    @Test fun roomIsLeftAroundWhatSounds() {
        val x = of("speech")
        fun quiet(pad: Int) = x.read.segments("a", x.cut(ChopMode.Silence, { it.copy(padMs = pad) }), x.frames).filter { it.kind == SegmentKind.Silent }.sumOf { it.length }
        assertTrue(quiet(0) > quiet(60)); assertTrue(quiet(60) > quiet(250))
    }

    /** A line 11 dB under the ones around it and one 9 over them. */
    @Test fun aLineThatSticksOutIsBroughtPartOfTheWay() {
        val x = of("rap-one-soft-line"); val pieces = x.pieces(ChopMode.Phrases); val hints = levelHints(pieces)
        assertEquals(2, hints.size)
        assertTrue("$hints", hints[0].offDb in -13f..-9f && hints[0].gainDb in 3f..6f)
        assertTrue("$hints", hints[1].offDb in 8f..12f && hints[1].gainDb in -6f..-3f)
        for (n in listOf("rap-clean", "rap-stereo", "guitar", "held-pad", "only-the-room")) assertEquals(n, 0, levelHints(of(n).pieces(ChopMode.Phrases)).size)
    }

    private fun piece(i: Int, loud: Float, peak: Float = loud + 10, noise: Float = -70f, kind: SegmentKind = SegmentKind.Sound) =
        Segment("a", i * 48000L, (i + 1) * 48000L, CutWhy.Pause, kind, loud, peak, noise, 1f, List(8) { -9f }, 800f, emptyList(), 1f)

    @Test fun levelsKeepWhatIsMeant() {
        fun hints(vararg loud: Float) = levelHints(loud.mapIndexed { i, l -> piece(i, l) }).map { it.segment to it.gainDb }
        assertEquals("a soft verse stays soft", emptyList<Any>(), hints(-20f, -20f, -20f, -20f, -20f, -31f, -31f, -31f, -31f, -31f))
        assertEquals("a build-up builds", emptyList<Any>(), hints(-32f, -29f, -26f, -23f, -20f, -17f, -14f))
        assertEquals("a few decibels are a performance", emptyList<Any>(), hints(-20f, -23f, -19f, -17f, -22f, -20f))
        assertEquals("two lines are no measure", emptyList<Any>(), hints(-20f, -35f))
        assertEquals(listOf(2 to 6f), hints(-20f, -20f, -40f, -20f, -20f))
        // Into its own hiss, or to full scale: not as far, or not at all, and it says why.
        val hissy = levelHints(listOf(-20f, -20f, -32f, -20f).mapIndexed { i, l -> piece(i, l, noise = -46f) }).single()
        assertEquals(2f, hissy.gainDb); assertEquals(LevelHeld.Noise, hissy.held)
        val full = levelHints(listOf(-20f, -20f, -32f, -20f).mapIndexed { i, l -> piece(i, l, peak = -3f) }, gain = 1f).single()
        assertEquals(2f, full.gainDb); assertEquals(LevelHeld.Headroom, full.held)
        assertEquals(0f, levelHints(listOf(-20f, -20f, -32f, -20f).mapIndexed { i, l -> piece(i, l, peak = -3f) }, gain = 2f).single().gainDb)
    }

    /** Ten minutes and an hour: how long it takes to think, not to read. */
    @Test fun anHourIsNoTrouble() {
        val x = of("rap-noisy"); val one = x.map.hops
        val v = FloatArray(360_000 * MAP_VALUES) { i -> val h = (i / MAP_VALUES) % one; when (val k = i % MAP_VALUES) { 0 -> x.map.rms(h); 1 -> x.map.peak(h); else -> x.map.band(h, k - 2) } }
        val t = System.nanoTime()
        val r = SoundRead(SoundMap(48000, 480, 0, v))
        val first = (System.nanoTime() - t) / 1e9
        for (m in ChopMode.entries) assertTrue(r.cuts(ChopSettings(m), BeatGrid(0.0, 24000.0)).size < MAX_PIECES)
        val seconds = (System.nanoTime() - t) / 1e9
        println("AUTOCHOP an hour: %.2f s at first, %.2f s with every kind of cut".format(first, seconds))
        assertTrue("$seconds", seconds < 30)
    }

    @Test fun theSameSoundGivesTheSameCuts() {
        for (x in all.values) for (m in ChopMode.entries) assertEquals(x.cut(m), SoundRead(x.map).cuts(ChopSettings(m)))
    }
}
