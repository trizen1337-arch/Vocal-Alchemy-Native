package org.paw.app.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.paw.app.barvis.beatFacts
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Make a beat": what a style and a number have to come to, always. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BeatMakerTest {
    private val kits = KitStore(ApplicationProvider.getApplicationContext<Context>())
    private fun make(r: BeatRecipe) = makeBeat(r, kits::kit)
    private fun some() = BeatStyle.entries.flatMap { s -> (1..60).map { BeatRecipe(s, it * 1013, length = BeatLength.entries[it % 2]) } }

    /** The website's test holds its own maker to the same file (web/test/studio.js). */
    @Test fun aNumberIsTheSameBeatEverywhere() {
        val lines = javaClass.getResource("/beats.txt")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(lines.size > 70)
        for (line in lines) {
            val (what, print) = line.split(" = ")
            val (style, seed, variant, melody, drums) = what.split(' ')
            val fresh = buildMap { if (melody != "0") put(BeatLayer.Melody, melody.toInt()); if (drums != "0") put(BeatLayer.Drums, drums.toInt()) }
            assertEquals(what, print, make(BeatRecipe(BeatStyle.valueOf(style), seed.toInt(), variant.toInt(), fresh = fresh, length = BeatLength.valueOf(what.substringAfterLast(' ')))).fingerprint())
        }
    }

    @Test fun everythingInItCanBePlayed() {
        for (r in some()) {
            val made = make(r)
            val s = made.song
            val bars = made.sections.sumOf { it.bars }
            assertTrue(r.name, s.tempoBpm.toInt() in r.style.tempo)
            assertEquals(r.name, listOf(TRACK_BEAT) + List(s.tracks.size - 1) { TRACK_INSTRUMENT }, s.tracks.map { it.kind })
            assertTrue("${r.name}: ${s.tracks.map { it.name }}", s.tracks.size in (if (r.style.band) 5..8 else 6..8) && s.tracks.all { it.part != null })
            for (t in s.tracks) {
                assertTrue(r.name, t.clips.isNotEmpty() && t.clips.first().start >= 0 && t.clips.last().end <= s.barStartFrame(bars))
                assertTrue("${r.name}, ${t.name}: clips over each other", t.clips.sortedBy { it.start }.zipWithNext { a, b -> a.end <= b.start }.all { it })
                assertTrue(r.name, t.clips.all { s.pattern(it.pattern)?.track == t.id })
            }
            val pads = s.tracks[0].samples.map { it.id }.toSet()
            for (p in s.patterns) {
                assertTrue("${r.name}, ${p.name}", p.hits.isNotEmpty() || p.notes.isNotEmpty())
                assertTrue("${r.name}, ${p.name}", p.hits.all { it.sample in pads && it.tick in 0 until p.lengthTicks && it.velocity > 0f && it.velocity <= 1f })
                assertTrue("${r.name}, ${p.name}", p.notes.all { it.pitch in 21..108 && it.tick >= 0 && it.length > 0 && it.tick + it.length <= p.lengthTicks && it.velocity in 1..127 })
            }
            assertTrue(r.name, made.hook.bars >= 8)
        }
    }

    @Test fun onlyWhatIsAskedForIsNew() {
        fun MadeBeat.of(track: Int) = song.patterns.filter { it.track == track }.map { it.hits to it.notes }
        fun MadeBeat.tune() = song.tracks.first { it.part == MixRole.Melody && it.id == 4 }.id
        var moved = 0
        for (r in some()) {
            val a = make(r)
            val tune = make(r.copy(fresh = mapOf(BeatLayer.Melody to 77)))
            assertEquals(r.name, a.of(1), tune.of(1))
            assertEquals(r.name, a.of(2), tune.of(2))
            assertEquals(r.name, a.of(3), tune.of(3))
            assertNotEquals(r.name, a.of(a.tune()), tune.of(tune.tune()))
            val drums = make(r.copy(fresh = mapOf(BeatLayer.Drums to 77)))
            assertNotEquals(r.name, a.of(1), drums.of(1))
            assertEquals(r.name, a.of(3), drums.of(3))
            assertEquals(r.name, a.of(4), drums.of(4))
            val close = make(r.copy(variant = 1))
            assertEquals(r.name, listOf(a.key, a.chords, a.song.tempoBpm), listOf(close.key, close.chords, close.song.tempoBpm))
            if (close.fingerprint() != a.fingerprint()) moved++
        }
        assertTrue("a variation is another beat: $moved of ${some().size}", moved > some().size * 97 / 100)
    }

    @Test fun itIsSavedAndOpenedAsItWas() {
        for (r in some().filterIndexed { i, _ -> i % 5 == 0 }) {
            val a = make(r)
            val song = a.song.withUids()
            val back = songFromJson(song.toJson())
            assertEquals(r.name, song, back)
            assertEquals(r.name, a.fingerprint(), a.copy(song = back).fingerprint())
        }
    }

    @Test fun aStretchOfItIsASongOfItsOwn() {
        val made = make(BeatRecipe(BeatStyle.Drill, 5, length = BeatLength.Full))
        val hook = made.song.cutOut(made.hook.bar, 8)
        assertEquals(0, hook.tracks.flatMap { it.clips }.minOf { it.start })
        assertEquals(made.song.barStartFrame(made.hook.bar + 8) - made.song.barStartFrame(made.hook.bar), hook.tracks.flatMap { it.clips }.maxOf { it.end })
    }

    /** A track the mix never hears would stay as loud as it was written down. */
    @Test fun aMixHearsEveryTrack() {
        for (r in some()) {
            val made = make(r)
            val s = made.forMixing()
            assertEquals(r.name, made.song.tracks.map { it.id }, s.tracks.map { it.id })
            assertTrue(r.name, s.tracks.all { t -> t.clips.isNotEmpty() && t.clips.all { it.start >= 0 && it.end <= s.barStartFrame(8) + 1 } })
        }
    }

    /** Sounds are asked for by their place in the file: this is that file. */
    @Test fun theSoundsStandWhereItLooksForThem() {
        val bytes = File("src/main/assets/starter.sf2").readBytes()
        val at = (0 until bytes.size - 8).last { i -> bytes[i] == 'p'.code.toByte() && String(bytes, i, 4, Charsets.ISO_8859_1) == "phdr" }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val names = HashMap<Int, String>()
        for (i in 0 until b.getInt(at + 4) / 38 - 1) {
            val o = at + 8 + i * 38
            if (b.getShort(o + 22).toInt() == 0) names[b.getShort(o + 20).toInt()] = String(bytes, o, 20, Charsets.ISO_8859_1).substringBefore('\u0000')
        }
        assertEquals(STARTER_ORDER, STARTER_ORDER.indices.map { names[it] })
    }

    /** What Barvis reads out of a song beside somebody who writes to it. */
    @Test fun aMadeBeatSaysWhatItIsAndWhereItsPartsAre() {
        for (style in BeatStyle.entries) {
            val made = make(BeatRecipe(style, seed = 14786)); val f = made.song.copy(name = "${style.title} 14786").beatFacts()
            assertEquals(style, f.style)
            assertEquals(made.song.tempoBpm, f.bpm.toFloat(), 1f)
            assertEquals("$style", "Hook", f.partAt(made.hook.bar)?.name)
            assertEquals("$style", "Verse", made.sections.firstOrNull { it.name == "Verse" }?.let { f.partAt(it.bar)?.name } ?: "Verse")
        }
    }
}
