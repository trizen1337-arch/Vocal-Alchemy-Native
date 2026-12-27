package org.paw.app.model

import kotlin.math.abs
import kotlin.math.roundToInt

// A whole beat from one number. Nothing here was learned from songs: chords
// walk from one to the next by weighted chance, melodies are a short idea that
// comes back changed, drums are chosen step by step, and all of it goes by a
// few rules for each style. What comes out is an ordinary song, with tracks,
// patterns, hits and notes that can be edited like any others.
//
// Behind "Make a beat": BeatRoom.kt mixes and plays it, ui/BeatPage.kt shows it.

/** @param tempo quarter notes a minute
 *  @param swing where the second of two sixteenths falls, in percent: 50 is straight */
enum class BeatStyle(val title: String, val tempo: IntRange, val swing: IntRange, val kit: String, val mix: MixStyle) {
    Trap("Trap", 128..152, 50..50, "trap-1", MixStyle.Trap),
    BoomBap("Boom bap", 84..96, 57..64, "boom-bap-2", MixStyle.BoomBap),
    Drill("Drill", 138..146, 50..50, "drill-1", MixStyle.Trap),
    Lofi("Lo-fi", 70..86, 56..64, "lofi-1", MixStyle.Lofi),
    // A recipe is counted by its style's place here: new ones go to the end.
    RnB("R&B", 62..84, 50..50, "analog-1", MixStyle.RnB),
    Rock("Rock", 104..152, 50..50, "studio-1", MixStyle.Rock),
    Metal("Metal", 108..176, 50..50, "heavy-1", MixStyle.Metal),
    Country("Country", 84..126, 50..50, "studio-1", MixStyle.Country);

    /** Played by a band: made in BandMaker.kt. */
    val band: Boolean get() = this >= RnB

    /** The snare on three, so that it feels half as fast as it counts. */
    val halfTime: Boolean get() = this == Trap || this == Drill
}

/** What can be rolled again while the rest stays. */
enum class BeatLayer { Song, Drums, Bass, Chords, Melody, Form }

enum class BeatLength { Short, Full }

/**
 * Everything a beat is made from. The same recipe is the same beat, on every
 * phone and on the website: the dice are our own and only count in whole numbers.
 *
 * @param variant 0 is the beat itself. Any other number changes about [change]
 *  percent of the small decisions and none of the big ones (key, tempo, chords,
 *  the tune, the sounds), so that it stays the same beat to the ear.
 * @param fresh layers with a number of their own, for "keep the drums, another melody"
 */
data class BeatRecipe(
    val style: BeatStyle, val seed: Int, val variant: Int = 0, val change: Int = 45,
    val fresh: Map<BeatLayer, Int> = emptyMap(),
    val length: BeatLength = BeatLength.Short,
    val bpm: Int? = null, /** 0 = C */ val key: Int? = null,
    /** Swung styles are played with the hand of a drummer; false leaves a plain, slightly loose machine. */
    val drummer: Boolean = true,
) {
    /** Short enough to read out: "Trap 48213", and what was changed since. */
    val name: String get() = "${style.title} ${seed.toUInt()}" + (if (variant != 0) " v${variant + 1}" else "")

    /** The dice for one decision. Each has its own, so that one more roll in
     *  one place changes nothing in another. */
    internal fun dice(layer: BeatLayer, what: String, big: Boolean = false): Dice {
        var h = scramble((fresh[layer] ?: seed) + style.ordinal * 7919)
        h = scramble(h xor (layer.ordinal + 1) * 104729)
        for (c in what) h = scramble(h xor c.code)
        if (variant != 0 && !big && (scramble(h xor variant * 31337) ushr 1) % 100 < change) h = scramble(h + variant * 15485863)
        return Dice(h)
    }
}

private fun scramble(x: Int): Int {
    var h = x * -1640531527
    h = (h xor (h ushr 15)) * -2048144789
    h = (h xor (h ushr 13)) * -1028477379
    return h xor (h ushr 16)
}

internal class Dice(private var state: Int) {
    private fun next(): Int { state += 0x6D2B79F5; return scramble(state) }
    fun of(n: Int): Int = (next() ushr 1) % n
    fun of(r: IntRange): Int = r.first + of(r.last - r.first + 1)
    fun chance(percent: Int): Boolean = of(100) < percent
    fun <T> pick(all: List<T>): T = all[of(all.size)]
    /** By weight. */
    fun <T> pick(vararg all: Pair<T, Int>): T {
        var at = of(all.sumOf { it.second })
        for ((what, weight) in all) { at -= weight; if (at < 0) return what }
        return all.last().first
    }
}

/** [hits] spread over [steps] as evenly as they go (Bjorklund), turned by [turn]. */
internal fun euclid(hits: Int, steps: Int, turn: Int = 0): List<Int> =
    (0 until steps).filter { (it * hits) % steps < hits }.map { (it + turn).mod(steps) }.sorted()

// ---- harmony ----

internal val MINOR = listOf(0, 2, 3, 5, 7, 8, 10)
internal val MAJOR = listOf(0, 2, 4, 5, 7, 9, 11)

/** @param degree 0..6 in the key
 *  @param pcs its notes as pitch classes over the key's root, its own root first */
internal data class Chord(val degree: Int, val pcs: List<Int>) { val root: Int get() = pcs[0] }

internal data class Key(val root: Int, val minor: Boolean) {
    val scale: List<Int> get() = if (minor) MINOR else MAJOR
    val name: String get() = NOTE_NAMES[root] + if (minor) " minor" else " major"
}

/** Where a chord may go next, by weight. Row: from; pairs: to, weight. */
private val MINOR_WALK = mapOf(
    0 to listOf(5 to 30, 3 to 22, 6 to 18, 2 to 14, 4 to 12), 2 to listOf(6 to 30, 3 to 25, 5 to 25, 0 to 10),
    3 to listOf(0 to 22, 4 to 28, 6 to 22, 5 to 16), 4 to listOf(0 to 35, 5 to 35, 3 to 15),
    5 to listOf(6 to 32, 2 to 22, 3 to 16, 4 to 22, 0 to 8), 6 to listOf(0 to 30, 5 to 25, 2 to 25, 4 to 10), 1 to listOf(4 to 60, 0 to 20),
)
private val MAJOR_WALK = mapOf(
    0 to listOf(5 to 28, 3 to 26, 1 to 18, 2 to 14, 4 to 10), 1 to listOf(4 to 55, 2 to 15, 3 to 15), 2 to listOf(5 to 45, 3 to 35, 1 to 10),
    3 to listOf(4 to 25, 0 to 22, 2 to 25, 1 to 18), 4 to listOf(0 to 35, 5 to 35, 2 to 10), 5 to listOf(1 to 32, 3 to 34, 4 to 15), 6 to listOf(0 to 50),
)

internal fun chordOn(degree: Int, key: Key, size: Int, bright: Boolean): Chord {
    val s = key.scale
    val pcs = (0 until size).map { i -> s[(degree + 2 * i) % 7] }.toMutableList()
    if (bright && key.minor && degree == 4) pcs[1] = 11  // the leading note
    return Chord(degree, pcs)
}

/** What a crate of old soul and jazz goes round on: one chord a bar, most of them minor, most of them two. */
internal val MINOR_LOOPS = listOf(listOf(0, 3, 0, 3) to 9, listOf(0, 5, 0, 5) to 9, listOf(0, 4, 0, 4) to 6, listOf(5, 4, 5, 4) to 5, listOf(3, 0, 3, 0) to 5, listOf(0, 0, 0, 0) to 5, listOf(0, 0, 3, 3) to 5,
    listOf(0, 0, 5, 4) to 5, listOf(0, 0, 0, 4) to 4, listOf(0, 5, 3, 4) to 5, listOf(0, 3, 5, 4) to 5, listOf(0, 2, 5, 4) to 3, listOf(3, 4, 0, 0) to 4)
internal val MAJOR_LOOPS = listOf(listOf(3, 2, 3, 2) to 4, listOf(1, 2, 1, 2) to 3, listOf(5, 1, 5, 1) to 4, listOf(3, 5, 3, 5) to 3)

