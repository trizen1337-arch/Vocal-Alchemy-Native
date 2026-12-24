package org.paw.app.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One point on the Picture EQ's curve: which of the effect's controls it
 *  moves. A cut has a place only, a shelf also a height, a bell also a width. */
enum class EqPoint(val title: String, val hz: Int, val db: Int = -1, val q: Int = -1) {
    LowCut("Low cut", 0), LowShelf("Low", 1, 2),
    Bell1("Bell 1", 3, 4, 5), Bell2("Bell 2", 6, 7, 8), Bell3("Bell 3", 9, 10, 11),
    HighShelf("High", 12, 13), HighCut("High cut", 14),
}

const val PICTURE_EQ_LEVEL = 15

/** The filters of the engine's PictureEq, to be looked at: at the ends of
 *  their range the cuts are off, there as here. */
class EqCurve(values: List<Float>, private val rate: Float) {
    private class Stage(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    private val level = values[PICTURE_EQ_LEVEL]
    private val stages: List<Stage> = buildList {
        if (values[0] > 20.5f) add(cut(false, values[0]))
        if (values[2] != 0f) add(shelf(false, values[1], values[2]))
        for (p in intArrayOf(3, 6, 9)) if (values[p + 1] != 0f) add(bell(values[p], values[p + 1], values[p + 2]))
        if (values[13] != 0f) add(shelf(true, values[12], values[13]))
        if (values[14] < 19_900f) add(cut(true, values[14]))
    }

    private fun turn(hz: Float) = 2 * PI * minOf(hz, 0.45f * rate) / rate

    private fun stage(b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) =
        Stage(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)

    private fun cut(high: Boolean, hz: Float): Stage {
        val c = cos(turn(hz)); val al = sin(turn(hz)) / sqrt(2.0)
        val one = if (high) 1 - c else 1 + c
        return stage(one / 2, if (high) one else -one, one / 2, 1 + al, -2 * c, 1 - al)
    }

    private fun bell(hz: Float, db: Float, q: Float): Stage {
        val a = 10.0.pow(db / 40.0); val c = cos(turn(hz)); val al = sin(turn(hz)) / (2 * q)
        return stage(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
    }

    private fun shelf(high: Boolean, hz: Float, db: Float): Stage {
        val a = 10.0.pow(db / 40.0); val c = cos(turn(hz)) * if (high) -1 else 1
        val beta = 2 * sqrt(a) * sin(turn(hz)) / sqrt(2.0); val s = if (high) -1 else 1
        return stage(
            a * (a + 1 - (a - 1) * c + beta), s * 2 * a * (a - 1 - (a + 1) * c), a * (a + 1 - (a - 1) * c - beta),
            a + 1 + (a - 1) * c + beta, s * -2 * (a - 1 + (a + 1) * c), a + 1 + (a - 1) * c - beta,
        )
    }

    fun db(hz: Float): Float {
        val w = 2 * PI * hz / rate
        var sum = level.toDouble()
        for (s in stages) {
            val top = hypot(s.b0 + s.b1 * cos(w) + s.b2 * cos(2 * w), s.b1 * sin(w) + s.b2 * sin(2 * w))
            val low = hypot(1 + s.a1 * cos(w) + s.a2 * cos(2 * w), s.a1 * sin(w) + s.a2 * sin(2 * w))
            sum += 20 * log10(maxOf(top, 1e-9) / low)
        }
        return sum.toFloat()
    }
}

/** Turns the last frames of a sound into levels by frequency. */
class Spectrum(private val size: Int) {
    private val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() }
    private val re = FloatArray(size)
    private val im = FloatArray(size)

    /** dBFS of a tone, for each of size / 2 steps of rate / size Hz. */
    fun of(frames: FloatArray, out: FloatArray) {
        var j = 0
        for (i in 0 until size) {
            re[j] = frames[i] * window[i]
            im[j] = 0f
            var bit = size shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
        }
        var span = 2
        while (span <= size) {
            val half = span / 2
            for (k in 0 until half) {
                val c = cos(-2 * PI * k / span).toFloat(); val s = sin(-2 * PI * k / span).toFloat()
                var i = k
                while (i < size) {
                    val m = i + half
                    val x = re[m] * c - im[m] * s; val y = re[m] * s + im[m] * c
                    re[m] = re[i] - x; im[m] = im[i] - y
                    re[i] += x; im[i] += y
                    i += span
                }
            }
            span *= 2
        }
        for (i in 0 until size / 2) out[i] = 20f * log10(maxOf(4f * hypot(re[i], im[i]) / size, 1e-7f))
    }
}
