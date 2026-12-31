package org.paw.app.model

// What engine 2 knows about each style, as data. Every number is set by hand or
// comes from engine 1: none was counted out of songs, and none is a rule about
// the music. docs/beat-maker-v2.md, 3.

internal enum class Hats { /** eighths, sixteenths in between as it gets busier */ Eighths, /** running, with rolls */ Runs, /** three and three and two */ Threes, /** a stick on something loud, in quarters or eighths */ Ride, /** a snare that never stops */ Train }

/** What the bass has to do with the kick. */
internal enum class Under { /** with it, sliding */ Slides, /** with it, and walking into the next chord */ Leans, /** eighths, whatever the feet do */ Drives, /** root and fifth, a run at the end */ Steps, /** exactly on it */ Locked }

/** What a hand does with a chord. */
internal enum class Play { Hold, Pick, Pulse, Push, /** struck late, its top again */ Lazy, /** muted, low */ Chug, /** power chords ringing on the riff */ Ring, /** down, up, thumb */ Strum, /** between the beats */ Off, /** pieces of a record */ Chop, /** three fingers on a banjo */ Roll }

internal enum class Hold3 { Drone, Loop, Riff }

/** One player. [from] is how much has to be going on before he comes in, 0..100; [verse] false keeps him out of verses. */
internal class Seat(val id: Int, val sounds: List<Pair<String, Int>>, val play: Play, val role: MixRole, val gain: Float, val chain: (Int) -> List<Effect>, val pan: Float = 0f, val from: Int = 0, val hook: Boolean = true, val verse: Boolean = true, val middle: Int = 60, val who: String = "", val name: String? = null)

/** Sounds that belong together: chords, hand, tune, bed, answer. */
internal class Table(val chords: String, val play: Play, val lead: String, val bed: String, val reply: String, val moods: List<BeatMood> = emptyList())

internal class Genre(
    val style: BeatStyle, val kit: String, val tempo: IntRange, val swing: IntRange, /** swing on eighths, as a shuffle is */ val shuffle: Boolean = false,
    /** Half as fast as it counts. */ val half: Boolean = false, /** How far players wander off the line, in ticks. */ val loose: Int, /** How late the snare lies. */ val late: IntRange,
    /** Kick lines of a bar and their answers; with [two], of two bars. */ val kicks: List<Pair<List<Int>, Int>>, val answers: List<Pair<List<Int>, Int>>, val two: Boolean = false,
    /** Of two bars. */ val back: List<Int>, val clap: Int, val hats: List<Pair<Hats, Int>>, val ghosts: List<Int>, val timelines: List<List<Int>>, val hands: List<Pair<Place, Int>>,
    val under: List<Pair<Under, Int>>, val basses: List<Pair<String, Int>>,
    val scales: List<Pair<Scale, Int>>, val loops: Map<Boolean, List<Pair<List<Int>, Int>>>, val hold: Hold3 = Hold3.Loop, /** Steps a chord lasts. */ val slots: List<Pair<Int, Int>>, /** Notes in a chord. */ val size: IntRange,
    /** Fifths side by side are fine. */ val parallel: Boolean = true, /** Chord to chord, by function: how a loop may go that isn't one of the known ones. */ val moves: Moves,
    val tables: List<Pair<Table, Int>>, val seats: List<Seat>, val phrases: List<List<Int>>, val long: Int, val middle: Int = 73,
    val forms: Map<BeatLength, List<String>>, val drumChain: List<Effect>, val drumGain: Float, val bassGain: Float, val bassChain: List<Effect>, val harmonies: Boolean = false,
    /** Where it is played, one drawn of twelve: a band with guitars likes the keys its open strings are in. */ val keys: List<Int> = (0..11).toList(),
)

private fun fx(id: String, vararg v: Float) = Effect("builtin:$id", v.toList())
internal fun lowCut2(hz: Float) = fx("paw_filter", 1f, hz, 0.707f)
internal fun highCut2(hz: Float) = fx("paw_filter", 0f, hz, 0.707f)
private fun plate(long: Float, mix: Float, top: Float = 6500f) = fx("paw_plate", long, 22f, 280f, top, 100f, mix)
private fun echo(bpm: Int, mix: Float, back: Float = 28f, top: Float = 4500f) = fx("paw_delay", (45_000f / bpm).coerceIn(20f, 2000f), back, mix, 320f, top, 70f, 1f)
private fun wide(percent: Float) = fx("paw_width", percent, 0f, 160f)
private fun comp(at: Float, by: Float, gain: Float = 2f) = fx("paw_comp", at, by, 14f, 120f, gain)
private fun tape(drive: Float, age: Float, wobble: Float) = fx("paw_tape", drive, age, wobble, 0f)
private fun pump(bpm: Int, deep: Float, every: Int = 2) = fx("paw_pumper", 60_000f / bpm * every, deep, 45f)

