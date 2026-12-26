package org.paw.app.model

import kotlin.math.pow
import org.json.JSONArray
import org.json.JSONObject

private const val GAIN = "builtin:paw_gain"
const val OPTO_ID = "builtin:paw_opto"
const val TREMOLO_ID = "builtin:paw_tremolo"
private const val EDITED = ", changed"

/** Effects that put the voice in a place: Space turns these, Depth the rest. */
private val SPACE = setOf("builtin:paw_reverb", "builtin:paw_delay", "builtin:paw_chorus", "builtin:paw_plate", "builtin:paw_shimmer",
    "builtin:paw_spring", "builtin:paw_roomy")

/** The voice's level a rack is set for, in dBFS while it sounds. */
const val RACK_VOICE_DB = -20f

/**
 * A chain with two hands on it. [base] is what the chain is at full Depth and
 * Space; turning Depth down moves every setting toward doing nothing, instead
 * of blending the finished sound with the dry one: half of a low cut blended
 * in is no half low cut, because the two sides no longer line up in time.
 *
 * The track's own effects are always [effects] of this, so the engine, the
 * exports and an older version of the app need not know what a rack is.
 */
data class Rack(
    val name: String,
    val base: List<Effect>,
    val depth: Float = 0.5f,
    val space: Float = 0.5f,
    /** Bring each take to [RACK_VOICE_DB] when it lands, so a hot one isn't
     *  squashed and a quiet one isn't missed. */
    val matchTakes: Boolean = true,
    /** Makes up for what the chain does to loudness: on and off sound equally
     *  loud, so the ear judges the sound. Null until it has been measured. */
    val trimDb: Float? = null,
    /** The words it was made from, if it was: see SaySound. */
    val said: String = "",
    /** How far those words moved the track's fader. */
    val saidDb: Float = 0f,
) {
    val hasSpace: Boolean get() = base.any { it.pluginId in SPACE }

    fun effects(): List<Effect> =
        base.map { it.scaled(if (it.pluginId in SPACE) space else depth) } + Effect(GAIN, listOf(trimDb ?: 0f))

    /** The same rack after a change by hand to [effects] (without the trim):
     *  what is there now is its new 100%. */
    fun edited(effects: List<Effect>): Rack = copy(
        name = if (name.endsWith(EDITED)) name else name + EDITED, base = effects, depth = 1f, space = 1f,
    )

    /** Everything that decides the sound but the trim itself. */
    fun sameSound(other: Rack?): Boolean = other != null && copy(trimDb = null, matchTakes = true, name = "", said = "", saidDb = 0f) ==
        other.copy(trimDb = null, matchTakes = true, name = "", said = "", saidDb = 0f)
}

private fun lin(from: Float, to: Float, k: Float) = from + (to - from) * k
private fun geo(from: Float, to: Float, k: Float) = from * (to / from).pow(k)

/** This effect at [k] of its strength; at 1 it is itself, to the bit. */
internal fun Effect.scaled(k: Float): Effect {
    if (k == 1f) return this
    fun v(i: Int) = values[i]
    return when (pluginId) {
        "builtin:paw_eq3" -> if (values.size < 4) this else
            copy(values = listOf(lin(0f, v(0), k), lin(0f, v(1), k), v(2), lin(0f, v(3), k)))
        "builtin:paw_eq8", FINE_EQ_ID -> copy(values = values.map { it * k })
        MAXIMIZER_ID -> if (values.size < 3) this else copy(values = listOf(v(0) * k, v(1), v(2)))
        "builtin:paw_mud" -> if (values.size < 2) this else copy(values = listOf(v(0), v(1) * k))
        "builtin:paw_gain" -> copy(values = values.map { it * k })
        "builtin:paw_filter" -> if (values.size < 3) this else {
            // A low cut starts under the voice, a high cut over it.
            val open = if (v(0) >= 0.5f) minOf(40f, v(1)) else maxOf(20_000f, v(1))
            copy(values = listOf(v(0), geo(open, v(1), k), lin(0.707f, v(2), k)))
        }
        "builtin:paw_comp" -> if (values.size < 5) this else
            copy(values = listOf(lin(maxOf(-10f, v(0)), v(0), k), lin(1f, v(1), k), v(2), v(3), v(4) * k))
        TREMOLO_ID -> if (values.size < 3) this else copy(values = listOf(v(0), v(1), v(2) * k))
        // Gain 50 leaves the level as it was; the mode is one or the other.
        OPTO_ID -> if (values.size < 3) this else copy(values = listOf(lin(50f, v(0), k), v(1) * k, v(2)))
        "builtin:paw_limiter", "builtin:paw_tplimiter" -> if (values.size < 3) this else
            copy(values = listOf(lin(0f, v(0), k), lin(0f, v(1), k), v(2)))
        // The push into it is the squeeze; Output only makes up for it.
        FET_ID -> if (values.size < 5) this else copy(values = listOf(v(0) * k, v(1) * k, v(2), v(3), lin(1f, v(4), k)))
        "builtin:paw_multiband" -> if (values.size < 9) this else
            copy(values = values.take(2) + (2..4).map { lin(0f, v(it), k) } + (5..7).map { v(it) * k } + lin(1f, v(8), k))
        PICTURE_EQ_ID -> if (values.size < 16) this else copy(values = values.mapIndexed { i, x ->
            when (i) {
                0 -> geo(20f, x, k)
                14 -> geo(20_000f, x, k)
                2, 4, 7, 10, 13, 15 -> x * k
                else -> x
            }
        })
        "builtin:paw_shaper", "builtin:paw_brighter", "builtin:paw_bassy", "builtin:paw_clearer", "builtin:paw_punchy",
        "builtin:paw_leveller", "builtin:paw_roomy", "builtin:paw_dirty", "builtin:paw_toasty" -> copy(values = values.map { it * k })
        "builtin:paw_exciter" -> if (values.size < 3) this else copy(values = listOf(v(0), v(1) * k, v(2)))
        "builtin:paw_width" -> if (values.size < 3) this else copy(values = listOf(lin(100f, v(0), k), v(1) * k, v(2)))
        "builtin:paw_vibrato" -> if (values.size < 2) this else copy(values = listOf(v(0), v(1) * k))
        "builtin:paw_crusher" -> if (values.size < 2) this else copy(values = listOf(lin(16f, v(0), k), geo(48_000f, v(1), k)))
        MAKE_ROOM_ID -> if (values.isEmpty()) this else copy(values = listOf(v(0) * k) + values.drop(1))
        GATER_ID -> if (values.size < 4) this else copy(values = listOf(v(0), v(1), v(2) * k, v(3)))
        PUMPER_ID -> if (values.size < 3) this else copy(values = listOf(v(0), v(1) * k, v(2)))
        // Another note or another singer is one or not: half of it blended in
        // would be two people.
        TUNE_ID, "builtin:paw_voice" -> this
        // De-esser, warmth, reverb, delay and anything from the effects folder.
        else -> copy(mix = mix * k)
    }
}

