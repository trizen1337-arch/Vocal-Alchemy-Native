package org.paw.app.model

const val GATER_ID = "builtin:paw_gater"
const val PUMPER_ID = "builtin:paw_pumper"
const val REVERSER_ID = "builtin:paw_reverser"
const val HARMONY_ID = "builtin:paw_harmony"
const val PICTURE_EQ_ID = "builtin:paw_picture_eq"
const val FET_ID = "builtin:paw_fet"
const val MAKE_ROOM_ID = "builtin:paw_make_room"

/** Effects whose first control is a time that can be a note of the song. */
val TIMED = setOf(DELAY_ID, GATER_ID, PUMPER_ID, REVERSER_ID)

enum class EffectKind(val title: String) {
    OneKnob("One knob"), Tone("Tone"), Dynamics("Dynamics"), Space("Space and echo"), Grit("Grit"),
    Movement("Movement"), Voices("Voices"), Beat("On the beat"), Level("Level and width"),
}

/**
 * What the effects list says about an effect, and where it starts when it is
 * added: at a setting that can be heard, on a voice of usual level, and that
 * doesn't jump out in loudness. The engine's own defaults are only what a song
 * from before a control existed gets for it.
 */
enum class LibraryEffect(
    val plugin: String, val title: String, val kind: EffectKind, val line: String, val start: List<Float> = emptyList(),
    /** For those in [TIMED]: the first time, as a note. */
    val note: NoteLength? = null,
    /** Other words somebody may search for. */
    val also: String = "",
) {
    Brighter("paw_brighter", "Brighter", EffectKind.OneKnob, "More top and air", listOf(50f), also = "treble presence"),
    Bassy("paw_bassy", "Bassy", EffectKind.OneKnob, "Weight under the voice", listOf(50f), also = "low bass warm"),
    Clearer("paw_clearer", "Clearer", EffectKind.OneKnob, "Less mud, clearer words", listOf(50f), also = "enhancer clarity"),
    Punchy("paw_punchy", "Punchy", EffectKind.OneKnob, "Tight, with the start of every word up front", listOf(50f), also = "compressor transient"),
    Leveller("paw_leveller", "Leveller", EffectKind.OneKnob, "Brings quiet and loud words together", listOf(50f), also = "compressor even volume"),
    Roomy("paw_roomy", "Roomy", EffectKind.OneKnob, "Puts a room around the voice", listOf(40f), also = "reverb space"),
    Dirty("paw_dirty", "Dirty", EffectKind.OneKnob, "From a rough edge to a broken speaker", listOf(40f), also = "distortion"),
    Toasty("paw_toasty", "Toasty", EffectKind.OneKnob, "Warm and soft, like tape", listOf(50f), also = "saturation warm"),

    PictureEq("paw_picture_eq", "Picture EQ", EffectKind.Tone, "Shape the sound on a curve, with the voice moving behind it",
        listOf(80f, 150f, 0f, 300f, 0f, 1f, 1000f, 0f, 1f, 3500f, 0f, 1f, 8000f, 0f, 20_000f, 0f), also = "visual parametric equalizer"),
    GraphicEq("paw_eq8", "Graphic EQ", EffectKind.Tone, "Eight fixed bands", List(9) { 0f }, also = "equalizer"),
    FineEq("paw_eq15", "Fine EQ", EffectKind.Tone, "Fifteen fixed bands, from the deepest bass to the last of the air", List(16) { 0f }, also = "equalizer graphic"),
    ThreeBand("paw_eq3", "3-band EQ", EffectKind.Tone, "Low, middle and high", listOf(0f, 0f, 1000f, 0f), also = "equalizer easy"),
    Filter("paw_filter", "Filter", EffectKind.Tone, "Cuts everything under one point, or over it", listOf(1f, 120f, 0.707f), also = "low cut high cut pass"),
    MudGuard("paw_mud", "Mud guard", EffectKind.Tone, "Takes the boom out, and only when there is some", listOf(320f, 5f), also = "dynamic eq boxy"),
    DeEsser("tap_deesser", "De-esser", EffectKind.Tone, "Turns down sharp S and T sounds", listOf(-28f, 6300f, 0f, 0f), also = "sibilance"),
    Exciter("paw_exciter", "Exciter", EffectKind.Tone, "Makes a new top for a take that has none", listOf(3500f, 30f, 50f), also = "air enhancer harmonics"),

    Compressor("paw_comp", "Compressor", EffectKind.Dynamics, "The full set: threshold, ratio, attack, release", listOf(-24f, 3f, 10f, 120f, 5f), also = "digital"),
    Opto("paw_opto", "Opto compressor", EffectKind.Dynamics, "Smooth and slow. Two knobs, for sung lines", listOf(62f, 40f, 0f), also = "leveling smooth"),
    Fast("paw_fet", "Fast compressor", EffectKind.Dynamics, "Grabs at once. For fast vocals, ad-libs, anything that jumps out", listOf(10f, -3f, 0.3f, 150f, 4f), also = "fet peak"),
    MultiBand("paw_multiband", "Multiband compressor", EffectKind.Dynamics, "Holds lows, middle and top each on their own",
        listOf(200f, 3500f, -26f, -24f, -32f, 5f, 5f, 4f, 2.5f)),
    Gate("paw_gate", "Noise gate", EffectKind.Dynamics, "Silence between the words", listOf(-48f, 1f, 120f, 200f), also = "background noise"),
    MakeRoom("paw_make_room", "Make room", EffectKind.Dynamics, "For the beat: steps back where the words are, only while somebody sings", listOf(4f, 2000f, -34f), also = "sidechain duck voice dynamic eq"),
    Shaper("paw_shaper", "Shaper", EffectKind.Dynamics, "More or less of the start of a sound, and of its tail", listOf(40f, -20f, -2f), also = "transient attack sustain punch"),
    Limiter("paw_limiter", "Limiter", EffectKind.Dynamics, "Louder, up to a ceiling", listOf(-4f, -1f, 80f), also = "loud"),
    CleanLimiter("paw_tplimiter", "Clean limiter", EffectKind.Dynamics, "A ceiling that also holds after MP3. For the end of a mix", listOf(-3f, -1f, 80f), also = "true peak master loud"),

    Echo("paw_delay", "Delay", EffectKind.Space, "Echoes that can bounce from side to side", listOf(250f, 25f, 20f, 200f, 5000f, 30f, 0f),
        note = NoteLength.Eighth, also = "echo ping pong filter"),
    Room("paw_reverb", "Reverb", EffectKind.Space, "From a small room to a hall", listOf(40f, 50f, 15f, 18f), also = "studio room hall"),
    Plate("paw_plate", "Plate reverb", EffectKind.Space, "The classic one for voices: smooth and dense", listOf(1.8f, 20f, 200f, 7000f, 100f, 20f), also = "vocal verb"),
    Shimmer("paw_shimmer", "Shimmer", EffectKind.Space, "A tail that climbs in octaves, like a choir far behind", listOf(5f, 50f, 5000f, 20f), also = "reverb octave ambient"),
    Spring("paw_spring", "Spring reverb", EffectKind.Space, "The drip of an old amplifier", listOf(2f, 3000f, 20f)),

    Drive("paw_drive", "Drive", EffectKind.Grit, "An edge at first, fuzz at the end", listOf(3f, 4000f, -2f), also = "distortion overdrive fuzz"),
    Tape("paw_tape", "Tape", EffectKind.Grit, "Rounds the tops off. Wears out and wobbles if you let it", listOf(3f, 25f, 0f, 0f), also = "saturation lofi cassette simulator"),
    Tube("tap_tubewarmth", "Tube warmth", EffectKind.Grit, "Soft colour from a tube", listOf(2.5f, 2f), also = "valve saturation"),
    Amp("paw_amp", "Amp and speaker", EffectKind.Grit, "Guitar amps, a phone, a radio", listOf(3f, 0f, 0f, 0f, 1f, 0f), also = "guitar cabinet telephone megaphone"),
    Crusher("paw_crusher", "Crusher", EffectKind.Grit, "An old sampler: fewer bits, lower rate", listOf(8f, 11_025f), also = "bitcrusher lofi"),

    Chorus("paw_chorus", "Chorus", EffectKind.Movement, "Several of you, slightly apart", listOf(0.7f, 50f, 40f), also = "ensemble dimension"),
    Doubler("paw_doubler", "Doubler", EffectKind.Movement, "A second take on each side", listOf(25f, 100f), also = "double wide"),
    Phaser("paw_phaser", "Phaser", EffectKind.Movement, "A slow swirl through the voice", listOf(0.25f, 0f), also = "swirl"),
    Flanger("paw_flanger", "Flanger", EffectKind.Movement, "A jet passing over", listOf(0.2f, 70f, 40f, 50f), also = "jet"),
    Tremolo("paw_tremolo", "Tremolo and pan", EffectKind.Movement, "Louder and softer, or from side to side", listOf(0.8f, 180f, 50f), also = "auto pan"),
    Vibrato("paw_vibrato", "Vibrato", EffectKind.Movement, "The pitch sways, and nothing else", listOf(5f, 25f)),
    MovingFilter("paw_moving_filter", "Moving filter", EffectKind.Movement, "Opens and shuts by itself, or with your voice", listOf(0f, 0f, 0.25f, 400f, 5000f, 1.4f, 50f), also = "auto wah lfo"),

    VoiceShifter("paw_voice", "Voice shifter", EffectKind.Voices, "Higher, deeper, a smaller or a bigger singer", listOf(-5f, -2f), also = "pitch shifter octave formant deep"),
    Harmony("paw_harmony", "Harmony", EffectKind.Voices, "One or two more singers, in the song's key", listOf(0f, 1f, 2f, 0f, -5f, 60f), also = "harmonizer choir third fifth"),

    Gater("paw_gater", "Gater", EffectKind.Beat, "Chops the voice up in time", listOf(250f, 50f, 100f, 4f), note = NoteLength.Sixteenth, also = "stutter trance chop"),
    Pumper("paw_pumper", "Pumper", EffectKind.Beat, "Ducks on every beat, as if a kick pushed it", listOf(500f, 55f, 70f), note = NoteLength.Quarter, also = "sidechain duck"),
    Reverser("paw_reverser", "Reverser", EffectKind.Beat, "Plays it backwards, slice by slice", listOf(500f, 100f), note = NoteLength.Quarter, also = "reverse backwards"),

    Maximizer("paw_maximizer", "Maximizer", EffectKind.Level, "Loud without being squashed. For the end of a mix", listOf(4f, -1f, 40f), also = "limiter master loud clipper"),
    Gain("paw_gain", "Gain", EffectKind.Level, "Louder or softer, nothing more", listOf(0f), also = "volume"),
    Width("paw_width", "Width", EffectKind.Level, "Wider or narrower, and safe on one speaker", listOf(100f, 50f, 150f), also = "stereo space mono");

    val id: String get() = "builtin:$plugin"

    /** As it goes into a chain, in time with [bpm]. */
    fun fresh(ports: List<PluginPort>, bpm: Float): Effect =
        Effect(id, ports.mapIndexed { i, p -> start.getOrElse(i) { p.def } }, note = note).inTime(bpm)

    fun matches(words: String): Boolean {
        val all = "$title $line $also ${kind.title}".lowercase()
        return words.lowercase().split(' ').filter { it.isNotBlank() }.all { it in all }
    }

    companion object {
        private val byId = entries.associateBy { it.id }
        fun of(id: String): LibraryEffect? = byId[id]
    }
}

/** The harmonies on this track, sung in the key the song is tuned to. Tuning
 *  to every note says nothing about a key. */
fun Track.harmoniesIn(tune: Tune): Track {
    if (tune.scale == TuneScale.All) return this
    fun List<Effect>.moved() = map {
        if (it.pluginId != HARMONY_ID || it.values.size < 2) it
        else it.copy(values = listOf(tune.key.toFloat(), tune.scale.ordinal.toFloat()) + it.values.drop(2))
    }
    return copy(effects = effects.moved(), rack = rack?.let { it.copy(base = it.base.moved()) })
}

/** What a step in the scale is called: 2 is the next note but one, a third. */
fun stepName(steps: Int): String {
    if (steps == 0) return "Off"
    val n = kotlin.math.abs(steps) + 1
    val name = when (n) { 8 -> "Octave"; 2 -> "2nd"; 3 -> "3rd"; else -> "${n}th" }
    return "$name ${if (steps > 0) "up" else "down"}"
}
