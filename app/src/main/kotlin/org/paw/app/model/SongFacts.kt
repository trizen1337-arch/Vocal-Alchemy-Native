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
    return BeatFacts(tempoBpm.roundToInt(), beatsPerBar, tracks.firstNotNullOfOrNull { it.tune }?.keyName, style, parts)
}
