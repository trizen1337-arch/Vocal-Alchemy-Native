package org.paw.app.listener

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What can be measured in a finished song, for the feedback Barvis gives on
 * it. Only numbers: what they mean, and whether they are good or bad, is said
 * elsewhere (social/worker/src/listener), because that depends on the style.
 *
 * No Android and nothing but Kotlin's own library in here, so that the phone
 * and the website measure with the same code. The song comes in as stereo at
 * 48 kHz, in pieces of any length, which is what both have in hand while they
 * make the Opus file. It keeps ten small numbers a second and never the song.
 */
class SongFacts {
    companion object {
        const val RATE = 48_000
        /** A tenth of a second. */
        const val STEP = RATE / 10
        private const val FFT = 4096
        /** Where the parts of the range end, Hz: sub, bass, low mids, mids, presence, treble, air. */
        val EDGES = listOf(25, 60, 120, 350, 2000, 5000, 10_000, 16_000)
        private const val NONE = -120.0
        /** So many samples in a row at the very same height is a top that was cut off: a 40 Hz sine has four. */
        private const val FLAT = 8
        private fun db(power: Double) = if (power > 1e-12) 10 * log10(power) else NONE
    }

    // The two filters of ITU-R BS.1770 at 48 kHz, one after the other.
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        fun next(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }
    private fun shelf() = Biquad(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585)
    private fun pass() = Biquad(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621)
    private val left1 = shelf(); private val left2 = pass(); private val right1 = shelf(); private val right2 = pass()

    private var at = 0
    private var weighed = 0.0; private var ll = 0.0; private var rr = 0.0; private var lr = 0.0
    private val mid = FloatArray(STEP)
    private val sideways = FloatArray(STEP)
    private var frames = 0L

    private val loud = ArrayList<Double>()      // K-weighted power, one a step
    private val plain = ArrayList<Double>()     // unweighted power, one a step
    private val bands = ArrayList<DoubleArray>()
    private var side = 0.0; private var middle = 0.0
    private val wide = ArrayList<Double>()      // the sides against the middle, one a step, as power: middle, then side
    private var sumL = 0.0; private var sumR = 0.0; private var sumLR = 0.0
    private var peak = 0.0
    // The three highest cut-off tops of every second, highest first: more are never asked for, and a song that is cut off
    // all the way has millions.
    private val flats = ArrayList<FloatArray>()
    private val held = floatArrayOf(0f, 0f)
    private val run = intArrayOf(0, 0)
    private var last = FloatArray(0)            // the last moment, for how it ends

    private val window = FloatArray(FFT) { (0.5 - 0.5 * cos(2 * PI * it / FFT)).toFloat() }

    /** [count] frames of [stereo], left and right by turns, starting at frame [from]. */
    fun add(stereo: FloatArray, count: Int, from: Int = 0) {
        for (i in from until from + count) {
            val l = stereo[2 * i]; val r = stereo[2 * i + 1]
            val kl = left2.next(left1.next(l.toDouble())); val kr = right2.next(right1.next(r.toDouble()))
            weighed += kl * kl + kr * kr
            ll += l * l; rr += r * r; lr += l * r
            peak = max(peak, max(abs(l), abs(r)).toDouble())
            flat(0, l); flat(1, r)
            mid[at] = 0.5f * (l + r); sideways[at] = 0.5f * (l - r)
            frames++
            if (++at == STEP) step()
        }
    }

    private fun flat(ch: Int, x: Float) {
        if (abs(x) > 0.1f && abs(x - held[ch]) < 6e-5f) { if (++run[ch] == FLAT) cut(abs(x)) }
        else { run[ch] = 1; held[ch] = x }
    }

    private fun cut(high: Float) {
        val s = loud.size / 10
        while (flats.size <= s) flats.add(FloatArray(3))
        val top = flats[s]
        if (high <= top[2]) return
        val i = if (high > top[0]) 0 else if (high > top[1]) 1 else 2
        for (k in 2 downTo i + 1) top[k] = top[k - 1]
        top[i] = high
    }

