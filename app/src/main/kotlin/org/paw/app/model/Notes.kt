package org.paw.app.model

import java.security.MessageDigest
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/** One note of a pattern on an instrument track. [velocity] is 1 to 127. */
data class Note(val tick: Int, val length: Int, val pitch: Int, val velocity: Int = 100) {
    val end: Int get() = tick + length
}

/** The sound an instrument track plays: a patch of a SoundFont. [font] names
 *  the file by what is in it (see SoundStore), so the same sound is found on
 *  any phone that has the font, whatever it is called there. */
data class Sound(val font: String, val bank: Int, val program: Int, val name: String)

/** What notes land on while they are drawn, moved or tidied. */
enum class NoteGrid(val title: String, val ticks: Int) {
    Quarter("1/4", 960), Eighth("1/8", 480), EighthTriplet("1/8T", 320),
    Sixteenth("1/16", 240), SixteenthTriplet("1/16T", 160), ThirtySecond("1/32", 120), Free("Free", 1),
}

const val MIN_NOTE_TICKS = 60
/** A whole song played in one go fits. */
const val MAX_PART_BARS = 512

internal fun Sound.toJson() = JSONObject().put("font", font).put("bank", bank).put("program", program).put("name", name)

internal fun soundFromJson(o: JSONObject) = Sound(o.getString("font"), o.getInt("bank"), o.getInt("program"), o.optString("name", ""))

/** Notes as [tick, length, pitch, velocity], four numbers each: a long part
 *  has hundreds. */
internal fun notesToJson(notes: List<Note>) = JSONArray(notes.map { JSONArray(listOf(it.tick, it.length, it.pitch, it.velocity)) })

internal fun notesFromJson(a: JSONArray): List<Note> = (0 until a.length()).mapNotNull { i ->
    val n = a.optJSONArray(i) ?: return@mapNotNull null
    if (n.length() < 4) null else Note(n.getInt(0).coerceAtLeast(0), n.getInt(1).coerceAtLeast(1), n.getInt(2).coerceIn(0, 127), n.getInt(3).coerceIn(1, 127))
}

/** Starts moved to the nearest line of [grid]; lengths stay as played. Two
 *  that land on the same key at the same time become the louder one. */
fun List<Note>.tidied(grid: NoteGrid, lengthTicks: Int): List<Note> {
    val step = grid.ticks
    return map { n ->
        val to = (n.tick.toDouble() / step).roundToInt() * step
        // There is no line after the last one: what is nearest to it stays inside.
        n.copy(tick = if (to >= lengthTicks) (to - step).coerceAtLeast(0) else to)
    }.groupBy { it.tick to it.pitch }.values.map { same -> same.maxBy { it.velocity }.copy(length = same.maxOf { it.length }) }
        .sortedWith(compareBy({ it.tick }, { it.pitch }))
}

/** Everything a track plays, in the engine's terms: sorted by frame, a note's
 *  end before another's start on the same frame. */
class NoteEvents(val frames: LongArray, val pitches: IntArray, val velocities: IntArray) {
    val isEmpty: Boolean get() = frames.isEmpty()
    val end: Long get() = frames.lastOrNull() ?: 0L
}

/**
 * The notes of every clip on [track], each pattern repeated for as long as its
 * clip runs. A note ends with its clip at the latest, and with the next one on
 * the same key: a key can only be down once.
 */
fun Song.noteEvents(track: Track): NoteEvents {
    class Played(val on: Long, var off: Long, val pitch: Int, val velocity: Int)
    val played = ArrayList<Played>()
    for (c in track.clips) {
        val p = pattern(c.pattern) ?: continue
        val len = framesOf(p.lengthTicks)
        if (len <= 0) continue
        for (n in p.notes) {
            if (n.tick >= p.lengthTicks) continue
            var pos = Math.floorMod(framesOf(n.tick) - c.srcStart, len)
            val long = framesOf(n.tick + n.length) - framesOf(n.tick)
            while (pos < c.length) {
                val off = minOf(pos + long, c.length)
                if (off > pos) played += Played(c.start + pos, c.start + off, n.pitch, n.velocity)
                pos += len
            }
        }
    }
    val kept = ArrayList<Played>(played.size)
    for (same in played.groupBy { it.pitch }.values) {
        val inOrder = same.sortedWith(compareBy({ it.on }, { -it.velocity }))
        for (n in inOrder) {
            val last = kept.lastOrNull()?.takeIf { it.pitch == n.pitch }
            if (last != null && last.on == n.on) { last.off = maxOf(last.off, n.off); continue }
            if (last != null && last.off > n.on) last.off = n.on
            kept += n
        }
    }
    class Event(val frame: Long, val pitch: Int, val velocity: Int)
    val events = kept.flatMap { listOf(Event(it.on, it.pitch, it.velocity), Event(it.off, it.pitch, 0)) }
        .sortedWith(compareBy({ it.frame }, { if (it.velocity == 0) 0 else 1 }, { it.pitch }))
    return NoteEvents(
        LongArray(events.size) { events[it].frame }, IntArray(events.size) { events[it].pitch }, IntArray(events.size) { events[it].velocity },
    )
}

/** A name for the sound of these notes: the same music on the same sound has
 *  the same one, and anything that changes what is heard changes it. */
fun freezeKey(sound: Sound, gain: Float, events: NoteEvents): String {
    val md = MessageDigest.getInstance("SHA-256")
    val head = "va-notes 1|${sound.font}|${sound.bank}|${sound.program}|$gain|".toByteArray()
    md.update(head)
    val buf = java.nio.ByteBuffer.allocate(16)
    for (i in events.frames.indices) {
        buf.clear()
        buf.putLong(events.frames[i]).putInt(events.pitches[i]).putInt(events.velocities[i])
        md.update(buf.array())
    }
    return md.digest().take(12).joinToString("") { "%02x".format(it) }
}
