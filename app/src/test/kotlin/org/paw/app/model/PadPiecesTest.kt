package org.paw.app.model

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What pieces of a recording become on pads. What that sounds like is the end of tools/autochop_sanity.cpp. */
class PadPiecesTest {
    private val clip = Clip(id = 5, take = "audio/lead.wav", srcStart = 1_000, length = 480_000, start = 96_000, fadeIn = 4_800, fadeOut = 9_600, gain = 1.5f)
    private val cuts = listOf(144_000L, 200_000L, 400_000L)
    private fun pads(n: Int, from: Int = 1) = List(n) { Sample(from + it, "P${from + it}", KIT_PREFIX + "trap-1/0$it.wav", 0, 24_000, gain = 0.5f, pitch = 3f, pan = 0.2f, group = 1, place = it, uid = "u${from + it}") }
    private fun sounds(n: Int, seconds: Int = 1) = List(n) { Sample(0, "Lead ${it + 1}", "audio/lead.wav", it * 48_000L, seconds * 48_000L, gain = 1.5f, fadeIn = 1f, fadeOut = 10f) }

    @Test fun aPieceIsTheRecordingFromCutToCut() {
        val p = padPieces(clip, cuts, attacks = setOf(200_000L), kinds = listOf(SegmentKind.Sound, SegmentKind.Silent), name = "Lead", fadeMs = 10)
        assertEquals(listOf(96_000L, 144_000L, 200_000L, 400_000L), p.map { it.start })
        assertEquals(listOf(1_000L, 49_000L, 105_000L, 305_000L), p.map { it.sound.srcStart })
        assertEquals("end to end", clip.length, p.sumOf { it.sound.length })
        p.zipWithNext { a, b -> assertEquals(a.sound.srcStart + a.sound.length, b.sound.srcStart) }
        assertTrue(p.all { it.sound.gain == 1.5f && it.sound.take == clip.take && it.sound.pitch == 0f && it.sound.from == 0f && it.sound.to == 1f })
        // The clip's own fades outside, short ones at the cuts, next to none before a hit.
        assertEquals(listOf(100f, 10f, 1f, 10f), p.map { it.sound.fadeIn })
        assertEquals(listOf(10f, 10f, 10f, 200f), p.map { it.sound.fadeOut })
        assertEquals(listOf("Lead 1", "Lead 2", "Lead 3", "Lead 4"), p.map { it.sound.name })
        assertEquals(listOf(SegmentKind.Sound, SegmentKind.Silent, SegmentKind.Sound, SegmentKind.Sound), p.map { it.kind })
        // Without fades it would click, and a short one isn't faded away.
        assertEquals(1f to 5f, padPieces(clip, cuts, emptySet(), emptyList(), "", 0)[1].sound.let { it.fadeIn to it.fadeOut })
        val short = padPieces(clip.copy(length = 480, fadeIn = 0, fadeOut = 0), emptyList(), emptySet(), emptyList(), "x", 100).single().sound
        assertEquals(1f to 5f, short.fadeIn to short.fadeOut)
        // The number stays readable, and a level stays within what a project file takes.
        val long = padPieces(clip.copy(gain = 400f), cuts, emptySet(), emptyList(), "A name that is longer than a pad", 10)[2].sound
        assertEquals("A name that is longer 3", long.name); assertEquals(MAX_PAD_GAIN, long.gain)
    }

    @Test fun aLongPieceIsCutToWhatAPadHolds() {
        val p = padPieces(clip.copy(length = 40L * SAMPLE_RATE), emptyList(), emptySet(), emptyList(), "Lead", 10).single()
        assertTrue(p.tooLong); assertEquals(MAX_PAD_FRAMES, p.sound.length); assertEquals(40L * SAMPLE_RATE, p.length)
        assertEquals("not the clip's own fade: that comes later", 5f, p.sound.fadeOut)
    }

    @Test fun whatWasChoppedBeforeComesInItsOrder() {
        val song = Song(name = "S", tracks = listOf(Track(1, "Lead", clips = listOf(Clip(id = 2, take = "audio/first.wav", srcStart = 0, length = 700_000, start = 0), clip))), nextClipId = 10)
        val done = song.chopped(1, 5, cuts, listOf(PieceEdit(), PieceEdit(out = true), PieceEdit(gainDb = 6f), PieceEdit()))!!.song
        val moved = done.copy(tracks = done.tracks.map { t -> t.copy(clips = t.clips.map { if (it.start == 400_000L) it.copy(start = 0) else it } + t.clips.first { it.start == 200_000L }.copy(id = 40, start = 900_000)) })
        val p = moved.track(1)!!.cutPieces(5)
        // The silenced one is no piece, and one that was copied counts once.
        assertEquals(listOf(0L, 96_000L, 200_000L), p.map { it.start })
        assertEquals(listOf(305_000L, 1_000L, 105_000L), p.map { it.sound.srcStart })
        assertEquals(1.5f * 1.9953f, p[2].sound.gain, 0.001f)
        assertTrue(song.track(1)!!.cutPieces(99).isEmpty())
    }

    @Test fun freePadsAreFilledBehindTheLast() {
        val f = pads(16).filledWith(sounds(5), emptySet(), nextId = 50)
        assertEquals(pads(16), f.pads.take(16)); assertEquals(listOf(50, 51, 52, 53, 54), f.got); assertEquals(55, f.nextId)
        assertEquals(sounds(5).map { it.srcStart }, f.pads.drop(16).map { it.srcStart })
        assertEquals(0 to 0, f.replaced to f.left)
        // More than there is room for: the first ones, and it says how many not.
        val many = pads(16).filledWith(sounds(40), emptySet(), 50)
        assertEquals(MAX_PADS, many.pads.size); assertEquals(24, many.left); assertEquals("Lead 16", many.pads.last().name); assertTrue(!many.heavy)
        assertEquals(3, pads(MAX_PADS).filledWith(sounds(3), emptySet(), 50).left)
        assertEquals(MAX_PADS, emptyList<Sample>().filledWith(sounds(40), emptySet(), 1).got.size)
    }

