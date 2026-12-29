package org.paw.app.model

import java.io.File
import kotlin.math.abs

// The sounds AutoChop is held against (tools/autochop/sounds.cpp makes them), and how its cuts are counted. For the
// tests and for tools/autochop, so both count the same way.

/** The curves of one sound and what is known about it, seconds. */
class ChopSound(val name: String, val map: SoundMap, val frames: Long, val made: String, val bpm: Double, val pauses: List<Pair<Double, Double>>, val hits: List<Double>, val changes: List<Double>) {
    val read by lazy { SoundRead(map) }
    val seconds: Double get() = frames.toDouble() / map.rate
}

fun chopSound(f: File): ChopSound {
    val b = f.readBytes(); val cut = b.indexOf('\n'.code.toByte())
    val head = String(b, 0, cut).split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
    fun list(k: String) = head[k].orEmpty().split(',').filter { it.isNotEmpty() }.map { it.toDouble() }
    val rate = head.getValue("rate").toInt()
    return ChopSound(
        f.nameWithoutExtension, SoundMap(rate, head.getValue("hop").toInt(), 0, FloatArray(b.size - cut - 1) { (b[cut + 1 + it].toInt() and 255) * 146f / 255f - 140f }),
        head.getValue("frames").toLong(), head["made"].orEmpty(), head["bpm"]?.toDouble() ?: 0.0, list("pauses").chunked(2) { it[0] to it[1] }, list("hits"), list("changes"),
    )
}

/** How many of the places somebody would cut were cut, and how many cuts are somewhere else. */
class ChopScore(val found: Int, val of: Int, val astray: Int, val cuts: Int) {
    val missed get() = of - found
    override fun toString() = "$found of $of, $astray astray"
}

fun ChopSound.score(cuts: List<Cut>, mode: ChopMode): ChopScore {
    val at = cuts.map { it.at.toDouble() / map.rate }
    // A cut belongs to a pause when it lies in it, or in the last of the sound dying away before it.
    fun inPause(t: Double) = pauses.any { t in it.first - 0.03..it.second + 0.03 }
    return when (mode) {
        ChopMode.Hits -> ChopScore(hits.drop(1).count { h -> at.any { abs(it - h) <= 0.03 } }, hits.size - 1, at.count { t -> hits.none { abs(it - t) <= 0.03 } }, at.size)
        ChopMode.Auto -> { val inner = pauses.filter { it.first > 0.05 && it.second < seconds - 0.05 }
            ChopScore(inner.count { p -> at.any { it in p.first - 0.03..p.second + 0.03 } } + changes.count { c -> at.any { abs(it - c) < 0.4 } }, inner.size + changes.size, at.count { t -> !inPause(t) && changes.none { abs(it - t) < 0.4 } && hits.none { abs(it - t) <= 0.03 } }, at.size) }
        else -> { val inner = pauses.filter { it.first > 0.05 && it.second < seconds - 0.05 && (mode != ChopMode.Silence || it.second - it.first > 0.46) }
            ChopScore(inner.count { p -> at.any { it in p.first - 0.03..p.second + 0.03 } }, inner.size, at.count { !inPause(it) && it > 0.6 && it < seconds - 1.0 }, at.size) }
    }
}
