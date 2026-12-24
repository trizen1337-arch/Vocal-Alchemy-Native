package org.paw.app.model

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import org.json.JSONArray
import org.json.JSONObject

/**
 * The finishing sounds. Each is written at Normal; the intensity takes it from
 * less than half of that to half as much again, and its loudness with it.
 */
enum class MasterStyle(val title: String, val line: String, private val recipe: Recipe) {
    Balanced("Balanced", "A little of everything. Right for most songs",
        Recipe(low = 0.6f, mud = -0.8f, voice = 0.6f, air = 1.4f, ratio = 1.5f, exciter = 8f, width = 104f, clip = 45f)),
    Loud("Loud", "Dense and in your face",
        Recipe(low = 1f, mud = -1.2f, voice = 1f, air = 1.6f, ratio = 2f, tape = 1.8f, clip = 70f, louder = 1f)),
    Clarity("Clarity", "Less mud, more words and air",
        Recipe(low = -0.3f, mud = -2f, voice = 1.4f, air = 2.4f, ratio = 1.4f, exciter = 20f, width = 106f, clip = 45f)),
    Tape("Tape", "Warm and round, glued together like on tape",
        Recipe(low = 1.2f, mud = -0.2f, voice = 0f, air = 0f, ratio = 1.6f, tape = 3.6f, age = 10f, clip = 30f)),
    Natural("Natural", "Finished, with its ups and downs left alone",
        Recipe(low = 0.2f, mud = -0.4f, voice = 0.2f, air = 0.6f, ratio = 1.2f, clip = 30f, louder = -1.5f)),
    Wide("Wide", "Opens to the sides, with a touch of room",
        Recipe(low = 0.3f, mud = -1f, voice = 0.4f, air = 1.8f, ratio = 1.4f, exciter = 6f, width = 138f, fill = 8f, room = 3.5f, tail = 1.1f, clip = 40f)),
    Cinema("Cinema", "Deep, big and slow to let go",
        Recipe(low = 2.2f, lowHz = 65f, mud = -1.4f, voice = -0.2f, air = 1.6f, ratio = 1.35f, width = 120f, fill = 4f, room = 4f, tail = 2.6f, clip = 30f, louder = -1f)),
    Punch("Punch", "Drums up front and words that hit",
        Recipe(low = 1.5f, lowHz = 85f, mud = -1.6f, voice = 1.3f, air = 1.4f, ratio = 1.6f, hit = 22f, clip = 65f));

    /** At Normal. Heights in dB; the rest as on the effects that make them. */
    internal class Recipe(
        val low: Float, val lowHz: Float = 100f, val mud: Float, val voice: Float, val air: Float, val ratio: Float,
        val hit: Float = 0f, val tape: Float = 0f, val age: Float = 0f, val exciter: Float = 0f, val width: Float = 100f, val fill: Float = 0f,
        val room: Float = 0f, val tail: Float = 1f, val clip: Float, val louder: Float = 0f,
    )

    internal fun recipe() = recipe
}

/** A song to sound like: what was heard in it, and not the song itself. */
data class MasterReference(val name: String, val tone: SongTone)

/** How a whole song sounds; see MixTone.h. */
data class SongTone(
    val lufs: Float,
    /** The sides against the middle, dB. */
    val sideDb: Float,
    /** The level in each of [BANDS_HZ], dB. */
    val bandDb: List<Float>,
) {
    companion object {
        val BANDS_HZ = listOf(25f, 40f, 63f, 100f, 160f, 250f, 400f, 630f, 1000f, 1600f, 2500f, 4000f, 6300f, 10_000f, 16_000f)
    }
}

const val FINE_EQ_ID = "builtin:paw_eq15"
private const val GAIN_ID = "builtin:paw_gain"
const val MAXIMIZER_ID = "builtin:paw_maximizer"

/** The loudness every mix is brought to before a style shapes it, so a quiet
 *  phone mix and a hot one get the same treatment. */
const val MASTER_INPUT_LUFS = -18f

/** True peak ceiling of a finished master, and the limiter setting under it
 *  that leaves room for what the 4x measurement can miss. */