private fun chords(r: BeatRecipe, key: Key): List<Chord> {
    val d = r.dice(BeatLayer.Chords, "walk", big = true)
    if (r.style == BeatStyle.BoomBap) return d.pick(*(if (key.minor) MINOR_LOOPS else MAJOR_LOOPS).toTypedArray()).map { chordOn(it, key, 4, false) }
    val walk = if (key.minor) MINOR_WALK else MAJOR_WALK
    val size = when (r.style) { BeatStyle.Lofi -> if (d.chance(35)) 5 else 4; BeatStyle.BoomBap -> 4; else -> 3 }
    val still = r.style.halfTime && d.chance(22)  // two chords, each twice as long
    val bright = d.chance(if (r.style == BeatStyle.Drill) 60 else 40)
    val degrees = ArrayList<Int>()
    degrees += if (d.chance(72)) 0 else if (key.minor) d.pick(5 to 3, 3 to 2) else d.pick(1 to 3, 3 to 3)
    while (degrees.size < 4) {
        if (still && degrees.size % 2 == 1) { degrees += degrees.last(); continue }
        degrees += d.pick(*walk.getValue(degrees.last()).filter { it.first !in degrees.takeLast(2) }.toTypedArray())
    }
    return degrees.map { chordOn(it, key, size, bright) }
}

/** The chord's notes close together, as near as they get to where the hand is. */
internal fun voice(chord: Chord, key: Key, last: List<Int>?, middle: Int): List<Int> {
    val pcs = chord.pcs.let { if (it.size > 4) it.drop(1) else it }  // the bass has the root
    val all = pcs.indices.flatMap { turn ->
        (-1..1).map { octave ->
            var low = middle - 6 + (pcs[turn] + key.root - (middle - 6)).mod(12) + 12 * octave
            pcs.indices.map { i -> val pc = (pcs[(turn + i) % pcs.size] + key.root).mod(12); while (low.mod(12) != pc) low++; low }
        }
    }
    return all.minBy { v -> abs(v.average() - middle) * 0.8 + (last?.let { l -> v.indices.sumOf { i -> abs(v[i] - l[i.coerceAtMost(l.size - 1)]) } * 0.5 } ?: 0.0) + if (v.zipWithNext().any { it.second - it.first == 1 }) 1.5 else 0.0 }
}

// ---- the tune ----

private class Tone(val step: Int, val length: Int, val at: Int)  // sixteenths; [at] in steps of the scale from the root

/** Half-bar rhythms, as sixteenths. The plainer, the likelier. */
private val CELLS = listOf(
    listOf(0, 4) to 14, listOf(0, 2, 4, 6) to 12, listOf(0, 3, 6) to 16, listOf(0, 6) to 10, listOf(0, 3) to 8, listOf(2, 4, 6) to 8,
    listOf(0, 4, 6) to 12, listOf(0, 2, 4) to 9, listOf(0, 2, 3, 6) to 6, listOf(3, 6) to 7, listOf(0) to 9, listOf(0, 1, 4, 6) to 4, listOf(2, 5) to 4,
)

private fun rhythm(d: Dice, halves: Int, busy: Int): List<Int> {
    val first = List(halves) { i ->
        if (i > 0 && d.chance(38 - busy * 8)) emptyList() else d.pick(*CELLS.filter { busy == 0 || it.first.size > 1 }.filter { busy == 2 || it.first.size < 4 }.toTypedArray())
    }
    // The second half likes to answer with the first one's rhythm.
    return first.mapIndexed { i, c -> (if (i >= halves / 2 && d.chance(55)) first[i - halves / 2] else c).map { it + 8 * i } }.flatten()
}

private fun idea(d: Dice, steps: Int, busy: Int): List<Tone> {
    val on = rhythm(d, steps / 8, busy)
    var at = d.pick(0 to 3, 2 to 4, 4 to 5, 7 to 2)
    var leapt = 0
    return on.mapIndexed { i, s ->
        val until = (on.getOrNull(i + 1) ?: steps) - s
        if (i > 0) {
            val by = if (leapt != 0) -leapt * d.pick(1 to 4, 2 to 1) else d.pick(0 to 10, 1 to 20, -1 to 26, 2 to 9, -2 to 11, 4 to 5, -4 to 4, 3 to 4, -3 to 4)
            leapt = if (abs(by) > 2) by / abs(by) else 0
            at += by
            if (at > 9) at -= 3
            if (at < -2) at += 3
        }
        Tone(s, until.coerceAtMost(if (busy > 0) 6 else 10), at)
    }
}

/** How much a listener would like to hum it: it moves, but not much, comes back
 *  to a note or two, and has a highest one. */
private fun appeal(t: List<Tone>): Int {
    if (t.size < 3) return -20
    val at = t.map { it.at }
    val range = at.max() - at.min()
    val steps = at.zipWithNext { a, b -> abs(a - b) }
    var score = 0
    score -= abs(range - 5) * 3
    score += steps.count { it in 1..2 } * 10 / steps.size
    score -= steps.zipWithNext().count { it.first == 0 && it.second == 0 } * 5
    score += if (at.count { it == at.max() } == 1) 5 else 0
    score += if (at.toSet().size in 3..5) 5 else 0
    score += if (t.first().step == 0) 2 else 0
    return score
}

/** [at] in steps of the scale, moved onto the chord where it lasts or leans. */
private fun land(tone: Tone, chord: Chord, key: Key, base: Int): Int {
    val scale = if (11 in chord.pcs && key.minor) listOf(0, 2, 3, 5, 7, 8, 11) else key.scale
    val pitch = base + 12 * tone.at.floorDiv(7) + scale[tone.at.mod(7)]
    val pc = (pitch - base).mod(12)
    val strong = tone.step % 8 == 0 || tone.length >= 4
    val rubs = chord.pcs.take(4).any { (pc - it).mod(12) in listOf(1, 11) }
    if (if (rubs) !strong && tone.length <= 1 else pc in chord.pcs || !strong) return pitch
    // Not next to another note of the chord either: a root over its major seventh bites.
    val good = chord.pcs.filter { c -> chord.pcs.none { (c - it).mod(12) in listOf(1, 11) } }
    return (1..6).firstNotNullOf { by -> listOf(pitch - by, pitch + by).firstOrNull { (it - base).mod(12) in good } }
}

/** Where a short answer lies in its bar, in sixteenths. */
private val LICKS = listOf(listOf(2, 4, 6, 7, 10) to 5, listOf(0, 3, 6) to 4, listOf(4, 6, 7, 10) to 6, listOf(6, 7, 8, 10) to 5, listOf(2, 3, 6, 10) to 5, listOf(0, 2, 3, 6, 8) to 4, listOf(4, 7, 10) to 4, listOf(6, 8, 10, 11) to 4, listOf(0, 6, 7, 10) to 4, listOf(2, 6, 8) to 3)

/** No tune: the loop is the tune. Somebody on a horn answers it in every fourth
 *  bar, a few notes of the blues on their way down, and is quiet again. */
internal fun answers(r: BeatRecipe, key: Key, chords: List<Chord>, bars: Int): List<Note> {
    val d = r.dice(BeatLayer.Melody, "lick", big = true)
    val five = if (key.minor) listOf(0, 3, 5, 7, 10) else listOf(0, 2, 4, 7, 9)
    val low = 53 + (key.root - 53).mod(12)
    fun pitch(at: Int) = low + 12 * at.floorDiv(5) + five[at.mod(5)]
    val steps = d.pick(*LICKS.toTypedArray())
    var at = d.of(4..6)
    val line = steps.mapIndexed { i, s ->
        if (i > 0) at = (at + d.pick(-1 to 12, -2 to 5, 1 to 6, 0 to 3, 2 to 2)).coerceIn(-1, 7)
        s to at
    }
    val out = ArrayList<Note>()
    for (bar in 3 until bars step 4) {
        val again = r.dice(BeatLayer.Melody, "again $bar")
        line.forEachIndexed { i, (s, p) ->
            val last = i == line.lastIndex
            // It comes to rest on the chord, and the second time somewhere else than the first.
            val rests = chords[bar % chords.size].let { c -> if ((c.pcs[3] - c.root).mod(12) == 11) c.pcs.subList(1, 4) else c.pcs.take(4) }
            val to = if (last) ((if (bar > 3) p - again.of(1..3) else p).coerceAtLeast(-1).let { q -> (0..4).flatMap { listOf(q - it, q + it) }.first { five[it.mod(5)] in rests } }) else p
            val until = line.getOrNull(i + 1)?.first ?: BAR
            out += Note((bar * BAR + s) * STEP, (until - s).coerceAtMost(5) * STEP - STEP / 8, pitch(to), (if (s % 4 == 0) 96 else 86) + again.of(8) - 4)
        }
    }
    return out
}

