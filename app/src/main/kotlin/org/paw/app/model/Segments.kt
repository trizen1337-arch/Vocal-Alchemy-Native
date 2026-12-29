package org.paw.app.model

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

// What is where in a recording: its pauses, hits and changes, and the segments
// between them. Works from the curves the engine reads (cpp/SoundMap.h), with
// plain arithmetic and no Android in it, so the phone, the website and the
// desktop app come to the same cuts. Nothing in it knows a style: every limit is
// taken from the recording itself, its own quiet and its own loud.
//
// Nothing here changes a song. That is AutoChop.kt.

/** Numbers of one hop: RMS, peak, then the octaves. As in cpp/SoundMap.h. */
const val MAP_VALUES = 10
const val MAP_BANDS = 8
/** The middle of each octave, Hz. */
private val BAND_HZ = floatArrayOf(75f, 177f, 354f, 707f, 1414f, 2828f, 5657f, 11314f)
/** About what the ear makes of each octave, dB (the K curve of loudness meters). */
private val EAR_DB = floatArrayOf(-4f, -0.6f, -0.2f, 0f, 0.8f, 3f, 3.9f, 4f)
private const val NOTHING = -140f
/** Below this there is no room and no voice, only a file with nothing in it. */
private const val EMPTY_DB = -105f

/** The curves of a stretch of a recording that starts at its frame [from]; a hop is [hop] frames, about 10 ms. */
class SoundMap(val rate: Int, val hop: Int, val from: Long, private val v: FloatArray) {
    val hops: Int = v.size / MAP_VALUES
    fun rms(h: Int) = v[h * MAP_VALUES]
    fun peak(h: Int) = v[h * MAP_VALUES + 1]
    fun band(h: Int, b: Int) = v[h * MAP_VALUES + 2 + b]
    /** Hops in so many seconds. */
    fun hopsIn(seconds: Double): Int = max(1, (seconds * rate / hop).roundToInt())
    /** The first frame of hop [h] in the recording. */
    fun frame(h: Int): Long = from + h.toLong() * hop
    fun hopAt(frame: Long): Int = ((frame - from) / hop).toInt().coerceIn(0, max(0, hops - 1))
    val end: Long get() = frame(hops)
}

/** Why a cut is where it is. */
enum class CutWhy { Pause, Hit, Beat, Change }

/** A place to cut, at a frame of the recording. The stronger one stays when two are too close. */
data class Cut(val at: Long, val why: CutWhy, val strength: Float, /** Something is struck right behind it. */ val struck: Boolean = why == CutWhy.Hit)

enum class ChopMode { Phrases, Silence, Hits, Beat, Auto }

/** What a segment holds: sound, next to nothing (a breath, a tail, a hum), or only the room. */
enum class SegmentKind { Sound, Faint, Silent }

/**
 * One stretch of a recording and what is known about it. It names the recording and its frames, not a place in the
 * song, so it stays true when clips are moved, and two takes can be laid side by side. Never saved: it is worked out
 * anew in a moment, so a later version can know more about old songs without touching them.
 *
 * What later features need to know besides goes into [traits], see [SegmentTrait].
 */
data class Segment(
    val take: String,
    val start: Long,
    val end: Long,
    /** Why it starts there; null for the start of the stretch that was looked at. */
    val opens: CutWhy?,
    val kind: SegmentKind,
    /** How loud it is while it sounds, by ear, and its loudest sample; dB full scale, as recorded. */
    val loudDb: Float,
    val peakDb: Float,
    /** What is under it: the room, the hiss, the hum. */
    val noiseDb: Float,
    /** The share of it that sounds, 0 to 1. */
    val sounding: Float,
    /** How strong each octave is against the whole, dB: its color. */
    val color: List<Float>,
    /** Where the middle of its spectrum lies, Hz: dark to bright. */
    val brightHz: Float,
    /** Where something is struck or begins in it, frames of the recording. */
    val hits: List<Long>,
    /** How sure the cut at its start is, 0 to 1. */
    val sure: Float,
    /** Where its start lies in beats of the grid it was held against, or null without one. */
    val beat: Double? = null,
    val traits: Map<String, List<Float>> = emptyMap(),
) {
    val length: Long get() = end - start
}

/** Something more to know about a segment, worked out from the curves: a pitch line, a cadence, how it swells. A later
 *  feature adds one to [SEGMENT_TRAITS] and reads it back by its [id]; those who don't know it pass over it. */