const val MASTER_CEILING_DBTP = -1.0
private const val CEILING_START = -1.2f

/** Past this the limiter is audible damage, not loudness. */
private const val MAX_DRIVE_DB = 16f

/** What a measurement may read over the ceiling and still count as on it. */
private const val PEAK_TOLERANCE_DB = 0.05

/**
 * How a song is finished. It stands at the end of the master's chain, after
 * whatever effects the musician has put there, and is always the same row of
 * effects ([effects]), some of them switched out: going from one style to the
 * next moves settings and rebuilds nothing, so the music plays on through it.
 */
data class Mastering(
    val style: MasterStyle = MasterStyle.Balanced,
    /** 0 is Light, 5 Normal, 10 Heavy. */
    val step: Int = NORMAL,
    val low: Float = 0f, val mid: Float = 0f, val high: Float = 0f,  // the three-band EQ, dB
    /** Sounds like this song instead of like [style]. */
    val reference: MasterReference? = null,
    val on: Boolean = true,
    // What was worked out for this mix.
    val inputDb: Float = 0f, val driveDb: Float = 0f, val ceilingDb: Float = CEILING_START,
    val curve: List<Float> = List(SongTone.BANDS_HZ.size) { 0f }, val widthPct: Float = 100f,
    /** What the finished song measured, once it has been. */
    val lufs: Float? = null, val peakDb: Float? = null,
    /** The mix this was worked out for; see SongController.mixPrint. */
    val heard: Int = 0,
) {
    val title: String get() = reference?.name ?: style.title

    /** From 0.4 over 1 at Normal to 1.6. */
    private val amount: Float get() = 0.4f + 0.12f * step

    /** How much of the way to a reference: 0.5, 0.75, 1. */
    internal val closeness: Float get() = 0.5f + 0.05f * step

    /** How loud it is meant to be. Creative choices rather than a rule:
     *  streaming services turn louder songs down on their own. */
    val targetLufs: Float
        get() = reference?.tone?.lufs?.coerceIn(-16f, -8f) ?: (-11f + 0.5f * (step - NORMAL) + style.recipe().louder)

    /** The same choices by the musician, whatever was worked out for them. */
    fun sameChoices(o: Mastering) = style == o.style && step == o.step && low == o.low && mid == o.mid && high == o.high && reference == o.reference

    fun effects(): List<Effect> {
        val s = style.recipe()
        val matching = reference != null
        val k = if (matching) 0f else amount
        fun on(yes: Boolean) = if (yes) 1f else 0f
        return listOf(
            Effect(GAIN_ID, listOf(inputDb)),
            // Under 26 Hz there is nothing but work for the limiter.
            Effect(PICTURE_EQ_ID, listOf(26f, s.lowHz, s.low * k, 300f, s.mud * k, 0.8f, 3200f, s.voice * k, 0.7f, 1000f, 0f, 1f, 9500f, s.air * k, 20_000f, 0f)),
            Effect(FINE_EQ_ID, curve + 0f, mix = on(matching)),
            Effect("builtin:paw_multiband", listOf(130f, 3800f, -18f, -19f, -19f, 0f, 0f, 0f, 1f + ((if (matching) 1.4f else s.ratio) - 1f) * (if (matching) 1f else k))),
            Effect("builtin:paw_shaper", listOf(s.hit * k, 0f, 0f), mix = on(!matching && s.hit != 0f)),
            Effect("builtin:paw_tape", listOf(s.tape * k, s.age * k, 0f, 0f), mix = on(!matching && s.tape != 0f)),
            Effect("builtin:paw_exciter", listOf(4200f, s.exciter * k, 40f), mix = on(!matching && s.exciter != 0f)),
            Effect("builtin:paw_plate", listOf(s.tail, 12f, 350f, 8500f, 100f, s.room * k), mix = on(!matching && s.room != 0f)),
            Effect("builtin:paw_width", if (matching) listOf(widthPct, 0f, 120f) else listOf(100f + (s.width - 100f) * k, s.fill * k, 120f)),
            Effect(PICTURE_EQ_ID, listOf(20f, 110f, low, 300f, 0f, 1f, 1000f, mid, 0.5f, 3500f, 0f, 1f, 6500f, high, 20_000f, 0f)),
            Effect(MAXIMIZER_ID, listOf(driveDb, ceilingDb, if (matching) 45f else (s.clip * (0.7f + 0.06f * step)).coerceAtMost(100f))),
        ).map { e -> e.copy(values = e.values.map { it + 0f }, bypass = !on) }  // no minus zero: a file gives back a plain one
    }

    companion object {
        const val NORMAL = 5
        const val STEPS = 10
        const val EQ_MOST = 6f
        /** How many effects at the end of the master are this. */
        const val UNITS = 11
        fun stepName(step: Int) = when (step) { 0 -> "Light"; NORMAL -> "Normal"; STEPS -> "Heavy"; else -> "${step * 10}" }
    }
}