    private fun step() {
        loud.add(weighed / STEP); plain.add((ll + rr) / 2 / STEP)
        sumL += ll; sumR += rr; sumLR += lr
        wide.add((ll + rr + 2 * lr) / 4); wide.add((ll + rr - 2 * lr) / 4)
        weighed = 0.0; ll = 0.0; rr = 0.0; lr = 0.0
        val m = spectrum(mid); val s = spectrum(sideways)
        val b = DoubleArray(EDGES.size - 1)
        for (k in 1 until FFT / 2) {
            val hz = k * RATE.toDouble() / FFT
            var i = 0
            while (i < b.size && hz >= EDGES[i + 1]) i++
            if (hz >= EDGES[0] && i < b.size) b[i] += m[k] + s[k]
            if (hz > 200) { middle += m[k]; side += s[k] }
        }
        bands.add(b)
        last = FloatArray(STEP) { mid[it] }
        at = 0
    }

    private fun spectrum(x: FloatArray): DoubleArray {
        val re = DoubleArray(FFT) { x[it].toDouble() * window[it] }; val im = DoubleArray(FFT)
        var j = 0
        for (i in 1 until FFT) { var bit = FFT shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t } }
        var len = 2
        while (len <= FFT) {
            val half = len / 2; val stride = FFT / len
            var i = 0
            while (i < FFT) {
                for (k in 0 until half) {
                    val wr = COS[k * stride]; val wi = -SIN[k * stride]
                    val xr = re[i + k + half] * wr - im[i + k + half] * wi; val xi = re[i + k + half] * wi + im[i + k + half] * wr
                    re[i + k + half] = re[i + k] - xr; im[i + k + half] = im[i + k] - xi
                    re[i + k] += xr; im[i + k] += xi
                }
                i += len
            }
            len = len shl 1
        }
        return DoubleArray(FFT / 2) { re[it] * re[it] + im[it] * im[it] }
    }
    private val COS = DoubleArray(FFT / 2) { cos(2 * PI * it / FFT) }
    private val SIN = DoubleArray(FFT / 2) { sin(2 * PI * it / FFT) }

    /** Everything, once the song is over. Nothing for less than five seconds or silence. */
    fun finish(): Facts? {
        val n = loud.size
        if (n < 50) return null
        val lufs = gated() ?: return null
        val seconds = frames.toDouble() / RATE

        // Three seconds at a time, one value a second.
        val curve = (0..(n - 30) step 10).map { s -> -0.691 + db((s until s + 30).sumOf { loud[it] } / 30) }
        val heard = curve.filter { it > lufs - 25 }.sorted()
        val spread = if (heard.size < 4) 0.0 else heard[(heard.size * 0.95).toInt().coerceAtMost(heard.size - 1)] - heard[(heard.size * 0.1).toInt()]

        // Silence is 60 dB under a full signal, or 45 under this song.
        val hush = max(-60.0, lufs - 45)
        val silent = plain.map { db(it) < hush }
        val head = silent.indexOfFirst { !it }.coerceAtLeast(0)
        val tail = n - 1 - silent.indexOfLast { !it }
        val gaps = ArrayList<Pair<Double, Double>>()
        var from = -1
        for (i in head until n - tail) {
            if (silent[i]) { if (from < 0) from = i } else if (from >= 0) { if (i - from >= 15) gaps.add(from / 10.0 to i / 10.0); from = -1 }
        }

        // How loud the very last 50 ms still are, against the song.
        val end = last.takeLast(RATE / 20).let { t -> db(t.sumOf { it.toDouble() * it } / max(1, t.size)) } + 0.0

        // What is left between the sounds: the quietest twentieth that isn't silence, and how much of it is up high.
        val quiet = (head until n - tail).filter { !silent[it] }.sortedBy { plain[it] }.let { it.take(max(1, it.size / 20)) }
        val floor = db(quiet.sumOf { plain[it] } / quiet.size)
        val hiss = quiet.sumOf { bands[it][5] + bands[it][6] } / max(1e-12, quiet.sumOf { q -> bands[q].sum() })

        val sound = bands.filterIndexed { i, _ -> !silent[i] }
        val mean = DoubleArray(EDGES.size - 1) { b -> sound.sumOf { it[b] } / max(1, sound.size) }
        val all = max(1e-12, mean.sum())
        val cut = flats.indices.filter { flats[it][2] > peak * 0.8 }

        val corr = sumLR / max(1e-9, sqrt(sumL * sumR))
        return Facts(
            seconds = one(seconds), lufs = one(lufs), peakDb = one(db(peak * peak)), spread = one(spread),
            curve = curve.map { it.coerceAtLeast(-70.0).roundToInt() },
            silentStart = head / 10.0, silentEnd = tail / 10.0, gaps = gaps,
            endDb = one(end - db(plain.sorted()[n / 2])), floorDb = one(floor - lufs), hiss = (hiss * 100).roundToInt() / 100.0,
            bands = mean.map { one(db(it / all)) }, sideDb = one(if (middle > 0) db(side / middle) else NONE), corr = (corr * 100).roundToInt() / 100.0,
            leftRight = one(db(max(1e-12, sumL)) - db(max(1e-12, sumR))),
            clipped = cut,
            // Whatever goes wrong with this, the rest is still worth having.
            map = runCatching { map() }.getOrDefault(emptyList()),
        )
    }

    /**
     * The song second by second, in halves of a dB: level, low end (to 120 Hz), voice range (350 to 5,000), top end (from
     * 5,000), and how wide it is. Out of what was added up already, so it costs next to nothing. What changes where is
     * worked out on the server (social/worker/src/listener/map.js), once for the phone and the website.
     */
    private fun map(): List<List<Int>> = (0 until loud.size / 10).map { s ->
        val t = s * 10 until s * 10 + 10
        fun of(vararg b: Int) = half(db(t.sumOf { i -> b.sumOf { bands[i][it] } } / 10))
        val m = t.sumOf { wide[2 * it] } / 10; val w = t.sumOf { wide[2 * it + 1] } / 10
        listOf(half(db(m + w)), of(0, 1), of(3, 4), of(5, 6), half((db(w) - db(m)).coerceIn(-40.0, 10.0)))
    }
    private fun half(x: Double) = (x * 2).roundToInt()

    private fun one(x: Double) = (x * 10).roundToInt() / 10.0

    /** Loudness of the whole as BS.1770 has it: 400 ms at a time, quiet ones left out twice. */
    private fun gated(): Double? {
        val blocks = (0..loud.size - 4).map { (loud[it] + loud[it + 1] + loud[it + 2] + loud[it + 3]) / 4 }.filter { -0.691 + db(it) > -70 }
        if (blocks.isEmpty()) return null
        val gate = -0.691 + db(blocks.average()) - 10
        return -0.691 + db(blocks.filter { -0.691 + db(it) > gate }.average())
    }
}