/** From every degree to every other one, in weights. Rows add up to 100 at the most, and 0 is never. */
internal class Moves(val start: List<Int>, val rows: List<List<Int>>, /** What the last chord may be when it leads round to the first. */ val open: List<Int>) {
    init { require(rows.size == 7 && rows.all { r -> r.size == 7 && r.all { it >= 0 } && r.sum() in 1..100 } && start.sum() in 1..100 && open.max() <= 5) }
}
private val DARK = Moves(listOf(60, 0, 4, 10, 2, 22, 2), listOf(listOf(12, 0, 8, 20, 14, 28, 18), listOf(0, 0, 10, 0, 60, 0, 10), listOf(8, 0, 4, 22, 4, 36, 26), listOf(28, 0, 6, 8, 22, 18, 18), listOf(44, 0, 4, 10, 6, 28, 4), listOf(18, 0, 14, 16, 18, 6, 28), listOf(42, 0, 20, 6, 0, 26, 4)), listOf(0, 0, 1, 3, 5, 2, 5))
private val LIGHT = Moves(listOf(56, 6, 2, 16, 4, 16, 0), listOf(listOf(8, 10, 6, 28, 26, 22, 0), listOf(4, 2, 6, 8, 64, 6, 0), listOf(4, 8, 2, 40, 4, 40, 0), listOf(28, 10, 4, 6, 36, 8, 0), listOf(42, 2, 4, 18, 6, 28, 0), listOf(10, 18, 8, 34, 22, 4, 0), listOf(80, 0, 10, 0, 0, 10, 0)), listOf(0, 2, 0, 4, 5, 1, 0))
/** What jazz left: round by fourths, seldom straight home. */
private val SOUL = Moves(listOf(30, 14, 6, 26, 4, 18, 2), listOf(listOf(10, 14, 8, 30, 10, 22, 6), listOf(6, 4, 14, 4, 56, 4, 6), listOf(4, 14, 4, 16, 4, 54, 4), listOf(22, 10, 24, 6, 20, 6, 12), listOf(36, 4, 18, 14, 4, 20, 4), listOf(6, 42, 8, 16, 14, 4, 10), listOf(34, 0, 40, 6, 6, 10, 4)), listOf(0, 3, 1, 3, 5, 2, 3))

private val POCKET = listOf(listOf(0, 10) to 8, listOf(0, 2, 10) to 9, listOf(0, 7, 10) to 10, listOf(0, 3, 10) to 5, listOf(0, 8, 10) to 5, listOf(0, 6, 10) to 6, listOf(0, 10, 11) to 6, listOf(0, 2, 7, 10) to 5, listOf(0, 7, 8) to 4, listOf(0, 5, 10) to 3)
private val POCKET2 = listOf(listOf(0, 7, 10) to 10, listOf(0, 10, 11) to 6, listOf(0, 2, 10) to 6, listOf(2, 7, 10) to 6, listOf(0, 10, 15) to 6, listOf(0, 7, 10, 15) to 5, listOf(0, 6, 10) to 5, listOf(2, 10) to 4, listOf(0, 10, 14) to 5)
private val MINORS = listOf(listOf(0, 3, 0, 3) to 6, listOf(0, 5, 0, 5) to 6, listOf(0, 4, 0, 4) to 4, listOf(5, 4, 5, 4) to 4, listOf(3, 0, 3, 0) to 4, listOf(0, 0, 3, 3) to 5, listOf(0, 0, 5, 4) to 5, listOf(0, 5, 3, 4) to 5, listOf(0, 3, 5, 4) to 5, listOf(0, 2, 5, 4) to 3)
private val DARKS = listOf(listOf(0, 0, 5, 5) to 8, listOf(0, 5, 3, 4) to 7, listOf(0, 0, 5, 4) to 7, listOf(5, 4, 0, 0) to 6, listOf(0, 3, 5, 4) to 6, listOf(0, 5, 0, 4) to 5, listOf(3, 3, 0, 0) to 5, listOf(0, 6, 5, 4) to 6, listOf(5, 5, 0, 0) to 5, listOf(5, 6, 0, 0) to 5, listOf(0, 2, 5, 4) to 4, listOf(5, 2, 6, 0) to 4)
private val MAJORS = listOf(listOf(0, 4, 5, 3) to 7, listOf(0, 3, 4, 3) to 5, listOf(5, 3, 0, 4) to 6, listOf(0, 5, 3, 4) to 5, listOf(0, 0, 3, 4) to 5, listOf(0, 3, 0, 4) to 5, listOf(3, 0, 4, 5) to 3)
private val SOFTS = listOf(listOf(1, 4, 0, 5) to 8, listOf(3, 2, 1, 0) to 7, listOf(0, 5, 1, 4) to 7, listOf(3, 4, 2, 5) to 6, listOf(3, 0, 1, 2) to 4, listOf(0, 2, 3, 4) to 4, listOf(3, 2, 3, 2) to 4)
private val SOFTM = listOf(listOf(3, 6, 2, 5) to 8, listOf(5, 4, 0, 0) to 5, listOf(0, 5, 2, 6) to 6, listOf(3, 4, 0, 0) to 5, listOf(5, 6, 0, 2) to 4, listOf(0, 3, 5, 4) to 5)

/** I intro, H hook, V verse, P the way into a hook, B somewhere else, D nearly nothing, O outro; bars. */
private val BEAT_FORMS = mapOf(BeatLength.Loop to listOf("H8"), BeatLength.Short to listOf("I4 H8 V8 H8", "I4 H8 V8 H8", "I4 V8 H8 H8"),
    BeatLength.Full to listOf("I4 H8 V16 H8 V16 H8 H8 O4", "I8 H8 V16 P4 H8 V16 P4 H8 O4", "I4 H8 V16 P4 H8 V8 B8 H16 O4", "I4 V16 H8 V16 H8 D8 H8 O4"),
    BeatLength.Long to listOf("I8 H8 V16 P4 H8 V16 P4 H8 B8 V8 D4 H16 O8", "I4 H16 V16 P4 H8 V16 P4 H8 D8 B8 H16 O8"))
private val BAND_FORMS = mapOf(BeatLength.Loop to listOf("H8"), BeatLength.Short to listOf("I4 V8 H8 H8", "I4 H8 V8 H8"),
    BeatLength.Full to listOf("I4 V16 H8 V16 H8 B8 H8 O4", "I8 V8 P4 H8 V8 P4 H8 B8 H16 O4", "I4 V16 P4 H8 V8 H8 D4 H8 O4"),
    BeatLength.Long to listOf("I8 V16 P4 H8 V16 P4 H8 B8 D4 V8 H16 O8"))

