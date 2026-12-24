package org.paw.app.ui

import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.PeakData

/**
 * What a clip's waveform shows, column by column: the right piece of the take,
 * whole peaks, and a smooth edge at any level and any zoom.
 */
class WaveLinesTest {
    private val bucket = 256
    private val height = 100f

    /** Silent take with a single full-scale bucket at [burstBucket]. */
    private fun peaks(buckets: Int, burstBucket: Int): PeakData {
        val data = ShortArray(buckets * 2)
        data[2 * burstBucket] = -32767
        data[2 * burstBucket + 1] = 32767
        return PeakData(data, bucket, buckets.toLong() * bucket)
    }

    private fun lines(p: PeakData, srcStart: Long, perPx: Double, cols: Int, first: Int = 0, total: Int = cols, h: Float = height, gain: Float = 1f) =
        waveLines(p, srcStart, perPx, first, cols, total, h, 0f, gain)

    /** How far each column goes up from the middle. */
    private fun ups(lines: FloatArray, h: Float = height) = List(lines.size / 4) { h / 2 - lines[4 * it + 1] }

    /** The columns with a peak, which reaches the edge, and those with any sound. */
    private fun full(lines: FloatArray) = ups(lines).withIndex().filter { it.value > 49.9f }.map { it.index }
    private fun lit(lines: FloatArray) = ups(lines).withIndex().filter { it.value > 1f }.map { it.index }

    /** The regression: the per-column end frame was clamped before the trim
     *  was added, so later audio smeared leftward after a left trim. */
    @Test
    fun trimmedClipDrawsTheBurstWhereItSits() {
        val perPx = 512.0                      // frames per column, two whole buckets
        val srcStart = 40L * 512               // a 40-column left trim
        val burstFrame = srcStart + 100 * 512
        val p = peaks(buckets = 1000, burstBucket = (burstFrame / bucket).toInt())
        val lines = lines(p, srcStart, perPx, 200)
        assertEquals(listOf(100), full(lines))
        assertEquals("a soft edge of one column and no more", listOf(99, 100, 101), lit(lines))
    }

    @Test
    fun untrimmedClipIsUnchanged() {
        val p = peaks(buckets = 1000, burstBucket = 60)
        assertEquals(listOf(30), full(lines(p, 0, 512.0, 100)))
    }

    @Test
    fun aClipShowsNothingFromBeyondItsEnds() {
        // The burst is in the very next column before the clip, then after it.
        val p = peaks(buckets = 100, burstBucket = 29)
        assertTrue(lit(lines(p, 30L * bucket, 256.0, 20)).isEmpty())
        assertTrue(lit(lines(p, 9L * bucket, 256.0, 20)).isEmpty())
    }

    /** A take that peaks at -50 dBFS, turned up 36 dB, in a lane as tall as
     *  they get. In 8 bits its edge moved in steps of 18 pixels. */
    @Test
    fun aQuietTakeTurnedUpHasNoSteps() {
        val n = 2000
        val data = ShortArray(n * 2)
        for (i in 0 until n) {
            val v = (sqrt(0.003f * i / n) * 32767f).toInt()
            data[2 * i] = (-v).toShort()
            data[2 * i + 1] = v.toShort()
        }
        val up = ups(lines(PeakData(data, bucket, n.toLong() * bucket), 0, 512.0, 1000, h = 577f, gain = 63f), 577f)
        assertTrue("it is a ramp", up.last() > 100f)
        // The square root is steep where it starts.
        for (i in 101 until up.size) assertTrue("column $i: ${up[i - 1]} to ${up[i]}", abs(up[i] - up[i - 1]) < 0.7f && up[i] >= up[i - 1] - 0.2f)
    }

    /** Closer in than a bucket the edge is a slope from one to the next. */
    @Test
    fun closeInThereAreSlopesAndNotStairs() {
        val up = ups(lines(peaks(buckets = 20, burstBucket = 10), 0, 16.0, 320))
        val top = up.indexOf(up.max())
        assertTrue("the peak is in its bucket: $top", top in 160..175)
        assertTrue(up.max() > 48f)
        for (i in 1 until up.size) assertTrue("column $i", abs(up[i] - up[i - 1]) < 4f)
    }

    @Test
    fun silenceIsAThinLine() {
        val lines = lines(PeakData(ShortArray(200), bucket, 100L * bucket), 0, 512.0, 50)
        for (c in 0 until 50) assertEquals(1.5f, lines[4 * c + 3] - lines[4 * c + 1], 1e-3f)
    }

    /** Tiles are cut from one wave: the same column is the same in any of them. */
    @Test
    fun tilesMeetWithoutASeam() {
        val data = ShortArray(4000) { i -> (((i / 2 * 7919) % 30000) * if (i % 2 == 0) -1 else 1).toShort() }
        val p = PeakData(data, bucket, 2000L * bucket)
        val whole = lines(p, 777, 300.0, 1000)
        val joined = ups(lines(p, 777, 300.0, 400, 0, 1000)) + ups(lines(p, 777, 300.0, 600, 400, 1000))
        assertArrayEquals(ups(whole).toFloatArray(), joined.toFloatArray(), 0f)
    }

    /** From far away no peak is lost, however many buckets share a column. */
    @Test
    fun aPeakIsSeenFromAnyDistance() {
        val p = peaks(buckets = 100_000, burstBucket = 54_321)
        for (perPx in listOf(300.0, 2_500.0, 40_000.0, 60_000.0)) {
            val cols = (100_000L * bucket / perPx).toInt()
            val seen = full(lines(p, 0, perPx, cols))
            // In the column it starts in, and in the next when it runs over.
            assertEquals("$perPx", (54_321L * bucket / perPx).toInt(), seen.first())
            assertTrue("$perPx: $seen", seen.size <= 2)
        }
    }
}
