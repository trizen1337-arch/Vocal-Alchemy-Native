package org.paw.app.model

import kotlin.math.max
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// A stand-in for the renderer: input gain moves loudness one to one, limiter
// drive gains less the harder it is pushed. tools/ has the real DSP.
class AutoMasterTest {
    private var renders = 0

    private fun mix(lufs: Double, overshoot: Double = 0.0): suspend (List<Effect>) -> MixMeasurement = { fx ->
        renders++
        val gain = fx.firstOrNull { it.pluginId == "builtin:paw_gain" }?.values?.get(0)?.toDouble() ?: 0.0
        val lim = fx.lastOrNull { it.pluginId == "builtin:paw_tplimiter" }?.values
        val drive = lim?.let { (it[1] - it[0]).toDouble() } ?: 0.0
        val out = lufs + gain + drive - max(0.0, drive - 4) * 0.35
        val peak = lim?.let { it[1] + overshoot } ?: (lufs + 14)
        MixMeasurement(out, peak - 0.3, peak, 48_000, 0)
    }

    @Test
    fun quietAndLoudMixesEndUpEquallyLoud() = runBlocking {
        for (strength in listOf(MasteringStrength.Light, MasteringStrength.Normal)) {
            val results = listOf(-33.0, -22.0, -13.0).map { levelMaster(MasteringPreset.Balanced, strength, mix(it)) }
            for (r in results) {
                assertTrue(r.onTarget)
                assertEquals(strength.targetLufs, r.measured.lufs!!, 0.5)
                assertTrue(r.measured.truePeakDbtp!! <= MASTER_CEILING_DBTP + 0.05)
            }
        }
        assertTrue("$renders renders", renders <= 6 * 8)
    }

    @Test
    fun aPeakThatSlipsThroughLowersTheCeiling() = runBlocking {
        val r = levelMaster(MasteringPreset.Punch, MasteringStrength.Light, mix(-20.0, overshoot = 0.9))
        assertTrue(r.measured.truePeakDbtp!! <= MASTER_CEILING_DBTP + 0.05)
    }

    @Test
    fun aMixThatCannotGetThereSaysSo() = runBlocking {
        val r = levelMaster(MasteringPreset.Balanced, MasteringStrength.Strong) { fx ->
            mix(-20.0)(fx).let { if (fx.isEmpty()) it else it.copy(lufs = minOf(it.lufs!!, -13.0)) }
        }
        assertFalse(r.onTarget)
        // The limiter is never driven past what it can do cleanly.
        val limiter = r.effects.last().values
        assertTrue(limiter[1] - limiter[0] <= 14.01f)
    }

    /** The last try is over the ceiling: an earlier one that was not is used. */
    @Test
    fun aLastTryOverTheCeilingIsNotReturned() = runBlocking {
        var n = 0
        val r = levelMaster(MasteringPreset.Balanced, MasteringStrength.Normal) { fx ->
            val m = mix(-20.0)(fx)
            // Never quite loud enough, and only the third try is clean.
            if (fx.isEmpty()) m else { n++; m.copy(lufs = -12.0, truePeakDbtp = if (n == 3) -1.1 else -0.4) }
        }
        assertTrue(r.peakSafe)
        assertEquals(-1.1, r.measured.truePeakDbtp!!, 0.0)
        assertFalse(r.onTarget)
    }

    @Test
    fun aMixThatNeverGetsUnderTheCeilingIsRefused() {
        for (peak in listOf(-0.9, 0.7, null)) {
            val e = runCatching {
                runBlocking {
                    levelMaster(MasteringPreset.Punch, MasteringStrength.Strong) { fx -> mix(-20.0)(fx).copy(truePeakDbtp = peak) }
                }
            }.exceptionOrNull()
            assertTrue("$peak: $e", e is IllegalStateException && e.message!!.contains("peaks"))
        }
    }

    @Test
    fun silenceIsRefused() {
        val silent = MixMeasurement(null, null, null, 48_000, 0)
        val e = runCatching { runBlocking { levelMaster(MasteringPreset.Warm, MasteringStrength.Light) { silent } } }
        assertTrue(e.exceptionOrNull() is IllegalStateException)
    }
}