// ---- like another song ----

/** What the Fine EQ has to do so that [mix] has [ref]'s balance, as far as
 *  [amount] goes: 15 heights in dB. */
fun matchCurve(mix: SongTone, ref: SongTone, amount: Float): List<Float> {
    val n = SongTone.BANDS_HZ.size
    val raw = FloatArray(n) { ref.bandDb[it] - mix.bandDb[it] }
    // Loudness is another matter: from 100 Hz to 6 kHz the ups and downs cancel.
    val even = (3..12).map { raw[it] }.average().toFloat()
    val top = mix.bandDb.max()
    val want = DoubleArray(n) { i ->
        val near = (raw[maxOf(i - 1, 0)] + 2 * raw[i] + raw[minOf(i + 1, n - 1)]) / 4 - even
        // Where the mix has next to nothing, turning up brings up hiss and rumble.
        val most = if (mix.bandDb[i] < top - 45f) 2f else if (i == 0 || i == n - 1) 4f else 8f
        (near * amount).coerceIn(-8f, most).toDouble()
    }
    // Every band also moves its neighbours: what each has to stand at so that
    // together they do what is wanted.
    val hz = SongTone.BANDS_HZ
    val a = Array(n) { i -> DoubleArray(n) { j -> bellDb(hz[j], 6f, FINE_EQ_Q, hz[i]) / 6.0 } }
    return solve(a, want).map { it.toFloat().coerceIn(-12f, 12f) }
}

private const val FINE_EQ_Q = 1.9f

/** What a loudness meter makes of each band, in dB (BS.1770's weighting). */
private val EAR_DB = floatArrayOf(-10.4f, -5.6f, -2.7f, -1.2f, -0.5f, -0.2f, 0f, 0.2f, 0.7f, 2f, 3.2f, 3.8f, 4f, 4f, 4f)

/** How much louder [curve] makes a mix, about: what the matching adds before
 *  the compressor has to be taken off again. */
internal fun liftOf(mix: SongTone, curve: List<Float>): Float {
    val hz = SongTone.BANDS_HZ
    fun loud(more: (Int) -> Double) = hz.indices.sumOf { 10.0.pow((mix.bandDb[it] + EAR_DB[it] + more(it)) / 10) }
    return (10 * log10(loud { i -> hz.indices.sumOf { j -> bellDb(hz[j], curve[j], FINE_EQ_Q, hz[i]) } } / loud { 0.0 })).toFloat()
}

/** How far to open or close the sides for [ref]'s width. */
fun matchWidth(mix: SongTone, ref: SongTone, amount: Float): Float {
    // A mix with nothing at the sides has nothing there to turn up.
    if (mix.sideDb < -30f) return 100f
    return (100f * 10f.pow((ref.sideDb - mix.sideDb) / 20f * amount)).coerceIn(60f, 150f)
}

private fun bellDb(hz: Float, db: Float, q: Float, at: Float): Double =
    EqCurve(MutableList(16) { 0f }.also { it[0] = 20f; it[14] = 20_000f; it[6] = hz; it[7] = db; it[8] = q }, 48_000f).db(at).toDouble()

