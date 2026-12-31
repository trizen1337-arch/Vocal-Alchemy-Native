package org.paw.app.model

import kotlin.math.abs
import kotlin.math.roundToInt

// A whole beat from one number. Nothing here was learned from songs: it goes by
// dice and a few rules for each style. What comes out is an ordinary song, with
// tracks, patterns, hits and notes that can be edited like any others.
//
// Here are the recipe, the dice, harmony, time, and the drums and basses that
// boom bap and lo-fi share. StudioMaker.kt makes trap, drill, lo-fi and boom
// bap of it, BandMaker.kt R&B, rock, metal and country.
//
// Behind "Make a beat": BeatRoom.kt mixes and plays it, ui/BeatPage.kt shows it.

/** @param tempo quarter notes a minute
 *  @param swing where the second of two sixteenths falls, in percent: 50 is straight */
enum class BeatStyle(val title: String, val tempo: IntRange, val swing: IntRange, val kit: String, val mix: MixStyle) {
    Trap("Trap", 128..152, 50..50, "trap-2", MixStyle.Trap),
    BoomBap("Boom bap", 84..96, 57..64, "boom-bap-2", MixStyle.BoomBap),
    Drill("Drill", 138..146, 50..50, "drill-2", MixStyle.Trap),
    Lofi("Lo-fi", 70..86, 56..64, "lofi-2", MixStyle.Lofi),
    // A recipe is counted by its style's place here: new ones go to the end.
    RnB("R&B", 62..84, 50..50, "rnb-1", MixStyle.RnB),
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

const val HUMAN_BODY_KIT = "human-body-1"
const val BEATBOX_KIT = "beatbox-1"
fun isHumanPercussionKit(id: String?): Boolean = id == HUMAN_BODY_KIT || id == BEATBOX_KIT

enum class BeatLength { Short, Full, /* only engine 2: */ Loop, Long }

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
    /** 1 is everything in this file and never changes again. 2 is Composer.kt, which goes by what follows (docs/beat-maker-v2.md). */
    val engine: Int = 1, val shape: Shape = Shape(), val kept: Map<BeatNode, Roll> = emptyMap(), val locks: Set<BeatLayer> = emptySet(),
    /** Explicit engine-2 palette; absent from existing recipes. */
    val drumKit: String? = null,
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

internal fun scramble(x: Int): Int {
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
    /** For weights that are too many for an Int: 62 even bits, so that what is left over of them is nothing to hear. */
    fun ofLong(n: Long): Long = (((next() ushr 1).toLong() shl 31) or (next() ushr 1).toLong()) % n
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

// ---- time ----

private const val STEP = TICKS_PER_QUARTER / 4
private const val BAR = 16

/** So many sixteenths in ticks. A browser counts in finer fractions than a phone does: the crumb keeps both on the same tick. */
internal fun ticks(sixteenths: Float): Int = (sixteenths * STEP + 0.01f).toInt()

/**
 * How a drummer leaned on each sixteenth of a bar: [early] and late in ticks, and
 * how hard the hat was hit, in percent. Medians over whole hip-hop performances in
 * the Groove MIDI Dataset by Google's Magenta (CC BY 4.0), named by [from]. Only
 * the lean is taken, none of what was played.
 */
internal class Hand(val from: String, val snare: Int, val early: List<Int>, val hat: List<Int>)

private val HANDS = listOf(
    Hand("drummer8/session1/5", 5, listOf(-13, -3, 2, 5, -8, 12, 11, 5, 0, -8, 6, 5, -12, 2, 6, 5), listOf(65, 35, 100, 83, 61, 42, 100, 83, 54, 46, 100, 83, 60, 36, 100, 83)),
    Hand("drummer7/session2/87", 4, listOf(2, 0, 0, 0, 8, -8, 2, -4, -6, -6, 0, -2, 8, -5, -3, -4), listOf(82, 38, 68, 39, 100, 33, 100, 43, 92, 41, 94, 37, 96, 37, 98, 39)),
    Hand("drummer7/session3/92", 4, listOf(6, -4, 8, 0, 8, -4, -2, -4, 4, 2, 12, 2, 16, 4, -6, -10), listOf(100, 36, 98, 39, 100, 38, 100, 35, 100, 40, 100, 41, 100, 43, 100, 39)),
    Hand("drummer7/session3/24", 5, listOf(-4, 0, 6, 8, 18, 1, 0, -4, -2, -4, -2, 2, 4, 11, 0, 0), listOf(89, 29, 72, 31, 100, 30, 95, 28, 93, 28, 86, 28, 88, 33, 97, 31)),
    Hand("drummer1/eval_session/6", -2, listOf(7, -14, -6, -7, 7, 1, 9, 9, 8, 10, -3, -4, 2, 8, 8, 2), listOf(87, 39, 100, 33, 98, 40, 96, 40, 96, 34, 87, 39, 85, 45, 78, 33)),
    Hand("drummer8/session2/9", -4, listOf(-4, 0, 2, 0, -4, 0, 0, 0, 4, 0, 4, 0, 1, 0, 6, 0), listOf(87, 50, 59, 50, 91, 50, 70, 50, 88, 50, 41, 50, 100, 50, 59, 50)),
)

/** How the grid is played. */
internal class Feel(val swing: Int, val loose: Int, val snareLate: Int, val hand: Hand?, private val r: BeatRecipe) {
    fun tick(step: Int): Int = step * STEP + if (step % 2 != 0) (swing - 50) * STEP * 2 / 100 else 0
    /** A little off, as a hand is; the same every time the pattern comes round. */
    fun off(what: String, step: Int): Int = if (loose == 0) 0 else (hand?.let { if (what == Place.Hat.name) it.early[step % BAR] else if (what == Place.Snare.name) it.snare else 0 } ?: 0) + Dice(scramble(r.seed xor what.length * 977 + step * 31)).of(if (hand == null) -loose..loose else -loose / 2..loose / 2)
}

internal fun feelOf(r: BeatRecipe, whole: Dice) = Feel(whole.of(r.style.swing), loose = when (r.style) { BeatStyle.BoomBap -> 5; BeatStyle.Lofi -> 9; else -> 0 }, snareLate = when (r.style) { BeatStyle.Lofi -> 18; BeatStyle.BoomBap -> 8; else -> 0 },
    hand = whole.pick(HANDS).takeIf { r.drummer && !r.style.halfTime }, r)

internal fun Feel.swung(notes: List<Note>, what: String): List<Note> = notes.map { n ->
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

internal fun kicks(r: BeatRecipe, loop: Int): List<Int> {
    if (r.style == BeatStyle.BoomBap) return nods(r, loop)
    val d = r.dice(BeatLayer.Drums, "kick", big = true)
    // Step: how likely, in percent.
    val odds = mapOf(0 to 100, 6 to 18, 7 to 34, 8 to 20, 10 to 58, 14 to 12, 15 to 10)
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

/** Four bars of drums, for boom bap and lo-fi. [full]: the hook's, with everything in it. */
internal fun drums(r: BeatRecipe, feel: Feel, kick: List<Int>, full: Boolean): List<Strike> {
    val out = ArrayList<Strike>()
    fun hit(p: Place, step: Int, loud: Int, more: Int = 0) { out += Strike(p, (feel.tick(step) + more + feel.off(p.name, step)).coerceAtLeast(0), loud.coerceIn(8, 100)) }
    val boom = r.style == BeatStyle.BoomBap
    val big = r.dice(BeatLayer.Drums, "kit", big = true)
    val clap = big.chance(if (boom) 12 else 25)
    val soft = !boom && big.chance(45)  // a stick on the rim for a snare
    val lead = r.dice(BeatLayer.Drums, "ghosts")
    for (s in kick) {
        // A kick right before another one is the run-up to it.
        val runUp = boom && s % 2 != 0 && s + 1 in kick
        hit(Place.Kick, s, if (runUp) 66 - lead.of(8) else if (s % BAR == 0) 100 else if (boom) 96 - lead.of(6) else 90 - lead.of(10))
    }
    for (bar in 0 until 4) {
        for (s in listOf(4, 12)) {
            val at = bar * BAR + s
            hit(if (soft) Place.Snare2 else Place.Snare, at, if (boom) 100 else 96, feel.snareLate)
            if (clap && full) hit(Place.Clap, at, 82, feel.snareLate)
        }
        val g = r.dice(BeatLayer.Drums, "ghost $bar")
        // Hardly there, and missed when they are gone. Not on top of a kick.
        if (boom) { for (s in listOf(7, 9, 15)) if (g.chance(if (bar % 2 == 1) 42 else 26) && bar * BAR + s !in kick) hit(Place.Snare2, bar * BAR + s, 20 + g.of(14)) }
        else if (g.chance(25)) hit(Place.Rim, bar * BAR + g.pick(listOf(7, 11, 15)), 26)
    }
    hats(r, feel, full, ::hit)
    // One more voice, spread evenly and turned to where it isn't in the way.
    val perc = r.dice(BeatLayer.Drums, "perc", big = true)
    if (perc.chance(if (boom) (if (full) 45 else 0) else if (full) 75 else 40)) {
        val what = if (boom) perc.pick(Place.Shaker to 5, Place.Snap to 4, Place.Perc to 2) else perc.pick(Place.Perc to 3, Place.Rim to 3, Place.Snap to 2, Place.Shaker to 4)
        val steps = if (what == Place.Shaker) listOf(2, 6, 10, 14) else if (boom && what == Place.Snap) listOf(4, 12) else euclid(perc.pick(listOf(3, 3, 5)), BAR, perc.pick(listOf(2, 3, 6, 7)))
        for (bar in 0 until 4) for (s in steps) if (s % 8 != 0 && (what == Place.Shaker || (boom && what == Place.Snap) || bar % 2 == 1 || !perc.chance(40))) hit(what, bar * BAR + s, if (what == Place.Shaker) 40 else 46 + perc.of(14))
    }
    return out
}

private fun hats(r: BeatRecipe, feel: Feel, full: Boolean, hit: (Place, Int, Int, Int) -> Unit) {
    val big = r.dice(BeatLayer.Drums, "hats", big = true)
    val open = big.pick(listOf(2, 6, 10, 14, 14))
    for (bar in 0 until 4) {
        val d = r.dice(BeatLayer.Drums, "hats $bar${if (full) "" else " verse"}")
        val steps = (0 until BAR step 2) + listOf(3, 7, 11, 15).filter { d.chance(16) }
        val openHere = if (full || bar % 2 == 1) open else -1
        for (s in steps) {
            if (s == openHere) continue
            if (d.chance(if (r.style == BeatStyle.BoomBap) 0 else 5)) continue
            val accent = feel.hand?.let { 28 + it.hat[s] * 52 / 100 } ?: if (s % 4 == 0) 78 else if (s % 2 == 0) 62 else 46
            hit(Place.Hat, bar * BAR + s, accent + d.of(10) - 5 - if (r.style == BeatStyle.Lofi) 18 else 0, 0)
        }
        if (openHere >= 0) hit(Place.OpenHat, bar * BAR + openHere, if (r.style == BeatStyle.Lofi) 34 else 58, 0)
    }
}

// ---- bass ----

internal fun bass(r: BeatRecipe, key: Key, chords: List<Chord>, slot: Int, kick: List<Int>, bars: Int, feel: Feel): List<Note> {
    val out = ArrayList<Note>()
    val steps = bars * BAR
    // Low enough to be felt and high enough for a phone to play: F1 to E2.
    fun low(pc: Int) = 29 + (pc + key.root - 29).mod(12)
    val on = (0 until steps).filter { it % (4 * BAR) in kick }.toMutableList()
    val big = r.dice(BeatLayer.Bass, "line", big = true)
    val walks = big.chance(65)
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
            d.chance(14) -> root + 12
            d.chance(12) -> low(chord.pcs[2 % chord.pcs.size]).let { if (it < root) it + 12 else it }
            else -> root
        }
        out += Note(feel.tick(s), ((next - s).coerceAtMost(5) * STEP - STEP / 8), pitch, if (s % slot == 0) 112 else 98 + d.of(10))
    }
    return out
}

// ---- chords ----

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
internal fun under(r: BeatRecipe, key: Key, chords: List<Chord>, bars: Int, sound: String): List<Note> {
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
internal fun chops(r: BeatRecipe, key: Key, chords: List<Chord>, bars: Int): List<Note> {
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

/** In the order they are in the starter font (tools/starter_sounds.py, then tools/recorded_sounds.py, then tools/studio_sounds.py, then tools/live_sounds.py). */
internal val STARTER_ORDER = ("Piano|Soft keys|808|808 hard|Sub bass|Pluck|Nylon guitar|Bells|Music box|Strings|Choir pad|Brass|Organ|Lead|Flute|Dusty piano|Electric keys|Clav|" +
    "Harpsichord|Church organ|Marimba|Vibes|Kalimba|Glockenspiel|Steel drum|Upright bass|Finger bass|Synth bass|Reese bass|Steel guitar|Clean guitar|Muted guitar|Harp|Koto|Sitar|" +
    "Violin|Cello|Pizzicato|Short strings|Tremolo strings|Voices ooh|Trumpet|Low brass|Clarinet|Pan flute|Whistle lead|Square lead|Saw lead|Super saw|Synth brass|Warm pad|Glass pad|Dark pad|Sweep pad|" +
    "Real piano|Rhodes|Double bass|Soul strings|Horn section|Alto sax|Muted trumpet|Jazz guitar|" +
    "Electric guitar|Palm mute|Acoustic guitar|Electric bass|Fiddle|Pedal steel|Steel bend|Slide bass|" +
    "Slide 808|Slide 808 dirty|Round bass|Grand piano|Felt piano|FM keys|Vibraphone|Night bells|Thumb piano|Concert harp|Analog pluck|Real flute|Ocarina|Spiccato|Plucked strings|Brass hits|Night pad|Dark choir|Vinyl|" +
    "Live acoustic|Live electric|Live fiddle|Banjo|Live steel").split('|')

internal fun soundOf(name: String) = Sound("starter-1", 0, STARTER_ORDER.indexOf(name).also { check(it >= 0) { name } }, name)

// ---- the whole thing ----

/** A stretch of a beat: what it is, the bar it starts in and how many it has. */
data class BeatSection(val name: String, val bar: Int, val bars: Int)

/**
 * What there is to say about a beat of engine 2. @param said what was put right or lent @param cents how far the tuning of a sky recipe lies from
 * the keys that are played: nothing of it is heard @param crowd how much stands where a voice would, in the verses, 0..100: an estimate
 */
data class BeatAbout(val said: List<String>, val scale: Scale, val cents: List<Pair<String, Int>>, val crowd: Int?)

/** What a beat turned out as, for a name, a tag and a check. */
data class MadeBeat(
    val song: Song, val recipe: BeatRecipe, val key: String, val chords: String, /** The tune as steps and rhythm, for telling two apart. */ val print: String,
    val sections: List<BeatSection> = emptyList(), /** Engine 2 only. */ val about: BeatAbout? = null,
) {
    /** What is heard first. */
    val hook: BeatSection get() = sections.first { it.name == "Hook" }

    /** Eight bars with every track in them, for a mix to go by: the last hook, which has the most in it. What only plays
     *  elsewhere, as the loop from far away in the intro does, is laid over it: nobody hears this, but every track gets its level. */
    fun forMixing(): Song {
        val bars = 8; val end = song.barStartFrame(bars)
        val cut = song.cutOut(sections.last { it.name == "Hook" }.bar, bars)
        return cut.copy(tracks = cut.tracks.map { t ->
            if (t.clips.isNotEmpty()) t else song.track(t.id)!!.clips.let { all -> val from = all.minOf { it.start }; t.copy(clips = all.map { it.copy(start = it.start - from) }.filter { it.start < end }.map { it.copy(length = minOf(it.length, end - it.start)) }) }
        })
    }

    /** Everything that was decided, in whole numbers. Two beats with the same
     *  one are the same beat, whatever made them: a phone, a browser or a test. */
    fun fingerprint(): String {
        var h = 0
        fun add(n: Int) { h = scramble(h xor n) + 1 }
        fun add(s: String) { for (c in s) add(c.code); add(-1) }
        // A browser and a phone don't agree about what lies exactly between two numbers: the crumb decides.
        fun Float.whole() = (this * 10 + 0.01f).roundToInt()
        add(song.tempoBpm.whole())
        for (p in song.patterns) {
            add(p.name); add(p.track); add(p.bars)
            for (x in p.hits) { add(x.sample); add(x.tick); add((x.velocity * 100).roundToInt()) }
            for (n in p.notes) { add(n.tick); add(n.length); add(n.pitch); add(n.velocity) }
        }
        for (t in song.tracks) {
            add(t.name); add(t.sound?.program ?: -1); add((t.gain * 100 + 0.01f).roundToInt()); add(t.part?.ordinal ?: -1)
            for (c in t.clips) { add(c.pattern ?: -1); add((c.start / 16).toInt()); add((c.length / 16).toInt()); add((c.srcStart / 16).toInt()) }
            for (e in t.effects) { add(e.pluginId); e.values.forEach { add(it.whole()) } }
            for (s in t.samples) add(s.take)
        }
        return "$key, ${song.tempoBpm.roundToInt()}, ${song.patterns.sumOf { it.hits.size }} hits, ${song.patterns.sumOf { it.notes.size }} notes, ${h.toUInt()}"
    }
}

fun makeBeat(r: BeatRecipe, kitOf: (String) -> Kit?): MadeBeat {
    require(r.drumKit == null || (r.engine == 2 && isHumanPercussionKit(r.drumKit))) { "Unknown drum palette" }
    val chosen: (String) -> Kit? = if (r.drumKit == null) kitOf else {
        val selected = kitOf(r.drumKit) ?: error("No kit ${r.drumKit}")
        val use: (String) -> Kit? = { selected }
        use
    }
    return if (r.engine == 2) compose(r, chosen) else if (r.style.band) makeBand(r, kitOf) else makeStudio(r, kitOf)
}

internal fun chordNames(chords: List<Chord>, key: Key): String =
    chords.joinToString(" ") { c -> NOTE_NAMES[(c.root + key.root) % 12] + (if ((c.pcs[1] - c.root).mod(12) == 3) "m" else "") + (if (c.pcs.size > 3) (if ((c.pcs[3] - c.root).mod(12) == 11) "maj7" else "7") else "") }

/** The stretch [from] here to [bars] later as a song of its own. */
fun Song.cutOut(from: Int, bars: Int): Song {
    val a = barStartFrame(from); val b = barStartFrame(from + bars)
    return copy(tracks = tracks.map { t -> t.copy(clips = t.clips.filter { it.start >= a && it.end <= b }.map { it.copy(start = it.start - a) }) })
}