internal fun melody(r: BeatRecipe, key: Key, chords: List<Chord>, slot: Int, bars: Int): List<Note> {
    if (r.style == BeatStyle.BoomBap) return answers(r, key, chords, bars)
    val big = r.dice(BeatLayer.Melody, "idea", big = true)
    val busy = when (r.style) { BeatStyle.Trap -> big.pick(0 to 3, 1 to 5, 2 to 2); BeatStyle.Drill -> big.pick(0 to 3, 1 to 5); else -> big.pick(0 to 5, 1 to 3) }
    fun best(name: String) = r.dice(BeatLayer.Melody, name, big = true).let { d -> List(12) { idea(d, 32, busy) }.maxBy(::appeal) }
    val a = best("a")
    val b = best("b")
    val plan = big.pick(listOf(listOf(a, a, a, b), listOf(a, b, a, b), listOf(a, a, b, a), listOf(a, b, a, a)))
    // Over the chords, in whichever octave its middle comes nearest to G5 or so.
    val middle = plan.flatten().map { it.at }.average() * 12 / 7 + key.root
    val base = key.root + 12 * ((if (big.chance(30)) 79.0 else 74.0) - middle).div(12).roundToInt()
    val out = ArrayList<Note>()
    for (two in 0 until bars / 2) {
        val idea = plan[two % plan.size]
        val small = r.dice(BeatLayer.Melody, "turn $two")
        idea.forEachIndexed { i, t ->
            // What came before comes back with a note left out or moved on.
            if (two > 0 && i > 0 && small.chance(7)) return@forEachIndexed
            val moved = if (two > 0 && i == idea.lastIndex && small.chance(35)) Tone(t.step, t.length, t.at + small.pick(listOf(-1, 1, 2))) else t
            val step = two * 32 + moved.step
            val pitch = land(moved, chords[(step / slot) % chords.size], key, base)
            val loud = 84 + (if (t.step % 8 == 0) 12 else if (t.step % 4 == 0) 5 else 0) + small.of(9) - 4
            out += Note(step * STEP, moved.length * STEP - STEP / 5, pitch, loud)
        }
    }
    return out
}

// ---- time ----

private const val STEP = TICKS_PER_QUARTER / 4
private const val BAR = 16

/**
 * How a drummer leaned on each sixteenth of a bar: [early] and late in ticks, and
 * how hard the hat was hit, in percent. Medians over whole hip-hop performances in
 * the Groove MIDI Dataset by Google's Magenta (CC BY 4.0), named by [from]. Only
 * the lean is taken, none of what was played.
 */
private class Hand(val from: String, val snare: Int, val early: List<Int>, val hat: List<Int>)

private val HANDS = listOf(
    Hand("drummer8/session1/5", 5, listOf(-13, -3, 2, 5, -8, 12, 11, 5, 0, -8, 6, 5, -12, 2, 6, 5), listOf(65, 35, 100, 83, 61, 42, 100, 83, 54, 46, 100, 83, 60, 36, 100, 83)),
    Hand("drummer7/session2/87", 4, listOf(2, 0, 0, 0, 8, -8, 2, -4, -6, -6, 0, -2, 8, -5, -3, -4), listOf(82, 38, 68, 39, 100, 33, 100, 43, 92, 41, 94, 37, 96, 37, 98, 39)),
    Hand("drummer7/session3/92", 4, listOf(6, -4, 8, 0, 8, -4, -2, -4, 4, 2, 12, 2, 16, 4, -6, -10), listOf(100, 36, 98, 39, 100, 38, 100, 35, 100, 40, 100, 41, 100, 43, 100, 39)),
    Hand("drummer7/session3/24", 5, listOf(-4, 0, 6, 8, 18, 1, 0, -4, -2, -4, -2, 2, 4, 11, 0, 0), listOf(89, 29, 72, 31, 100, 30, 95, 28, 93, 28, 86, 28, 88, 33, 97, 31)),
    Hand("drummer1/eval_session/6", -2, listOf(7, -14, -6, -7, 7, 1, 9, 9, 8, 10, -3, -4, 2, 8, 8, 2), listOf(87, 39, 100, 33, 98, 40, 96, 40, 96, 34, 87, 39, 85, 45, 78, 33)),
    Hand("drummer8/session2/9", -4, listOf(-4, 0, 2, 0, -4, 0, 0, 0, 4, 0, 4, 0, 1, 0, 6, 0), listOf(87, 50, 59, 50, 91, 50, 70, 50, 88, 50, 41, 50, 100, 50, 59, 50)),
)

/** How the grid is played. */
private class Feel(val swing: Int, val loose: Int, val snareLate: Int, val hand: Hand?, private val r: BeatRecipe) {
    fun tick(step: Int): Int = step * STEP + if (step % 2 != 0) (swing - 50) * STEP * 2 / 100 else 0
    /** A little off, as a hand is; the same every time the pattern comes round. */
    fun off(what: String, step: Int): Int = if (loose == 0) 0 else (hand?.let { if (what == Place.Hat.name) it.early[step % BAR] else if (what == Place.Snare.name) it.snare else 0 } ?: 0) + Dice(scramble(r.seed xor what.length * 977 + step * 31)).of(if (hand == null) -loose..loose else -loose / 2..loose / 2)
}

private fun Feel.swung(notes: List<Note>, what: String): List<Note> = notes.map { n ->
    val step = n.tick / STEP
    n.copy(tick = (tick(step) + n.tick % STEP + off(what, step)).coerceAtLeast(0))
}

// ---- drums ----

/** A drum hit before it is on a pad: [tick], how loud 0..100. */
internal class Strike(val place: Place, val tick: Int, val loud: Int)

private class Drums(val kick: List<Int>, val bars: List<List<Strike>>)

/** Kicks under a snare on two and four, a bar each: the ones that make a head
 *  nod. Every line leaves the snare alone and leans on the "and" of three. */
private val OPENINGS = listOf(listOf(0, 10) to 8, listOf(0, 2, 10) to 9, listOf(0, 7, 10) to 10, listOf(0, 3, 10) to 5, listOf(0, 8, 10) to 5, listOf(0, 6, 10) to 6, listOf(0, 10, 11) to 6, listOf(0, 2, 7, 10) to 5, listOf(0, 7, 8) to 4, listOf(0, 5, 10) to 3, listOf(0, 9, 10) to 4)
private val ANSWERS = listOf(listOf(0, 7, 10) to 10, listOf(0, 10, 11) to 6, listOf(0, 2, 10) to 6, listOf(2, 7, 10) to 6, listOf(0, 10, 15) to 6, listOf(0, 7, 10, 15) to 5, listOf(0, 6, 10) to 5, listOf(2, 10) to 4, listOf(0, 7, 9, 10) to 4, listOf(0, 10, 14) to 5, listOf(0, 3, 7, 10) to 3)

private fun nods(r: BeatRecipe, loop: Int): List<Int> {
    val d = r.dice(BeatLayer.Drums, "kick", big = true)
    val a = d.pick(*OPENINGS.toTypedArray())
    val b = d.pick(*ANSWERS.filter { it.first != a }.toTypedArray())
    val small = r.dice(BeatLayer.Drums, "kick turn")
    // The fourth bar turns the loop round: one kick more, or one less.
    val c = when (small.of(4)) { 0 -> b; 1 -> (b + 14).distinct().sorted(); 2 -> (b + 15).distinct().sorted(); else -> b.filter { it != 10 } + listOf(11) }.distinct().sorted()
    return (a + b.map { it + BAR } + a.map { it + 2 * BAR } + c.map { it + 3 * BAR }).filter { it < loop * BAR }
}