/** The four around a tune that nearly every made-at-a-desk beat has. Their sounds come from the table. */
private fun desk(comp: Float, bed: Float, dust: Boolean = false, middle: Int = 60) = listOf(
    Seat(3, emptyList(), Play.Push, MixRole.Melody, comp, { b -> if (dust) listOf(lowCut2(130f), highCut2(5600f), tape(3f, 32f, 20f), wide(96f), pump(b, 18f, 1), fx("paw_reverb", 36f, 58f, 8f, 14f)) else listOf(lowCut2(170f), comp(-24f, 2.5f, 3f), wide(110f), pump(b, 22f), plate(2.1f, 18f)) }, middle = middle),
    Seat(5, emptyList(), Play.Hold, MixRole.Sounds, bed, { b -> listOf(lowCut2(260f), if (dust) highCut2(4200f) else highCut2(9000f), wide(124f), pump(b, if (dust) 20f else 28f, if (dust) 1 else 2), plate(3f, 28f)) }, from = 55, middle = 66),
)

private val TRAP = Genre(BeatStyle.Trap, "trap-2", 128..152, 50..50, half = true, loose = 0, late = 0..0,
    kicks = listOf(listOf(0) to 4, listOf(0, 3) to 5, listOf(0, 6) to 7, listOf(0, 7) to 5, listOf(0, 10) to 8, listOf(0, 6, 10) to 8, listOf(0, 3, 10) to 7, listOf(0, 7, 10) to 6, listOf(0, 11) to 5, listOf(0, 10, 14) to 5, listOf(0, 6, 11) to 5, listOf(0, 3, 6) to 5, listOf(0, 2, 10) to 4),
    answers = listOf(listOf(0, 10) to 5, listOf(2, 10) to 6, listOf(0, 6, 14) to 5, listOf(3, 6, 10) to 5, listOf(6, 10) to 5, listOf(7, 10, 14) to 4, listOf(0, 14) to 5, listOf(2, 6, 11) to 5, listOf(3, 10) to 5, listOf(0, 11, 14) to 5, listOf(2, 5, 10) to 3, listOf(10) to 3),
    back = listOf(8, 24), clap = 90, hats = listOf(Hats.Runs to 1), ghosts = listOf(11, 14, 15, 27, 30), timelines = listOf(euclid(3, 16, 2), euclid(5, 16, 3), euclid(3, 16, 6), euclid(5, 16, 7)), hands = listOf(Place.Rim to 4, Place.Perc to 4, Place.Snap to 3),
    under = listOf(Under.Slides to 1), basses = listOf("Slide 808" to 6, "Slide 808 dirty" to 5),
    scales = listOf(Scale.Minor to 62, Scale.Harmonic to 22, Scale.Phrygian to 12, Scale.Dorian to 4), loops = mapOf(true to DARKS, false to MAJORS), slots = listOf(32 to 8, 16 to 2), size = 3..3, moves = DARK,
    tables = listOf(Table("Grand piano", Play.Pick, "Night bells", "Dark choir", "Real flute", listOf(BeatMood.Dark, BeatMood.Tense)) to 6, Table("Live acoustic", Play.Pick, "Real flute", "Night pad", "Night bells", listOf(BeatMood.Warm, BeatMood.Bright)) to 6, Table("Night pad", Play.Hold, "Night bells", "Dark choir", "Plucked strings", listOf(BeatMood.Dreamy, BeatMood.Dark)) to 5, Table("Felt piano", Play.Pulse, "Real flute", "Dark choir", "Concert harp", listOf(BeatMood.Warm, BeatMood.Dreamy)) to 5,
        Table("Spiccato", Play.Pulse, "Concert harp", "Soul strings", "Brass hits", listOf(BeatMood.Tense, BeatMood.Hard)) to 4, Table("Night pad", Play.Hold, "Analog pluck", "Dark choir", "Night bells", listOf(BeatMood.Dreamy)) to 5, Table("Concert harp", Play.Pick, "Ocarina", "Night pad", "Plucked strings", listOf(BeatMood.Bright, BeatMood.Dreamy)) to 4, Table("FM keys", Play.Push, "Analog pluck", "Night pad", "Real flute", listOf(BeatMood.Bright)) to 4, Table("Grand piano", Play.Push, "Soul strings", "Dark choir", "Night bells", listOf(BeatMood.Hard, BeatMood.Tense)) to 4),
    seats = desk(0.72f, 0.36f), phrases = PHRASES2, long = 7, forms = BEAT_FORMS, drumChain = listOf(fx("paw_shaper", 18f, -8f, 0f), fx("paw_comp", -12f, 2f, 22f, 90f, 1f), fx("paw_drive", 1.2f, 14_000f, 0f)), drumGain = 0.72f, bassGain = 0.8f, bassChain = listOf(fx("paw_drive", 1.6f, 5000f, 0f), fx("paw_comp", -14f, 2.5f, 25f, 120f, 1f)))

