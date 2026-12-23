package org.paw.app.model
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MixMeasurementTest {
    @Test fun measuredLevelsRetainUnitsAndPreClipWarning() {
        val m = MixMeasurement.parse("""{"lufs":-12.34,"samplePeakDbfs":0.1,"truePeakDbtp":1.25,"frames":96000,"clippedSamples":45}""")
        assertEquals("-12.3 LUFS", m.level(m.lufs, "LUFS"))
        assertEquals("1.3 dBTP", m.level(m.truePeakDbtp, "dBTP"))
        assertEquals(45L, m.clippedSamples)
        assertFalse(m.silent)
    }
    @Test fun silenceAndBelowGateAreNotFakeZeroLufs() {
        val silent = MixMeasurement.parse("""{"lufs":null,"samplePeakDbfs":null,"truePeakDbtp":null,"frames":48000,"clippedSamples":0}""")
        assertTrue(silent.silent)
        assertNull(silent.lufs)
        assertEquals("— LUFS", silent.level(silent.lufs, "LUFS"))
        val below = MixMeasurement.parse("""{"lufs":null,"samplePeakDbfs":-90,"truePeakDbtp":-89.9,"frames":48000,"clippedSamples":0}""")
        assertFalse(below.silent)
        assertNull(below.lufs)
    }
    @Test fun invalidMeasurementsAreRejected() {
        assertTrue(runCatching { MixMeasurement.parse("""{"lufs":-12,"samplePeakDbfs":-1,"truePeakDbtp":-2,"frames":48000,"clippedSamples":0}""") }.isFailure)
        assertTrue(runCatching { MixMeasurement.parse("missing take") }.isFailure)
    }
}