interface SegmentTrait {
    val id: String
    fun of(read: SoundRead, from: Int, to: Int): List<Float>
}

/** How the loudness goes from the first half of a segment to the second, dB. A crescendo isn't a mistake. */
object Swell : SegmentTrait {
    override val id = "swell"
    override fun of(read: SoundRead, from: Int, to: Int): List<Float> {
        val mid = (from + to) / 2
        val a = read.loudOver(from, mid); val b = read.loudOver(mid, to)
        return listOf(if (a <= NOTHING || b <= NOTHING) 0f else b - a)
    }
}

val SEGMENT_TRAITS: List<SegmentTrait> = listOf(Swell)

/** Lines at [first] + n * [step] frames of the recording; [beats] of the music lie between two of them. */
data class BeatGrid(val first: Double, val step: Double, val beats: Double = 1.0, /** The recording's own beat, not the song's. */ val own: Boolean = false) {
    fun line(n: Long): Double = first + n * step
    fun nearest(frame: Long): Long = line(((frame - first) / step).let { Math.round(it) }).roundToLong()
}

data class ChopSettings(
    val mode: ChopMode = ChopMode.Phrases,
    /** 0 cuts only where it is plain, 1 at everything there might be. */
    val sensitivity: Float = 0.5f,
    /** No piece shorter than this. */
    val minMs: Int = mode.usualMinMs,
    /** Room left around what sounds, so that no breath or tail is cut into. */
    val padMs: Int = 60,
    /** Fades beside a part that was taken out. */
    val fadeMs: Int = 10,
    /** Fades at every cut as well. It can be heard, so it is off. */
    val fadeAll: Boolean = false,
    /** Cuts go onto the lines of the grid. */
    val snap: Boolean = false,
    /** Grid lines to a beat: 0.25 for a bar of four, 1, 2, 4. */
    val perBeat: Float = 1f,
    /** The silent parts are taken off the timeline. */
    val takeOut: Boolean = false,
    /** The takes under the clip are cut at the same places. */
    val under: Boolean = false,
)

val ChopMode.usualMinMs: Int get() = when (this) { ChopMode.Phrases -> 300; ChopMode.Silence -> 250; ChopMode.Hits -> 60; ChopMode.Beat -> 60; ChopMode.Auto -> 400 }

/** More pieces than this in one clip help nobody, and every one of them is drawn, saved and sent along. */
const val MAX_PIECES = 400

private fun ms(read: SoundMap, ms: Double) = read.hopsIn(ms / 1000)
private fun mix(a: Float, b: Float, c: Float, at: Float) = if (at <= 0.5f) a + (b - a) * at * 2 else b + (c - b) * (at - 0.5f) * 2
private fun FloatArray.percentile(p: Float, n: Int = size): Float = if (n == 0) NOTHING else { sort(0, n); this[((n - 1) * p).roundToInt()] }
private fun powerOf(db: Float) = 10.0.pow(db / 10.0)
private fun dbOf(power: Double) = if (power > 1e-14) (10 * log10(power)).toFloat() else NOTHING

/**
 * What the curves say, worked out once for a recording and asked again for every setting: how far each moment is above
 * the recording's own background, where things start, and how loud it is.
 */
class SoundRead(val map: SoundMap) {
    private val n = map.hops

    /** By ear, dB. */
    val loud = FloatArray(n)
    /** How far each moment stands out of the background around it, dB. 0 in an empty file. */
    val above = FloatArray(n)
    /** How much begins at each moment: the mean rise over the octaves, dB. */
    val rise = FloatArray(n)
    /** How far the recording's loud moments are above its background. Little of it: there is no pause to be heard. */
    var span = 0f
        private set
    /** How loud it usually is while it sounds, by ear. */
    private var usual = NOTHING
    private val block = max(1, map.hopsIn(1.0))
    private val blocks = max(1, (n + block / 2) / block)
    /** The background: for every second and octave. */
    private val floor = Array(blocks) { FloatArray(MAP_BANDS) { NOTHING } }
    private val live: List<Int>

