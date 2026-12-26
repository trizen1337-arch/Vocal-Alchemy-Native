package org.paw.app.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

// What was played on the pads or the keys with nothing running, made into a
// pattern afterwards. Nobody has to press anything before a good idea.

/** Something struck: a pad's sound or a key, when, and when it was let go of. */
class Struck(val what: Int, val velocity: Int, val on: Double, var off: Double = -1.0)

/** How far apart the times are from lining up on a grid of [every], 1 for on it to the hair, and by how much the grid is late. */
private fun lineUp(times: List<Double>, every: Double): Pair<Double, Double> {
    var x = 0.0; var y = 0.0
    for (t in times) { val a = 2 * PI * t / every; x += cos(a); y += sin(a) }
    return hypot(x, y) / times.size to atan2(y, x) / (2 * PI) * every
}

/**
 * The speed something was played at, in beats a minute, from when each thing
 * was struck, in ms; null when it is too little or keeps to no beat. What is
 * struck falls on sixteenths, most of it on eighths and beats: that tells a
 * speed from the ones half as fast again.
 */
fun tempoPlayed(onsets: List<Double>): Float? {
    val at = onsets.sorted().fold(ArrayList<Double>()) { all, t -> if (all.isEmpty() || t - all.last() > 45) all += t; all }
    if (at.size < 4 || at.last() - at.first() < 1200) return null
    var best = 0.0; var bpm = 0.0
    var b = 62.0
    while (b <= 178.0) {
        val beat = 60_000 / b
        // The sixteenths, and as much again for falling on the bigger ones. Hands
        // that make beats sit around 98, and seldom far from it.
        val score = (lineUp(at, beat / 4).first + 0.55 * lineUp(at, beat / 2).first + 0.55 * lineUp(at, beat).first) * (0.5 + 0.5 * exp(-(ln(b / 98) / 0.42).let { it * it }))
        if (score > best) { best = score; bpm = b }
        b += 0.1
    }
    if (lineUp(at, 15_000 / bpm).first < 0.6) return null
    // To a whole number where it makes no difference to what was played.
    val whole = bpm.roundToInt().toDouble()
    return (if (abs(whole - bpm) / bpm * (at.last() - at.first()) < 30) whole else (bpm * 10).roundToInt() / 10.0).toFloat()
}

/** [bars] long, and where in it everything struck belongs, as ticks. */
class Jammed(val bars: Int, val at: List<Pair<Struck, Int>>)

/** How many bars a loop of something may have: it goes round best in twos. */
private fun evenBars(n: Int) = listOf(1, 2, 4, 8).firstOrNull { it >= n } ?: 8

/**
 * [played] at [bpm] laid onto bars of [like]: the first thing struck is the
 * start. Of more than eight bars it is the last eight. With [tidy] everything
 * goes to the nearest step.
 */
fun layDown(played: List<Struck>, bpm: Float, like: Pattern, tidy: Boolean): Jammed {
    val perTick = 60_000.0 / bpm / TICKS_PER_QUARTER
    val sixteenth = perTick * like.ticksPerStep
    val first = played.minOf { it.on }
    // Everybody is a little off: the grid goes through the middle of them.
    val late = lineUp(played.map { it.on - first }, sixteenth).second
    val bar = like.ticksPerBar
    fun tick(ms: Double): Int = ((ms - first - late) / perTick).roundToInt().let { t -> if (tidy) floor((t + like.ticksPerStep / 2.0) / like.ticksPerStep).toInt() * like.ticksPerStep else t }.coerceAtLeast(0)
    var all = played.map { it to tick(it.on) }.sortedBy { it.second }
    // The last thing is often the "one" that ends it, which is the loop's own start.
    val end = all.last().second
    val near = if (tidy) 0 else like.ticksPerStep / 2
    val ends = ((end + near) / bar)
    if (ends in listOf(1, 2, 4, 8) && end - ends * bar <= near && end - ends * bar >= -near) all = all.filter { it.second < ends * bar - near }.ifEmpty { all }
    var bars = all.last().second / bar + 1
    if (bars > 8) {
        val from = (bars - 8) * bar
        all = all.filter { it.second >= from }.map { it.first to it.second - from }
        bars = 8
    }
    return Jammed(evenBars(bars), all)
}
