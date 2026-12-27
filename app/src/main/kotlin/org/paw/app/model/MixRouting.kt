package org.paw.app.model

import org.json.JSONArray
import org.json.JSONObject

// One layer of groups and returns. A bus can take any number of sources but
// only feed the master, so no edit can inadvertently create a feedback loop.
const val TRACK_BUS = 3
const val MAX_BUSES = 8
const val MAX_SENDS = 8
const val MAX_MIX_POINTS = 2048

/** Time stays in song frames even when tempo or the size of an audio buffer changes. */
data class MixPoint(val frame: Long, val value: Float)

/** Pre taps the output of the inserts. Post includes the fader, pan and their automation. */
data class Send(
    val bus: Int,
    val gain: Float = 0f,
    val pre: Boolean = false,
    val automation: List<MixPoint> = emptyList(),
)

/** Same linear interpolation and held end values as the engine. */
fun List<MixPoint>.valueAt(frame: Long, fallback: Float): Float {
    if (isEmpty()) return fallback
    val i = binarySearchBy(frame) { it.frame }
    if (i >= 0) return this[i].value
    val right = -i - 1
    if (right == 0) return first().value
    if (right == size) return last().value
    val a = this[right - 1]
    val b = this[right]
    return a.value + (b.value - a.value) * ((frame - a.frame).toFloat() / (b.frame - a.frame))
}

internal val Track.hasMixRouting: Boolean get() =
    isBus || output != MASTER_TRACK_ID || sends.isNotEmpty() || gainAutomation.isNotEmpty() || panAutomation.isNotEmpty()

internal fun Track.sameRouting(other: Track) = isBus == other.isBus && output == other.output &&
    sends == other.sends && gainAutomation == other.gainAutomation && panAutomation == other.panAutomation

/** Deleting a group releases its members to the master and forgets only sends to it. */
internal fun Song.withoutMixTrack(id: Int): Song = copy(tracks = tracks.filterNot { it.id == id }.map { t ->
    if (t.output != id && t.sends.none { it.bus == id }) t
    else t.copy(output = if (t.output == id) MASTER_TRACK_ID else t.output, sends = t.sends.filterNot { it.bus == id })
})

private fun List<MixPoint>.validLane(low: Float, high: Float): Boolean = size <= MAX_MIX_POINTS &&
    indices.all { i ->
        val p = this[i]
        p.frame in 0..Int.MAX_VALUE.toLong() && p.value in low..high && (i == 0 || p.frame > this[i - 1].frame)
    }

internal fun Track.validRouting(buses: Set<Int>): Boolean {
    if (isBus && (output != MASTER_TRACK_ID || sends.isNotEmpty() || clips.isNotEmpty() ||
            samples.isNotEmpty() || sound != null || armed || monitor || inputMode != INPUT_NONE || inputDevice != InputDevice.None)) return false
    if (output != MASTER_TRACK_ID && output !in buses) return false
    if (sends.size > MAX_SENDS || sends.map { it.bus }.distinct().size != sends.size) return false
    return gainAutomation.validLane(0f, 2f) && panAutomation.validLane(-2f, 2f) &&
        sends.all { it.bus in buses && it.bus != output && it.gain in 0f..1f && it.automation.validLane(0f, 1f) }
}

internal fun Song.validMixRouting(): Boolean {
    val buses = tracks.filter { it.isBus }.map { it.id }.toSet()
    return !master.hasMixRouting && buses.size <= MAX_BUSES && tracks.all { it.validRouting(buses) } &&
        patterns.none { it.track in buses }
}

// Omit the new keys for an unautomated, straight-to-master track.
private fun List<MixPoint>.json() = JSONArray(map { JSONArray().put(it.frame).put(it.value.toDouble()) })

internal fun JSONObject.writeRouting(t: Track) {
    if (t.output != MASTER_TRACK_ID) put("output", t.output)
    if (t.gainAutomation.isNotEmpty()) put("gainAutomation", t.gainAutomation.json())
    if (t.panAutomation.isNotEmpty()) put("panAutomation", t.panAutomation.json())
    if (t.sends.isNotEmpty()) put("sends", JSONArray(t.sends.map { s ->
        JSONObject().apply {
            put("bus", s.bus)
            put("gain", s.gain.toDouble())
            put("pre", s.pre)
            if (s.automation.isNotEmpty()) put("automation", s.automation.json())
        }
    }))
}