private fun kicks(r: BeatRecipe, loop: Int): List<Int> {
    if (r.style == BeatStyle.BoomBap) return nods(r, loop)
    val d = r.dice(BeatLayer.Drums, "kick", big = true)
    // Step: how likely, in percent.
    val odds = when (r.style) {
        BeatStyle.Trap -> mapOf(0 to 100, 3 to 22, 6 to 34, 7 to 24, 10 to 52, 11 to 20, 14 to 34, 15 to 10)
        BeatStyle.Drill -> mapOf(0 to 100, 3 to 20, 6 to 30, 7 to 14, 10 to 48, 11 to 26, 13 to 14, 14 to 30)
        else -> mapOf(0 to 100, 6 to 18, 7 to 34, 8 to 20, 10 to 58, 14 to 12, 15 to 10)
    }
    fun bar(first: Boolean): List<Int> {
        var all: List<Int>
        do all = odds.filter { (s, p) -> d.chance(if (s == 0 && !first) 72 else p) }.keys.toList() while (all.size !in (if (first) 2..5 else 1..5) || all.zipWithNext().count { it.second - it.first == 1 } > 1)
        return all
    }
    val a = bar(true); val b = bar(false)
    val small = r.dice(BeatLayer.Drums, "kick turn")
    val c = if (small.chance(50)) b else b.filter { it == 0 || !small.chance(35) } + (if (small.chance(50)) listOf(14) else emptyList())
    return (a + b.map { it + BAR } + a.map { it + 2 * BAR } + c.distinct().sorted().map { it + 3 * BAR }).filter { it < loop * BAR }
}

/** Four bars of drums. [full]: the hook's, with everything in it. */
private fun drums(r: BeatRecipe, feel: Feel, kick: List<Int>, full: Boolean): List<Strike> {
    val out = ArrayList<Strike>()
    fun hit(p: Place, step: Int, loud: Int, more: Int = 0) { out += Strike(p, (feel.tick(step) + more + feel.off(p.name, step)).coerceAtLeast(0), loud.coerceIn(8, 100)) }
    val big = r.dice(BeatLayer.Drums, "kit", big = true)
    val clap = big.chance(if (r.style.halfTime) 60 else if (r.style == BeatStyle.BoomBap) 12 else 25)
    val soft = r.style == BeatStyle.Lofi && big.chance(45)  // a stick on the rim for a snare
    val lead = r.dice(BeatLayer.Drums, "ghosts")
    val boom = r.style == BeatStyle.BoomBap
    for (s in kick) {
        // A kick right before another one is the run-up to it.
        val runUp = boom && s % 2 != 0 && s + 1 in kick
        hit(Place.Kick, s, if (runUp) 66 - lead.of(8) else if (s % BAR == 0) 100 else if (boom) 96 - lead.of(6) else 90 - lead.of(10))
    }
    for (bar in 0 until 4) {
        val back = when (r.style) {
            BeatStyle.Trap -> listOf(8)
            BeatStyle.Drill -> if (bar % 2 == 0) listOf(8) else listOf(12)
            else -> listOf(4, 12)
        }
        for (s in back) {
            val at = bar * BAR + s
            hit(if (soft) Place.Snare2 else Place.Snare, at, if (boom) 100 else 96, feel.snareLate)
            if (clap && (full || r.style == BeatStyle.Trap)) hit(Place.Clap, at, if (full) 82 else 62, feel.snareLate)
        }
        val g = r.dice(BeatLayer.Drums, "ghost $bar")
        when (r.style) {
            // Hardly there, and missed when they are gone. Not on top of a kick.
            BeatStyle.BoomBap -> for (s in listOf(7, 9, 15)) if (g.chance(if (bar % 2 == 1) 42 else 26) && bar * BAR + s !in kick) hit(Place.Snare2, bar * BAR + s, 20 + g.of(14))
            BeatStyle.Drill -> for (s in listOf(3, 6, 14)) if (g.chance(30)) hit(Place.Rim, bar * BAR + s, 40 + g.of(20))
            BeatStyle.Trap -> if (bar == 3 && g.chance(35)) hit(Place.Snare2, bar * BAR + g.pick(listOf(11, 14, 15)), 55)
            else -> if (g.chance(25)) hit(Place.Rim, bar * BAR + g.pick(listOf(7, 11, 15)), 26)
        }
    }
    hats(r, feel, full, ::hit)
    // One more voice, spread evenly and turned to where it isn't in the way.
    val perc = r.dice(BeatLayer.Drums, "perc", big = true)
    if (perc.chance(if (boom) (if (full) 45 else 0) else if (full) 75 else 40)) {
        val what = if (boom) perc.pick(Place.Shaker to 5, Place.Snap to 4, Place.Perc to 2) else perc.pick(Place.Perc to 3, Place.Rim to 3, Place.Snap to 2, Place.Shaker to if (r.style.halfTime) 1 else 4)
        val steps = if (what == Place.Shaker) listOf(2, 6, 10, 14) else if (boom && what == Place.Snap) listOf(4, 12) else euclid(perc.pick(listOf(3, 3, 5)), BAR, perc.pick(listOf(2, 3, 6, 7)))
        for (bar in 0 until 4) for (s in steps) if (s % 8 != 0 && (what == Place.Shaker || (boom && what == Place.Snap) || bar % 2 == 1 || !perc.chance(40))) hit(what, bar * BAR + s, if (what == Place.Shaker) 40 else 46 + perc.of(14))
    }
    return out
}

private fun hats(r: BeatRecipe, feel: Feel, full: Boolean, hit: (Place, Int, Int, Int) -> Unit) {
    val big = r.dice(BeatLayer.Drums, "hats", big = true)
    val open = big.pick(listOf(2, 6, 10, 14, 14))
    val every = when (r.style) {
        BeatStyle.Trap -> big.pick(listOf(2, 2, 1))
        BeatStyle.Drill -> 0
        else -> 2
    }
    for (bar in 0 until 4) {
        val d = r.dice(BeatLayer.Drums, "hats $bar${if (full) "" else " verse"}")
        val steps = when {
            r.style == BeatStyle.Drill -> if (big.chance(50)) listOf(0, 3, 6, 8, 11, 14) else listOf(0, 3, 6, 9, 12, 14)
            every == 1 -> (0 until BAR).toList()
            else -> (0 until BAR step 2).toList() + (if (r.style.halfTime) emptyList() else listOf(3, 7, 11, 15).filter { d.chance(16) })
        }
        // Where the hats run: how many in how many sixteenths.
        val rolls = HashMap<Int, Pair<Int, Int>>()
        if (r.style.halfTime) {
            val many = if (full) d.of(1..3) else d.of(0..2)
            repeat(many) {
                val at = d.pick(listOf(2, 4, 6, 10, 12, 14))
                rolls[at] = d.pick((4 to 2) to 5, (3 to 2) to 4, (6 to 2) to 3, (6 to 4) to 2, (8 to 2) to if (full) 1 else 0)
            }
        }
        val openHere = if (full || bar % 2 == 1) open else -1
        for (s in steps) {
            if (rolls.any { (at, how) -> s >= at && s < at + how.second }) continue
            if (s == openHere) continue
            if (!r.style.halfTime && d.chance(if (r.style == BeatStyle.BoomBap) 0 else 5)) continue
            val accent = feel.hand?.let { 28 + it.hat[s] * 52 / 100 } ?: if (s % 4 == 0) 78 else if (s % 2 == 0) 62 else 46
            hit(Place.Hat, bar * BAR + s, accent + d.of(10) - 5 - if (r.style == BeatStyle.Lofi) 18 else 0, 0)
        }
        // In the order of the bar: a map's own order is another one in a browser, and every roll throws dice.
        for ((at, how) in rolls.entries.sortedBy { it.key }) {
            val (n, over) = how
            val up = d.chance(60)
            for (i in 0 until n) hit(Place.Hat, bar * BAR + at, 44 + 38 * (if (up) i else n - 1 - i) / (n - 1), i * over * STEP / n)
        }
        if (openHere >= 0) hit(Place.OpenHat, bar * BAR + openHere, if (r.style == BeatStyle.Lofi) 34 else 58, 0)
    }
}