private val DRILL = Genre(BeatStyle.Drill, "drill-2", 138..146, 50..50, half = true, loose = 0, late = 0..0, two = true,
    kicks = listOf(listOf(0, 10, 18, 22) to 5, listOf(0, 6, 16, 26) to 5, listOf(0, 3, 14, 19, 26) to 5, listOf(0, 11, 16, 22) to 5, listOf(0, 10, 13, 22, 26) to 5, listOf(0, 6, 11, 18, 24) to 5, listOf(0, 14, 19, 22) to 5, listOf(0, 3, 10, 16, 25) to 4, listOf(0, 13, 16, 22, 30) to 4),
    answers = listOf(listOf(0, 6, 14, 22, 26) to 5, listOf(0, 10, 16, 19, 30) to 5, listOf(0, 7, 10, 18, 26) to 5, listOf(0, 11, 14, 22) to 5, listOf(0, 3, 13, 18, 22) to 5, listOf(0, 10, 19, 24) to 5, listOf(0, 6, 13, 16, 26) to 5),
    back = listOf(8, 28), clap = 85, hats = listOf(Hats.Threes to 1), ghosts = listOf(3, 14, 19, 22, 30), timelines = listOf(listOf(14, 19, 22), listOf(3, 14, 22), listOf(6, 14, 19), listOf(11, 14, 24), listOf(3, 6, 22, 30), listOf(13, 19, 30)), hands = listOf(Place.Rim to 6, Place.Perc to 3, Place.Snare2 to 3),
    under = listOf(Under.Slides to 1), basses = listOf("Slide 808 dirty" to 6, "Slide 808" to 4),
    scales = listOf(Scale.Minor to 50, Scale.Harmonic to 32, Scale.Phrygian to 14, Scale.Dominant to 4), loops = mapOf(true to DARKS, false to MAJORS), slots = listOf(32 to 9, 16 to 1), size = 3..3, moves = DARK,
    tables = listOf(Table("Grand piano", Play.Pulse, "Soul strings", "Dark choir", "Spiccato", listOf(BeatMood.Dark, BeatMood.Tense)) to 6, Table("Soul strings", Play.Hold, "Grand piano", "Dark choir", "Night bells", listOf(BeatMood.Dreamy, BeatMood.Dark)) to 6, Table("Dark choir", Play.Hold, "Night bells", "Soul strings", "Plucked strings", listOf(BeatMood.Dark, BeatMood.Dreamy)) to 5, Table("Spiccato", Play.Push, "Grand piano", "Dark choir", "Real flute", listOf(BeatMood.Hard, BeatMood.Tense)) to 5,
        Table("Live acoustic", Play.Pick, "Ocarina", "Dark choir", "Plucked strings", listOf(BeatMood.Warm, BeatMood.Bright)) to 4, Table("Felt piano", Play.Pick, "Plucked strings", "Soul strings", "Night bells", listOf(BeatMood.Warm)) to 4, Table("Concert harp", Play.Pick, "Soul strings", "Dark choir", "Grand piano", listOf(BeatMood.Bright, BeatMood.Dreamy)) to 3),
    seats = desk(0.72f, 0.36f), phrases = PHRASES2, long = 8, forms = BEAT_FORMS, drumChain = listOf(fx("paw_shaper", 18f, -8f, 0f), fx("paw_comp", -12f, 2f, 22f, 90f, 1f), fx("paw_drive", 1.2f, 14_000f, 0f)), drumGain = 0.74f, bassGain = 0.76f, bassChain = listOf(fx("paw_drive", 1.2f, 5000f, 0f), fx("paw_comp", -14f, 2.5f, 25f, 120f, 1f)))

private val BOOM = Genre(BeatStyle.BoomBap, "boom-bap-2", 84..96, 57..64, loose = 6, late = 5..12, kicks = POCKET, answers = POCKET2,
    back = listOf(4, 12, 20, 28), clap = 12, hats = listOf(Hats.Eighths to 1), ghosts = listOf(7, 9, 15, 23, 25, 31), timelines = listOf(listOf(2, 6, 10, 14), euclid(3, 16, 6), euclid(5, 16, 3)), hands = listOf(Place.Shaker to 5, Place.Snap to 4, Place.Perc to 2),
    under = listOf(Under.Leans to 1), basses = listOf("Double bass" to 8, "Round bass" to 2),
    scales = listOf(Scale.Minor to 46, Scale.Dorian to 34, Scale.Blues to 14, Scale.Mixolydian to 6), loops = mapOf(true to MINORS, false to SOFTS), slots = listOf(16 to 9, 32 to 2), size = 4..4, moves = SOUL,
    tables = listOf(Table("Rhodes", Play.Chop, "Muted trumpet", "Soul strings", "Jazz guitar", listOf(BeatMood.Warm, BeatMood.Dreamy)) to 5, Table("Real piano", Play.Chop, "Alto sax", "Soul strings", "Vibraphone", listOf(BeatMood.Dark)) to 5, Table("Jazz guitar", Play.Chop, "Real flute", "Horn section", "Rhodes", listOf(BeatMood.Bright, BeatMood.Warm)) to 3, Table("Vibraphone", Play.Chop, "Alto sax", "Soul strings", "Rhodes", listOf(BeatMood.Dreamy)) to 2, Table("Real piano", Play.Chop, "Muted trumpet", "Horn section", "Rhodes", listOf(BeatMood.Hard, BeatMood.Tense)) to 3),
    seats = desk(0.86f, 0.62f, dust = true) + Seat(8, listOf("Vinyl" to 1), Play.Hold, MixRole.Sounds, 0.8f, { listOf(lowCut2(120f)) }, who = "needle"), phrases = PHRASES1, long = 6, middle = 68, forms = BEAT_FORMS,
    drumChain = listOf(fx("paw_comp", -14f, 2.5f, 28f, 90f, 2f), tape(2f, 0f, 0f), fx("paw_reverb", 16f, 55f, 2f, 9f)), drumGain = 0.9f, bassGain = 0.8f, bassChain = listOf(highCut2(2200f), tape(3f, 15f, 0f)))

