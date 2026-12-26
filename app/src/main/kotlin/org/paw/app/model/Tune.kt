package org.paw.app.model

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

const val TUNE_ID = "builtin:paw_tune"

/** The scales pitch correction knows, in the engine's order. */
enum class TuneScale(val title: String) {
    All("Every note"), Major("Major"), Minor("Minor"),
    MajorFive("Major 5-note"), MinorFive("Minor 5-note"), Blues("Blues"), Harmonic("Harmonic minor"),
}

val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/**
 * Pitch correction on a track. It is stored as the first effect of the
 * track's chain, so whatever plays, records through or exports that chain
 * needs to know nothing about it. It comes before the rack and is none of it:
 * a change of rack or of Depth leaves the tuning alone.
 */
data class Tune(
    val on: Boolean = true,
    val key: Int = 0,  // 0 = C
    val scale: TuneScale = TuneScale.All,
    /** How long the voice takes to reach the note, ms. */
    val speedMs: Float = 40f,
    /** How much of the way it goes, 0..1. */
    val amount: Float = 1f,
    /** The A the beat is tuned to, Hz. */
    val a4: Float = 440f,
) {
    fun toEffect() = Effect(TUNE_ID, listOf(key.toFloat(), scale.ordinal.toFloat(), speedMs, amount * 100f, a4), bypass = !on)

    val keyName: String get() = if (scale == TuneScale.All) scale.title else "${NOTE_NAMES[key]} ${scale.title.lowercase()}"

    /** The key belongs to the song: every tuned voice in it shares one. */
    fun inKeyOf(o: Tune) = copy(key = o.key, scale = o.scale, a4 = o.a4)

    companion object {
        const val SLOWEST = 400f
        const val FASTEST = 4f
        fun speedAt(pos: Float) = SLOWEST * (FASTEST / SLOWEST).pow(pos.coerceIn(0f, 1f))
        fun posOf(speedMs: Float) = (ln(speedMs.coerceIn(FASTEST, SLOWEST) / SLOWEST) / ln(FASTEST / SLOWEST))
    }
}

private fun Effect.toTune(): Tune? {
    if (pluginId != TUNE_ID || values.size < 5) return null
    return Tune(
        on = !bypass, key = values[0].roundToInt().coerceIn(0, 11),
        scale = TuneScale.entries.getOrElse(values[1].roundToInt()) { TuneScale.All },
        speedMs = values[2], amount = values[3] / 100f, a4 = values[4],
    )
}

val Track.tune: Tune? get() = effects.firstOrNull()?.toTune()

/** The tuning as it stands at the front of the chain with what its style adds, or nothing. */
internal val Track.tuneSlot: List<Effect> get() = tune?.let { t -> effects.take(1 + (tuneStyle?.effects(t)?.size ?: 0)) } ?: emptyList()

/** [style] sings along in the key of [t] and is off when [t] is. */
fun Track.withTune(t: Tune?, style: StylePick? = tuneStyle): Track {
    val rest = effects.drop(tuneSlot.size)
    return if (t == null) copy(effects = rest, tuneStyle = null)
    else copy(effects = listOf(t.toEffect()) + style?.effects(t).orEmpty() + rest, tuneStyle = style)
}

/** "A3", or "A3 +20" with the cents that are over. Empty for no note. */
fun noteName(midi: Float, cents: Boolean = false): String {
    if (midi <= 0f) return ""
    val n = midi.roundToInt()
    val over = ((midi - n) * 100).roundToInt()
    return NOTE_NAMES[n.mod(12)] + (n / 12 - 1) + if (cents && over != 0) " %+d".format(over) else ""
}