private fun JSONObject.lane(key: String): List<MixPoint> {
    if (!has(key)) return emptyList()
    val points = getJSONArray(key)
    require(points.length() <= MAX_MIX_POINTS)
    return List(points.length()) { i ->
        val p = points.getJSONArray(i)
        val frame = p.getDouble(0)
        require(p.length() == 2 && frame == frame.toInt().toDouble())
        MixPoint(frame.toLong(), p.getDouble(1).toFloat())
    }
}

internal fun Track.readRouting(o: JSONObject): Track {
    val sends = if (!o.has("sends")) emptyList() else {
        val a = o.getJSONArray("sends")
        require(a.length() <= MAX_SENDS)
        List(a.length()) { i ->
            val s = a.getJSONObject(i)
            Send(s.getInt("bus"), s.getDouble("gain").toFloat(), s.getBoolean("pre"), s.lane("automation"))
        }
    }
    return copy(
        output = if (o.has("output")) o.getInt("output") else MASTER_TRACK_ID,
        sends = sends,
        gainAutomation = o.lane("gainAutomation"),
        panAutomation = o.lane("panAutomation"),
    )
}

/** Flat words across JNI and the browser bridge, identical for realtime and bounce.
 *  Integer frames stay exact past 2^24. Floats travel as their raw IEEE bits. */
internal fun Track.routingWords(): IntArray {
    if (!hasMixRouting) return IntArray(0)
    val lanes = gainAutomation.size + panAutomation.size + sends.sumOf { it.automation.size }
    val words = IntArray(5 + 4 * sends.size + 2 * lanes)
    var i = 0
    fun lane(points: List<MixPoint>) {
        words[i++] = points.size
        for (p in points) {
            words[i++] = p.frame.toInt()
            words[i++] = p.value.toBits()
        }
    }
    words[i++] = if (isBus) 1 else 0
    words[i++] = output
    lane(gainAutomation)
    lane(panAutomation)
    words[i++] = sends.size
    for (s in sends) {
        words[i++] = s.bus
        words[i++] = s.gain.toBits()
        words[i++] = if (s.pre) 1 else 0
        lane(s.automation)
    }
    return words
}

/** Print each signal reaching the master exactly once. A compressor shared by
 *  two singers must hear both of them together. The bus is therefore one stem,
 *  not two independently compressed voices. Dry exports keep individual takes. */
internal data class Stem(val name: String, val tracks: List<Track>)

internal fun Song.stemPlan(dry: Boolean): List<Stem> {
    val solo = tracks.any { it.solo }
    val sources = tracks.filter { !it.isBus && !it.mute && it.clips.isNotEmpty() }
    val buses = tracks.filter { it.isBus && !it.mute }
    fun feeds(t: Track, bus: Track) = (!solo || t.solo || bus.solo) &&
        (t.output == bus.id || t.sends.any { it.bus == bus.id })
    fun direct(t: Track) = t.output == MASTER_TRACK_ID && (!solo || t.solo)
    return buildList {
        for (t in sources) {
            if (dry) {
                if (direct(t) || buses.any { feeds(t, it) }) add(Stem(t.name, listOf(t.copy(
                    solo = false, effects = emptyList(), rack = null, gain = 1f, pan = 0f,
                    output = MASTER_TRACK_ID, sends = emptyList(), gainAutomation = emptyList(), panAutomation = emptyList(),
                ))))
            } else if (direct(t)) add(Stem(t.name, listOf(t.copy(solo = false, sends = emptyList()))))
        }
        if (!dry) for (bus in buses) {
            val inputs = sources.filter { feeds(it, bus) }.map { it.copy(solo = false) }
            if (inputs.isNotEmpty()) add(Stem(bus.name, inputs + bus.copy(solo = true)))
        }
    }
}