    init {
        for (h in 0 until n) {
            var p = 0.0
            for (b in 0 until MAP_BANDS) p += powerOf(map.band(h, b) + EAR_DB[b])
            loud[h] = dbOf(p)
        }
        // An octave the file can't hold, or that has nothing in it from end to end, has no say.
        val tops = FloatArray(MAP_BANDS) { b -> FloatArray(n) { map.band(it, b) }.percentile(0.98f) }
        live = (0 until MAP_BANDS).filter { tops[it] > EMPTY_DB }
        // Each octave smoothed over 50 ms, which steadies noise and keeps words apart.
        fun smooth(b: Int): FloatArray {
            val out = FloatArray(n); var sum = 0.0
            val p = DoubleArray(n) { powerOf(map.band(it, b)) }
            for (h in 0 until n + 2) { if (h < n) sum += p[h]; if (h - 5 >= 0) sum -= p[h - 5]; val at = h - 2; if (at in 0 until n) out[at] = dbOf(max(0.0, sum) / (min(n - 1, h) - max(0, h - 4) + 1)) }
            return out
        }
        val top1 = FloatArray(n); val top2 = FloatArray(n); val up1 = FloatArray(n); val up2 = FloatArray(n)
        val even = live.associateWith { smooth(it) }
        background(even)
        for (b in live) {
            val s = even.getValue(b)
            for (h in 0 until n) {
                if (map.rms(h) <= EMPTY_DB) continue
                val over = s[h] - floorAt(h, b)
                if (over > top1[h]) { top2[h] = top1[h]; top1[h] = over } else if (over > top2[h]) top2[h] = over
            }
            begins(b, tops[b], up1, up2)
        }
        // One octave alone may be a truck outside, or a bass: it has to stand out more.
        for (h in 0 until n) above[h] = max(if (live.size > 1) top2[h] else top1[h], top1[h] - 8f)
        // A hat is in the two highest octaves alone, a kick in the two lowest; a word is in most of them.
        for (h in 0 until n) rise[h] = max(rise[h] / max(1, live.size), 0.45f * (up1[h] + up2[h]) / 2)
        // Both by the loudest fiftieth, a third of a second at least: one line after a long wait is what counts.
        val some = FloatArray(n); val heard = FloatArray(n); var k = 0
        for (h in 0 until n) if (map.rms(h) > EMPTY_DB) { some[k] = above[h]; heard[k++] = loud[h] }
        val top = max(k / 50, ms(map, 300.0))
        if (k > top) { span = some.percentile(1f - top.toFloat() / k, k); val most = heard.percentile(1f - top.toFloat() / k, k); usual = dbOf((0 until k).filter { heard[it] > most - 20f }.let { l -> l.sumOf { powerOf(heard[it]) } / max(1, l.size) }) }
    }

    /** The background of each octave for every second: the quiet tenth of the seconds around it. Never far above the
     *  quietest there is in the recording, or a held note would become its own background, unless the quiet of all
     *  the octaves went up together: then it is the room that changed, a window or another microphone. */
    private fun background(even: Map<Int, FloatArray>) {
        val some = FloatArray(2 * block + 1)
        val lows = even.mapValues { (_, s) ->
            FloatArray(blocks) { k ->
                var c = 0
                for (h in k * block until if (k == blocks - 1) n else (k + 1) * block) if (map.rms(h) > EMPTY_DB && c < some.size) some[c++] = s[h]
                if (c >= min(10, max(1, block / 10))) some.percentile(0.1f, c) else Float.NaN
            }
        }
        val least = lows.mapValues { (_, low) -> low.filter { !it.isNaN() }.toFloatArray().percentile(0.03f) }
        for (k in 0 until blocks) {
            val here = lows.mapValues { (_, low) ->
                fun least(js: IntRange): Float { var m = Float.MAX_VALUE; for (j in js) if (!low[j].isNaN()) m = min(m, low[j]); return m }
                // The seconds before and the seconds after by themselves: a room that changes does it at once.
                val before = least(max(0, k - 4)..k); val after = least(k..min(blocks - 1, k + 4))
                if (before == Float.MAX_VALUE) after else if (after == Float.MAX_VALUE) before else max(before, after)
            }
            val up = here.map { (b, m) -> if (m == Float.MAX_VALUE) 0f else m - least.getValue(b) }.sorted()
            val together = if (up.size < 3) 0f else max(0f, up[1])
            // Noise lies on both sides of its level; the quiet tenth of it is about 2 dB under.
            for ((b, m) in here) floor[k][b] = min(m, least.getValue(b) + 12f + together) + 2f
        }
    }