private val LOFI = Genre(BeatStyle.Lofi, "lofi-2", 70..86, 56..64, loose = 9, late = 12..22, kicks = listOf(listOf(0, 10) to 8, listOf(0, 7) to 5, listOf(0, 7, 10) to 7, listOf(0, 8) to 4, listOf(0, 6, 10) to 4), answers = listOf(listOf(0, 10) to 5, listOf(0, 7, 10) to 6, listOf(10) to 3, listOf(0, 10, 14) to 4, listOf(2, 10) to 3, listOf(0, 8, 15) to 3),
    back = listOf(4, 12, 20, 28), clap = 25, hats = listOf(Hats.Eighths to 1), ghosts = listOf(7, 11, 15, 23, 31), timelines = listOf(listOf(2, 6, 10, 14), euclid(3, 16, 2), euclid(3, 16, 6), euclid(5, 16, 7)), hands = listOf(Place.Shaker to 4, Place.Rim to 3, Place.Perc to 3, Place.Snap to 2),
    under = listOf(Under.Leans to 1), basses = listOf("Round bass" to 4, "Double bass" to 4, "Sub bass" to 2),
    scales = listOf(Scale.Minor to 26, Scale.Dorian to 26, Scale.Major to 32, Scale.Lydian to 8, Scale.Mixolydian to 8), loops = mapOf(true to SOFTM, false to SOFTS), slots = listOf(16 to 8, 32 to 2), size = 4..5, moves = SOUL, parallel = false,
    tables = listOf(Table("Rhodes", Play.Lazy, "Vibraphone", "Night pad", "Jazz guitar", listOf(BeatMood.Warm, BeatMood.Dreamy)) to 6, Table("Felt piano", Play.Lazy, "Jazz guitar", "Soul strings", "Vibraphone", listOf(BeatMood.Warm)) to 6, Table("Jazz guitar", Play.Lazy, "Real flute", "Night pad", "Felt piano", listOf(BeatMood.Bright)) to 4, Table("FM keys", Play.Lazy, "Muted trumpet", "Night pad", "Vibraphone", listOf(BeatMood.Dark)) to 4,
        Table("Rhodes", Play.Lazy, "Felt piano", "Soul strings", "Real flute", listOf(BeatMood.Dreamy)) to 5, Table("Real piano", Play.Lazy, "Vibraphone", "Soul strings", "Alto sax", listOf(BeatMood.Dark, BeatMood.Tense)) to 4, Table("Felt piano", Play.Lazy, "Thumb piano", "Night pad", "Real flute", listOf(BeatMood.Bright, BeatMood.Dreamy)) to 3),
    seats = desk(0.68f, 0.34f, dust = true, middle = 62) + Seat(8, listOf("Vinyl" to 1), Play.Hold, MixRole.Sounds, 1.1f, { listOf(lowCut2(120f)) }, who = "needle"), phrases = PHRASES1, long = 5, middle = 72, forms = BEAT_FORMS,
    drumChain = listOf(fx("paw_comp", -16f, 2.2f, 24f, 110f, 2f), tape(2.2f, 12f, 0f), fx("paw_reverb", 22f, 60f, 4f, 7f)), drumGain = 0.86f, bassGain = 0.8f, bassChain = listOf(highCut2(900f), tape(2.5f, 10f, 0f)))

private val RNB = Genre(BeatStyle.RnB, "rnb-1", 62..84, 50..56, loose = 7, late = 12..30, kicks = listOf(listOf(0, 7, 10) to 7, listOf(0, 3, 10) to 6, listOf(0, 10, 11) to 5, listOf(0, 6, 10) to 5, listOf(0, 7, 14) to 4, listOf(0, 2, 10) to 4, listOf(0, 10) to 4), answers = listOf(listOf(0, 7, 10) to 6, listOf(0, 10, 14) to 5, listOf(0, 3, 10) to 5, listOf(0, 7, 10, 15) to 4, listOf(2, 10) to 3, listOf(0, 9, 10) to 3),
    back = listOf(4, 12, 20, 28), clap = 80, hats = listOf(Hats.Eighths to 1), ghosts = listOf(7, 9, 15, 23, 25, 31), timelines = listOf(listOf(3, 11), listOf(3, 6, 11), euclid(3, 16, 3), euclid(5, 16, 3)), hands = listOf(Place.Rim to 5, Place.Snap to 4, Place.Shaker to 4),
    under = listOf(Under.Leans to 7, Under.Slides to 3), basses = listOf("Electric bass" to 6, "Round bass" to 4, "Slide 808" to 4),
    scales = listOf(Scale.Minor to 40, Scale.Dorian to 34, Scale.Major to 18, Scale.Lydian to 8), loops = mapOf(true to MINORS + SOFTM, false to SOFTS), slots = listOf(16 to 9, 8 to 2), size = 4..5, moves = SOUL, parallel = false,
    tables = listOf(Table("Rhodes", Play.Lazy, "Alto sax", "Soul strings", "Jazz guitar", listOf(BeatMood.Warm)) to 6, Table("Real piano", Play.Lazy, "Jazz guitar", "Soul strings", "Muted trumpet", listOf(BeatMood.Dark)) to 3, Table("FM keys", Play.Lazy, "Night bells", "Dark choir", "Real flute", listOf(BeatMood.Dark, BeatMood.Dreamy)) to 5, Table("Felt piano", Play.Lazy, "Real flute", "Night pad", "Jazz guitar", listOf(BeatMood.Dreamy, BeatMood.Bright)) to 4, Table("Jazz guitar", Play.Lazy, "Alto sax", "Soul strings", "Rhodes", listOf(BeatMood.Warm, BeatMood.Bright)) to 3),
    seats = listOf(Seat(3, emptyList(), Play.Lazy, MixRole.Melody, 0.82f, { listOf(lowCut2(120f), highCut2(9000f), fx("paw_chorus", 0.5f, 35f, 30f), wide(120f), plate(2f, 18f, 7500f)) }, middle = 61),
        Seat(5, emptyList(), Play.Hold, MixRole.Sounds, 0.46f, { listOf(lowCut2(260f), highCut2(6500f), wide(138f), plate(2.8f, 26f, 6000f)) }, from = 50, middle = 67),
        Seat(7, listOf("Electric guitar" to 1), Play.Off, MixRole.Sounds, 0.62f, { listOf(fx("paw_gain", 3f), lowCut2(220f), fx("paw_comp", -24f, 3f, 8f, 120f, 3f), fx("paw_chorus", 0.6f, 40f, 35f), highCut2(6000f), plate(2f, 22f)) }, pan = 0.45f, from = 50, middle = 66, who = "guitar", name = "Clean guitar")),
    phrases = PHRASES1, long = 6, middle = 71, forms = BEAT_FORMS, drumChain = listOf(fx("paw_comp", -16f, 2f, 20f, 110f, 2f)), drumGain = 0.8f, bassGain = 0.72f, bassChain = listOf(fx("paw_comp", -22f, 3.5f, 14f, 120f, 3f), highCut2(1800f)))