/** Gauss with the largest pivot; [a] is close to diagonal, so this is safe. */
private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
    val n = b.size
    val m = Array(n) { a[it].copyOf() + b[it] }
    for (c in 0 until n) {
        val p = (c until n).maxBy { abs(m[it][c]) }
        val t = m[c]; m[c] = m[p]; m[p] = t
        for (r in 0 until n) if (r != c) {
            val f = m[r][c] / m[c][c]
            for (k in c..n) m[r][k] -= f * m[c][k]
        }
    }
    return DoubleArray(n) { m[it][n] / m[it][it] }
}

// ---- how loud ----

/** A mix as the search for its loudness sees it. [quick] measures an excerpt
 *  that stands for the song, and is null when the song is short. */
class MasterBench(
    val tone: SongTone,
    val quick: (suspend (List<Effect>) -> MixMeasurement)?,
    /** What the excerpt, or a short song, sounds like through a chain. */
    val heard: suspend (List<Effect>) -> SongTone,
    val whole: suspend (List<Effect>) -> MixMeasurement,
)

/** [mastering] with everything worked out for this mix. [onTarget] is false
 *  when the mix could not get that loud within [MAX_DRIVE_DB] of limiting. */
data class LeveledMaster(val mastering: Mastering, val measured: MixMeasurement, val onTarget: Boolean) {
    /** The measured true peak is at or under the ceiling. Nothing that isn't
     *  is handed out by [levelMaster] or put on a song. */
    val peakSafe: Boolean get() = measured.peakSafe
}

private val MixMeasurement.peakSafe: Boolean
    get() = truePeakDbtp != null && truePeakDbtp <= MASTER_CEILING_DBTP + PEAK_TOLERANCE_DB

/** What can be said without listening again: the level going in, and a first
 *  guess at the limiter. Good enough to start hearing a style at once. */
fun Mastering.roughFor(tone: SongTone): Mastering {
    val ref = reference
    val curve = if (ref == null) List(SongTone.BANDS_HZ.size) { 0f } else matchCurve(tone, ref.tone, closeness)
    return copy(
        inputDb = inputFor(tone, curve),
        driveDb = (targetLufs - MASTER_INPUT_LUFS + 1f).coerceIn(0f, MAX_DRIVE_DB), ceilingDb = CEILING_START,
        curve = curve,
        widthPct = if (ref == null) 100f else matchWidth(tone, ref.tone, closeness),
        lufs = null, peakDb = null,
    )
}

/** What brings the mix, through [curve], to the loudness the styles are made for. */
private fun inputFor(tone: SongTone, curve: List<Float>): Float =
    (MASTER_INPUT_LUFS - tone.lufs - if (curve.all { it == 0f }) 0f else liftOf(tone, curve)).coerceIn(-24f, 24f)

/** Louder or softer by [miss] dB: with the limiter as far as it goes back, and
 *  below that with less of everything. */
private fun Mastering.closer(miss: Double, input: Float): Mastering {
    val push = driveDb + (inputDb - input) + miss.toFloat()
    return copy(driveDb = push.coerceIn(0f, MAX_DRIVE_DB), inputDb = (input + push.coerceAtMost(0f)).coerceAtLeast(-24f))
}

/**
 * Finds the settings that take this mix to [want]'s loudness without its true
 * peak passing [MASTER_CEILING_DBTP], by trying and measuring: first on the
 * excerpt, telling [onGuess] how it stands, then on the whole song, at most
 * [MAX_WHOLE] times. Only settings whose own measurement of the whole song kept
 * under the ceiling are ever returned: when the last try is over it, the
 * closest earlier one that was not. Throws IllegalStateException when there is
 * none, or nothing to level.
 */