    private fun floorAt(h: Int, b: Int) = floor[min(blocks - 1, h / block)][b]

    /** Adds what begins in one octave to [rise]. */
    private fun begins(b: Int, top: Float, up1: FloatArray, up2: FloatArray) {
        // Fluctuations far under the loudest, or in the background, are nothing that begins.
        for (h in 0 until n) {
            val ground = powerOf(max(floorAt(h, b) + 3f, top - 40f))
            fun at(i: Int) = if (i < 0) ground else powerOf(map.band(i, b)) + ground
            val now = at(h)
            val r = 10 * log10(now / max(at(h - 1), at(h - 2)))
            if (r <= 0) continue
            rise[h] += r.toFloat()
            if (r > up1[h]) { up2[h] = up1[h]; up1[h] = r.toFloat() } else if (r > up2[h]) up2[h] = r.toFloat()
        }
    }

    /** How loud a stretch is while it sounds. */
    fun loudOver(from: Int, to: Int): Float {
        var top = NOTHING
        for (h in from until to) top = max(top, loud[h])
        var sum = 0.0; var c = 0
        // As loudness meters do it: what is far below the rest of it doesn't count.
        for (h in from until to) if (loud[h] > top - 20f) { sum += powerOf(loud[h]); c++ }
        return if (c == 0) NOTHING else dbOf(sum / c)
    }

    fun noiseAt(h: Int): Float { var p = 0.0; for (b in live) p += powerOf(floorAt(h, b) + EAR_DB[b]); return dbOf(p) }

    // ---- pauses ----

    /** Stretches where nothing stands out of the background: [from] until [to], and whether that is only the room. */
    class Pause(val from: Int, val to: Int, val silent: Boolean)

    /** How far above the background sound begins, for a sensitivity; null when the recording never gets quiet. */
    fun threshold(sensitivity: Float): Float? = if (span < 12f) null else (span * mix(0.18f, 0.3f, 0.45f, sensitivity)).coerceIn(4.5f, 14f)

    internal fun soundsAt(h: Int, limit: Float?) = map.rms(h) > EMPTY_DB && (limit == null || above[h] >= limit || loud[h] >= usual - 9f)

    fun pauses(sensitivity: Float, least: Int): List<Pause> {
        val limit = threshold(sensitivity)
        val quiet = BooleanArray(n) { h -> !soundsAt(h, limit) }
        // Out of a pause only for something clearly above it.
        if (limit != null) {
            var h = 0
            while (h < n) {
                if (quiet[h]) { h++; continue }
                val from = h; var most = 0f
                while (h < n && !quiet[h]) most = max(most, above[h++])
                val short = h - from < ms(map, 45.0)
                if (most < limit + 2f || short && most < limit + 12f) for (i in from until h) quiet[i] = true
            }
        }
        val out = ArrayList<Pause>()
        var h = 0
        while (h < n) {
            if (!quiet[h]) { h++; continue }
            val from = h
            while (h < n && quiet[h]) h++
            // Where it isn't still, a string dies away or somebody breathes: a rest has to be longer to be one.
            val room = still(from, h, limit)
            if (h - from >= (if (room) least else least * 3 / 2) || from == 0 || h == n) out += Pause(from, h, room)
        }
        return out
    }

    /** Only the room: level from end to end. A note that dies away slopes, a breath swells. */
    private fun still(from: Int, to: Int, limit: Float?): Boolean {
        // The smoothing carries a little of the neighbours into the ends.
        val a = min(from + 4, to); val b = max(to - 4, a)
        if (b - a < 5) return false
        var c = 0; var sum = 0f; val part = FloatArray(b - a)
        for (h in a until b) if (map.rms(h) > EMPTY_DB) { part[c++] = above[h]; sum += above[h] }
        if (c < (b - a) / 10) return true
        val mid = sum / c
        return mid < 0.6f * (limit ?: 0f) && part.percentile(0.9f, c) - part[0] < 6f
    }

    // ---- hits ----