/** The last bar before something new. */
private fun fill(r: BeatRecipe, bar: List<Strike>): List<Strike> {
    val d = r.dice(BeatLayer.Drums, "fill")
    val from = 3 * BAR * STEP
    val half = from + BAR * STEP / 2
    fun after(t: Int, vararg p: Place) = bar.filterNot { it.tick >= t && it.place in p }
    // Nobody rolls a fill here: the drums drop out for a moment, or the snare says it twice.
    if (r.style == BeatStyle.BoomBap) return when (d.of(5)) {
        0 -> after(half + 4 * STEP, Place.Kick, Place.Hat, Place.OpenHat, Place.Snare, Place.Snare2, Place.Snap, Place.Shaker)
        1 -> after(half, Place.Kick, Place.Hat, Place.OpenHat, Place.Snare2, Place.Shaker, Place.Snap) + listOf(7 to 74).map { (s, v) -> Strike(Place.Snare, half + s * STEP, v) }
        2 -> after(half + 2 * STEP, Place.Kick) + listOf(6 to 70, 7 to 88).map { (s, v) -> Strike(Place.Snare, half + s * STEP, v) }
        3 -> after(half + 4 * STEP, Place.Kick, Place.Hat, Place.OpenHat) + listOf(5 to 60, 6 to 74, 7 to 90).map { (s, v) -> Strike(Place.Tom, half + s * STEP, v) }
        else -> after(half, Place.Kick, Place.Snare2) + listOf(2, 3, 6).map { Strike(Place.Kick, half + it * STEP, 84 + it * 2) }
    }
    return when (d.of(4)) {
        0 -> after(half, Place.Kick) + listOf(0, 2, 4, 5, 6, 7).mapIndexed { i, s -> Strike(Place.Snare, half + s * STEP, 45 + i * 9) }
        1 -> after(half + BAR * STEP / 4, Place.Kick, Place.Hat, Place.OpenHat, Place.Snare, Place.Clap)
        2 -> after(half, Place.Hat, Place.OpenHat) + (0 until 12).map { Strike(Place.Hat, half + it * STEP * 8 / 12, 36 + it * 5) }
        else -> after(half + 4 * STEP, Place.Kick, Place.Hat) + listOf(4, 6, 7).mapIndexed { i, s -> Strike(if (r.style == BeatStyle.Lofi) Place.Rim else Place.Tom, half + s * STEP, 60 + i * 12) }
    }
}

// ---- bass ----

private fun bass(r: BeatRecipe, key: Key, chords: List<Chord>, slot: Int, kick: List<Int>, bars: Int, feel: Feel): List<Note> {
    val out = ArrayList<Note>()
    val steps = bars * BAR
    // Low enough to be felt and high enough for a phone to play: F1 to E2.
    fun low(pc: Int) = 29 + (pc + key.root - 29).mod(12)
    val on = (0 until steps).filter { it % (4 * BAR) in kick }.toMutableList()
    val big = r.dice(BeatLayer.Bass, "line", big = true)
    val walks = big.chance(if (r.style.halfTime) 30 else 65)
    for (s in 0 until steps step slot) if (s !in on) on += s
    on.sort()
    on.forEachIndexed { i, s ->
        val d = r.dice(BeatLayer.Bass, "note ${s % (4 * BAR)} ${s / slot % 4}")
        if (s % slot != 0 && d.chance(if (r.style == BeatStyle.Lofi) 35 else 18)) return@forEachIndexed
        val chord = chords[s / slot % chords.size]
        val next = on.getOrNull(i + 1) ?: steps
        val root = low(chord.root)
        val last = next % slot == 0
        val pitch = when {
            s % slot == 0 -> root
            walks && last && next < steps + 1 && d.chance(45) -> {
                // On the way to the next root, from a step away.
                val to = low(chords[next / slot % chords.size].root)
                key.scale.map { low(it) }.filter { abs(it - to) in 1..2 }.ifEmpty { listOf(root) }.let { d.pick(it) }
            }
            d.chance(if (r.style == BeatStyle.Drill) 26 else 14) -> root + 12
            d.chance(12) -> low(chord.pcs[2 % chord.pcs.size]).let { if (it < root) it + 12 else it }
            else -> root
        }
        val most = if (r.style.halfTime) (if (d.chance(25)) 3 else 12) else 5
        out += Note(feel.tick(s), ((next - s).coerceAtMost(most) * STEP - STEP / 8), pitch, if (s % slot == 0) 112 else 98 + d.of(10))
    }
    return out
}

// ---- chords ----

private fun comping(r: BeatRecipe, key: Key, chords: List<Chord>, slot: Int, bars: Int): List<Note> {
    val d = r.dice(BeatLayer.Chords, "hand", big = true)
    val out = ArrayList<Note>()
    var hand: List<Int>? = null
    val middle = if (r.style.halfTime) 60 else 62
    val how = when (r.style) {
        BeatStyle.Trap -> d.pick("hold" to 4, "broken" to 5, "stabs" to 2)
        BeatStyle.Drill -> d.pick("hold" to 4, "broken" to 3, "stabs" to 4)
        BeatStyle.BoomBap -> "chops"
        else -> d.pick("lazy" to 7, "hold" to 3)
    }
    val stabs = when (r.style) {
        BeatStyle.Drill -> d.pick(listOf(listOf(0, 3, 6), listOf(0, 3, 6, 11), listOf(0, 6, 11)))
        else -> d.pick(listOf(listOf(0, 3), listOf(0, 7, 10), listOf(0, 6), listOf(0, 3, 10), listOf(2, 8, 11)))
    }
    val lazy = d.pick(listOf(listOf(0, 7), listOf(0, 6, 10), listOf(0, 10), listOf(0, 3, 10)))
    val order = d.pick(listOf(listOf(0, 1, 2, 1), listOf(0, 2, 1, 2), listOf(0, 1, 2, 3), listOf(2, 1, 0, 1)))
    val pace = if (r.style == BeatStyle.Trap && d.chance(35)) 1 else 2
    if (how == "chops") return chops(r, key, chords, bars)
    for (s in 0 until bars * BAR step slot) {
        val c = chords[s / slot % chords.size]
        val v = voice(c, key, hand, middle)
        hand = v
        fun play(step: Int, long: Int, loud: Int, strum: Int = 0) = v.forEachIndexed { i, p -> out += Note((s + step) * STEP + i * strum, long * STEP - STEP / 6 - i * strum, p, loud - i * 2) }
        when (how) {
            "hold" -> play(0, slot, 78)
            "stabs" -> for (b in 0 until slot step BAR) stabs.forEachIndexed { i, x -> play(b + x, 2, if (i == 0) 92 else 78) }
            "lazy" -> for (b in 0 until slot step BAR) lazy.forEachIndexed { i, x -> play(b + x, (lazy.getOrNull(i + 1) ?: BAR) - x, if (i == 0) 80 else 64, 14) }
            else -> for (x in 0 until slot step pace) {
                val i = order[x / pace % order.size]
                out += Note((s + x) * STEP, (if (pace == 1) 2 else 3) * STEP, if (i < v.size) v[i] else v[0] + 12, 66 + (if (x % 8 == 0) 14 else if (x % 4 == 0) 7 else 0))
            }
        }
    }
    return out
}

/** What happens on each eighth of a bar of the record: the chord, its upper half,
 *  the top note alone; a dash lets it ring. */
private val PHRASES = listOf("C-------", "C-----U-", "C--C----", "C---U---", "C--C--U-", "C---C-U-", "C-U---U-", "C--U--T-")

/** How the hand lies on it. The same hand on every chord: a pad that is played
 *  higher or lower moves all of it, and no pianist's voice leading does that. */
