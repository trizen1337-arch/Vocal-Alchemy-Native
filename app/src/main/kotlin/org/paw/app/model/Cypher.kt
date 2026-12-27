package org.paw.app.model

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** What the server says about a cypher's beat: the stretch everyone raps on starts after [introBars] and is [bars] long. */
data class CypherPlan(val id: String, val title: String, val bpm: Float, val introBars: Int, val bars: Int)

/** The stretch in the beat's own frames, as it really is there. */
data class CypherLoop(val start: Long, val length: Long, val bars: Int) {
    val bar: Long get() = length / bars
    /** Heard before a verse, and after it. Not longer than the stretch itself. */
    val around: Long get() = min(CYPHER_AROUND, bars) * bar
    /** How long a verse is as a file: the lead-in, the verse, its tail. */
    val verse: Long get() = around + length + around
    val bpm: Float get() = (240.0 * SAMPLE_RATE * bars / length).toFloat()
}
internal const val CYPHER_AROUND = 2

/**
 * Finds the stretch. A tempo as people write it is a little off, and over
 * sixteen bars that is heard where the beat goes round. So the beat is held
 * against itself, one stretch later, and what fits best near [CypherPlan.bpm]
 * is its real length. [shape] is the beat's loudness, one value every [step]
 * frames. Where nothing fits clearly better, the written tempo stands.
 */
fun findCypherLoop(plan: CypherPlan, shape: FloatArray, step: Int, frames: Long): CypherLoop {
    val bar = 240.0 * SAMPLE_RATE / plan.bpm
    fun loop(length: Double): CypherLoop {
        val n = length.roundToLong()
        return CypherLoop((n.toDouble() / plan.bars * plan.introBars).roundToLong(), n, plan.bars)
    }
    val written = loop(bar * plan.bars)
    // Attacks say when; how loud a note is held says little.
    val hit = FloatArray(shape.size) { i -> if (i < 1) 0f else max(0f, shape[i] - shape[i - 1]) }
    val from = (written.start / step).toInt()
    val nominal = written.length.toDouble() / step
    val reach = (nominal * 0.012).toInt().coerceAtLeast(2)
    val wide = min(nominal.toInt(), hit.size - from - nominal.toInt() - reach - 2)
    // At least two bars that come again, or there is nothing to hold it against.
    if (wide < 2 * bar / step) return written.fitting(frames)
    var own = 0.0
    for (i in from until from + wide) own += hit[i].toDouble() * hit[i]
    if (own < 1e-9) return written.fitting(frames)
    fun score(shift: Int): Double {
        var dot = 0.0
        var other = 0.0
        for (i in from until from + wide) { val b = hit[i + shift]; dot += hit[i].toDouble() * b; other += b.toDouble() * b }
        return if (other < 1e-9) 0.0 else dot / sqrt(own * other)
    }
    val middle = nominal.roundToInt()
    val scores = DoubleArray(2 * reach + 1) { score(middle - reach + it) }
    val best = scores.indices.maxBy { scores[it] }
    if (scores[best] < 0.35 || scores[best] < scores[reach] * 1.05 || best == 0 || best == scores.lastIndex) return written.fitting(frames)
    // Between two steps, where the top of the curve is.
    val (a, b, c) = Triple(scores[best - 1], scores[best], scores[best + 1])
    val fine = if (a - 2 * b + c < -1e-9) (0.5 * (a - c) / (a - 2 * b + c)).coerceIn(-0.5, 0.5) else 0.0
    return loop((middle - reach + best + fine) * step).fitting(frames)
}

/** A beat that ends early is a little shorter than its bars say: then the stretch starts sooner. */
private fun CypherLoop.fitting(frames: Long): CypherLoop = if (start + length <= frames) this else copy(start = max(0, frames - length))

/** The beat as someone raps on it: two bars to come in, the stretch, two bars more. */
internal fun CypherLoop.under(take: String, firstId: Int): List<Clip> = listOf(
    Clip(id = firstId, take = take, srcStart = start + length - around, length = around, start = 0),
    Clip(id = firstId + 1, take = take, srcStart = start, length = length, start = around),
    Clip(id = firstId + 2, take = take, srcStart = start, length = around, start = around + length, fadeOut = bar / 2),
)

/** One verse of a cypher as it came: [who] made it, [take] is its file in the song. */
data class CypherVerse(val who: String, val take: String, val frames: Long)

/**
 * All of them as one song: up to four bars of the beat's own beginning, the
 * stretch once for everyone in their order, and four bars to go out on. A
 * verse keeps its lead-in and its tail, so what somebody says before the
 * first bar runs over the end of the one before, as it does in a room.
 */
internal fun Song.asCypher(beatTake: String, loop: CypherLoop, verses: List<CypherVerse>, beatFrames: Long): Song {
    val intro = min(loop.start, 4 * loop.bar)
    var id = nextClipId
    val beat = mutableListOf<Clip>()
    if (intro > 0) beat += Clip(id = id++, take = beatTake, srcStart = loop.start - intro, length = intro, start = 0)
    for (i in verses.indices) beat += Clip(id = id++, take = beatTake, srcStart = loop.start, length = loop.length, start = intro + i * loop.length)
    // What really follows the stretch, when there is enough of it.
    val out = min(4, loop.bars) * loop.bar
    val after = if (loop.start + loop.length + out <= beatFrames) loop.start + loop.length else loop.start
    beat += Clip(id = id++, take = beatTake, srcStart = after, length = out, start = intro + verses.size * loop.length, fadeOut = 2 * loop.bar)
    val back = Track(id = nextTrackId, name = "Beat", gain = 0.75f, inputDevice = InputDevice.None, inputMode = INPUT_NONE, clips = beat, backing = true)
    val lines = verses.mapIndexed { i, v ->
        val at = intro + i * loop.length - loop.around
        val cut = max(0L, -at)  // the first one's lead-in, where the beat has no beginning
        Track(
            id = nextTrackId + 1 + i, name = v.who.take(24), inputDevice = InputDevice.None, inputMode = INPUT_NONE,
            clips = listOf(Clip(id = id++, take = v.take, srcStart = cut, length = min(v.frames, loop.verse) - cut, start = at + cut, fadeIn = 480, fadeOut = 480)),
        )
    }
    return copy(
        tracks = listOf(back) + lines, nextTrackId = nextTrackId + 1 + lines.size, nextClipId = id, tempoBpm = loop.bpm,
        takeOrigins = takeOrigins + (beatTake to 0L) + verses.mapIndexed { i, v -> v.take to max(0L, intro + i * loop.length - loop.around) },
    )
}
