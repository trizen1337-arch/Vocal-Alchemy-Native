package org.paw.app.model

import org.json.JSONObject

// A tuning style is a way to be tuned and what goes with it: other singers in
// the key, or a colour. What goes with it sits right behind the tuning, before
// the rack, so that a rack neither knows it nor takes it away.

/** Where the other singers of a style stand, whatever the scale. */
private enum class Singer { Third, Fifth, LowFifth, Octave, LowOctave }

/** Steps in the scale. With every note allowed there is no telling a big third
 *  from a small one, so a fifth stands in until the song has a key. */
private fun Singer.steps(scale: TuneScale): Int {
    val octave = when (scale) {
        TuneScale.All -> 12
        TuneScale.MajorFive, TuneScale.MinorFive -> 5
        TuneScale.Blues -> 6
        else -> 7
    }
    val fifth = when (octave) { 12 -> 7; 5 -> 3; else -> 4 }
    return when (this) {
        Singer.Third -> if (scale == TuneScale.All) fifth else 2
        Singer.Fifth -> fifth
        Singer.LowFifth -> -fifth
        Singer.Octave -> octave
        Singer.LowOctave -> -octave
    }
}

private fun fx(plugin: String, vararg values: Float) = Effect("builtin:$plugin", values.toList())

enum class TuneStyle(
    val title: String,
    val line: String,
    val speedMs: Float,
    private val singers: List<Singer> = emptyList(),
    private val voicesDb: Float = -6f,
    private val spread: Float = 60f,
    private val colours: List<Effect> = emptyList(),
    /** Takes out what the rest adds to the loudness (tools/style_sanity.cpp). */
    private val trimDb: Float = 0f,
) {
    Wide("Wide", "Tight, with a second you on each side", 18f, colours = listOf(fx("paw_doubler", 25f, 100f)), trimDb = -1.1f),
    Airy("Airy", "Tight, with breath on top", 25f, colours = listOf(fx("paw_exciter", 5000f, 40f, 40f), fx("paw_chorus", 0.6f, 30f, 25f)), trimDb = 2f),
    Third("Third up", "Another singer a third above you", 25f, listOf(Singer.Third), trimDb = -0.7f),
    Fifth("Fifth down", "Another singer a fifth below you", 25f, listOf(Singer.LowFifth), trimDb = -0.8f),
    Shadow("Shadow", "You, an octave down, far behind", 18f, listOf(Singer.LowOctave), voicesDb = -9f, spread = 0f, trimDb = -0.5f),
    Octaves("Octaves", "One above, one below", 12f, listOf(Singer.LowOctave, Singer.Octave), voicesDb = -8f, trimDb = -1.4f),
    Choir("Choir", "Two more singers and a soft shimmer", 40f, listOf(Singer.Third, Singer.Fifth), voicesDb = -5f, spread = 90f, colours = listOf(fx("paw_chorus", 0.5f, 45f, 40f)), trimDb = 1.1f),
    Robot("Robot", "Snaps to the note, metal in the throat", 4f, colours = listOf(fx("paw_flanger", 0.1f, 35f, 65f, 50f), fx("paw_crusher", 9f, 16_000f)), trimDb = 0.8f),
    Radio("Radio", "Snaps to the note, out of a small speaker", 4f, colours = listOf(fx("paw_amp", 3f, 0f, 0f, 0f, 4f, 0f)), trimDb = -0.4f);

    val hasVoices: Boolean get() = singers.isNotEmpty()
    val hasColour: Boolean get() = colours.isNotEmpty()

    /** Always the same effects in the same order for a style. */
    internal fun effects(voices: Float, colour: Float, tune: Tune): List<Effect> = buildList {
        if (hasVoices) add(Effect(HARMONY_ID, listOf(
            tune.key.toFloat(), tune.scale.ordinal.toFloat(),
            singers[0].steps(tune.scale).toFloat(), (singers.getOrNull(1)?.steps(tune.scale) ?: 0).toFloat(),
            voicesDb + (voices - 0.5f) * VOICES_RANGE_DB, spread,
        )))
        for (c in colours) add(c.copy(mix = colour))
        add(Effect("builtin:paw_gain", listOf(trimDb)))
    }.map { it.copy(bypass = !tune.on) }

    companion object {
        /** From the bottom of the Voices knob to its top. */
        const val VOICES_RANGE_DB = 24f
    }
}

/** A style as it is set on a track. */
data class StylePick(val style: TuneStyle, val voices: Float = 0.5f, val colour: Float = 1f) {
    fun effects(tune: Tune) = style.effects(voices, colour, tune)
}

internal fun StylePick.toJson() = JSONObject().put("name", style.name).put("voices", voices.toDouble()).put("colour", colour.toDouble())

/** Null for a style this version doesn't know: its effects are then effects like any other. */
internal fun stylePickFromJson(o: JSONObject): StylePick? = TuneStyle.entries.find { it.name == o.optString("name") }?.let {
    StylePick(it, o.optDouble("voices", 0.5).toFloat().coerceIn(0f, 1f), o.optDouble("colour", 1.0).toFloat().coerceIn(0f, 1f))
}