internal class Grip(val minor: List<Int>, val major: List<Int>, val seventh: List<Int>)
internal val GRIPS = listOf(Grip(listOf(3, 7, 10, 14), listOf(4, 7, 11, 14), listOf(4, 9, 10, 14)) to 5, Grip(listOf(0, 7, 10, 15), listOf(0, 7, 11, 16), listOf(0, 7, 10, 16)) to 4,
    Grip(listOf(0, 10, 14, 15, 19), listOf(0, 11, 14, 16, 19), listOf(0, 10, 14, 16, 21)) to 4, Grip(listOf(0, 7, 14, 15, 22), listOf(0, 7, 14, 16, 23), listOf(0, 7, 14, 16, 22)) to 2)

internal fun gripped(c: Chord, key: Key, grip: Grip): List<Int> {
    val base = 45 + (c.root + key.root - 45).mod(12)
    return (if ((c.pcs[1] - c.root).mod(12) == 3) grip.minor else if ((c.pcs[3] - c.root).mod(12) == 11) grip.major else grip.seventh).map { base + it }
}

/** What else was on the record: strings that lie under the hook, or horns that hit it. */
private fun under(r: BeatRecipe, key: Key, chords: List<Chord>, bars: Int, sound: String): List<Note> {
    val d = r.dice(BeatLayer.Chords, "under", big = true)
    val hits = d.pick(listOf(listOf(0 to 2, 26 to 3), listOf(10 to 2, 26 to 4), listOf(0 to 2, 6 to 3), listOf(14 to 2, 16 to 6), listOf(22 to 2, 24 to 5)))
    return (0 until bars).flatMap { bar ->
        val c = chords[bar % chords.size]
        val v = gripped(c, key, GRIPS[0].first)
        if (sound == "Horn section") hits.filter { it.first / BAR == bar % 2 }.flatMap { (s, long) -> v.takeLast(3).map { Note((bar * BAR + s % BAR) * STEP, long * STEP - STEP / 6, it + if (v.last() < 66) 12 else 0, 90) } }
        else v.filterIndexed { i, _ -> i % 2 == 1 }.map { Note(bar * BAR * STEP, BAR * STEP - STEP / 4, it + 12, 72) }
    }
}

/** Where the pads are hit, in sixteenths of two bars. */
private val CHOPS = listOf(listOf(0, 6, 10, 16, 22, 26), listOf(0, 3, 6, 10, 16, 19, 22, 26), listOf(0, 10, 16, 26), listOf(0, 6, 12, 16, 22, 28), listOf(0, 4, 10, 16, 20, 26), listOf(0, 7, 10, 16, 23, 26), listOf(0, 6, 16, 22, 28), listOf(0, 8, 14, 16, 24, 30), listOf(0, 3, 10, 16, 26, 29))

/**
 * A record that was never pressed, chopped: a phrase is written for every bar,
 * then only pieces of it play, each from one of its own beginnings, and every
 * piece ends where the next one starts, whatever was still ringing.
 */
private fun chops(r: BeatRecipe, key: Key, chords: List<Chord>, bars: Int): List<Note> {
    val d = r.dice(BeatLayer.Chords, "record", big = true)
    val phrases = List(2) { d.pick(PHRASES) }
    val pads = d.pick(CHOPS)
    val air = d.chance(45)  // the last piece stops early
    val grip = d.pick(*GRIPS.toTypedArray())
    val voices = chords.map { gripped(it, key, grip) }
    /** What starts on [eighth] of a bar: pitches and how loud. */
    fun at(bar: Int, eighth: Int): Pair<List<Int>, Int>? {
        val v = voices[bar % voices.size]
        return when (phrases[bar % 2][eighth]) { 'C' -> v to 94; 'U' -> v.takeLast(2) to 80; 'T' -> v.takeLast(1) to 84; else -> null }
    }
    val out = ArrayList<Note>()
    fun two(from: Int, what: Dice): List<Pair<Int, Int>> {
        var last = 0
        return pads.map { s ->
            val bar = from + s / BAR
            val begins = (0 until 8).filter { at(bar, it) != null }
            val along = begins.last { it <= s % BAR / 2 }
            last = if (s % BAR == 0) 0 else what.pick(along to 4, 0 to 4, last to 3)
            s to last
        }
    }
    val same = two(0, d)
    for (from in 0 until bars step 2) {
        // The same two bars all along, and the last ones cut another way.
        val pieces = if (from == bars - 2) two(from, r.dice(BeatLayer.Chords, "chop turn")) else same
        pieces.forEachIndexed { i, (s, begin) ->
            val end = pieces.getOrNull(i + 1)?.first ?: (2 * BAR - if (air) 3 else 0)
            val bar = from + s / BAR
            val here = (begin until 8).mapNotNull { e -> at(bar, e)?.let { (s + (e - begin) * 2) to it } }.filter { it.first < end }
            here.forEachIndexed { n, (step, what) ->
                // A chord rings on under the single notes; those ring until the next one.
                val until = if (what.first.size > 1) here.drop(n + 1).firstOrNull { it.second.first.size > 1 }?.first ?: end else here.getOrNull(n + 1)?.first ?: end
                for ((k, p) in what.first.withIndex()) {
                    if (here.take(n).any { p in it.second.first && it.second.first.size > 1 && what.first.size == 1 }) continue
                    out += Note((from * BAR + step) * STEP, (until - step) * STEP - STEP / 6, p, what.second - k * 2)
                }
            }
        }
    }
    return out
}

// ---- sounds ----

/** Programs of the starter sounds, by what they are good for here. */
private class Voices(val bass: List<Pair<String, Int>>, val chords: List<Pair<String, Int>>, val lead: List<Pair<String, Int>>, val extra: List<Pair<String, Int>>)

private fun voicesOf(style: BeatStyle) = when (style) {
    BeatStyle.Trap -> Voices(listOf("808" to 5, "808 hard" to 5), listOf("Dark pad" to 3, "Choir pad" to 2, "Soft keys" to 3, "Pluck" to 3, "Glass pad" to 2, "Piano" to 2),
        listOf("Bells" to 4, "Pluck" to 3, "Flute" to 3, "Music box" to 2, "Piano" to 2, "Kalimba" to 2, "Square lead" to 1), listOf("Strings" to 3, "Voices ooh" to 3, "Bells" to 2, "Whistle lead" to 1))
    BeatStyle.Drill -> Voices(listOf("808 hard" to 6, "808" to 3), listOf("Strings" to 4, "Piano" to 4, "Choir pad" to 3, "Dark pad" to 2, "Pizzicato" to 2),
        listOf("Piano" to 4, "Violin" to 2, "Bells" to 3, "Pizzicato" to 3, "Flute" to 2, "Koto" to 1), listOf("Short strings" to 3, "Voices ooh" to 2, "Choir pad" to 2))
    // Nothing computed here: these are recordings (tools/recorded_sounds.py).
    BeatStyle.BoomBap -> Voices(listOf("Double bass" to 1), listOf("Rhodes" to 5, "Real piano" to 5, "Jazz guitar" to 2, "Soul strings" to 2),
        listOf("Muted trumpet" to 4, "Alto sax" to 4, "Jazz guitar" to 2), listOf("Soul strings" to 5, "Horn section" to 3))
    else -> Voices(listOf("Upright bass" to 4, "Sub bass" to 4), listOf("Electric keys" to 5, "Dusty piano" to 4, "Soft keys" to 3, "Nylon guitar" to 2),
        listOf("Vibes" to 4, "Kalimba" to 2, "Nylon guitar" to 2, "Flute" to 2, "Clarinet" to 1, "Music box" to 2), listOf("Warm pad" to 4, "Strings" to 2, "Voices ooh" to 2))
}