suspend fun levelMaster(want: Mastering, bench: MasterBench, onGuess: suspend (Mastering) -> Unit = {}): LeveledMaster {
    var now = want.roughFor(bench.tone)
    val target = now.targetLufs.toDouble()
    var input = now.inputDb
    // The limiter gives back less than it is pushed, so it is pushed more.
    fun closer(miss: Double) = now.closer(if (now.driveDb > 0f) miss * 1.2 else miss, input)

    bench.quick?.let { measure ->
        // How the excerpt's loudness compares with the song's, by itself.
        val bare = measure(listOf(Effect(GAIN_ID, listOf(MASTER_INPUT_LUFS - bench.tone.lufs)))).lufs ?: return@let
        val offset = MASTER_INPUT_LUFS - bare
        for (pass in 0 until 4) {
            val miss = target - ((measure(now.copy(on = true).effects()).lufs ?: break) + offset)
            if (abs(miss) <= 0.15) break
            now = closer(miss)
        }
        onGuess(now)
    }
    // Holding a song down changes its balance as well: listen to what came of
    // the match, and make up for what is still missing.
    val ref = want.reference
    if (ref != null) {
        val before = bench.heard(listOf(Effect(GAIN_ID, listOf(now.inputDb))))
        val curve = now.curve; val width = now.widthPct
        fun aim(i: Int) = bench.tone.bandDb[i] + (ref.tone.bandDb[i] - bench.tone.bandDb[i]) * want.closeness
        var more = FloatArray(SongTone.BANDS_HZ.size)
        repeat(2) {
            val after = bench.heard(now.copy(on = true).effects())
            // The song as it would be heard, were the excerpt all of it.
            val got = SongTone(after.lufs, after.sideDb + bench.tone.sideDb - before.sideDb, List(more.size) { after.bandDb[it] - before.bandDb[it] + bench.tone.bandDb[it] })
            val left = matchCurve(got, SongTone(0f, 0f, List(more.size) { aim(it) }), 1f)
            more = FloatArray(more.size) { more[it] + left[it] }
            val next = List(more.size) { (curve[it] + more[it].coerceIn(-5f, 5f)).coerceIn(-12f, 12f) }
            val level = inputFor(bench.tone, next)
            now = now.copy(
                curve = next, inputDb = now.inputDb + level - input,
                widthPct = (now.widthPct * matchWidth(got, ref.tone, want.closeness) / 100f).coerceIn(60f, 160f).takeIf { width != 100f } ?: width,
            )
            input = level
        }
        onGuess(now)
    }
    var best: LeveledMaster? = null
    for (pass in 1..MAX_WHOLE) {
        val m = bench.whole(now.copy(on = true).effects())
        val lufs = checkNotNull(m.lufs) { "The mix is silent" }
        val miss = target - lufs
        // An unknown peak is no better than one that is too high.
        val over = m.truePeakDbtp?.minus(MASTER_CEILING_DBTP) ?: 1.0
        val tried = LeveledMaster(now.copy(lufs = lufs.toFloat(), peakDb = m.truePeakDbtp?.toFloat()), m, abs(miss) <= 0.5)
        if (tried.peakSafe && best.let { it == null || abs(miss) < abs(target - it.measured.lufs!!) }) best = tried
        if (tried.peakSafe && (abs(miss) <= 0.3 || now.driveDb >= MAX_DRIVE_DB && miss > 0)) break
        now = closer(if (abs(miss) <= 0.3) 0.0 else miss)
        if (over > PEAK_TOLERANCE_DB) now = now.copy(ceilingDb = (now.ceilingDb - over.toFloat() - 0.05f).coerceAtLeast(-4f))
    }
    return checkNotNull(best) { "Couldn't keep the peaks of this mix under −1 dB. Turn down its loudest track and try again" }
}

private const val MAX_WHOLE = 5

/**
 * The stretches of a song that stand for it: from quiet to loud evenly, the
 * one with the highest peak among them, in the order they come. [stretches] is
 * loudness and peak of every three seconds. Null when the song is no longer
 * than what would be picked.
 */
fun excerptOf(stretches: List<Pair<Float, Float>>, count: Int = 9): List<Int>? {
    if (stretches.size <= count + 3) return null
    val loudest = stretches.maxOf { it.first }
    // What a loudness meter leaves out, as it does.
    val counted = stretches.indices.filter { stretches[it].first > loudest - 18f }.sortedBy { stretches[it].first }
    if (counted.size <= count) return counted.sorted().takeIf { it.isNotEmpty() }
    val picked = (0 until count - 1).map { counted[((it + 0.5f) / (count - 1) * counted.size).toInt()] }.toMutableSet()
    picked += counted.maxBy { stretches[it].second }
    return picked.sorted()
}

// ---- in the song ----