private val WALL = listOf(fx("paw_gain", 12f), lowCut2(95f), fx("paw_amp", 8f, 2.5f, -2f, 2.5f, 2f, -9f), highCut2(8200f))
private val CRUNCH = listOf(fx("paw_gain", 9f), lowCut2(85f), fx("paw_amp", 5f, 1f, 1.5f, 1.5f, 2f, -6f), highCut2(7800f), fx("paw_reverb", 30f, 50f, 8f, 8f))
private fun leadAmp(bpm: Int, drive: Float) = listOf(fx("paw_gain", 11f), lowCut2(190f), fx("paw_amp", drive, 0f, 3f, 1.2f, 1f, -8f), highCut2(6500f), fx("paw_delay", (45_000f / bpm).coerceIn(20f, 2000f), 24f, 16f, 300f, 4500f, 45f, 1f), plate(2f, 17f))

private val ROCK = Genre(BeatStyle.Rock, "studio-1", 104..152, 50..50, loose = 6, late = 0..6, kicks = listOf(listOf(0, 8) to 5, listOf(0, 7, 8) to 5, listOf(0, 8, 10) to 8, listOf(0, 2, 8, 10) to 4, listOf(0, 10) to 5, listOf(0, 6, 8, 10) to 3, listOf(0, 7, 10) to 4), answers = listOf(listOf(0, 8, 10) to 6, listOf(0, 7, 10) to 5, listOf(0, 8, 14) to 4, listOf(0, 2, 8, 10) to 4, listOf(0, 6, 10) to 4),
    back = listOf(4, 12, 20, 28), clap = 0, hats = listOf(Hats.Ride to 1), ghosts = listOf(7, 9, 15, 23), timelines = listOf(listOf(2, 6, 10, 14), listOf(0, 4, 8, 12)), hands = listOf(Place.Snap to 3, Place.Shaker to 2),
    under = listOf(Under.Drives to 3, Under.Locked to 1), basses = listOf("Electric bass" to 1),
    scales = listOf(Scale.Major to 38, Scale.Minor to 36, Scale.Mixolydian to 20, Scale.Dorian to 6), loops = mapOf(true to listOf(listOf(0, 5, 2, 6) to 7, listOf(0, 6, 5, 6) to 6, listOf(0, 2, 6, 3) to 5, listOf(0, 0, 5, 6) to 5, listOf(0, 3, 6, 2) to 3, listOf(5, 6, 0, 0) to 3), false to MAJORS), slots = listOf(16 to 9, 32 to 2), size = 3..3, moves = LIGHT,
    tables = listOf(Table("Electric guitar", Play.Ring, "Electric guitar", "", "") to 1),
    seats = listOf(Seat(3, listOf("Electric guitar" to 1), Play.Ring, MixRole.Melody, 0.85f, { CRUNCH }, pan = -0.8f, who = "left", name = "Guitar left"), Seat(5, listOf("Electric guitar" to 1), Play.Ring, MixRole.Melody, 0.85f, { CRUNCH }, pan = 0.8f, from = 45, who = "right", name = "Guitar right"),
        Seat(6, listOf("Palm mute" to 1), Play.Chug, MixRole.Melody, 0.95f, { CRUNCH }, pan = -0.45f, hook = false, who = "left", name = "Muted guitar"),
        Seat(7, listOf("Electric guitar" to 1), Play.Pick, MixRole.Sounds, 0.6f, { b -> listOf(fx("paw_gain", 4f), lowCut2(170f), fx("paw_comp", -24f, 3f, 10f, 140f, 4f), fx("paw_chorus", 0.6f, 55f, 45f), echo(b, 24f, 28f, 5000f), plate(2f, 18f, 7000f)) }, pan = 0.35f, hook = false, from = 35, middle = 60, who = "clean", name = "Clean guitar")),
    phrases = RIFFS, long = 8, middle = 69, forms = BAND_FORMS, drumChain = listOf(fx("paw_comp", -16f, 3f, 20f, 110f, 3f)), drumGain = 0.8f, bassGain = 0.7f, bassChain = listOf(fx("paw_comp", -24f, 4f, 12f, 110f, 4f), fx("paw_drive", 1.5f, 4000f, -1f)), harmonies = true, keys = listOf(4, 4, 4, 9, 9, 9, 2, 2, 7, 7, 0, 11))