    /** Hops where something is struck, spoken anew or begins, and how much. */
    fun hits(sensitivity: Float): List<Pair<Int, Float>> {
        if (n < 4) return emptyList()
        val half = ms(map, 250.0)
        var sum = 0f
        val total = FloatArray(n + 1); for (h in 0 until n) { sum += rise[h]; total[h + 1] = sum }
        val over = FloatArray(n) { h -> val a = max(0, h - half); val b = min(n, h + half + 1); rise[h] - 0.6f * (total[b] - total[a]) / (b - a) }
        val strong = over.copyOf().also { it.sort() }.let { it[((n - 1) * 0.995f).toInt()] }
        val least = max(mix(4.5f, 2.2f, 1.0f, sensitivity), strong * mix(0.45f, 0.2f, 0.08f, sensitivity))
        val out = ArrayList<Pair<Int, Float>>()
        val near = ms(map, 40.0)
        for (h in 0 until n) {
            if (over[h] < least) continue
            var best = true
            for (i in max(0, h - near)..min(n - 1, h + near)) if (over[i] > over[h] || over[i] == over[h] && i < h) { best = false; break }
            if (best) out += h to over[h]
        }
        return out
    }

    // ---- changes ----

    /** Hops where the recording becomes something else and stays it: louder, brighter, another room or microphone. The
     *  second before is held against the second after, what sounds with what sounds and the pauses with the pauses. */
    fun changes(sensitivity: Float): List<Pair<Int, Float>> {
        val step = ms(map, 100.0); val wide = 12
        val cells = n / step
        if (cells < 2 * wide || live.isEmpty()) return emptyList()
        val limit = threshold(0.5f)
        // For each tenth of a second, what sounds and what doesn't: how many, sum and sum of squares of every octave.
        class Sums { val count = FloatArray(cells + 1); val a = Array(live.size) { DoubleArray(cells + 1) }; val q = Array(live.size) { DoubleArray(cells + 1) } }
        val sets = listOf(Sums(), Sums())
        for (c in 0 until cells) {
            val got = IntArray(2)
            for (h in c * step until (c + 1) * step) {
                if (map.rms(h) <= EMPTY_DB) continue
                val which = if (soundsAt(h, limit)) 0 else 1
                got[which]++
                live.forEachIndexed { i, b -> val x = map.band(h, b).toDouble(); sets[which].a[i][c + 1] += x; sets[which].q[i][c + 1] += x * x }
            }
            for (w in 0..1) with(sets[w]) { count[c + 1] = count[c] + got[w]; for (i in live.indices) { a[i][c + 1] += a[i][c]; q[i][c + 1] += q[i][c] } }
        }
        fun apart(s: Sums, c: Int): Float {
            val l = s.count[c] - s.count[c - wide]; val r = s.count[c + wide] - s.count[c]
            if (l < 0.35f * wide * step || r < 0.35f * wide * step) return 0f
            var d = 0.0
            for (i in live.indices) {
                val ml = (s.a[i][c] - s.a[i][c - wide]) / l; val mr = (s.a[i][c + wide] - s.a[i][c]) / r
                val vl = (s.q[i][c] - s.q[i][c - wide]) / l - ml * ml; val vr = (s.q[i][c + wide] - s.q[i][c]) / r - mr * mr
                // What stays the same is hardly ever the same to the decibel: 3 of them are nothing.
                d += (ml - mr) * (ml - mr) / (max(0.0, vl) / 2 + max(0.0, vr) / 2 + 9.0)
            }
            return sqrt(d / live.size).toFloat()
        }
        val d = FloatArray(cells + 1) { c -> if (c < wide || c > cells - wide) 0f else max(apart(sets[0], c), apart(sets[1], c)) }
        val least = mix(1.9f, 1.15f, 0.75f, sensitivity)
        val out = ArrayList<Pair<Int, Float>>()
        for (c in d.indices) {
            if (d[c] < least) continue
            if ((max(0, c - wide)..min(cells, c + wide)).any { d[it] > d[c] || d[it] == d[c] && it < c }) continue
            out += c * step to d[c]
        }
        return out
    }

    // ---- the beat ----

    /** How well what begins lies on the lines of a grid: 1 is chance, 2 and more is no accident. */
    fun fits(grid: BeatGrid): Float {
        if (n == 0 || grid.step < map.hop * 4) return 0f
        val near = 2
        fun best(h: Int): Float { var m = 0f; for (i in max(0, h - near)..min(n - 1, h + near)) m = max(m, rise[i]); return m }
        var all = 0f; for (h in 0 until n step 3) all += best(h)
        val usual = all / ((n + 2) / 3)
        if (usual <= 0f) return 0f
        var sum = 0f; var c = 0
        var k = kotlin.math.ceil((map.from - grid.first) / grid.step).toLong()
        while (grid.line(k) < map.end) { sum += best(((grid.line(k) - map.from) / map.hop).toInt().coerceIn(0, n - 1)); c++; k++ }
        return if (c == 0) 0f else sum / c / usual
    }