/** The chain without the tuning before it and the rack's trim or the mastering after it: what
 *  the musician sees and edits as effects. */
val Track.shownEffects: List<Effect>
    get() = effects.drop(tuneSlot.size).let { if (mastering != null) it.dropLast(Mastering.UNITS) else if (rack == null) it else it.dropLast(1) }

/** Whether there is anything to see under FX, on or off. */
val Track.hasFx: Boolean get() = shownEffects.isNotEmpty() || tune != null

/** How many things on this track change its sound. */
val Track.fxOn: Int get() = shownEffects.count { !it.bypass } + if (tune?.on == true) 1 else 0

fun Track.withRack(r: Rack?): Track = if (r == null) copy(rack = null) else copy(rack = r, effects = tuneSlot + r.effects())

/** This track after a change by hand to its visible chain. */
fun Track.withShownEffects(next: List<Effect>): Track =
    rack?.let { withRack(it.edited(next)) }
        ?: copy(effects = tuneSlot + next + if (mastering == null) emptyList() else effects.takeLast(Mastering.UNITS))

/** The rack a track is on, or its chain as one: Depth works on any chain. */
fun Track.asRack(): Rack = rack ?: Rack("Your chain", shownEffects, depth = 1f, space = 1f, matchTakes = false)

internal fun Effect.toJson() = JSONObject().apply {
    put("plugin", pluginId)
    put("values", JSONArray(values.map { it.toDouble() }))
    put("bypass", bypass)
    put("mix", mix.toDouble())
    note?.let { put("note", it.name) }
}

internal fun effectFromJson(o: JSONObject): Effect {
    val values = o.getJSONArray("values")
    return Effect(
        pluginId = o.getString("plugin"),
        values = (0 until values.length()).map { values.getDouble(it).toFloat() },
        bypass = o.optBoolean("bypass", false),      // may be absent
        mix = o.optDouble("mix", 1.0).toFloat(),
        note = NoteLength.entries.find { it.name == o.optString("note") },
    )
}

internal fun Rack.toJson() = JSONObject().apply {
    put("name", name)
    put("base", JSONArray(base.map { it.toJson() }))
    put("depth", depth.toDouble())
    put("space", space.toDouble())
    put("matchTakes", matchTakes)
    trimDb?.let { put("trimDb", it.toDouble()) }
    if (said.isNotEmpty()) put("said", said)
    if (saidDb != 0f) put("saidDb", saidDb.toDouble())
}

internal fun rackFromJson(o: JSONObject): Rack {
    val base = o.getJSONArray("base")
    return Rack(
        name = o.getString("name"),
        base = (0 until base.length()).map { effectFromJson(base.getJSONObject(it)) },
        depth = o.optDouble("depth", 1.0).toFloat().coerceIn(0f, 1f),
        space = o.optDouble("space", 1.0).toFloat().coerceIn(0f, 1f),
        matchTakes = o.optBoolean("matchTakes", true),
        trimDb = if (o.has("trimDb")) o.getDouble("trimDb").toFloat() else null,
        said = o.optString("said", "").take(300),
        saidDb = o.optDouble("saidDb", 0.0).toFloat(),
    )
}

/** The musician's own racks, as saved in one small file beside the songs. */
fun racksToJson(racks: List<Rack>): String = JSONObject()
    .put("version", 1)
    .put("racks", JSONArray(racks.map { it.copy(trimDb = null).toJson() }))
    .toString(2)

/** Throws when the text is not such a file; a rack that can't be read is left
 *  out and doesn't take the others with it. */
fun racksFromJson(text: String): List<Rack> {
    val a = JSONObject(text).getJSONArray("racks")
    return (0 until a.length()).mapNotNull { i -> runCatching { rackFromJson(a.getJSONObject(i)) }.getOrNull() }
}
