package org.paw.app.model

import kotlin.math.roundToInt
import org.paw.app.barvis.BeatFacts
import org.paw.app.barvis.SongPart

// What Barvis is told about a song while somebody writes to it.

private val PARTS = listOf("Intro", "Verse", "Hook", "Chorus", "Bridge", "Break", "Drop", "Outro")

/** Reads the beat out of the song itself: its tempo, the key its voices are tuned to, and the names of its patterns. */
fun Song.beatFacts(): BeatFacts {
    val style = BeatStyle.entries.firstOrNull { name.startsWith(it.title + " ") }?.title
    val bar = framesPerBar
    // Every name a pattern has where it plays; "Hook 2" is a hook.
    val named = tracks.filter { it.kind == TRACK_BEAT || it.kind == TRACK_INSTRUMENT }.flatMap { t ->
        t.clips.mapNotNull { c ->
            val called = patterns.firstOrNull { it.id == c.pattern }?.name ?: return@mapNotNull null
            val part = PARTS.firstOrNull { called.startsWith(it, ignoreCase = true) } ?: return@mapNotNull null
            SongPart(part, (c.start / bar).roundToInt(), (c.length / bar).roundToInt().coerceAtLeast(1))
        }
    }
    val parts = mutableListOf<SongPart>()
    for (p in named.distinct().sortedWith(compareBy({ it.bar }, { -it.bars }))) {
        val last = parts.lastOrNull()
        when {
            last == null || p.bar >= last.bar + last.bars -> if (last != null && last.name == p.name && p.bar == last.bar + last.bars) parts[parts.lastIndex] = last.copy(bars = last.bars + p.bars) else parts += p
            last.name == p.name && p.bar + p.bars > last.bar + last.bars -> parts[parts.lastIndex] = last.copy(bars = p.bar + p.bars - last.bar)
        }
    }
    return BeatFacts(tempoBpm.roundToInt(), beatsPerBar, tracks.firstNotNullOfOrNull { it.tune }?.keyName?.takeIf { it.endsWith("minor") || it.endsWith("major") } ?: keyOfNotes(), style, parts)
}

private val MAJOR_KEY = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
private val MINOR_KEY = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

/** The key the instruments play in, by how long each note sounds (Krumhansl's profiles); null with too little to go by. */
internal fun Song.keyOfNotes(): String? {
    val long = DoubleArray(12); var n = 0
    val played = tracks.filter { it.kind == TRACK_INSTRUMENT }.flatMap { t -> t.clips.map { it.pattern } }.toSet()
    for (p in patterns) if (p.id in played) for (note in p.notes) { long[note.pitch.mod(12)] += note.length.toDouble(); n++ }
    if (n < 12) return null
    val mean = long.average()
    fun fits(shape: DoubleArray, root: Int): Double {
        val m = shape.average(); var xy = 0.0; var xx = 0.0; var yy = 0.0
        for (i in 0 until 12) { val a = long[(i + root) % 12] - mean; val b = shape[i] - m; xy += a * b; xx += a * a; yy += b * b }
        return if (xx == 0.0) 0.0 else xy / kotlin.math.sqrt(xx * yy)
    }
    val best = (0 until 24).maxByOrNull { fits(if (it < 12) MAJOR_KEY else MINOR_KEY, it % 12) }!!
    return if (fits(if (best < 12) MAJOR_KEY else MINOR_KEY, best % 12) < 0.5) null else "${NOTE_NAMES[best % 12]} ${if (best < 12) "major" else "minor"}"
}
