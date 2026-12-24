package org.paw.app.model

import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The arithmetic of finishing a song. What it sounds like is held to numbers
 *  by RealSessionTest on the real engine, and the parts by tools/. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MasteringTest {
    private var wholes = 0
    private var quicks = 0
    private val flat = List(15) { -30f }

    /** Input gain moves loudness one to one, drive gains less the harder it is pushed. */
    private fun out(lufs: Double, fx: List<Effect>): Double {
        val gain = fx.firstOrNull { it.pluginId == "builtin:paw_gain" }?.values?.get(0) ?: 0f
        val drive = fx.lastOrNull { it.pluginId == MAXIMIZER_ID }?.values?.get(0) ?: 0f
        return lufs + gain + drive - max(0.0, drive - 4.0) * 0.35
    }

    private fun bench(
        lufs: Double, excerptOff: Double = 1.5, short: Boolean = false, tone: SongTone = SongTone(lufs.toFloat(), -12f, flat),
        heard: (List<Effect>) -> SongTone = { tone }, peak: (Int, List<Effect>) -> Double? = { _, fx -> fx.last().values[1] + 0.02 },
        cap: Double = 0.0,
    ) = MasterBench(
        tone,
        quick = if (short) null else { fx -> quicks++; MixMeasurement(out(lufs + excerptOff, fx).coerceAtMost(cap), -2.0, -1.2, 1, 0) },
        heard = { heard(it) },
        whole = { fx -> wholes++; MixMeasurement(out(lufs, fx).coerceAtMost(cap), -2.0, peak(wholes, fx), 1, 0) },
    )

    @Test
    fun quietAndLoudMixesEndUpEquallyLoud() = runBlocking {
        for (step in listOf(0, 5, 10)) for (style in MasterStyle.entries) for (mix in listOf(-33.0, -22.0, -13.0)) for (short in listOf(true, false)) {
            wholes = 0
            val r = levelMaster(Mastering(style, step), bench(mix, short = short))
            assertTrue("$style $step $mix", r.onTarget && r.peakSafe)
            assertEquals(r.mastering.targetLufs, r.mastering.lufs!!, 0.31f)
            assertTrue("$style $step $mix took $wholes", wholes <= if (short) 5 else 2)
        }
    }

    @Test
    fun aPeakThatSlipsThroughLowersTheCeiling() = runBlocking {
        val r = levelMaster(Mastering(MasterStyle.Punch, 0), bench(-20.0, peak = { _, fx -> fx.last().values[1] + 0.9 }))
        assertTrue("${r.measured}", r.measured.truePeakDbtp!! <= MASTER_CEILING_DBTP + 0.05)
        assertTrue(r.mastering.ceilingDb < -1.8f)
    }

    /** Matching a soft song turns the mix down, not the limiter below nothing. */
    @Test
    fun aSoftReferenceIsMatchedSoftly() = runBlocking {
        val mix = SongTone(-14f, -12f, flat)
        val soft = MasterReference("Soft", SongTone(-24f, -12f, List(15) { -30f + if (it < 4) 8f else 0f }))
        for (step in listOf(0, 5, 10)) {
            val r = levelMaster(Mastering(step = step, reference = soft), bench(-14.0, tone = mix))
            assertEquals(-16f, r.mastering.targetLufs)
            assertTrue("$step ${r.mastering}", r.onTarget && r.mastering.driveDb >= 0f)
            assertEquals(-16f, r.mastering.lufs!!, 0.31f)
        }
        // Lows count for little to a meter, highs for more than they show.
        assertTrue(liftOf(mix, List(15) { if (it == 1) 6f else 0f }) < 0.4f)
        assertEquals(0f, liftOf(mix, List(15) { 0f }), 1e-3f)
        assertTrue(liftOf(mix, List(15) { if (it == 12) 6f else 0f }) in 0.8f..2f)
    }

    @Test
    fun aMixThatCannotGetThereSaysSo() = runBlocking {
        val r = levelMaster(Mastering(MasterStyle.Loud, 10), bench(-20.0, cap = -13.0))
        assertFalse(r.onTarget)
        assertTrue("never driven past what it can do cleanly", r.mastering.driveDb <= 16.01f)
    }

    /** The last try is over the ceiling: an earlier one that was not is used. */
    @Test
    fun aLastTryOverTheCeilingIsNotReturned() = runBlocking {
        val r = levelMaster(Mastering(), bench(-20.0, cap = -12.0, peak = { n, _ -> if (n == 3) -1.1 else -0.4 }))
        assertTrue(r.peakSafe)
        assertEquals(-1.1, r.measured.truePeakDbtp!!, 0.0)
        assertFalse(r.onTarget)
    }

    @Test
    fun aMixThatNeverGetsUnderTheCeilingIsRefused() {
        for (peak in listOf(-0.9, 0.7, null)) {
            val e = runCatching { runBlocking { levelMaster(Mastering(), bench(-20.0, peak = { _, _ -> peak })) } }.exceptionOrNull()
            assertTrue("$peak: $e", e is IllegalStateException && e.message!!.contains("peaks"))
        }
    }

    /** What the engine plays has to be somewhere on its controls. */
    @Test
    fun everyStyleIsTheSameRowInsideItsRange() {
        val engine = parseEffectCatalog(javaClass.classLoader!!.getResource("effects.json")!!.readText())
        val ref = MasterReference("Song", SongTone(-9f, -6f, List(15) { -30f + (it % 4) * 3 }))
        val row = Mastering().effects().map { it.pluginId }
        assertEquals(Mastering.UNITS, row.size)
        val all = MasterStyle.entries.flatMap { s -> (0..10).map { Mastering(s, it, low = 6f, mid = -6f, high = 6f) } } +
            (0..10).map { Mastering(step = it, reference = ref).roughFor(SongTone(-25f, -14f, flat)) }
        for (m in all) {
            val chain = m.roughFor(SongTone(-25f, -14f, flat)).effects()
            assertEquals(row, chain.map { it.pluginId })
            for (e in chain) {
                val ports = engine.single { it.id == e.pluginId }.ports
                assertEquals(e.pluginId, ports.size, e.values.size)
                ports.zip(e.values).forEach { (p, v) -> assertTrue("${m.title} ${m.step} ${e.pluginId} ${p.name} $v", v in p.min..p.max) }
                assertTrue(!e.bypass && e.mix in 0f..1f)
            }
            assertTrue(m.copy(on = false).effects().all { it.bypass })
        }
        assertEquals(all.size, all.map { it.effects() }.distinct().size)
        // More of it is louder, and Natural is the gentlest.
        for (s in MasterStyle.entries) assertTrue((0..10).map { Mastering(s, it).targetLufs }.zipWithNext().all { (a, b) -> b > a })
        assertEquals(MasterStyle.Natural, MasterStyle.entries.minBy { Mastering(it).targetLufs })
    }

    /** The bands together do what was wanted, neighbours and all. */
    @Test
    fun theFineEqMakesOneTonesBalanceIntoAnothers() {
        val mix = SongTone(-18f, -12f, List(15) { -30f })
        val ref = SongTone(-9f, -12f, listOf(-28f, -26f, -26f, -28f, -30f, -31f, -32f, -31f, -30f, -30f, -31f, -30f, -28f, -27f, -28f))
        val curve = matchCurve(mix, ref, 1f)
        fun together(hz: Float) = curve.indices.sumOf { b ->
            EqCurve(MutableList(16) { 0f }.also { it[0] = 20f; it[14] = 20_000f; it[6] = SongTone.BANDS_HZ[b]; it[7] = curve[b]; it[8] = 1.9f }, 48_000f).db(hz).toDouble()
        }
        val even = (3..12).map { ref.bandDb[it] - mix.bandDb[it] }.average()
        for (b in 1..13) {
            val near = (ref.bandDb[b - 1] + 2 * ref.bandDb[b] + ref.bandDb[b + 1]) / 4 + 30 - even
            assertEquals("${SongTone.BANDS_HZ[b]} Hz", near, together(SongTone.BANDS_HZ[b]), 0.4)
        }
        assertTrue(matchCurve(mix, ref.copy(lufs = -20f, bandDb = ref.bandDb.map { it - 11 }), 1f).zip(curve).all { (a, b) -> abs(a - b) < 1e-3f })
        // Where there is nothing, nothing is dragged up.
        val hollow = mix.copy(bandDb = List(15) { if (it < 3) -90f else -30f })
        assertTrue(matchCurve(hollow, ref, 1f).take(2).all { it < 4f })
        assertEquals(100f, matchWidth(mix.copy(sideDb = -40f), ref, 1f))
        assertEquals(150f, matchWidth(mix, ref.copy(sideDb = -3f), 1f))
        assertTrue(matchWidth(mix, ref.copy(sideDb = -14f), 0.5f) in 88f..90f)
    }

    /** What holding it down does to the balance is made up for as well. */
    @Test
    fun aMatchListensToWhatCameOfIt() = runBlocking {
        val mix = SongTone(-18f, -12f, flat)
        val ref = MasterReference("Bright", SongTone(-10f, -12f, List(15) { -30f + if (it >= 11) 4f else 0f }))
        // A stand-in that loses half of what the EQ adds.
        val r = levelMaster(Mastering(step = 10, reference = ref), bench(-18.0, tone = mix, heard = { fx ->
            val eq = fx.firstOrNull { it.pluginId == FINE_EQ_ID }?.values
            mix.copy(bandDb = List(15) { -30f + (eq?.get(it) ?: 0f) * 0.5f })
        }))
        val once = matchCurve(mix, ref.tone, 1f)
        assertTrue("${r.mastering.curve}", r.mastering.curve[13] > once[13] + 1f)
        assertEquals(-10f, r.mastering.targetLufs)
    }

    @Test
    fun theExcerptHasQuietAndLoudInOrder() {
        assertNull(excerptOf(List(12) { -20f to -3f }))
        val song = List(60) { (if (it < 6) -45f else -24f + it % 10) to (if (it == 33) 0f else -6f) }
        val picked = excerptOf(song)!!
        assertEquals(picked.sorted().distinct(), picked)
        assertTrue(picked.size in 8..9 && 33 in picked && picked.none { it < 6 })
        assertTrue(picked.minOf { song[it].first } < -22f && picked.maxOf { song[it].first } > -17f)
    }

    @Test
    fun itStandsAfterTheMastersOwnEffectsAndGoesWithTheSong() {
        val own = Effect("builtin:paw_chorus", listOf(1f, 2f, 3f))
        val ref = MasterReference("Song \"A\"", SongTone(-9.3f, -6.1f, List(15) { -30.5f - it }))
        val master = Track(id = MASTER_TRACK_ID, name = "Master", effects = listOf(own), inputMode = INPUT_NONE)
        for (m in listOf(Mastering(MasterStyle.Tape, 7, low = 1.5f, on = false, lufs = -10f, peakDb = -1.1f, heard = 12), Mastering(step = 3, reference = ref).roughFor(SongTone(-20f, -12f, flat)))) {
            val t = master.withMastering(m)
            assertEquals(listOf(own), t.shownEffects)
            assertEquals(listOf(own) + m.effects(), t.effects)
            val back = songFromJson(org.json.JSONObject(Song(name = "S", master = t).toJson().toString())).master
            assertEquals(m, back.mastering)
            assertEquals(t, back)
            // Its own effects can change under it, and it can go again.
            assertEquals(m.effects(), t.withShownEffects(emptyList()).effects)
            assertEquals(master, t.withMastering(null))
        }
        assertEquals(listOf(ref), referencesFromJson(referencesToJson(listOf(ref))))
    }

    /** A master from before there was a page for it makes way. */
    @Test
    fun anOlderMasterIsReplacedAndNotMasteredAgain() {
        fun ids(vararg id: String) = id.map { Effect("builtin:$it", listOf(0f)) }
        val old = listOf(
            ids("paw_limiter"), ids("paw_eq3", "paw_comp", "paw_limiter"), ids("paw_eq3", "paw_comp", "tap_tubewarmth", "paw_limiter"),
            ids("paw_gain", "paw_eq3", "paw_comp", "paw_tplimiter"), ids("paw_gain", "paw_eq3", "paw_comp", "tap_tubewarmth", "paw_tplimiter"),
        )
        val master = Track(id = MASTER_TRACK_ID, name = "Master")
        for (chain in old) assertEquals(Mastering.UNITS, master.copy(effects = chain).withMastering(Mastering()).effects.size)
        for (chain in listOf(ids("paw_eq3"), ids("paw_comp", "paw_limiter"), ids("paw_reverb"), ids("paw_eq3", "paw_comp", "paw_chorus")))
            assertEquals(chain.size + Mastering.UNITS, master.copy(effects = chain).withMastering(Mastering()).effects.size)
        assertNotNull(master.withMastering(Mastering()).mastering)
    }
}