    /** A grid of [step] frames, laid where the most begins on its lines. */
    fun lay(step: Double, beats: Double): BeatGrid {
        var best = BeatGrid(map.from.toDouble(), step, beats, own = true); var most = -1f
        val tries = max(1, (step / map.hop).toInt())
        for (t in 0 until tries) {
            val g = best.copy(first = map.from + t * map.hop + map.hop / 2.0)
            val f = fits(g)
            if (f > most) { most = f; best = g }
        }
        return best
    }
}

/**
 * Where to cut by [s]. The frames are those of the recording, sorted, never closer than the shortest piece asked for,
 * and none at the very ends. They are good to a hop; the engine's cutSpots() then finds the exact one.
 */
fun SoundRead.cuts(s: ChopSettings, grid: BeatGrid? = null): List<Cut> {
    val m = map
    if (m.hops < 4) return emptyList()
    val pad = ms(m, s.padMs.toDouble())
    val found = when (s.mode) {
        ChopMode.Phrases -> pauseCuts(s, ms(m, mix(450f, 200f, 90f, s.sensitivity).toDouble()), ms(m, 600.0), pad)
        ChopMode.Silence -> pauseCuts(s, ms(m, mix(900f, 400f, 180f, s.sensitivity).toDouble()), 1, pad)
        ChopMode.Hits -> hits(s.sensitivity).map { (h, x) -> Cut(m.frame(h), CutWhy.Hit, x) }
        ChopMode.Beat -> grid?.let { beatCuts(it, s) } ?: emptyList()
        ChopMode.Auto -> autoCuts(s, pad)
    }
    val least = max(MIN_CLIP_FRAMES, s.minMs * m.rate / 1000L)
    val on = if (s.snap && grid != null && s.mode != ChopMode.Beat) found.map { it.onto(grid, m.rate) } else found
    return on.thinned(m.from, m.end, least)
}

private fun SoundRead.pauseCuts(s: ChopSettings, least: Int, own: Int, pad: Int): List<Cut> {
    val out = ArrayList<Cut>()
    for (p in pauses(s.sensitivity, least)) {
        val first = p.from == 0; val last = p.to == map.hops
        if (first && last) return emptyList()
        // At the ends a pause has sound on one side only.
        val a = if (first) 0 else min(p.from + pad, p.to); val b = if (last) p.to else max(p.to - pad, p.from)
        val strength = 5f + min(20f, (p.to - p.from).toFloat() * map.hop / map.rate * 10f)
        if (b - a >= max(own, ms(map, max(100, s.minMs / 2).toDouble()))) {
            if (!first) out += Cut(map.frame(a), CutWhy.Pause, strength)
            if (!last) out += Cut(map.frame(b), CutWhy.Pause, strength + 0.5f)
        } else if (!first && !last) {
            // One cut in the quietest place, and rather late than early: what comes next starts soon after its cut.
            var best = p.from; var low = Float.MAX_VALUE
            for (h in p.from until p.to) { val x = above[h] + 3f * (p.to - h) / (p.to - p.from); if (x < low) { low = x; best = h } }
            out += Cut(map.frame(best), CutWhy.Pause, strength)
        }
    }
    return out
}

private fun SoundRead.beatCuts(g: BeatGrid, s: ChopSettings): List<Cut> {
    val out = ArrayList<Cut>()
    val near = ms(map, 35.0)
    var k = kotlin.math.ceil((map.from - g.first) / g.step).toLong()
    // Somebody plays a little before or after the line. The cut goes ahead of what they played, or its start would be
    // left on the piece before; exactly on the line only when that was asked for.
    val struck = if (s.snap) emptyList() else hits(0.6f)
    while (g.line(k) < map.end) {
        val at = g.line(k).roundToLong()
        val h = map.hopAt(at)
        val hit = struck.minByOrNull { abs(it.first - h) }?.takeIf { abs(it.first - h) <= near }
        out += if (hit != null) Cut(map.frame(hit.first), CutWhy.Beat, 20f, struck = true) else Cut(at, CutWhy.Beat, 19f)
        k++
    }
    return out
}