/** In the order they are in the starter font (tools/starter_sounds.py, then tools/recorded_sounds.py). */
internal val STARTER_ORDER = ("Piano|Soft keys|808|808 hard|Sub bass|Pluck|Nylon guitar|Bells|Music box|Strings|Choir pad|Brass|Organ|Lead|Flute|Dusty piano|Electric keys|Clav|" +
    "Harpsichord|Church organ|Marimba|Vibes|Kalimba|Glockenspiel|Steel drum|Upright bass|Finger bass|Synth bass|Reese bass|Steel guitar|Clean guitar|Muted guitar|Harp|Koto|Sitar|" +
    "Violin|Cello|Pizzicato|Short strings|Tremolo strings|Voices ooh|Trumpet|Low brass|Clarinet|Pan flute|Whistle lead|Square lead|Saw lead|Super saw|Synth brass|Warm pad|Glass pad|Dark pad|Sweep pad|" +
    "Real piano|Rhodes|Double bass|Soul strings|Horn section|Alto sax|Muted trumpet|Jazz guitar|" +
    "Electric guitar|Palm mute|Acoustic guitar|Electric bass|Fiddle|Pedal steel|Steel bend|Slide bass").split('|')

internal fun soundOf(name: String) = Sound("starter-1", 0, STARTER_ORDER.indexOf(name).also { check(it >= 0) { name } }, name)

/** What a sound can hold of its own: a flute starting on every sixteenth is no flute. */
private fun effectsFor(style: BeatStyle, layer: BeatLayer, bpm: Int): List<Effect> {
    fun cut(hz: Float) = Effect("builtin:paw_filter", listOf(1f, hz, 0.707f))
    val beat = 60_000f / bpm
    if (style == BeatStyle.BoomBap) {
        // All of it off the same old record: no top, a tape that has been played, one small room. No crusher:
        // on a held note its steps are heard as a game console, not as a sampler.
        fun top(hz: Float) = Effect("builtin:paw_filter", listOf(0f, hz, 0.7f))
        fun tape(drive: Float, age: Float, wobble: Float) = Effect("builtin:paw_tape", listOf(drive, age, wobble, 0f))
        return when (layer) {
            BeatLayer.Drums -> listOf(Effect("builtin:paw_comp", listOf(-14f, 2.5f, 28f, 90f, 2f)), tape(2f, 0f, 0f))
            BeatLayer.Bass -> listOf(top(2200f), tape(3f, 15f, 0f))
            BeatLayer.Chords -> listOf(cut(130f), top(4200f), tape(4f, 40f, 14f), Effect("builtin:paw_reverb", listOf(28f, 60f, 5f, 12f)))
            BeatLayer.Melody -> listOf(cut(200f), top(4600f), tape(3f, 35f, 12f), Effect("builtin:paw_reverb", listOf(40f, 55f, 15f, 20f)))
            else -> listOf(cut(220f), top(3800f), tape(3f, 40f, 14f), Effect("builtin:paw_reverb", listOf(45f, 55f, 15f, 20f)))
        }
    }
    return when (layer) {
        BeatLayer.Chords -> when (style) {
            BeatStyle.Lofi -> listOf(cut(150f), Effect("builtin:paw_filter", listOf(0f, 3600f, 0.8f)), Effect("builtin:paw_tape", listOf(3f, 40f, 28f, 0f)), Effect("builtin:paw_reverb", listOf(45f, 60f, 10f, 16f)))
            else -> listOf(cut(170f), Effect("builtin:paw_plate", listOf(2.4f, 20f, 250f, 6500f, 100f, 24f)))
        }
        BeatLayer.Melody -> listOf(cut(220f), Effect("builtin:paw_delay", listOf((beat * 0.75f).coerceIn(20f, 2000f), 28f, if (style.halfTime) 18f else 12f, 300f, 5000f, 60f, 1f)), Effect("builtin:paw_plate", listOf(2.2f, 25f, 300f, 7000f, 100f, 22f)))
        BeatLayer.Form -> listOf(cut(250f), Effect("builtin:paw_plate", listOf(3f, 25f, 300f, 6000f, 100f, 32f)))
        else -> emptyList()
    }
}

// ---- the whole thing ----

private enum class Part { Intro, Hook, Verse, Outro }
private class Section(val part: Part, val bars: Int)

/** A stretch of a beat: what it is, the bar it starts in and how many it has. */
data class BeatSection(val name: String, val bar: Int, val bars: Int)

/** What a beat turned out as, for a name, a tag and a check. */
data class MadeBeat(
    val song: Song, val recipe: BeatRecipe, val key: String, val chords: String, /** The tune as steps and rhythm, for telling two apart. */ val print: String,
    val sections: List<BeatSection> = emptyList(),
) {
    /** Where everything plays: what a mix has to go by, and what is heard first. */
    val hook: BeatSection get() = sections.first { it.name == "Hook" }

    /** Everything that was decided, in whole numbers. Two beats with the same
     *  one are the same beat, whatever made them: a phone, a browser or a test. */
    fun fingerprint(): String {
        var h = 0
        fun add(n: Int) { h = scramble(h xor n) + 1 }
        fun add(s: String) { for (c in s) add(c.code); add(-1) }
        fun Float.whole() = (this * 10).roundToInt()
        add(song.tempoBpm.whole())
        for (p in song.patterns) {
            add(p.name); add(p.track); add(p.bars)
            for (x in p.hits) { add(x.sample); add(x.tick); add((x.velocity * 100).roundToInt()) }
            for (n in p.notes) { add(n.tick); add(n.length); add(n.pitch); add(n.velocity) }
        }
        for (t in song.tracks) {
            add(t.name); add(t.sound?.program ?: -1); add((t.gain * 100).roundToInt()); add(t.part?.ordinal ?: -1)
            for (c in t.clips) { add(c.pattern ?: -1); add((c.start / 16).toInt()); add((c.length / 16).toInt()); add((c.srcStart / 16).toInt()) }
            for (e in t.effects) { add(e.pluginId); e.values.forEach { add(it.whole()) } }
            for (s in t.samples) add(s.take)
        }
        return "$key, ${song.tempoBpm.roundToInt()}, ${song.patterns.sumOf { it.hits.size }} hits, ${song.patterns.sumOf { it.notes.size }} notes, ${h.toUInt()}"
    }
}