/** The numbers of one song. Levels in dB, times in seconds. */
data class Facts(
    val seconds: Double,
    val lufs: Double,
    val peakDb: Double,
    /** From its quiet stretches to its loud ones, three seconds at a time. */
    val spread: Double,
    /** Loudness, one value a second. */
    val curve: List<Int>,
    val silentStart: Double,
    val silentEnd: Double,
    val gaps: List<Pair<Double, Double>>,
    /** The last 50 ms against an ordinary moment of the song. Near 0: it was cut off. */
    val endDb: Double,
    /** The quietest spots against the song's loudness, and which share of them is over 5 kHz. */
    val floorDb: Double,
    val hiss: Double,
    /** Sub, bass, low mids, mids, presence, treble, air: each against all of it. */
    val bands: List<Double>,
    val sideDb: Double,
    /** 1: both sides the same. Under 0: they cancel out on one speaker. */
    val corr: Double,
    val leftRight: Double,
    /** The seconds in which tops are cut off flat. */
    val clipped: List<Int>,
    /** Second by second: level, low end, voice range, top end, width, in halves of a dB. */
    val map: List<List<Int>> = emptyList(),
) {
    /** As it goes to the server. */
    fun json(): String = "{\"v\":1,\"seconds\":$seconds,\"lufs\":$lufs,\"peakDb\":$peakDb,\"spread\":$spread,\"curve\":$curve," +
        "\"silentStart\":$silentStart,\"silentEnd\":$silentEnd,\"gaps\":${gaps.map { listOf(it.first, it.second) }},\"endDb\":$endDb," +
        "\"floorDb\":$floorDb,\"hiss\":$hiss,\"bands\":$bands,\"sideDb\":$sideDb,\"corr\":$corr,\"leftRight\":$leftRight,\"clipped\":$clipped" +
        (if (map.isEmpty()) "" else ",\"map\":{\"v\":1,\"rows\":${map.toString().replace(" ", "")}}") + "}"
}
