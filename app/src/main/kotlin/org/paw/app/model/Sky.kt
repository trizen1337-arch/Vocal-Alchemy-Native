package org.paw.app.model

import kotlin.math.abs
import kotlin.math.log2

// Harmonic Intelligence: numbers from somewhere else, bound to what a beat is
// told. Off unless somebody turns it on, and never a promise that a beat is
// better for it. Every number here says where it is from and how sure that is.
// Phases are fractions of whole numbers, worked out fresh for every step:
// nothing is added up, so nothing drifts (docs/beat-maker-v2.md, 4).

/** How far a claim can be leaned on. */
enum class Proof(val title: String) { Arithmetic("Arithmetic"), Measured("Measured"), Tradition("From a tradition"), Guess("An experiment") }

enum class SkySource(val title: String) { Proportion("Proportions"), Astronomy("Measured in the sky"), Tradition("Traditions"), Shape("Shapes and cycles"), Hybrid("Mixed") }

/** What a relationship can lean on. */
enum class SkyTarget(val title: String) { Rhythm("rhythm"), Harmony("chords"), Melody("tune"), Tuning("tuning"), Phrases("phrase lengths"), Form("arrangement"), Modulation("movement"), Interplay("who plays when"), Expression("touch") }

/** What is done to the numbers on their way there. */
enum class SkyTurn { /** cycles as steps that are hit */ Cycles, /** a ratio as the nearest note */ Notes, /** a row of sizes as ups and downs */ Contour, /** where in the whole something stands */ Place, /** a slow wave */ Wave, /** meetings of two cycles */ Meetings, /** the scale and its ways */ Grammar }

/** A fraction in its lowest terms. Small enough that products of two of them with a step fit a Long many times over. */
data class Ratio(val num: Long, val den: Long) {
    init { require(num in 1 until LIMIT && den in 1 until LIMIT) { "$num/$den" } }
    operator fun times(o: Ratio) = ratio(num * o.num, den * o.den)
    operator fun div(o: Ratio) = ratio(num * o.den, den * o.num)
    /** Into one octave: 1 to 2. */
    fun folded(): Ratio { var a = num; var b = den; while (a >= 2 * b) b *= 2; while (a < b) a *= 2; return ratio(a, b) }
    /** For showing and for the nearest key; no decision about time hangs on it. */
    val cents: Double get() = 1200 * log2(num.toDouble() / den)
    override fun toString() = "$num:$den"
    companion object { const val LIMIT = 1L shl 20 }
}
private fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
fun ratio(num: Long, den: Long): Ratio { val g = gcd(num, den); return Ratio(num / g, den / g) }

/** Something that comes round every [period] steps. A frequency is the other way up, and has to be turned to get in here. */
data class Cycle(val period: Ratio) {
    /** Where it stands at step [n], as a fraction of a turn: [first] of [second]. Exact. */
    fun at(n: Long): Pair<Long, Long> { require(n in 0 until (1L shl 20)); return n * period.den % period.num to period.num }
    /** How many turns are over by step [n]. */
    fun turns(n: Long): Long { require(n in 0 until (1L shl 20)); return n * period.den / period.num }
    /** The first step at or after each beginning of a turn. */
    fun hits(steps: Int): List<Int> = generateSequence(0L) { it + 1 }.map { k -> ((k * period.num + period.den - 1) / period.den).toInt() }.takeWhile { it < steps }.distinct().toList()
    companion object { fun ofFrequency(perStep: Ratio) = Cycle(ratio(perStep.den, perStep.num)) }
}

/** When two cycles stand at the same place: every synodic period once, each counted at the first step not before it. */
fun meetings(a: Cycle, b: Cycle, steps: Int): List<Int> {
    // 1/s = |1/a - 1/b|
    val n = abs(a.period.den * b.period.num - b.period.den * a.period.num)
    if (n == 0L) return if (steps > 0) listOf(0) else emptyList()
    val num = a.period.num * b.period.num  // below 2^40, and the count of meetings below 2^20
    return generateSequence(0L) { it + 1 }.map { k -> require(k < Ratio.LIMIT); (k * num + n - 1) / n }.takeWhile { it < steps }.map { it.toInt() }.distinct().toList()
}

/** A row of numbers, where it is from, and how sure that is. */
class Relationship(val title: String, val source: SkySource, val proof: Proof, /** The numbers: ratios of pitch, or of frequency. */ val ratios: List<Ratio>, val from: String)

private fun r(vararg p: Pair<Int, Int>) = p.map { ratio(it.first.toLong(), it.second.toLong()) }