fun makeBeat(r: BeatRecipe, kitOf: (String) -> Kit?): MadeBeat {
    if (r.style.band) return makeBand(r, kitOf)
    val style = r.style
    val whole = r.dice(BeatLayer.Song, "song", big = true)
    val bpm = r.bpm ?: whole.of(style.tempo).let { if (style.halfTime) it / 2 * 2 else it }
    val minor = whole.chance(when (style) { BeatStyle.Lofi -> 60; BeatStyle.BoomBap -> 94; else -> 97 })
    val key = Key(r.key ?: whole.of(12), minor)
    val feel = Feel(whole.of(style.swing), loose = when (style) { BeatStyle.BoomBap -> 5; BeatStyle.Lofi -> 11; else -> 0 }, snareLate = when (style) { BeatStyle.Lofi -> 18; BeatStyle.BoomBap -> 8; else -> 0 },
        hand = whole.pick(HANDS).takeIf { r.drummer && !style.halfTime }, r)
    val slot = if (style.halfTime) 2 * BAR else BAR   // how long a chord lasts
    val loop = 8                                      // bars of music before it comes round
    val chords = chords(r, key)

    val kick = kicks(r, 4)
    val verse = drums(r, feel, kick, full = false)
    val hook = drums(r, feel, kick, full = true)
    val low = bass(r, key, chords, slot, kick, loop, feel)
    val comp = feel.swung(comping(r, key, chords, slot, loop), "chords")
    val plain = melody(r, key, chords, slot, loop)
    val tune = feel.swung(plain, "melody")
    val pick = r.dice(BeatLayer.Song, "sounds", big = true)
    val voices = voicesOf(style)
    val chordSound = pick.pick(*voices.chords.toTypedArray())
    val leadSound = pick.pick(*voices.lead.filter { it.first != chordSound }.toTypedArray())
    val extraSound = pick.pick(*voices.extra.filter { it.first != chordSound && it.first != leadSound }.toTypedArray())
    val bassSound = pick.pick(*voices.bass.toTypedArray())
    // The hook's extra layer: the top of each chord, long and an octave up.
    var top: List<Int>? = null
    val extra = if (style == BeatStyle.BoomBap) under(r, key, chords, loop, extraSound) else (0 until loop * BAR step slot).map { s ->
        val v = voice(chords[s / slot % chords.size], key, top, 72).also { top = it }
        Note(s * STEP, slot * STEP - STEP / 4, v.last(), 74)
    }

    // ---- laid out ----
    val form = r.dice(BeatLayer.Form, "form", big = true)
    val sections = if (r.length == BeatLength.Short) listOf(Section(Part.Intro, 4), Section(Part.Hook, 8), Section(Part.Verse, 8), Section(Part.Hook, 8))
    else listOf(Section(Part.Intro, form.pick(listOf(4, 8))), Section(Part.Hook, 8), Section(Part.Verse, 16), Section(Part.Hook, 8), Section(Part.Verse, 16), Section(Part.Hook, form.pick(listOf(8, 8, 16))), Section(Part.Outro, 4))
    val kit = kitOf(style.kit) ?: error("No kit ${style.kit}")
    val pads = kit.sounds.indices.map { kit.pad(it + 1, it) }
    var patterns = 0
    var clips = 0
    val made = ArrayList<Pattern>()
    fun pattern(track: Int, name: String, bars: Int, hits: List<Hit> = emptyList(), notes: List<Note> = emptyList()): Pattern =
        Pattern(id = ++patterns, name = name, track = track, bars = bars, hits = hits, notes = notes.map { it.copy(length = minOf(it.length, bars * BAR * STEP - it.tick)) }).also { made += it }
    fun hits(all: List<Strike>) = all.filter { it.tick < 4 * BAR * STEP }.groupBy { it.place to it.tick }.values.map { same -> same.maxBy { it.loud } }
        .sortedWith(compareBy({ it.tick }, { it.place.ordinal })).map { Hit(it.place.ordinal + 1, it.tick, it.loud / 100f) }
    val crash = Strike(Place.Crash, 0, if (style == BeatStyle.Lofi) 26 else 52)
    val drumTrack = 1; val bassTrack = 2; val chordTrack = 3; val leadTrack = 4; val extraTrack = 5
    val pVerse = pattern(drumTrack, "Verse", 4, hits(verse)); val pVerseFill = pattern(drumTrack, "Verse, fill", 4, hits(fill(r, verse)))
    val pHookIn = pattern(drumTrack, "Hook, crash", 4, hits(hook + crash)); val pHook = pattern(drumTrack, "Hook", 4, hits(hook)); val pHookFill = pattern(drumTrack, "Hook, fill", 4, hits(fill(r, hook)))
    val introHats = form.chance(55)
    val pIntro = pattern(drumTrack, "Intro", 4, hits(verse.filter { it.place == Place.Hat || it.place == Place.OpenHat || it.place == Place.Shaker }.let { if (introHats) it else emptyList() } + if (style.halfTime) listOf(Strike(Place.Fx, 2 * BAR * STEP, 30)) else emptyList()))
    val pBass = pattern(bassTrack, "Bass", loop, notes = low)
    val pChords = pattern(chordTrack, "Chords", loop, notes = comp)
    val pTune = pattern(leadTrack, "Melody", loop, notes = tune)
    // The verse leaves room for the words: every other two bars of it.
    val pSparse = pattern(leadTrack, "Melody, thin", loop, notes = tune.filter { it.tick / (2 * BAR * STEP) % 2 == 1 }.map { it.copy(velocity = it.velocity - 10) })
    val pExtra = pattern(extraTrack, "Layer", loop, notes = extra)

    val song = Song(name = r.name, tempoBpm = bpm.toFloat())
    val lanes = HashMap<Int, MutableList<Clip>>()
    fun put(p: Pattern, bar: Int, bars: Int, from: Int = 0) {
        val at = song.barStartFrame(bar)
        lanes.getOrPut(p.track) { mutableListOf() } += Clip(id = ++clips, take = "", srcStart = song.barStartFrame(from), length = song.barStartFrame(bar + bars) - at, start = at, pattern = p.id)
    }
    val verseTune = form.chance(style.let { if (it == BeatStyle.BoomBap) 0 else 65 })
    val dropBass = form.chance(40)
    var bar = 0
    for ((n, s) in sections.withIndex()) {
        when (s.part) {
            Part.Intro -> { put(if (form.chance(60) && style != BeatStyle.BoomBap) pTune else pChords, bar, s.bars, 0); if (form.chance(75) && lanes[chordTrack] == null) put(pChords, bar, s.bars); if (pIntro.hits.isNotEmpty()) put(pIntro, bar, s.bars) }
            Part.Hook -> {
                for (b in 0 until s.bars step 4) put(if (b == 0) pHookIn else if (b + 4 >= s.bars) pHookFill else pHook, bar + b, 4)
                put(pBass, bar, s.bars); put(pChords, bar, s.bars); put(pTune, bar, s.bars); put(pExtra, bar, s.bars)
            }
            Part.Verse -> {
                for (b in 0 until s.bars step 4) put(if (b + 4 >= s.bars) pVerseFill else pVerse, bar + b, 4)
                // The bass may wait two bars, so that it is missed.
                val late = if (dropBass && n > 2) 2 else 0
                put(pBass, bar + late, s.bars - late, late); put(pChords, bar, s.bars)
                if (verseTune) put(pSparse, bar, s.bars)
            }
            Part.Outro -> { put(pTune, bar, s.bars); put(pChords, bar, s.bars) }
        }
        bar += s.bars
    }
    fun played(id: Int, sound: String, layer: BeatLayer, part: MixRole) = Track(id = id, name = sound, kind = TRACK_INSTRUMENT, sound = soundOf(sound), gain = if (style != BeatStyle.BoomBap) 0.7f else when (layer) { BeatLayer.Bass -> 0.8f; BeatLayer.Chords -> if (sound == "Real piano" || sound == "Jazz guitar") 0.95f else 0.76f; BeatLayer.Melody -> 0.78f; else -> 0.52f }, clips = lanes[id].orEmpty(),
        effects = effectsFor(style, layer, bpm), inputDevice = InputDevice.None, inputMode = INPUT_NONE, part = part)
    val tracks = listOf(
        Track(id = drumTrack, name = "Drums", kind = TRACK_BEAT, samples = pads, gain = if (style == BeatStyle.BoomBap) 0.9f else 0.8f, clips = lanes[drumTrack].orEmpty(), effects = effectsFor(style, BeatLayer.Drums, bpm), inputDevice = InputDevice.None, inputMode = INPUT_NONE, part = MixRole.Drums),
        played(bassTrack, bassSound, BeatLayer.Bass, MixRole.Bass), played(chordTrack, chordSound, BeatLayer.Chords, MixRole.Melody),
        played(leadTrack, leadSound, BeatLayer.Melody, MixRole.Melody), played(extraTrack, extraSound, BeatLayer.Form, MixRole.Sounds),
    )
    val full = song.copy(tracks = tracks, patterns = made.filter { it.hits.isNotEmpty() || it.notes.isNotEmpty() }, nextTrackId = 6, nextClipId = clips + 1, nextPatternId = patterns + 1, nextSampleId = pads.size + 1)
    return MadeBeat(full, r, key.name, chordNames(chords, key),
        plain.zipWithNext { a, b -> "${b.pitch - a.pitch}:${(b.tick - a.tick) / STEP}" }.joinToString(" "),
        sections.mapIndexed { i, s -> BeatSection(s.part.name, sections.take(i).sumOf { it.bars }, s.bars) })
}

internal fun chordNames(chords: List<Chord>, key: Key): String =
    chords.joinToString(" ") { c -> NOTE_NAMES[(c.root + key.root) % 12] + (if ((c.pcs[1] - c.root).mod(12) == 3) "m" else "") + (if (c.pcs.size > 3) "7" else "") }

/** The stretch [from] here to [bars] later as a song of its own. */
fun Song.cutOut(from: Int, bars: Int): Song {
    val a = barStartFrame(from); val b = barStartFrame(from + bars)
    return copy(tracks = tracks.map { t -> t.copy(clips = t.clips.filter { it.start >= a && it.end <= b }.map { it.copy(start = it.start - a) }) })
}