private val METAL = Genre(BeatStyle.Metal, "heavy-1", 108..176, 50..50, loose = 4, late = 0..2,
    kicks = listOf(listOf(0, 2, 3, 6, 7, 8, 10, 11, 14, 15) to 7, listOf(0, 3, 6, 9, 12, 14) to 6, listOf(0, 3, 4, 7, 10, 11, 14) to 6, listOf(0, 1, 6, 7, 8, 13) to 4, listOf(0, 2, 5, 8, 9, 12) to 4, listOf(0, 1, 3, 6, 8, 9, 11, 14) to 5), answers = listOf(listOf(0, 3, 6, 9, 12, 15) to 5, listOf(0, 2, 3, 6, 7, 8, 11, 14) to 5, listOf(0, 3, 6, 7, 10, 13) to 5, listOf(0, 1, 2, 6, 9, 10) to 4),
    back = listOf(4, 12, 20, 28), clap = 0, hats = listOf(Hats.Ride to 1), ghosts = emptyList(), timelines = listOf(euclid(3, 16, 0), euclid(5, 16, 0)), hands = listOf(Place.Crash to 1),
    under = listOf(Under.Locked to 1), basses = listOf("Electric bass" to 1), scales = listOf(Scale.Minor to 42, Scale.Phrygian to 34, Scale.Harmonic to 18, Scale.Dominant to 6),
    loops = mapOf(true to listOf(listOf(0, 5, 2, 6) to 8, listOf(0, 2, 5, 6) to 5, listOf(0, 5, 6, 2) to 5, listOf(0, 3, 5, 6) to 5, listOf(0, 6, 5, 4) to 5, listOf(5, 6, 0, 0) to 4, listOf(0, 0, 5, 6) to 4), false to MAJORS), hold = Hold3.Riff, slots = listOf(16 to 9, 32 to 2), size = 3..3, moves = DARK,
    tables = listOf(Table("Electric guitar", Play.Ring, "Electric guitar", "", "") to 1),
    seats = listOf(Seat(3, listOf("Electric guitar" to 1), Play.Ring, MixRole.Melody, 0.95f, { WALL }, pan = -0.85f, verse = false, who = "left", name = "Guitar left"), Seat(5, listOf("Electric guitar" to 1), Play.Ring, MixRole.Melody, 0.95f, { WALL }, pan = 0.85f, verse = false, who = "right", name = "Guitar right"),
        Seat(6, listOf("Palm mute" to 1), Play.Chug, MixRole.Melody, 1.2f, { WALL }, pan = -0.85f, hook = false, who = "left", name = "Chug left"), Seat(7, listOf("Palm mute" to 1), Play.Chug, MixRole.Melody, 1.2f, { WALL }, pan = 0.85f, hook = false, who = "right", name = "Chug right")),
    phrases = RIFFS, long = 8, middle = 71, forms = BAND_FORMS, drumChain = listOf(fx("paw_comp", -16f, 3f, 18f, 90f, 3f)), drumGain = 0.8f, bassGain = 0.66f, bassChain = listOf(fx("paw_comp", -26f, 5f, 8f, 90f, 5f), fx("paw_drive", 4f, 3500f, -2f)), harmonies = true)

private val TWANG = listOf(fx("paw_gain", 6f), lowCut2(140f), fx("paw_comp", -24f, 4f, 6f, 120f, 4f), fx("paw_amp", 1.6f, -1f, 0f, 3f, 1f, -2f), fx("paw_delay", 115f, 12f, 10f, 250f, 4500f, 0f, 0f), fx("paw_spring", 1.6f, 3500f, 10f))
private fun weep(bpm: Int) = listOf(fx("paw_gain", 2f), lowCut2(170f), fx("paw_comp", -24f, 2.5f, 15f, 200f, 2f), fx("paw_delay", (60_000f / bpm).coerceIn(20f, 2000f), 20f, 18f, 300f, 4500f, 40f, 1f), fx("paw_spring", 2.2f, 4000f, 16f))
private val COUNTRY = Genre(BeatStyle.Country, "studio-1", 84..126, 50..64, shuffle = true, loose = 7, late = 0..6, kicks = listOf(listOf(0, 8) to 9, listOf(0, 8, 10) to 4, listOf(0, 6, 8) to 3), answers = listOf(listOf(0, 8) to 6, listOf(0, 8, 14) to 4, listOf(0, 8, 10) to 5),
    back = listOf(4, 12, 20, 28), clap = 0, hats = listOf(Hats.Eighths to 5, Hats.Train to 4), ghosts = listOf(7, 15, 23, 31), timelines = listOf(listOf(4, 12), listOf(2, 6, 10, 14)), hands = listOf(Place.Snap to 3, Place.Shaker to 3),
    under = listOf(Under.Steps to 1), basses = listOf("Electric bass" to 5, "Double bass" to 4), scales = listOf(Scale.Major to 66, Scale.Mixolydian to 20, Scale.Minor to 8, Scale.MajorPenta to 6),
    loops = mapOf(false to listOf(listOf(0, 3, 4, 0) to 7, listOf(0, 0, 3, 4) to 5, listOf(0, 3, 0, 4) to 6, listOf(0, 4, 5, 3) to 6, listOf(5, 3, 0, 4) to 4, listOf(0, 5, 3, 4) to 5, listOf(3, 4, 0, 0) to 3), true to listOf(listOf(0, 6, 5, 6) to 5, listOf(0, 3, 0, 4) to 4, listOf(0, 2, 6, 0) to 4)), slots = listOf(16 to 1), size = 3..3, moves = LIGHT,
    // Nobody in this band plays a computed sound. The steel is an electric guitar played like one, so it has less to say than the rest.
    tables = listOf(Table("Live acoustic", Play.Strum, "Live fiddle", "", "") to 5, Table("Live acoustic", Play.Strum, "Live electric", "", "") to 4, Table("Live acoustic", Play.Strum, "Live steel", "", "") to 2),
    seats = listOf(Seat(3, listOf("Live acoustic" to 1), Play.Strum, MixRole.Melody, 1.05f, { listOf(lowCut2(90f), fx("paw_comp", -22f, 2.5f, 18f, 120f, 2f), plate(1.1f, 7f, 8000f)) }, pan = -0.35f, middle = 59, who = "strum"),
        Seat(5, listOf("Banjo" to 6, "Live electric" to 5, "Real piano" to 3), Play.Off, MixRole.Melody, 0.8f, { listOf(lowCut2(170f), fx("paw_comp", -22f, 2.5f, 10f, 110f, 2f), plate(1.1f, 8f, 8000f)) }, pan = 0.42f, from = 40, middle = 63, who = "picks", name = "Picks"),
        Seat(6, listOf("Live steel" to 5, "Live fiddle" to 4), Play.Hold, MixRole.Sounds, 0.5f, { b -> weep(b) }, pan = 0.2f, from = 50, middle = 66, who = "steel", name = "Swells")),
    phrases = RIFFS, long = 8, middle = 71, forms = BAND_FORMS, drumChain = listOf(fx("paw_comp", -16f, 2.2f, 22f, 110f, 2f)), drumGain = 0.8f, bassGain = 0.76f, bassChain = listOf(fx("paw_comp", -22f, 3.5f, 14f, 120f, 3f), highCut2(3500f)), harmonies = true, keys = listOf(7, 7, 7, 2, 2, 2, 9, 9, 4, 4, 0, 0))