/** Pauses, and where it changes. When there is neither, what stands out in it most: a loop has nothing else to go by. */
private fun SoundRead.autoCuts(s: ChopSettings, pad: Int): List<Cut> {
    val rests = pauseCuts(s, ms(map, mix(600f, 280f, 140f, s.sensitivity).toDouble()), ms(map, 600.0), pad)
    val struck = hits(0.5f)
    val turns = changes(s.sensitivity).map { (h, x) ->
        // A change is heard at the next thing that starts, or in a pause, if there is one close by.
        val reach = ms(map, 350.0)
        val hit = struck.filter { abs(it.first - h) <= reach }.maxByOrNull { it.second - abs(it.first - h) * 4f / reach }
        Cut(map.frame(hit?.first ?: h), if (hit != null) CutWhy.Hit else CutWhy.Change, 12f + x).copy(why = CutWhy.Change)
    }
    val both = rests + turns.filter { t -> rests.none { abs(it.at - t.at) < map.rate * 0.35 } }
    if (both.isNotEmpty() || struck.size < 4) return both
    return struck.map { (h, x) -> Cut(map.frame(h), CutWhy.Hit, x) }
}

/** Onto the line of [grid], when there is one close by. A hit is never moved behind its own start. */
private fun Cut.onto(grid: BeatGrid, rate: Int): Cut {
    val line = grid.nearest(at)
    val reach = min(grid.step * 0.35, rate * 0.09)
    if (abs(line - at) > reach || why == CutWhy.Hit && line > at + rate * 0.012) return this
    return copy(at = line, why = CutWhy.Beat, strength = strength + 1f, struck = false)
}

/** The strongest first, until no two are closer than [least], nor to the ends; at most [MAX_PIECES]. */
internal fun List<Cut>.thinned(from: Long, end: Long, least: Long): List<Cut> {
    val kept = ArrayList<Cut>()
    for (c in sortedWith(compareByDescending<Cut> { it.strength }.thenBy { it.at })) {
        if (kept.size >= MAX_PIECES - 1) break
        if (c.at - from < least || end - c.at < least || kept.any { abs(it.at - c.at) < least }) continue
        kept += c
    }
    return kept.sortedBy { it.at }
}

/** The pieces between [cuts], and what is known about each. */
fun SoundRead.segments(take: String, cuts: List<Cut>, end: Long, grid: BeatGrid? = null, sensitivity: Float = 0.5f): List<Segment> {
    val m = map
    if (m.hops == 0) return emptyList()
    val limit = threshold(sensitivity)
    val struck = hits(0.5f)
    val rests = pauses(sensitivity, 1)
    val edges = listOf(m.from) + cuts.map { it.at } + end
    return (0 until edges.size - 1).map { i ->
        val a = m.hopAt(edges[i] + m.hop / 2); val b = max(a + 1, m.hopAt(edges[i + 1] - m.hop / 2) + 1)
        var sounds = 0; var peak = NOTHING
        val power = DoubleArray(MAP_BANDS); var all = 0.0; var c = 0
        for (h in a until b) {
            peak = max(peak, m.peak(h))
            if (soundsAt(h, limit)) sounds++
        }
        for (h in a until b) {
            if (sounds > 0 && !soundsAt(h, limit)) continue
            for (k in 0 until MAP_BANDS) { val p = powerOf(m.band(h, k)); power[k] += p; all += p }
            c++
        }
        val share = sounds.toFloat() / (b - a)
        // A click of a few hundredths in a pause makes no sound of it.
        val kind = if (share > 0.04f && sounds * m.hop > m.rate / 25) SegmentKind.Sound else if (rests.filter { it.from < b && it.to > a }.all { it.silent }) SegmentKind.Silent else SegmentKind.Faint
        var bright = 0.0
        for (k in 0 until MAP_BANDS) if (all > 0) bright += power[k] / all * ln(BAND_HZ[k].toDouble())
        val cut = cuts.getOrNull(i - 1)
        Segment(
            take, edges[i], edges[i + 1], cut?.why, kind,
            loudDb = loudOver(a, b), peakDb = peak, noiseDb = noiseAt((a + b) / 2), sounding = share,
            color = power.map { if (all > 0) dbOf(it / all).coerceAtLeast(-60f) else -60f },
            brightHz = if (all > 0) kotlin.math.exp(bright).toFloat() else 0f,
            hits = struck.filter { it.first in a until b }.map { m.frame(it.first) },
            sure = when (cut?.why) { null -> 1f; CutWhy.Beat -> 0.9f; CutWhy.Pause -> (cut.strength / 15f).coerceIn(0.3f, 1f); CutWhy.Hit -> (cut.strength / 10f).coerceIn(0.2f, 1f); CutWhy.Change -> ((cut.strength - 12f) / 2.5f).coerceIn(0.3f, 1f) },
            beat = grid?.let { (edges[i] - it.first) / it.step * it.beats },
            traits = SEGMENT_TRAITS.associate { t -> t.id to t.of(this, a, b) },
        )
    }
}