object Relationships {
    val overtones = Relationship("Overtones 1 to 8", SkySource.Proportion, Proof.Arithmetic, r(1 to 1, 2 to 1, 3 to 1, 4 to 1, 5 to 1, 6 to 1, 7 to 1, 8 to 1), "Whole multiples of one frequency")
    val just = Relationship("Just thirds and fifths", SkySource.Proportion, Proof.Arithmetic, r(1 to 1, 5 to 4, 3 to 2, 6 to 5, 4 to 3, 5 to 3), "Ratios of 2, 3 and 5")
    val fifths = Relationship("Pythagorean fifths", SkySource.Proportion, Proof.Arithmetic, r(1 to 1, 3 to 2, 9 to 8, 27 to 16, 81 to 64), "3:2 taken again and again, folded into one octave")
    val plato = Relationship("Plato's 1 2 3 4 8 9 27", SkySource.Tradition, Proof.Tradition, r(1 to 1, 2 to 1, 3 to 1, 4 to 1, 8 to 1, 9 to 1, 27 to 1), "Timaeus 35b, about 360 BC: a row of numbers for the world soul, not a measurement")
    /** Rounds of a planet while the slowest makes two. */
    val trappist = Relationship("TRAPPIST-1", SkySource.Astronomy, Proof.Measured, r(24 to 2, 15 to 2, 9 to 2, 6 to 2, 4 to 2, 3 to 2, 2 to 2), "Periods 1.510826 to 18.772866 days, Agol et al. 2021 (Planet. Sci. J. 2, 1). The whole numbers are near, not exact: 60 cents over the whole chain")
    val hd110067 = Relationship("HD 110067", SkySource.Astronomy, Proof.Measured, r(54 to 9, 36 to 9, 24 to 9, 16 to 9, 12 to 9, 9 to 9), "Periods 9.114 to 54.770 days, Luque et al. 2023 (Nature 623). Within 3 cents of 54:36:24:16:12:9")
    val kepler223 = Relationship("Kepler-223", SkySource.Astronomy, Proof.Measured, r(8 to 3, 6 to 3, 4 to 3, 3 to 3), "Four planets at 8:6:4:3, Mills et al. 2016 (Nature 533)")
    /** Fastest over slowest, seen from the sun: ((1+e)/(1-e))^2 as small fractions. */
    val kepler = Relationship("Planets' fast and slow", SkySource.Astronomy, Proof.Measured, r(76 to 33, 37 to 36, 31 to 29, 16 to 11, 45 to 37, 16 to 13), "Speed at the near over the far end of the orbits of Mercury to Saturn, squared (1+e)/(1-e), for eccentricities 0.2056, 0.0068, 0.0167, 0.0935, 0.0487 and 0.0520 (NASA planetary fact sheet). That these are songs is Kepler's reading, Harmonices Mundi, 1619")
    /** Days of each kind of month, against the Moon's round by the stars. */
    val moon = Relationship("The Moon's months", SkySource.Astronomy, Proof.Measured, r(254 to 235, 235 to 235, 269 to 251), "29.530589 days from new to new, 27.321661 by the stars, 27.554550 from near to near; 254 star months to 235 new moons is the cycle of Meton")
    val golden = Relationship("Golden section", SkySource.Shape, Proof.Arithmetic, r(1 to 1, 2 to 1, 3 to 2, 5 to 3, 8 to 5, 13 to 8), "Neighbours in the row 1 1 2 3 5 8 13. That it pleases more than other cuts isn't shown")
    val nested = Relationship("Wheels within wheels", SkySource.Shape, Proof.Arithmetic, r(1 to 1, 3 to 4, 5 to 8, 7 to 16), "3 over 4, 5 over 8 and 7 over 16 at once")
    val yaman = Relationship("Yaman", SkySource.Tradition, Proof.Tradition, r(1 to 1, 9 to 8, 5 to 4, 45 to 32, 3 to 2, 5 to 3, 15 to 8), "An evening raga of Hindustani music, by its commonly taught way up and down over a drone. A sketch: nobody who plays it has looked at this yet")
}

/** One line of the table: source, target, turn, and how much of what is asked for it gets, 0..100. */
class Binding(val what: Relationship, val target: SkyTarget, val turn: SkyTurn, val share: Int = 100)