internal val GENRES: Map<BeatStyle, Genre> by lazy { listOf(TRAP, BOOM, DRILL, LOFI, RNB, ROCK, METAL, COUNTRY).associateBy { it.style } }
internal val BeatStyle.genre: Genre get() = GENRES.getValue(this)

/** What a tune or an answer goes through, by who plays it. */
internal fun leadChain(g: Genre, sound: String, bpm: Int, answers: Boolean): List<Effect> = when {
    sound == "Live electric" || sound == "Electric guitar" && g.style == BeatStyle.Country -> TWANG
    sound == "Electric guitar" -> leadAmp(bpm, if (g.style == BeatStyle.Metal) 6.5f else 4.5f)
    sound == "Pedal steel" || sound == "Live steel" -> weep(bpm)
    // A small room and no more: a bow close by, not a string pad.
    sound == "Live fiddle" || sound == "Banjo" -> listOf(lowCut2(190f), fx("paw_comp", -22f, 2f, 20f, 160f, 2f), plate(1.3f, 13f, 7500f))
    g.style == BeatStyle.BoomBap || g.style == BeatStyle.Lofi -> listOf(lowCut2(if (answers) 260f else 220f), highCut2(if (answers) 5200f else 6500f), tape(2f, 28f, 16f), echo(bpm, if (answers) 24f else 16f, 28f, 3500f), plate(2.5f, 24f, 5200f))
    else -> listOf(lowCut2(if (answers) 300f else 220f), echo(bpm, if (answers) 26f else 20f, if (answers) 36f else 28f), plate(2.8f, if (answers) 30f else 24f, 7500f))
}
/** The loop from the next room, for an intro. */
internal fun farChain(dust: Boolean): List<Effect> = listOf(lowCut2(220f), highCut2(if (dust) 1300f else 900f), tape(2f, 45f, 22f), plate(3.4f, 36f, 5000f))

/** What an instrument can do. [mono] has one voice; [breath] is how many steps it can go without air; [tied] sounds run into each other. */
internal class Body(val low: Int, val high: Int, val middle: Int, val mono: Boolean = false, val breath: Int = 0, val tied: Boolean = false, val strings: Int = 0, val hands: Boolean = false, val short: Boolean = false, val lift: Float = 1f)
internal fun bodyOf(sound: String): Body = when (sound) {
    "Real flute" -> Body(60, 93, 75, mono = true, breath = 40, tied = true); "Ocarina" -> Body(64, 89, 77, mono = true, breath = 36, tied = true)
    "Alto sax" -> Body(49, 81, 67, mono = true, breath = 36, tied = true); "Muted trumpet" -> Body(54, 82, 68, mono = true, breath = 32, tied = true)
    "Soul strings" -> Body(48, 96, 72, tied = true, lift = 1.5f); "Fiddle" -> Body(55, 96, 76, mono = true, tied = true); "Live fiddle" -> Body(55, 96, 74, tied = true, strings = 2, lift = 1.5f); "Live steel" -> Body(47, 88, 69, tied = true, strings = 3); "Banjo" -> Body(43, 76, 64, strings = 4, short = true, lift = 1.6f)
    "Pedal steel" -> Body(48, 88, 69, tied = true, strings = 3)
    "Spiccato" -> Body(43, 96, 67, short = true, lift = 1.4f); "Plucked strings" -> Body(43, 96, 72, short = true, lift = 1.55f); "Brass hits" -> Body(41, 82, 64, short = true, lift = 1.55f); "Horn section" -> Body(43, 82, 64, breath = 24)
    "Acoustic guitar" -> Body(40, 84, 67, strings = 6, lift = 1.55f); "Live acoustic" -> Body(40, 84, 67, strings = 6, lift = 1.9f); "Live electric" -> Body(40, 88, 69, strings = 6, lift = 1.6f); "Jazz guitar" -> Body(40, 84, 67, strings = 6, lift = 1.55f); "Electric guitar" -> Body(35, 88, 69, strings = 6); "Palm mute" -> Body(31, 64, 43, strings = 3, short = true)
    "Grand piano", "Felt piano", "Real piano" -> Body(28, 100, 73, hands = true); "Rhodes", "FM keys" -> Body(33, 96, 71, hands = true)
    "Night bells" -> Body(60, 100, 76); "Vibraphone" -> Body(53, 89, 74); "Thumb piano" -> Body(55, 88, 72, lift = 1.9f); "Concert harp" -> Body(33, 100, 73, lift = 1.25f); "Analog pluck" -> Body(36, 96, 73)
    "Electric bass" -> Body(28, 60, 36, mono = true); "Double bass" -> Body(28, 58, 36, mono = true); "Round bass" -> Body(26, 55, 36, mono = true); "Sub bass", "Slide 808", "Slide 808 dirty" -> Body(24, 60, 34, mono = true)
    else -> Body(36, 96, 68)
}