// ---- in words ----

/** What was found, in a line: "12 phrases, 3 silent parts". For the page and for Barvis. */
fun chopSummary(mode: ChopMode, all: List<Segment>, grid: BeatGrid? = null): String {
    val sound = all.count { it.kind == SegmentKind.Sound }; val silent = all.count { it.kind == SegmentKind.Silent }; val faint = all.count { it.kind == SegmentKind.Faint }
    fun many(n: Int, one: String, more: String) = "$n ${if (n == 1) one else more}"
    val rest = listOfNotNull(many(silent, "silent part", "silent parts").takeIf { silent > 0 }, many(faint, "faint part", "faint parts").takeIf { faint > 0 })
    val none = all.size <= 1
    return when (mode) {
        ChopMode.Phrases -> if (none) "No pause to cut at" else (listOf(many(sound, "phrase", "phrases")) + rest).joinToString(", ")
        ChopMode.Silence -> if (rest.isEmpty()) "No silent parts" else rest.joinToString(", ")
        ChopMode.Hits -> if (none) "No clear hits" else many(all.size, "piece", "pieces") + ", cut at the hits"
        ChopMode.Beat -> if (none) "Shorter than one beat" else many(all.size, "piece", "pieces") + if (grid?.own == true) ", on its own beat" else ", on the song's beat"
        ChopMode.Auto -> if (none) "It stays the same all the way" else (listOf(many(sound, "part", "parts")) + rest).joinToString(", ")
    }
}

/** Where a recording becomes something else, in words: the segment it begins with, and "louder and brighter". */
data class SegmentChange(val segment: Int, val words: String)

/** Where it becomes something else and stays it: a step from one sounding segment to the next that is also there between
 *  the three before and the three after. One line sung brighter or softer is how somebody performs and says nothing. */
fun segmentChanges(all: List<Segment>): List<SegmentChange> {
    val heard = all.withIndex().filter { (_, g) -> g.kind == SegmentKind.Sound && g.brightHz > 0f }
    fun middle(from: Int, to: Int, of: (Segment) -> Float) = (max(0, from) until min(heard.size, to)).map { of(heard[it].value) }.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
    return (1 until heard.size).mapNotNull { n ->
        val (i, g) = heard[n]; val was = heard[n - 1].value
        /** The smaller of the two steps, 0 when they don't go the same way. */
        fun step(of: (Segment) -> Float): Float { val near = of(g) - of(was); val far = middle(n, n + 3, of) - middle(n - 3, n, of); return if (near * far <= 0f) 0f else if (abs(near) < abs(far)) near else far }
        val louder = step { it.loudDb }; val octaves = step { ln(it.brightHz) / ln(2f) }
        // Under something loud all the time the background can't be told.
        val noisier = if (was.loudDb - was.noiseDb < 12f || g.loudDb - g.noiseDb < 12f) 0f else step { it.noiseDb }
        val tone = listOfNotNull(
            if (louder >= 5f) "louder" else if (louder <= -5f) "softer" else null,
            if (octaves >= 0.6f) "brighter" else if (octaves <= -0.6f) "darker" else null,
        ).joinToString(" and ")
        val noise = if (noisier >= 8f) "with more noise behind it" else if (noisier <= -8f) "with less noise behind it" else ""
        listOf(tone, noise).filter { it.isNotEmpty() }.joinToString(", ").takeIf { it.isNotEmpty() }?.let { SegmentChange(i, it) }
    }
}
