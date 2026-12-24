package org.paw.app.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The list on screen against what the engine really has. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EffectLibraryTest {
    private val engine = parseEffectCatalog(javaClass.classLoader!!.getResource("effects.json")!!.readText())

    @Test fun everyEffectIsInTheListOnce() {
        assertEquals(engine.map { it.id }.toSet() - TUNE_ID, LibraryEffect.entries.map { it.id }.toSet())
        assertEquals(LibraryEffect.entries.size, LibraryEffect.entries.map { it.id }.distinct().size)
        assertEquals(LibraryEffect.entries.size, LibraryEffect.entries.map { it.title }.distinct().size)
        for (k in EffectKind.entries) assertTrue(k.title, LibraryEffect.entries.any { it.kind == k })
    }

    @Test fun everyStartIsAPlaceOnItsControls() {
        for (e in LibraryEffect.entries) {
            val ports = engine.single { it.id == e.id }.ports
            assertEquals(e.title, ports.size, e.start.size)
            ports.zip(e.start).forEach { (p, v) -> assertTrue("${e.title} ${p.name} $v", v in p.min..p.max) }
            assertEquals(e.title, e.id in TIMED, e.note != null)
            if (e.id in TIMED) assertTrue(ports[0].name == "Time (ms)")
            val fresh = e.fresh(ports, 100f)
            assertEquals(e.note?.ms(100f) ?: e.start[0], fresh.values[0])
        }
    }

    /** Depth and Space take each one from nothing to itself, inside its range. */
    @Test fun everyEffectCanBeTurnedDown() {
        for (e in LibraryEffect.entries) {
            val ports = engine.single { it.id == e.id }.ports
            val full = e.fresh(ports, 120f)
            assertEquals(full, full.scaled(1f))
            val half = full.scaled(0.5f)
            assertEquals(e.title, full.values.size, half.values.size)
            // A ratio starts at 1, though the fast one's own control ends at 2.
            ports.zip(half.values).forEach { (p, v) -> assertTrue("${e.title} ${p.name} $v", v in minOf(p.min, 1f)..p.max) }
            if (e != LibraryEffect.VoiceShifter && full.values.any { it != 0f } && e != LibraryEffect.ThreeBand) assertTrue(e.title, half != full)
        }
    }

    @Test fun aWordFindsWhatItMeans() {
        fun found(words: String) = LibraryEffect.entries.filter { it.matches(words) }
        assertTrue(LibraryEffect.Echo in found("ping pong"))
        assertTrue(LibraryEffect.Pumper in found("sidechain"))
        assertTrue(LibraryEffect.MovingFilter in found("Wah"))
        assertTrue(found("reverb").containsAll(listOf(LibraryEffect.Room, LibraryEffect.Plate, LibraryEffect.Spring, LibraryEffect.Shimmer)))
        assertTrue(found("grit").size >= 5)
        assertEquals(LibraryEffect.entries.toList(), found("  "))
        assertTrue(found("xylophone").isEmpty())
    }

    @Test fun stepsHaveNames() {
        assertEquals(listOf("Off", "3rd up", "5th up", "Octave up", "3rd down", "Octave down"), listOf(0, 2, 4, 7, -2, -7).map(::stepName))
    }

    /** The picture against the filters on paper, as library_sanity.cpp holds
     *  the engine against them. */
    @Test fun theCurveIsWhatTheFiltersDo() {
        val flat = LibraryEffect.PictureEq.start.toMutableList().also { it[0] = 20f }
        fun with(vararg set: Pair<Int, Float>) = EqCurve(flat.toMutableList().also { for ((i, v) in set) it[i] = v }, 48_000f)
        for (hz in listOf(30f, 1000f, 15_000f)) assertEquals(0f, with().db(hz), 1e-4f)
        assertEquals(-12f, with(4 to -12f, 3 to 300f).db(300f), 0.01f)
        assertEquals(9f, with(7 to 9f, 6 to 6000f, 8 to 4f).db(6000f), 0.01f)
        assertEquals(-3.01f, with(0 to 200f).db(200f), 0.02f)
        assertEquals(-24.1f, with(0 to 200f).db(50f), 0.2f)
        assertEquals(-3.01f, with(14 to 5000f).db(5000f), 0.02f)
        assertEquals(6f, with(1 to 200f, 2 to 6f).db(20f), 0.1f)
        assertEquals(3f, with(1 to 200f, 2 to 6f).db(200f), 0.1f)
        assertEquals(-8f, with(12 to 6000f, 13 to -8f).db(20_000f), 0.2f)
        assertEquals(-4f, with(12 to 6000f, 13 to -8f).db(6000f), 0.1f)
        assertEquals(0f, with(12 to 6000f, 13 to -8f).db(100f), 0.05f)
        assertEquals(5f, with(PICTURE_EQ_LEVEL to 5f).db(1000f), 1e-4f)
    }

    @Test fun theSpectrumReadsATonesLevel() {
        val size = 2048
        val out = FloatArray(size / 2)
        val at = 100  // a whole number of waves in the window
        Spectrum(size).of(FloatArray(size) { (0.25 * sin(2 * PI * at * it / size)).toFloat() }, out)
        assertEquals(-12.04f, out[at], 0.05f)
        for (i in out.indices) if (abs(i - at) > 2) assertTrue("$i ${out[i]}", out[i] < -90f)
    }
}