    @Test fun replacedPadsKeepTheirPlaceAndStepsAndNothingElse() {
        val f = pads(4).filledWith(sounds(3), setOf(4, 2), nextId = 50)
        assertEquals(listOf(1, 2, 3, 4, 50), f.pads.map { it.id }); assertEquals(listOf(2, 4, 50), f.got); assertEquals(2, f.replaced)
        assertEquals(listOf("P1", "Lead 1", "P3", "Lead 2", "Lead 3"), f.pads.map { it.name })
        assertEquals(sounds(1)[0].copy(id = 2, uid = "u2"), f.pads[1])
        assertEquals(pads(4)[2], f.pads[2])
        // Fewer sounds than pads that were picked: the rest is left alone.
        assertEquals(pads(4).drop(1), pads(4).filledWith(sounds(1), setOf(1, 2, 3), 50).pads.drop(1))
    }

    @Test fun memoryIsKeptWithinWhatAPhoneHas() {
        val f = emptyList<Sample>().filledWith(sounds(20, seconds = 30), emptySet(), 1)
        assertEquals(8, f.got.size); assertEquals(12, f.left); assertTrue(f.heavy)
        assertTrue(emptyList<Sample>().filledWith(sounds(1, 30), emptySet(), 1, elsewhere = 230L * SAMPLE_RATE).got.isEmpty())
        // What is replaced makes room; a kit's own sounds don't count.
        assertEquals(8, f.pads.filledWith(sounds(8, 30), f.pads.map { it.id }.toSet(), 40).got.size)
        assertEquals(8, pads(16).filledWith(sounds(8, 30), emptySet(), 40).got.size)
    }

    /** Drum hits, vocal chops, instrumental samples and slices on the beat, from what AutoChop finds in them to the pads. */
    @Test fun everyKindOfSoundGetsThere() {
        fun fromSound(file: String, mode: ChopMode, perBeat: Float = 1f): Pair<List<PadPiece>, List<Cut>> {
            val sound = chopSound(File("src/test/resources/autochop/$file.map").takeIf { it.exists() } ?: File("app/src/test/resources/autochop/$file.map"))
            val whole = Clip(id = 1, take = "audio/$file.wav", srcStart = 0, length = sound.frames, start = 48_000, gain = 1.2f)
            val set = ChopSettings(mode, perBeat = perBeat)
            val grid = BeatGrid(0.0, 48_000 * 60 / (sound.bpm.takeIf { it > 0 } ?: 92.0) / perBeat, 1.0 / perBeat)
            val cuts = sound.read.cuts(set, grid)
            val parts = sound.read.segments(whole.take, cuts, sound.frames, grid, set.sensitivity)
            val at = cuts.map { whole.onTimeline(it.at) }
            val p = padPieces(whole, at, cuts.filter { it.struck }.map { whole.onTimeline(it.at) }.toSet(), parts.map { it.kind }, file, set.fadeMs)
            assertEquals(file, parts.map { it.start to it.length }, p.map { it.sound.srcStart to it.length })
            // On an empty track: in order, never on top of each other, as many as there is room for.
            val f = emptyList<Sample>().filledWith(p.filter { it.kind != SegmentKind.Silent }.map { it.sound }, emptySet(), 1)
            assertEquals(file, minOf(MAX_PADS, p.count { it.kind != SegmentKind.Silent }), f.got.size)
            f.pads.zipWithNext { a, b -> assertTrue(file, a.srcStart + a.length <= b.srcStart) }
            assertTrue(file, f.pads.all { it.gain == 1.2f && it.fadeIn >= 1f && it.fadeOut >= 1f })
            return p to cuts
        }
        for (drums in listOf("drum-loop", "real-drums-live", "real-drums-studio")) fromSound(drums, ChopMode.Hits).let { (p, _) ->
            assertTrue("$drums: ${p.size}", p.size > 20); assertTrue("hits keep their start", p.drop(1).all { it.sound.fadeIn == 1f })
        }
        for (voice in listOf("rap-clean", "rap-noisy", "singing", "speech")) fromSound(voice, ChopMode.Phrases).let { (p, _) ->
            assertTrue("$voice: ${p.size}", p.size in 4..32); assertTrue("cut in a pause", p.drop(1).all { it.sound.fadeIn == 10f })
        }
        for (sample in listOf("instrumental", "real-piano-and-bass", "guitar")) for (mode in listOf(ChopMode.Hits, ChopMode.Auto)) assertTrue("$sample $mode", fromSound(sample, mode).first.size >= 2)
        for (loop in listOf("drum-loop", "instrumental", "guitar")) {
            val (p, _) = fromSound(loop, ChopMode.Beat)
            assertTrue("$loop: ${p.size}", p.size > 8)
            val usual = p.drop(1).dropLast(1).map { it.length }.sorted().let { it[it.size / 2] }
            // But for a hit that came a little before or after the line: the cut goes ahead of it, at either end.
            assertTrue("$loop: slices of one length", p.drop(1).dropLast(1).all { kotlin.math.abs(it.length - usual) <= 48 * 90 })
        }
    }
}