/** Ready tables. New ones go to the end. */
enum class SkyRecipe(val title: String, val line: String, val scale: Scale? = null, internal val bindings: List<Binding>) {
    Overtones("Overtones", "Chords and tune lean on the first eight overtones", null, with(Relationships) { listOf(Binding(overtones, SkyTarget.Harmony, SkyTurn.Notes), Binding(overtones, SkyTarget.Melody, SkyTurn.Contour, 60), Binding(just, SkyTarget.Tuning, SkyTurn.Notes)) }),
    Fifths("Chain of fifths", "Roots go round by fifths", null, with(Relationships) { listOf(Binding(fifths, SkyTarget.Harmony, SkyTurn.Notes), Binding(plato, SkyTarget.Melody, SkyTurn.Contour, 50), Binding(fifths, SkyTarget.Tuning, SkyTurn.Notes)) }),
    Trappist("TRAPPIST-1", "Seven planets' rounds as cross-rhythms", null, with(Relationships) { listOf(Binding(trappist, SkyTarget.Rhythm, SkyTurn.Cycles), Binding(trappist, SkyTarget.Interplay, SkyTurn.Meetings), Binding(trappist, SkyTarget.Tuning, SkyTurn.Notes)) }),
    Sextet("HD 110067", "Six planets in step: 3 over 2, again and again", null, with(Relationships) { listOf(Binding(hd110067, SkyTarget.Rhythm, SkyTurn.Cycles), Binding(hd110067, SkyTarget.Harmony, SkyTurn.Notes, 60), Binding(hd110067, SkyTarget.Phrases, SkyTurn.Place)) }),
    Orbits("Planets' speeds", "Touch and tune swell as planets do near the sun", null, with(Relationships) { listOf(Binding(kepler, SkyTarget.Expression, SkyTurn.Wave), Binding(kepler, SkyTarget.Melody, SkyTurn.Contour), Binding(kepler223, SkyTarget.Rhythm, SkyTurn.Cycles, 50)) }),
    Moon("Moon", "Slow waves that meet and part", null, with(Relationships) { listOf(Binding(moon, SkyTarget.Modulation, SkyTurn.Wave), Binding(moon, SkyTarget.Interplay, SkyTurn.Meetings), Binding(moon, SkyTarget.Expression, SkyTurn.Wave, 70)) }),
    Golden("Golden section", "The peak stands at 0.618 of the way", null, with(Relationships) { listOf(Binding(golden, SkyTarget.Form, SkyTurn.Place), Binding(golden, SkyTarget.Melody, SkyTurn.Contour, 40), Binding(nested, SkyTarget.Rhythm, SkyTurn.Cycles, 60)) }),
    Evening("Yaman", "One drone, and a tune with a way up and a way down", Scale.Yaman, with(Relationships) { listOf(Binding(yaman, SkyTarget.Harmony, SkyTurn.Grammar), Binding(yaman, SkyTarget.Melody, SkyTurn.Grammar), Binding(yaman, SkyTarget.Tuning, SkyTurn.Notes)) }),
    Omega("OMEGA", "Everything at once: an experiment", null, with(Relationships) { listOf(Binding(trappist, SkyTarget.Rhythm, SkyTurn.Cycles, 80), Binding(fifths, SkyTarget.Harmony, SkyTurn.Notes, 60), Binding(kepler, SkyTarget.Melody, SkyTurn.Contour, 70), Binding(golden, SkyTarget.Form, SkyTurn.Place), Binding(moon, SkyTarget.Expression, SkyTurn.Wave, 80), Binding(moon, SkyTarget.Interplay, SkyTurn.Meetings, 60), Binding(just, SkyTarget.Tuning, SkyTurn.Notes)) });

    /** What it rests on, for somebody who wants to know. */
    val about: List<String> get() = bindings.map { it.what }.distinct().map { "${it.title}: ${it.proof.title.lowercase()}. ${it.from}." }
}

/** @param influence 0..100; 0 is the beat as it would be without it, to the last note */
data class Sky(val recipe: SkyRecipe, val influence: Int = 60)

/** The binding for [t] when the dice let it through: its share of the influence. */
internal fun Sky?.on(t: SkyTarget, d: Dice): Binding? = this?.recipe?.bindings?.firstOrNull { it.target == t }?.takeIf { d.chance(influence * it.share / 100) }

/** The step of [scale] nearest to a ratio, and how many cents off the key that is. */
internal fun nearest(x: Ratio, scale: List<Int>): Pair<Int, Int> {
    val c = x.folded().cents
    val at = scale.indices.minBy { i -> abs(c - scale[i] * 100).let { minOf(it, 1200 - it) } }
    val off = c - scale[at] * 100
    return at to kotlin.math.floor((if (off > 600) off - 1200 else off) + 0.5).toInt()
}

/** Cycles on the grid: how often each of [ratios] comes in [steps], the ones that say something in it. */
internal fun Relationship.cycles(steps: Int): List<Cycle> {
    val slow = ratios.minBy { it.num * 1_000_000 / it.den }
    return ratios.map { it / slow }.distinct().mapNotNull { f -> // f rounds while the slowest makes one, and the slowest takes all of [steps]
        val period = ratio(steps * f.den, f.num); if (period.num >= 2 * period.den && f.num * 2 >= f.den * 3) Cycle(period) else null }
}

/** One period of a rounded sine, sixteen places, -100..100. */
private val WAVE = listOf(0, 38, 71, 92, 100, 92, 71, 38, 0, -38, -71, -92, -100, -92, -71, -38)
internal fun Cycle.wave(step: Int): Int { val (a, b) = at(step.toLong()); return WAVE[(a * 16 / b).toInt()] }