/** The master's own effects, without the mastering after them. */
val Track.beforeMastering: List<Effect>
    get() = if (mastering != null) effects.dropLast(Mastering.UNITS) else if (looksMastered(effects)) emptyList() else effects

fun Track.withMastering(m: Mastering?): Track = copy(mastering = m, effects = beforeMastering + m?.effects().orEmpty())

/** A chain the mastering of alpha 16 and before has put there, or the limiter
 *  a vocal session starts with: the new mastering takes its place. */
internal fun looksMastered(chain: List<Effect>): Boolean {
    val ids = chain.map { it.pluginId.removePrefix("builtin:") }
    if (ids == listOf("paw_limiter")) return true
    val rest = ids.dropWhile { it == "paw_gain" } - "tap_tubewarmth"
    return ids.size - rest.size <= 2 && rest.size == 3 && rest[0] == "paw_eq3" && rest[1] == "paw_comp" && rest[2] in setOf("paw_limiter", "paw_tplimiter")
}

internal fun SongTone.toJson() = JSONObject()
    .put("lufs", lufs.toDouble()).put("side", sideDb.toDouble()).put("bands", JSONArray(bandDb.map { it.toDouble() }))

internal fun toneFromJson(o: JSONObject): SongTone {
    val b = o.getJSONArray("bands")
    require(b.length() == SongTone.BANDS_HZ.size)
    return SongTone(o.getDouble("lufs").toFloat(), o.getDouble("side").toFloat(), List(b.length()) { b.getDouble(it).toFloat() })
}

internal fun MasterReference.toJson() = JSONObject().put("name", name).put("tone", tone.toJson())
internal fun referenceFromJson(o: JSONObject) = MasterReference(o.getString("name"), toneFromJson(o.getJSONObject("tone")))

internal fun Mastering.toJson() = JSONObject().apply {
    put("style", style.name)
    put("step", step)
    put("low", low.toDouble()); put("mid", mid.toDouble()); put("high", high.toDouble())
    reference?.let { put("reference", it.toJson()) }
    put("on", on)
    put("input", inputDb.toDouble()); put("drive", driveDb.toDouble()); put("ceiling", ceilingDb.toDouble())
    if (reference != null) {
        put("curve", JSONArray(curve.map { it.toDouble() }))
        put("width", widthPct.toDouble())
    }
    lufs?.let { put("lufs", it.toDouble()) }
    peakDb?.let { put("peak", it.toDouble()) }
    put("heard", heard)
}

internal fun masteringFromJson(o: JSONObject): Mastering {
    fun f(key: String, or: Float) = o.optDouble(key, or.toDouble()).toFloat()
    val plain = Mastering()
    val curve = o.optJSONArray("curve")
    return Mastering(
        style = MasterStyle.entries.find { it.name == o.optString("style") } ?: plain.style,
        step = o.optInt("step", plain.step).coerceIn(0, Mastering.STEPS),
        low = f("low", 0f), mid = f("mid", 0f), high = f("high", 0f),
        reference = o.optJSONObject("reference")?.let(::referenceFromJson),
        on = o.optBoolean("on", true),
        inputDb = f("input", 0f), driveDb = f("drive", 0f), ceilingDb = f("ceiling", CEILING_START),
        curve = curve?.let { c -> List(c.length()) { c.getDouble(it).toFloat() } } ?: plain.curve, widthPct = f("width", 100f),
        lufs = if (o.has("lufs")) f("lufs", 0f) else null, peakDb = if (o.has("peak")) f("peak", 0f) else null,
        heard = o.optInt("heard", 0),
    )
}

/** The songs somebody has matched to, in one small file beside the songs. */
fun referencesToJson(all: List<MasterReference>): String =
    JSONObject().put("version", 1).put("references", JSONArray(all.map { it.toJson() })).toString(2)

/** One that can't be read is left out and doesn't take the others with it. */
fun referencesFromJson(text: String): List<MasterReference> {
    val a = JSONObject(text).getJSONArray("references")
    return (0 until a.length()).mapNotNull { i -> runCatching { referenceFromJson(a.getJSONObject(i)) }.getOrNull() }
}
