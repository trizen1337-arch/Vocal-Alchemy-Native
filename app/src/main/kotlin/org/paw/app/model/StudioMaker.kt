package org.paw.app.model

import kotlin.math.abs

// Beats that are made at a desk: trap, drill, lo-fi and boom bap. The same dice
// and recipes as BeatMaker.kt. What is new here is that a beat goes somewhere:
// it begins from far away, the drums drop out before a hook, the second hook
// has more in it than the first, and the second half of a verse isn't the first
// one again. And that the 808 slides, by notes that overlap (Instrument.cpp).

private const val S = TICKS_PER_QUARTER / 4
private const val B = 16
private const val LOOP = 8  // bars of music before it comes round

/** Where in a beat something plays. What has nothing for [Lift] plays its hook there, and its verse in [Later]. */
internal enum class Scene { Intro, Hook, /** A hook that isn't the first. */ Lift, Verse, /** The second half of a verse. */ Later, Outro }

/** One track of a beat: what it plays in each scene, eight bars at a time. */
private class Layer(val id: Int, val sound: String, val role: MixRole, val gain: Float, val effects: List<Effect>, val plays: Map<Scene, List<Note>>, val name: String = sound, val pan: Float = 0f) {
    fun at(s: Scene): List<Note>? = plays[s] ?: when (s) { Scene.Lift -> plays[Scene.Hook]; Scene.Later -> plays[Scene.Verse]; else -> null }
}

private class Studio(val chords: List<Chord>, val drums: Map<Scene, List<Strike>>, val layers: List<Layer>, val kit: String, val drumEffects: List<Effect>, val drumGain: Float)

private fun fx(id: String, vararg v: Float) = Effect("builtin:$id", v.toList())
private fun lowCut(hz: Float) = fx("paw_filter", 1f, hz, 0.707f)
private fun highCut(hz: Float) = fx("paw_filter", 0f, hz, 0.707f)
private fun plate(long: Float, mix: Float, top: Float = 6500f) = fx("paw_plate", long, 22f, 280f, top, 100f, mix)
/** In eighths and a half, from side to side. */
private fun echo(bpm: Int, mix: Float, back: Float = 28f, top: Float = 4500f) = fx("paw_delay", (45_000f / bpm).coerceIn(20f, 2000f), back, mix, 320f, top, 70f, 1f)
private fun wide(percent: Float) = fx("paw_width", percent, 0f, 160f)

/** What a recording lacks next to the others at the same key, in how much louder it is asked for (tools/starter_levels.cpp). */
private fun lift(sound: String) = when (sound) { "Thumb piano" -> 1.9f; "Plucked strings", "Brass hits", "Jazz guitar", "Acoustic guitar" -> 1.55f; "Spiccato" -> 1.4f; "Soul strings" -> 1.5f; "Concert harp" -> 1.25f; else -> 1f }

/** Where a sound likes to sing: its middle, as a key. */
internal fun middleOf(sound: String) = when (sound) { "Night bells", "Vibraphone" -> 76; "Real flute" -> 75; "Ocarina" -> 77; "Thumb piano" -> 72; "Acoustic guitar", "Jazz guitar" -> 67; "Alto sax", "Muted trumpet" -> 68; "Soul strings" -> 72; else -> 73 }

// ---- harmony ----

/** One chord for two bars each. */
private val DARK_LOOPS = listOf(listOf(0, 0, 5, 5) to 8, listOf(0, 5, 3, 4) to 7, listOf(0, 0, 5, 4) to 7, listOf(5, 4, 0, 0) to 6, listOf(0, 3, 5, 4) to 6, listOf(0, 5, 0, 4) to 5, listOf(3, 3, 0, 0) to 5,
    listOf(0, 6, 5, 4) to 6, listOf(5, 5, 0, 0) to 5, listOf(5, 6, 0, 0) to 5, listOf(0, 2, 5, 4) to 4, listOf(5, 2, 6, 0) to 4, listOf(0, 0, 3, 5) to 5, listOf(3, 5, 0, 4) to 4)
/** One a bar: what jazz left behind for lo-fi. */
private val SOFT_MINOR = listOf(listOf(3, 6, 2, 5) to 8, listOf(5, 4, 0, 0) to 5, listOf(0, 5, 2, 6) to 6, listOf(3, 4, 0, 0) to 5, listOf(5, 6, 0, 2) to 4, listOf(0, 3, 5, 4) to 5, listOf(5, 3, 0, 4) to 4)
private val SOFT_MAJOR = listOf(listOf(1, 4, 0, 5) to 8, listOf(3, 2, 1, 0) to 7, listOf(0, 5, 1, 4) to 7, listOf(3, 4, 2, 5) to 6, listOf(3, 0, 1, 2) to 4, listOf(0, 2, 3, 4) to 4)

private fun Chord.minorThird() = (pcs[1] - root).mod(12) == 3
/** The chord laid open, for fingers that pick it apart: root, fifth, octave, third, fifth. */
private fun open(c: Chord, key: Key, low: Int): List<Int> { val r = low + (c.root + key.root - low).mod(12); return listOf(r, r + (c.pcs[2] - c.root).mod(12), r + 12, r + 12 + (c.pcs[1] - c.root).mod(12), r + 12 + (c.pcs[2] - c.root).mod(12)) }

// ---- the tune ----

/** Two bars of rhythm for a tune over drums that feel half as fast. Every one has a hole in it: somebody is going to rap here. */
internal val PHRASES2 = listOf(listOf(0, 6, 12, 16, 22), listOf(0, 4, 8, 14, 20), listOf(0, 3, 6, 12, 16, 19, 22), listOf(0, 8, 12, 16, 24), listOf(0, 6, 8, 14, 16, 22), listOf(0, 4, 6, 12, 16), listOf(4, 8, 12, 20, 24), listOf(0, 6, 12, 18, 24), listOf(0, 2, 4, 12, 16, 18, 20),
    listOf(0, 10, 12, 16, 26), listOf(0, 4, 12, 16, 20), listOf(0, 8, 14, 16, 24), listOf(0, 6, 10, 16, 22), listOf(2, 6, 12, 18, 22), listOf(0, 4, 8, 12, 16), listOf(0, 3, 6, 8, 16), listOf(0, 12, 16, 20), listOf(0, 6, 16, 22), listOf(0, 4, 10, 12, 20), listOf(0, 2, 6, 12, 14, 18))
/** Two bars for a guitar that sings over a band. */
internal val RIFFS = listOf(listOf(0, 4, 6, 8, 16, 20, 24), listOf(0, 6, 8, 12, 16, 24), listOf(0, 2, 4, 8, 14, 16, 20, 24), listOf(4, 6, 8, 12, 16, 22, 24), listOf(0, 8, 12, 14, 16, 24), listOf(0, 3, 6, 8, 12, 16, 19, 22), listOf(0, 4, 8, 12, 14, 16), listOf(0, 6, 12, 16, 18, 20, 24), listOf(2, 4, 6, 8, 16, 20, 22), listOf(0, 12, 14, 16, 22, 24), listOf(0, 4, 10, 12, 16, 26), listOf(0, 8, 10, 12, 16, 20, 24, 28))
/** The same for a tune in the time of its drums: each step is worth twice as much there. */
internal val PHRASES1 = listOf(listOf(0, 3, 6, 10), listOf(2, 4, 6, 10, 16), listOf(0, 4, 7, 10, 18), listOf(4, 6, 8, 12), listOf(0, 6, 8, 10, 16, 22), listOf(0, 2, 3, 6, 12), listOf(6, 8, 11, 14, 18), listOf(0, 7, 10, 16), listOf(2, 6, 10, 16, 19), listOf(0, 3, 8, 11, 16), listOf(4, 7, 10, 14, 20), listOf(0, 6, 12, 16, 18))

/** The notes of a chord that don't rub against another one of it: over a major seventh the root isn't where a tune rests. */
private fun calm(c: Chord): List<Int> = c.pcs.filter { p -> c.pcs.none { (p - it).mod(12) in listOf(1, 11) } }.ifEmpty { c.pcs.take(3) }

private class Sung(val step: Int, val long: Int, val at: Int)

/**
 * A tune of eight bars: two bars, the same again with another end, the same from where the third chord wants it, and an
 * answer that comes home. Forty are written and the one that sings best is kept: it moves by steps, comes to rest on the
 * chord, has one highest note, doesn't wander, and leaves air.
 */
internal fun tune(r: BeatRecipe, key: Key, chords: List<Chord>, slot: Int, middle: Int, phrases: List<List<Int>>, long: Int, what: String = "tune"): List<Note> {
    val d = r.dice(BeatLayer.Melody, what, big = true)
    val base = key.root + 12 * ((middle - 4 - key.root) / 12.0).let { kotlin.math.floor(it + 0.5).toInt() }
    /** Over a chord with the leading note in it the tune has it too. */
    fun pitch(at: Int, c: Chord) = base + 12 * at.floorDiv(7) + (if (at.mod(7) == 6 && key.minor && 11 in c.pcs.take(3)) 11 else key.scale[at.mod(7)])
    fun home(at: Int, c: Chord): Int = (0..3).flatMap { listOf(at - it, at + it) }.first { a -> (pitch(a, c) - key.root).mod(12) in calm(c) }
    fun chord(step: Int) = chords[(step / slot) % chords.size]
    fun line(on: List<Int>, from: Int): List<Sung> {
        var at = from; var leapt = 0
        return on.mapIndexed { i, s ->
            if (i > 0) { val by = if (leapt != 0) -leapt * d.pick(1 to 5, 2 to 2) else d.pick(0 to 7, 1 to 22, -1 to 26, 2 to 9, -2 to 11, 4 to 4, 3 to 5, -3 to 3); leapt = if (abs(by) > 2) by / abs(by) else 0; at = (at + by).coerceIn(-4, 9) }
            Sung(s, ((on.getOrNull(i + 1) ?: 32) - s).coerceAtMost(long), at)
        }
    }
    fun one(): List<Sung> {
        val a = line(d.pick(phrases), d.pick(0 to 3, 2 to 4, 4 to 6, 7 to 2)); val b = line(d.pick(phrases), a.last().at + d.of(3) - 1)
        val other = a.dropLast(1) + a.last().let { Sung(it.step, it.long, it.at + d.pick(listOf(-1, 1, 2, -2))) }
        val up = d.pick(0 to 5, 1 to 2, -1 to 3, 2 to 1, -2 to 1)
        val plan = d.pick(listOf(listOf(a, other, a.map { Sung(it.step, it.long, it.at + up) }, b), listOf(a, b, a, other), listOf(a, other, a, b), listOf(a, b, a, b)))
        val all = plan.flatMapIndexed { i, p -> p.map { Sung(it.step + 32 * i, it.long, it.at) } }
        // What is long or stands on the beat rests on the chord.
        return all.mapIndexed { i, n -> if (n.long >= 4 || n.step % 16 == 0 || i == all.lastIndex) Sung(n.step, n.long, home(n.at, chord(n.step))) else n }
    }
    fun good(t: List<Sung>): Int {
        val at = t.map { it.at }; val by = at.zipWithNext { a, b -> b - a }; var n = 0
        n -= abs(at.max() - at.min() - 6) * 3
        n += by.count { abs(it) in 1..2 } * 14 / by.size
        n -= by.zipWithNext().count { it.first == 0 && it.second == 0 } * 5 + by.count { abs(it) > 4 } * 4
        n -= t.count { x -> val pc = (pitch(x.at, chord(x.step)) - key.root).mod(12); x.long >= 2 && chord(x.step).pcs.any { (pc - it).mod(12) in listOf(1, 11) } } * 5
        n += at.toSet().size.coerceAtMost(6) * 2 - at.count { it == at.max() }.coerceAtMost(5) * 2
        n += if (at.last().mod(7) in listOf(0, 2, 4)) 6 else 0
        n -= abs(at.average().let { kotlin.math.floor(it + 0.5).toInt() } - 3) * 2
        // A tune that goes the same way four times running is a scale.
        n -= by.windowed(4).count { w -> w.all { it > 0 } || w.all { it < 0 } } * 5
        return n
    }
    val best = List(40) { one() }.maxBy(::good)
    return best.map { n ->
        val hand = r.dice(BeatLayer.Melody, "$what touch ${n.step % 64}")
        Note(n.step * S, (n.long * S - S / 6).coerceAtLeast(S / 2), pitch(n.at, chord(n.step)), 88 + (if (n.step % 16 == 0) 12 else if (n.step % 8 == 0) 7 else if (n.step % 4 == 0) 3 else -4) + hand.of(9) - 4)
    }
}

/** Somebody answers where the tune holds its breath: two or three notes of the chord, on another instrument. */
private fun answer(r: BeatRecipe, key: Key, chords: List<Chord>, slot: Int, tune: List<Note>, middle: Int, pace: Int): List<Note> {
    val d = r.dice(BeatLayer.Melody, "answer", big = true); val down = d.chance(55); val out = ArrayList<Note>()
    for (two in 0 until 4) {
        val from = two * 32; val here = tune.filter { it.tick / S in from until from + 32 }.map { it.tick / S - from }
        // The longest hole of these two bars.
        val hole = (listOf(0) + here + 32).zipWithNext().maxBy { it.second - it.first }; val first = if (hole.first == 0 && 0 !in here) 0 else hole.first + pace
        if (hole.second - first < 2 * pace) continue
        val c = chords[(from + first) / slot % chords.size]; val all = (middle - 9..middle + 9).filter { (it - key.root).mod(12) in calm(c) }
        val start = d.of(1..2).let { if (down) all.lastIndex - it else it }
        for (i in 0 until ((hole.second - first) / pace).coerceAtMost(3)) out += Note((from + first + i * pace) * S, pace * S * (if (i == 2) 2 else 1) - S / 6, all[(if (down) start - i else start + i).coerceIn(all.indices)], 82 - i * 4)
    }
    return out.map { it.copy(length = minOf(it.length, LOOP * B * S - it.tick)) }
}

// ---- hands on chords ----

private enum class Hand3 { Hold, Pick, Pulse, Push, Low }

/** How a chord is played, in eight bars: held, picked apart, in quarters, or pushed ahead of the beat. */
private fun hand(r: BeatRecipe, key: Key, chords: List<Chord>, slot: Int, how: Hand3, middle: Int, loud: Int, what: String = "hand"): List<Note> {
    val d = r.dice(BeatLayer.Chords, what, big = true); val out = ArrayList<Note>(); var last: List<Int>? = null
    val order = d.pick(listOf(listOf(0, 1, 2, 3, 4, 3, 2, 1), listOf(0, 2, 1, 3, 2, 4, 3, 1), listOf(0, 1, 3, 1, 2, 1, 4, 1), listOf(0, 3, 2, 4, 1, 3, 2, 3), listOf(0, 2, 3, 4, 2, 3, 1, 2)))
    val push = d.pick(listOf(listOf(0, 6, 12), listOf(0, 6, 10), listOf(0, 3, 6, 12), listOf(0, 7, 10), listOf(0, 10, 14)))
    fun add(step: Int, long: Float, p: Int, v: Int, late: Int = 0) { val t = r.dice(BeatLayer.Chords, "$what ${step % 64} ${p % 5}"); out += Note((step * S + late + t.of(5) - 2).coerceAtLeast(0), (long * S).toInt() - S / 8, p, (v + t.of(9) - 4).coerceIn(24, 118)) }
    for (s in 0 until LOOP * B step slot) {
        val c = chords[s / slot % chords.size]; val v = voice(c, key, last, middle).also { last = it }
        when (how) {
            Hand3.Hold -> v.forEachIndexed { i, p -> add(s, slot - 0.3f, p, loud - i * 2, i * 9) }
            Hand3.Low -> open(c, key, middle - 12).let { o -> listOf(o[0], o[1], o[3]) }.forEachIndexed { i, p -> add(s, slot - 0.3f, p, loud - i * 2, i * 9) }
            Hand3.Pick -> open(c, key, middle - 14).let { o -> for (x in 0 until slot step 2) add(s + x, if (x % 16 == 0) 6f else 3.4f, o[order[x / 2 % 8]], loud + if (x % 16 == 0) 8 else if (x % 8 == 0) 2 else if (x % 4 == 0) -3 else -10) }
            Hand3.Pulse -> for (x in 0 until slot step 4) v.forEachIndexed { i, p -> add(s + x, 3.2f, p, loud - i * 2 - if (x % 16 == 0) 0 else if (x % 8 == 0) 5 else 11, i * 5) }
            Hand3.Push -> for (b in 0 until slot step B) push.forEachIndexed { n, x -> v.forEachIndexed { i, p -> add(s + b + x, ((push.getOrNull(n + 1) ?: B) - x) - 0.3f, p, loud - i * 2 - if (n == 0) 0 else 9, i * 6) } }
        }
    }
    return out
}

// ---- the 808 ----

private fun lowest(pc: Int, key: Key) = 28 + (pc + key.root - 28).mod(12)

/** From [n] into [to] without a new strike: the next note begins while this one still sounds, and [over] ticks later it is there. */
private fun slid(n: Note, at: Int, long: Int, to: Int, over: Int): List<Note> = listOf(n.copy(length = at + over - n.tick), Note(at, long.coerceAtLeast(over + S / 4), to, n.velocity))

/**
 * An 808 under the kicks: the root for as long as there is room, now and then an octave or a fifth, and slides at the end
 * of a line. [slides] is how likely one is, in percent. [short] ends each at the snare, so that it breathes.
 */
private fun eightOhEight(r: BeatRecipe, key: Key, chords: List<Chord>, slot: Int, kick: List<Int>, slides: Int): List<Note> {
    val d = r.dice(BeatLayer.Bass, "808", big = true); val short = d.chance(35); val steps = LOOP * B
    fun root(step: Int) = lowest(chords[(step % steps) / slot % chords.size].root, key)
    // Not every kick has one, and the chord always does.
    val on = (0 until steps).filter { s -> s % (4 * B) in kick && (s % slot == 0 || !r.dice(BeatLayer.Bass, "rest ${s % (4 * B)}").chance(16)) }.toMutableList()
    for (s in 0 until steps step slot) if (s !in on) on += s
    on.sort()
    val out = ArrayList<Note>()
    on.forEachIndexed { i, s ->
        val x = r.dice(BeatLayer.Bass, "note $s"); val next = on.getOrNull(i + 1) ?: steps; val gap = next - s; val low = root(s)
        val until = if (short && s % B < 8 && next > s - s % B + 8) s - s % B + 8 else next
        val long = minOf(until - s, 14)
        val high = s % slot != 0 && gap <= 4 && x.chance(28)
        val pitch = if (high) low + 12 else if (s % slot != 0 && x.chance(10)) lowest(chords[s / slot % chords.size].pcs[2], key) else low
        val n = Note(s * S, long * S - S / 8, pitch, (if (s % slot == 0) 114 else 102) + x.of(6))
        // The end of a two-bar line is where it slides, most of all the fourth and the eighth bar.
        val end = s / 32 != next / 32 || next == steps
        val may = if (!end) slides / 3 else if (next % (4 * B) == 0) slides else slides * 2 / 3
        if (high || gap < 5 || !x.chance(may)) { out += n; return@forEachIndexed }
        val room = minOf(gap, 16); val at = s + room - if (room >= 10) x.pick(listOf(4, 6, 4)) else 3; val over = x.pick(listOf(S, S * 3 / 2, S * 2))
        val to = when (x.of(6)) { 0, 1 -> pitch + 12; 2 -> pitch + 7; 3 -> root(next).let { if (it > pitch) it else if (it + 12 - pitch <= 12) it + 12 else pitch + 5 }; 4 -> pitch + if (key.minor) 3 else 4; else -> if (pitch - 5 >= 26) pitch - 5 else pitch + 5 }
        val both = slid(n.copy(length = (at - s) * S), at * S, (s + room - at) * S - S / 8, to, over)
        // Sometimes it comes back down before the bar is over.
        if (room >= 12 && to == pitch + 12 && x.chance(45)) { val back = at + 2; out += both[0]; out += slid(both[1], back * S, (s + room - back) * S - S / 8, pitch, S * 5 / 4) } else out += both
    }
    return out.map { it.copy(length = minOf(it.length, steps * S - it.tick)) }.sortedBy { it.tick }
}

// ---- drums ----

private class Kit4(val r: BeatRecipe) {
    val out = ArrayList<Strike>()
    fun hit(p: Place, step: Int, loud: Int, more: Int = 0) { out += Strike(p, (step * S + more).coerceAtLeast(0), loud.coerceIn(8, 100)) }
    /** [n] hits over so many steps, up or down. Every other one on [other], a little deeper. */
    fun roll(p: Place, step: Int, over: Int, n: Int, from: Int, to: Int, other: Place? = null) { for (i in 0 until n) hit(if (other != null && i % 2 == 1) other else p, step, from + (to - from) * i / (n - 1).coerceAtLeast(1), i * over * S / n) }
}

/** Kicks for a bar of trap. The snare is on eight, and nothing stands on it. */
private val FIRST = listOf(listOf(0) to 4, listOf(0, 3) to 5, listOf(0, 6) to 7, listOf(0, 7) to 5, listOf(0, 10) to 8, listOf(0, 6, 10) to 8, listOf(0, 3, 10) to 7, listOf(0, 7, 10) to 6, listOf(0, 11) to 5, listOf(0, 10, 14) to 5, listOf(0, 6, 11) to 5, listOf(0, 3, 6) to 5, listOf(0, 2, 10) to 4, listOf(0, 4, 10) to 4, listOf(0, 5, 10) to 3, listOf(0, 3, 11) to 4)
private val SECOND = listOf(listOf(0, 10) to 5, listOf(2, 10) to 6, listOf(0, 6, 14) to 5, listOf(3, 6, 10) to 5, listOf(6, 10) to 5, listOf(7, 10, 14) to 4, listOf(0, 14) to 5, listOf(2, 6, 11) to 5, listOf(0, 3, 10, 14) to 4, listOf(3, 10) to 5, listOf(0, 11, 14) to 5, listOf(4, 10, 13) to 3, listOf(2, 5, 10) to 3, listOf(6, 11, 14) to 4, listOf(0, 7, 13) to 3, listOf(10) to 3)
/** And of drill, two bars each: the second snare is on twelve. */
private val DRILL2 = listOf(listOf(0, 10, 18, 22), listOf(0, 6, 16, 26), listOf(0, 3, 14, 19, 26), listOf(0, 11, 16, 22), listOf(0, 10, 13, 22, 26), listOf(0, 6, 11, 18, 24), listOf(0, 14, 19, 22), listOf(0, 3, 10, 16, 25), listOf(0, 13, 16, 22, 30), listOf(0, 6, 14, 22, 26), listOf(0, 10, 16, 19, 30), listOf(0, 7, 10, 18, 26), listOf(0, 11, 14, 22), listOf(0, 3, 13, 18, 22), listOf(0, 10, 19, 24), listOf(0, 6, 13, 16, 26))

private fun feet(r: BeatRecipe): List<Int> {
    val d = r.dice(BeatLayer.Drums, "kick", big = true); val turn = r.dice(BeatLayer.Drums, "kick turn")
    if (r.style == BeatStyle.Drill) { val a = d.pick(DRILL2); val b = d.pick(DRILL2.filter { it != a }); return (a + (if (turn.chance(45)) a.dropLast(1) + b.last() else b).map { it + 32 }).distinct().sorted() }
    val a = d.pick(*FIRST.toTypedArray()); val b = d.pick(*SECOND.toTypedArray()); val c = d.pick(*SECOND.filter { it.first != b }.toTypedArray())
    val again = if (turn.chance(35)) (a + turn.pick(listOf(5, 11, 13, 14))).distinct().sorted() else a
    return a + b.map { it + B } + again.map { it + 2 * B } + (if (turn.chance(60)) c else b).map { it + 3 * B }
}

/** Trap: hats that run, a snare on three, and a hand that lets a bar go by. */
private fun trap(r: BeatRecipe, kick: List<Int>, scene: Scene): List<Strike> = Kit4(r).run {
    val full = scene == Scene.Hook || scene == Scene.Lift; val more = scene == Scene.Lift; val later = scene == Scene.Later
    val big = r.dice(BeatLayer.Drums, "kit", big = true); val every = big.pick(2 to 6, 1 to 2, 3 to 1); val open = big.pick(listOf(2, 6, 10, 14, 14, 13)); val openBars = big.pick(listOf(listOf(0, 2), listOf(1, 3), listOf(0, 1, 2, 3)))
    val perc = big.pick(Place.Rim to 4, Place.Perc to 4, Place.Snap to 3, Place.Tom to 1); val beats = euclid(big.pick(listOf(3, 3, 5)), B, big.pick(listOf(2, 3, 6, 7, 11))).filter { it % 8 != 0 }; val sits = big.chance(40)
    for (s in kick) hit(Place.Kick, s, if (s % B == 0) 100 else 90 + r.dice(BeatLayer.Drums, "foot $s").of(8))
    for (bar in 0 until 4) {
        val at = bar * B; val d = r.dice(BeatLayer.Drums, "bar $bar ${if (full) "hook" else "verse"}")
        hit(Place.Snare, at + 8, 98); if (full || later) hit(Place.Clap, at + 8, if (full) 88 else 70)
        if (more && bar % 2 == 1) hit(Place.Snap, at + 8, 60, S / 8)
        // Ghosts and a run into the next line.
        if (d.chance(if (full) 30 else 18)) hit(Place.Snare2, at + d.pick(listOf(11, 14, 15)), 46 + d.of(12))
        if (bar == 3 && full && d.chance(45)) d.pick(listOf(1, 2, 3)).let { k -> if (k == 1) for ((i, s) in listOf(12, 14, 15).withIndex()) hit(Place.Snare2, at + s, 50 + i * 12) else roll(Place.Snare2, at + 14, 2, if (k == 2) 4 else 3, 44, 78) }
        // Where the hats run: into the snare, out of it, or over the end of the bar.
        val runs = HashMap<Int, Int>(); val many = if (!full && !later) d.of(0..1) else if (bar % 2 == 0) d.of(1..2) else d.of(1..3)
        repeat(many) { val x = d.pick(6 to 6, 14 to 6, 10 to 4, 2 to 2, 4 to 2, 12 to 3); runs[x] = d.pick(4 to 6, 3 to 5, 6 to 4, 8 to if (full) 2 else 0) }
        val opens = (full || later) && bar in openBars
        for (s in 0 until B) {
            if (runs.keys.any { s in it..it + 1 } || (opens && s == open)) continue
            if (every == 3) { if (s % 8 == 0) for (i in 0 until 6) hit(Place.Hat, at + s, (if (i == 0) 80 else if (i == 3) 66 else 50) + d.of(8) - 4, i * 8 * S / 6); continue }
            if (s % every != 0) continue
            hit(Place.Hat, at + s, (if (s % 4 == 0) 80 else if (s % 2 == 0) 64 else 44) + d.of(10) - 5)
        }
        for ((x, n) in runs.entries.sortedBy { it.key }) d.chance(60).let { up -> roll(Place.Hat, at + x, 2, n, if (up) 40 else 80, if (up) 82 else 42, if (n > 4 && d.chance(50)) Place.Hat2 else null) }
        if (opens) hit(Place.OpenHat, at + open, 60)
        if (full && (more || sits || bar % 2 == 1)) for (s in beats) if (s != open && !d.chance(20)) hit(perc, at + s, 44 + d.of(16))
        if (more) for (s in listOf(4, 12)) hit(Place.Shaker, at + s, 46)
    }
    // The second half of a verse takes a breath: no kick for half a bar.
    if (later) out.removeAll { it.place == Place.Kick && it.tick in (B + 8) * S until 2 * B * S }
    if (every == 3) { val seen = HashSet<Int>(); out.removeAll { it.place == Place.Hat && !seen.add(it.tick) } }
    out
}

/** Drill: hats in threes, a snare that comes late every other bar, and wood and tin that talk back to it. */
private fun drill(r: BeatRecipe, kick: List<Int>, scene: Scene): List<Strike> = Kit4(r).run {
    val full = scene == Scene.Hook || scene == Scene.Lift; val more = scene == Scene.Lift; val later = scene == Scene.Later
    val big = r.dice(BeatLayer.Drums, "kit", big = true)
    val three = big.pick(listOf(0, 3, 6, 8, 11, 14) to 7, listOf(0, 3, 6, 9, 12, 14) to 4, listOf(0, 3, 6, 10, 12, 14) to 3, listOf(0, 2, 3, 6, 8, 11, 14) to 3)
    val talk = big.pick(listOf(listOf(14, 19, 22), listOf(3, 14, 22), listOf(6, 14, 19), listOf(11, 14, 24), listOf(3, 6, 22, 30), listOf(13, 19, 30), listOf(5, 14, 23)))
    val tin = big.chance(55); val open = big.pick(listOf(10, 13, 20, 26, 30))
    for (s in kick) hit(Place.Kick, s, if (s % B == 0) 100 else 91 + r.dice(BeatLayer.Drums, "foot $s").of(8))
    for (two in 0 until 2) {
        val at = two * 32; val d = r.dice(BeatLayer.Drums, "two $two ${if (full) "hook" else "verse"}")
        for (s in listOf(8, 28)) { hit(Place.Snare, at + s, 98); if (full || later) hit(Place.Clap, at + s, if (full) 84 else 66) }
        for (s in talk) if (!d.chance(if (full) 8 else 30)) hit(if (s % 3 == 0) Place.Rim else Place.Snare2, at + s, 48 + d.of(18))
        if (two == 1 && full) d.pick(listOf(0, 1, 2)).let { k -> if (k == 1) roll(Place.Snare2, at + 30, 2, 3, 46, 76) else if (k == 2) roll(Place.Rim, at + 30, 2, 4, 40, 70) }
        for (bar in 0 until 2) {
            val run = if (full || later) d.pick(-1 to 3, 6 to 3, 11 to 4, 14 to 5) else d.pick(-1 to 6, 14 to 3)
            for (s in three) { if (s == run || (full && bar * B + s == open)) continue; hit(Place.Hat, at + bar * B + s, (if (s == 0 || s == 8) 82 else 64) + d.of(12) - 6) }
            if (run >= 0) roll(Place.Hat, at + bar * B + run, 2, d.pick(3 to 6, 4 to 4, 6 to 2), 46, 80, if (d.chance(35)) Place.Hat2 else null)
        }
        if (full) hit(Place.OpenHat, at + open, 54)
        if (tin && (full || later)) hit(Place.Perc, at, 40)
        if (more) for (s in listOf(4, 12, 20, 26)) hit(Place.Shaker, at + s, 48)
        if (more && two == 1) for ((i, s) in listOf(18, 20, 22).withIndex()) hit(Place.Tom, at + s, 58 + i * 6)
    }
    if (later) out.removeAll { it.place == Place.Kick && it.tick in 48 * S until 58 * S }
    out
}

/** The bar before something new. [into] a hook everything stops: half a bar of nothing but the tune, and a cymbal that comes up. */
private fun turnOf(r: BeatRecipe, four: List<Strike>, into: Boolean, swell: Int): List<Strike> {
    val d = r.dice(BeatLayer.Drums, if (into) "drop" else "fill"); val last = 3 * B * S; fun until(step: Int) = four.filter { it.tick < last + step * S - S / 3 }
    fun on(p: Place, step: Int, loud: Int, more: Int = 0) = Strike(p, last + step * S + more, loud)
    val up = if (into && swell < 4 * B * S) listOf(Strike(Place.Fx, 4 * B * S - swell, 62)) else emptyList()
    return up + when (r.style) {
        BeatStyle.Trap -> when (d.of(if (into) 4 else 3)) {
            0 -> until(12) + listOf(on(Place.Kick, 12, 92))
            1 -> until(9) + (0 until 6).map { on(Place.Snare2, 12, 42 + it * 8, it * 4 * S / 6) }
            2 -> until(8) + listOf(on(Place.Snare, 8, 96), on(Place.Snare2, 11, 60), on(Place.Snare2, 14, 72))
            else -> until(4) + listOf(on(Place.Snare, 8, 98), on(Place.Clap, 8, 88))
        }
        BeatStyle.Drill -> when (d.of(3)) {
            0 -> until(12) + listOf(on(Place.Snare, 12, 98), on(Place.Clap, 12, 84))
            1 -> until(8) + listOf(on(Place.Tom, 8, 66), on(Place.Tom, 11, 72), on(Place.Snare, 12, 98), on(Place.Tom, 14, 78))
            else -> until(6) + listOf(on(Place.Snare, 12, 98)) + (0 until 4).map { on(Place.Rim, 14, 44 + it * 8, it * 2 * S / 4) }
        }
        else -> when (d.of(4)) {
            0 -> until(12)
            1 -> until(10) + listOf(on(Place.Snare, 12, 92), on(Place.Snare, 15, 66))
            2 -> until(8) + listOf(on(Place.Kick, 8, 88), on(Place.Kick, 10, 84), on(Place.Snare, 12, 94))
            else -> until(13) + listOf(on(Place.Snare2, 14, 46), on(Place.Snare2, 15, 58))
        }
    }
}

// ---- the four of them ----

/** What goes together. Chosen as one, or a flute ends up over a flute. */
private class Set5(val chords: String, val hand: Hand3, val lead: String, val bed: String, val reply: String, val middle: Int = 60)

private val TRAP_SETS = listOf(
    Set5("Grand piano", Hand3.Pick, "Night bells", "Dark choir", "Real flute") to 6, Set5("Acoustic guitar", Hand3.Pick, "Real flute", "Night pad", "Night bells") to 6, Set5("Night pad", Hand3.Hold, "Night bells", "Dark choir", "Plucked strings") to 5,
    Set5("Felt piano", Hand3.Pulse, "Real flute", "Dark choir", "Concert harp") to 5, Set5("Spiccato", Hand3.Pulse, "Concert harp", "Soul strings", "Brass hits") to 4, Set5("Night pad", Hand3.Hold, "Analog pluck", "Dark choir", "Night bells") to 5,
    Set5("Concert harp", Hand3.Pick, "Ocarina", "Night pad", "Plucked strings") to 4, Set5("FM keys", Hand3.Push, "Analog pluck", "Night pad", "Real flute") to 4, Set5("Grand piano", Hand3.Push, "Ocarina", "Soul strings", "Night bells") to 4, Set5("Analog pluck", Hand3.Pick, "Grand piano", "Night pad", "Thumb piano") to 4)
private val DRILL_SETS = listOf(
    Set5("Grand piano", Hand3.Pulse, "Soul strings", "Dark choir", "Spiccato") to 6, Set5("Soul strings", Hand3.Hold, "Grand piano", "Dark choir", "Night bells") to 6, Set5("Dark choir", Hand3.Hold, "Night bells", "Soul strings", "Plucked strings") to 5, Set5("Spiccato", Hand3.Push, "Grand piano", "Dark choir", "Real flute") to 5,
    Set5("Acoustic guitar", Hand3.Pick, "Ocarina", "Dark choir", "Plucked strings") to 4, Set5("Felt piano", Hand3.Pick, "Plucked strings", "Soul strings", "Night bells") to 4, Set5("Concert harp", Hand3.Pick, "Soul strings", "Dark choir", "Grand piano") to 3)
private val LOFI_SETS = listOf(
    Set5("Rhodes", Hand3.Push, "Vibraphone", "Night pad", "Jazz guitar", 62) to 6, Set5("Felt piano", Hand3.Push, "Jazz guitar", "Soul strings", "Vibraphone", 62) to 6, Set5("Jazz guitar", Hand3.Push, "Real flute", "Night pad", "Felt piano", 62) to 4, Set5("FM keys", Hand3.Push, "Muted trumpet", "Night pad", "Vibraphone", 62) to 4,
    Set5("Rhodes", Hand3.Push, "Felt piano", "Soul strings", "Real flute", 62) to 5, Set5("Real piano", Hand3.Push, "Vibraphone", "Soul strings", "Alto sax", 62) to 4, Set5("Felt piano", Hand3.Push, "Thumb piano", "Night pad", "Real flute", 62) to 3)

private fun List<Note>.up(by: Int) = map { it.copy(pitch = it.pitch + by) }
private fun List<Note>.softer(by: Int) = map { it.copy(velocity = (it.velocity - by).coerceAtLeast(20)) }
/** Every other two bars of it, for a verse: the words go in between. */
private fun List<Note>.thin(odd: Boolean = true) = filter { it.tick / (2 * B * S) % 2 == if (odd) 1 else 0 }

private fun nightly(r: BeatRecipe, key: Key, bpm: Int): Studio {
    val isDrill = r.style == BeatStyle.Drill; val slot = 2 * B
    val d = r.dice(BeatLayer.Chords, "walk", big = true)
    val bright = d.chance(if (isDrill) 65 else 45); val chords = d.pick(*DARK_LOOPS.toTypedArray()).map { chordOn(it, key, 3, bright) }
    val pick = r.dice(BeatLayer.Song, "sounds", big = true); val set = pick.pick(*(if (isDrill) DRILL_SETS else TRAP_SETS).toTypedArray())
    val kick = feet(r)
    val low = eightOhEight(r, key, chords, slot, kick, if (isDrill) 88 else 52)
    val loudness = if (set.hand == Hand3.Hold) 84 else 90
    val comp = hand(r, key, chords, slot, set.hand, set.middle, loudness)
    val held = hand(r, key, chords, slot, Hand3.Hold, 64, 82, "bed")
    val tune = tune(r, key, chords, slot, middleOf(set.lead), PHRASES2, if (set.lead in listOf("Soul strings", "Real flute", "Ocarina")) 8 else 6)
    val reply = answer(r, key, chords, slot, tune, middleOf(set.reply) + if (set.reply == "Grand piano" || set.reply == "Night bells") 5 else 0, 2)
    val form = r.dice(BeatLayer.Form, "layers", big = true); val alone = form.chance(50); val doubled = form.chance(if (isDrill) 60 else 40) && set.lead in listOf("Grand piano", "Night bells", "Analog pluck", "Plucked strings")
    val sung = if (doubled) tune + tune.up(-12).softer(12) else tune
    val beat = 60_000f / bpm
    // Everything that lies makes room for the kick, a little.
    val pump = fx("paw_pumper", beat * 2, if (isDrill) 22f else 28f, 45f)
    val chordFx = when (set.hand) { Hand3.Hold -> listOf(lowCut(190f), wide(114f), pump, plate(2.6f, 20f)); Hand3.Pick -> listOf(lowCut(170f), fx("paw_comp", -24f, 2.5f, 14f, 140f, 3f), echo(bpm, 12f), plate(2.2f, 20f)); else -> listOf(lowCut(170f), fx("paw_comp", -24f, 2.5f, 14f, 140f, 3f), wide(108f), plate(2f, 18f)) }
    val leadFx = listOf(lowCut(220f), echo(bpm, 20f), plate(2.8f, 24f, 7500f))
    val far = listOf(lowCut(220f), highCut(900f), fx("paw_tape", 2f, 45f, 22f, 0f), plate(3.4f, 38f, 5000f))
    fun of(play: (Scene) -> List<Strike>) = listOf(Scene.Hook, Scene.Lift, Scene.Verse, Scene.Later).associateWith(play)
    val dirty = pick.chance(if (isDrill) 62 else 45)
    val layers = listOfNotNull(
        Layer(2, if (dirty) "Slide 808 dirty" else "Slide 808", MixRole.Bass, if (dirty) 0.74f else 0.82f, listOf(fx("paw_drive", if (dirty) 1f else 1.8f, 5000f, 0f), fx("paw_comp", -14f, 2.5f, 25f, 120f, 1f)), mapOf(Scene.Hook to low, Scene.Verse to low), name = if (dirty) "808 dirty" else "808"),
        Layer(3, set.chords, MixRole.Melody, 0.72f * lift(set.chords), chordFx, mapOf(Scene.Hook to comp, Scene.Verse to comp, Scene.Outro to comp)),
        Layer(4, set.lead, MixRole.Melody, 0.78f * lift(set.lead), leadFx, buildMap { put(Scene.Hook, sung); if (!alone) put(Scene.Verse, sung.thin().softer(8)); put(Scene.Later, sung.thin(odd = alone).softer(6)); put(Scene.Outro, sung) }, pan = 0f),
        Layer(5, set.bed, MixRole.Sounds, 0.36f * lift(set.bed), listOf(lowCut(260f), wide(124f), pump, plate(3.2f, 28f)), mapOf(Scene.Hook to held, Scene.Later to held.softer(10))),
        Layer(6, set.reply, MixRole.Sounds, 0.52f * lift(set.reply), listOf(lowCut(300f), echo(bpm, 26f, 36f), plate(3f, 30f, 7000f)), if (reply.isEmpty()) emptyMap() else mapOf(Scene.Lift to reply, Scene.Later to reply.softer(6)), pan = if (pick.chance(50)) 0.28f else -0.28f),
        // The same music from the next room. The door opens with the drums.
        Layer(7, set.chords, MixRole.Sounds, 0.7f * lift(set.chords), far, mapOf(Scene.Intro to comp), name = "${set.chords}, far"),
    ).filter { it.plays.isNotEmpty() }
    return Studio(chords, of { if (isDrill) drill(r, kick, it) else trap(r, kick, it) }, layers, r.style.kit, listOf(fx("paw_shaper", 18f, -8f, 0f), fx("paw_comp", -12f, 2f, 22f, 90f, 1f), fx("paw_drive", 1.2f, 14_000f, 0f)), if (isDrill) 0.74f else 0.72f)
}

/** The needle in the groove, all the way through. */
private fun needle(gain: Float) = listOf(Note(0, LOOP * B * S, 60, 100)).let { on -> Layer(8, "Vinyl", MixRole.Sounds, gain, listOf(lowCut(120f)), Scene.entries.associateWith { on }) }

/** Behind the beat, with the ninth on top: struck once, then its upper half again where the hand falls. */
private fun lazy(r: BeatRecipe, key: Key, chords: List<Chord>, middle: Int): List<Note> {
    val d = r.dice(BeatLayer.Chords, "hand", big = true); val on = List(2) { d.pick(listOf(listOf(0, 10), listOf(0, 6, 10), listOf(0, 7), listOf(0, 3, 10), listOf(0, 6, 11), listOf(0, 8, 14), listOf(0, 10, 13))) }
    val out = ArrayList<Note>(); var last: List<Int>? = null
    for (bar in 0 until LOOP) {
        val c = chords[bar % chords.size]; val v = voice(c, key, last, middle).also { last = it }; val x = r.dice(BeatLayer.Chords, "touch $bar")
        val at = if (bar % 4 == 3 && x.chance(50)) on[1] + 14 else on[bar % 2]
        at.distinct().forEachIndexed { i, s -> val long = (at.distinct().getOrNull(i + 1) ?: B) - s; (if (i == 0) v else v.takeLast(if (i % 2 == 1) 2 else 3)).forEachIndexed { k, p -> out += Note((bar * B + s) * S + k * 13, long * S - S / 8 - k * 13, p, (if (i == 0) 88 else 72) - k * 2 + x.of(9) - 4) } }
        // And a hand down low, a tenth wide.
        if (x.chance(70)) out += Note(bar * B * S, 7 * S, v.first() - 12 + if (v.first() - 12 < 43) 12 else 0, 62)
    }
    return out.groupBy { it.tick to it.pitch }.values.map { it.first() }
}

private fun dusty(r: BeatRecipe, key: Key, bpm: Int, feel: Feel): Studio {
    val d = r.dice(BeatLayer.Chords, "walk", big = true); val chords = d.pick(*(if (key.minor) SOFT_MINOR else SOFT_MAJOR).toTypedArray()).map { chordOn(it, key, 5, d.chance(60)) }
    val pick = r.dice(BeatLayer.Song, "sounds", big = true); val set = pick.pick(*LOFI_SETS.toTypedArray()); val beat = 60_000f / bpm
    val kick = kicks(r, 4); val low = bass(r, key, chords, B, kick, LOOP, feel).let { if (it.minOf { n -> n.pitch } < 28) it.up(12) else it }
    val comp = feel.swung(lazy(r, key, chords, set.middle), "chords")
    val tune = feel.swung(tune(r, key, chords, B, middleOf(set.lead), PHRASES1, 5), "melody"); val reply = feel.swung(answer(r, key, chords, B, tune, middleOf(set.reply), 2), "reply")
    var hand: List<Int>? = null; val held = (0 until LOOP).flatMap { bar -> voice(chords[bar % chords.size], key, hand, 66).also { hand = it }.drop(1).map { Note(bar * B * S, B * S - S / 4, it, 74) } }
    val lowSound = pick.pick("Round bass" to 4, "Double bass" to 4, "Sub bass" to 2)
    val room = fx("paw_reverb", 42f, 55f, 12f, 16f); val pump = fx("paw_pumper", beat, 22f, 60f)
    val layers = listOf(
        Layer(2, lowSound, MixRole.Bass, if (lowSound == "Double bass") 0.95f else 0.66f, listOf(highCut(900f), fx("paw_tape", 2.5f, 10f, 0f, 0f)), mapOf(Scene.Hook to low, Scene.Verse to low)),
        Layer(3, set.chords, MixRole.Melody, 0.66f * lift(set.chords), listOf(lowCut(130f), highCut(5200f), fx("paw_tape", 2.5f, 35f, 26f, 0f), fx("paw_chorus", 0.5f, 30f, 22f), wide(90f), pump, room), mapOf(Scene.Hook to comp, Scene.Verse to comp, Scene.Outro to comp)),
        Layer(4, set.lead, MixRole.Melody, 0.58f * lift(set.lead), listOf(lowCut(230f), highCut(6500f), fx("paw_tape", 2f, 30f, 20f, 0f), echo(bpm, 20f, 30f, 3500f), plate(2.4f, 24f, 5200f)), mapOf(Scene.Hook to tune, Scene.Later to tune.thin().softer(8), Scene.Outro to tune.thin(odd = false))),
        Layer(5, set.bed, MixRole.Sounds, 0.34f * lift(set.bed), listOf(lowCut(240f), highCut(3600f), wide(120f), pump, plate(2.8f, 24f, 5000f)), mapOf(Scene.Hook to held, Scene.Later to held.softer(12))),
        Layer(6, set.reply, MixRole.Sounds, 0.38f * lift(set.reply), listOf(lowCut(260f), highCut(5200f), fx("paw_tape", 2f, 30f, 20f, 0f), echo(bpm, 26f, 34f, 3500f), plate(2.6f, 26f, 5200f)), if (reply.isEmpty()) emptyMap() else mapOf(Scene.Lift to reply), pan = if (pick.chance(50)) 0.3f else -0.3f),
        Layer(7, set.chords, MixRole.Sounds, 0.8f * lift(set.chords), listOf(lowCut(260f), highCut(1300f), fx("paw_tape", 3f, 60f, 34f, 0f), plate(3f, 26f, 4000f)), mapOf(Scene.Intro to comp), name = "${set.chords}, far"),
        needle(1.15f),
    ).filter { it.plays.isNotEmpty() }
    val verse = drums(r, feel, kick, full = false); val hook = drums(r, feel, kick, full = true)
    return Studio(chords, mapOf(Scene.Hook to hook, Scene.Verse to verse), layers, r.style.kit, listOf(fx("paw_comp", -16f, 2.2f, 24f, 110f, 2f), fx("paw_tape", 2.2f, 12f, 0f, 0f), fx("paw_reverb", 22f, 60f, 4f, 7f)), 0.86f)
}

private fun crate(r: BeatRecipe, key: Key, feel: Feel): Studio {
    val d = r.dice(BeatLayer.Chords, "walk", big = true); val chords = d.pick(*(if (key.minor) MINOR_LOOPS else MAJOR_LOOPS).toTypedArray()).map { chordOn(it, key, 4, false) }
    val pick = r.dice(BeatLayer.Song, "sounds", big = true)
    val chop = pick.pick("Rhodes" to 5, "Real piano" to 5, "Jazz guitar" to 3, "Soul strings" to 2, "Vibraphone" to 2); val horn = pick.pick("Muted trumpet" to 4, "Alto sax" to 4, "Real flute" to 3, "Jazz guitar" to 2).let { if (it == chop) "Alto sax" else it }
    val more = pick.pick("Soul strings" to 5, "Horn section" to 3).let { if (it == chop) "Horn section" else it }
    val kick = kicks(r, 4); val low = bass(r, key, chords, B, kick, LOOP, feel); val music = feel.swung(chops(r, key, chords, LOOP), "chords"); val reply = feel.swung(answers(r, key, chords, LOOP), "melody"); val lying = under(r, key, chords, LOOP, more)
    // A record has more than one player on it, and the sampler cuts all of them at once.
    val second = pick.pick("Soul strings" to 4, "Jazz guitar" to 3, "Vibraphone" to 3, "Rhodes" to 2).let { if (it == chop || it == more) (if (chop == "Rhodes") "Jazz guitar" else "Rhodes") else it }
    val also = music.groupBy { it.tick / (S / 2) }.values.filter { it.size >= 3 }.flatMap { c -> c.sortedBy { it.pitch }.takeLast(2).map { n -> n.copy(pitch = n.pitch + if (n.pitch < 62) 12 else 0, velocity = n.velocity - 6) } }
    // All of it off the same old record: no top, a tape that has been played, one small room. No crusher: on a held
    // note its steps are heard as a game console, not as a sampler. The record was cut in stereo, though.
    fun tape(drive: Float, age: Float, wobble: Float) = fx("paw_tape", drive, age, wobble, 0f)
    val muffled = r.dice(BeatLayer.Form, "muffled", big = true).chance(50)
    val layers = listOf(
        Layer(2, "Double bass", MixRole.Bass, 0.8f, listOf(highCut(2200f), tape(3f, 15f, 0f)), mapOf(Scene.Hook to low, Scene.Verse to low)),
        Layer(3, chop, MixRole.Melody, if (chop == "Real piano") 0.95f else if (chop == "Jazz guitar") 1.15f else 0.8f, listOf(lowCut(130f), highCut(5600f), tape(4f, 32f, 14f), fx("paw_doubler", 26f, 100f), fx("paw_reverb", 28f, 60f, 5f, 13f)), if (muffled) mapOf(Scene.Hook to music, Scene.Later to music, Scene.Outro to music) else mapOf(Scene.Hook to music, Scene.Verse to music, Scene.Outro to music)),
        Layer(6, second, MixRole.Sounds, (if (second == "Vibraphone") 0.62f else 0.78f) * lift(second), listOf(lowCut(200f), highCut(5000f), tape(4f, 32f, 14f), fx("paw_reverb", 34f, 60f, 8f, 18f)), if (muffled) mapOf(Scene.Hook to also, Scene.Later to also) else mapOf(Scene.Hook to also, Scene.Verse to also), name = "$second, sampled", pan = 0.18f),
        Layer(4, horn, MixRole.Melody, 0.95f * lift(horn), listOf(lowCut(200f), highCut(6400f), tape(3f, 28f, 12f), echo(90, 12f, 22f, 3500f), fx("paw_reverb", 44f, 50f, 15f, 24f)), mapOf(Scene.Hook to reply)),
        Layer(5, more, MixRole.Sounds, 0.74f, listOf(lowCut(220f), highCut(5000f), tape(3f, 32f, 14f), wide(150f), fx("paw_reverb", 48f, 55f, 15f, 22f)), mapOf(Scene.Hook to lying, Scene.Later to lying.softer(14))),
        // The producer's oldest trick: the filter closed over the loop, so that a verse has room, and opened for the hook.
        Layer(7, chop, MixRole.Sounds, if (chop == "Real piano") 1.0f else if (chop == "Jazz guitar") 1.2f else 0.85f, listOf(lowCut(110f), highCut(850f), tape(4f, 45f, 18f), fx("paw_doubler", 30f, 100f)), if (muffled) mapOf(Scene.Intro to music, Scene.Verse to music) else mapOf(Scene.Intro to music), name = "$chop, filtered"),
        needle(0.9f),
    )
    return Studio(chords, mapOf(Scene.Hook to drums(r, feel, kick, full = true), Scene.Verse to drums(r, feel, kick, full = false)), layers, r.style.kit, listOf(fx("paw_comp", -14f, 2.5f, 28f, 90f, 2f), tape(2f, 0f, 0f), fx("paw_reverb", 16f, 55f, 2f, 9f)), 0.9f)
}

// ---- laid out ----

internal fun makeStudio(r: BeatRecipe, kitOf: (String) -> Kit?): MadeBeat {
    val style = r.style; val whole = r.dice(BeatLayer.Song, "song", big = true)
    val bpm = r.bpm ?: whole.of(style.tempo).let { if (style.halfTime) it / 2 * 2 else it }
    val key = Key(r.key ?: whole.of(12), whole.chance(when (style) { BeatStyle.Lofi -> 55; BeatStyle.BoomBap -> 94; else -> 97 }))
    val feel = feelOf(r, whole)
    val made = when (style) { BeatStyle.BoomBap -> crate(r, key, feel); BeatStyle.Lofi -> dusty(r, key, bpm, feel); else -> nightly(r, key, bpm) }
    val kit = kitOf(made.kit) ?: error("No kit ${made.kit}"); val pads = kit.sounds.indices.map { kit.pad(it + 1, it) }

    val form = r.dice(BeatLayer.Form, "form", big = true)
    val plan = if (r.length == BeatLength.Short) listOf("Intro" to 4, "Hook" to 8, "Verse" to 8, "Hook" to 8)
    else listOf("Intro" to if (style.halfTime) 8 else 4, "Hook" to 8, "Verse" to 16, "Hook" to 8, "Verse" to 16, "Hook" to form.pick(if (style.halfTime) listOf(8, 16, 16) else listOf(8, 8, 16)), "Outro" to 4)
    val sections = plan.mapIndexed { i, (name, bars) -> BeatSection(name, plan.take(i).sumOf { it.second }, bars) }

    val song = Song(name = r.name, tempoBpm = bpm.toFloat()); val patterns = ArrayList<Pattern>(); val lanes = HashMap<Int, MutableList<Clip>>(); var clips = 0
    /** One of a name and the same content is one pattern, however often it comes. */
    fun pattern(track: Int, name: String, bars: Int, hits: List<Hit> = emptyList(), notes: List<Note> = emptyList()): Pattern? {
        if (hits.isEmpty() && notes.isEmpty()) return null
        val tidy = notes.filter { it.tick < bars * B * S }.map { it.copy(length = minOf(it.length, bars * B * S - it.tick)) }.sortedWith(compareBy({ it.tick }, { it.pitch }))
        patterns.firstOrNull { it.track == track && it.bars == bars && it.hits == hits && it.notes == tidy }?.let { return it }
        return Pattern(id = patterns.size + 1, name = if (patterns.any { it.track == track && it.name == name }) "$name ${patterns.count { it.track == track && it.name.startsWith(name) } + 1}" else name, track = track, bars = bars, hits = hits, notes = tidy).also { patterns += it }
    }
    fun put(p: Pattern?, bar: Int, bars: Int) {
        if (p == null || bars <= 0) return
        val at = song.barStartFrame(bar); lanes.getOrPut(p.track) { mutableListOf() } += Clip(id = ++clips, take = "", srcStart = 0, length = song.barStartFrame(bar + bars) - at, start = at, pattern = p.id)
    }
    fun hits(all: List<Strike>) = all.filter { it.tick < 4 * B * S }.groupBy { it.place to it.tick }.values.map { same -> same.maxBy { it.loud } }.sortedWith(compareBy({ it.tick }, { it.place.ordinal })).map { Hit(it.place.ordinal + 1, it.tick, it.loud / 100f) }
    // How long the cymbal takes to come up, in ticks: whole numbers, or two devices would disagree.
    val swell = ((kit.frames[Place.Fx.ordinal] * bpm * TICKS_PER_QUARTER + 2_879_999) / 2_880_000).toInt()
    fun drumsIn(s: Scene): List<Strike> = made.drums[s] ?: when (s) { Scene.Lift -> made.drums.getValue(Scene.Hook); else -> made.drums.getValue(Scene.Verse) }
    val crash = Strike(Place.Crash, 0, if (style == BeatStyle.Lofi) 30 else if (style == BeatStyle.BoomBap) 44 else 58)
    /** Nothing under the last half bar: what comes next lands. */
    fun List<Note>.dropped(): List<Note> { val end = (LOOP * B - 8) * S; return filter { it.tick < end }.map { it.copy(length = minOf(it.length, end - it.tick)) } }

    var hooks = 0; var verses = 0
    for ((n, s) in sections.withIndex()) {
        val next = sections.getOrNull(n + 1)?.name; val into = next == "Hook"
        when (s.name) {
            "Intro" -> {
                for (l in made.layers) put(l.at(Scene.Intro)?.let { pattern(l.id, l.name, LOOP, notes = it) }, s.bar, s.bars)
                // Hats from the next room, and the cymbal that opens the door.
                val hats = drumsIn(Scene.Verse).filter { it.place == Place.Hat || it.place == Place.OpenHat || it.place == Place.Shaker }.map { Strike(it.place, it.tick, it.loud * 3 / 4) }
                val last = (if (form.chance(60)) hats.filter { it.tick < (3 * B + 8) * S } else emptyList()) + listOf(Strike(Place.Fx, (4 * B * S - swell).coerceAtLeast(0), 60))
                put(pattern(1, "Intro", 4, hits(last)), s.bar + s.bars - 4, 4)
            }
            "Outro" -> { put(pattern(1, "Outro", 4, hits(listOf(crash, Strike(Place.Kick, 0, 96)))), s.bar, 4); for (l in made.layers) put(l.at(Scene.Outro)?.let { pattern(l.id, nameOf(l, Scene.Outro), LOOP, notes = it) }, s.bar, s.bars) }
            else -> {
                val hook = s.name == "Hook"; if (hook) hooks++ else verses++
                for (b in 0 until s.bars step LOOP) {
                    val scene = if (hook) (if (hooks == 1 && b == 0) Scene.Hook else Scene.Lift) else if (b > 0 || (verses > 1 && s.bars == LOOP)) Scene.Later else Scene.Verse; val end = b + LOOP >= s.bars
                    val four = drumsIn(scene); val title = when (scene) { Scene.Hook -> "Hook"; Scene.Lift -> "Hook, more"; Scene.Later -> "Verse, second half"; else -> "Verse" }
                    put(if (b == 0) pattern(1, "$title, crash", 4, hits(if (hook) four + crash else four + Strike(Place.Crash, 0, crash.loud * 2 / 3))) else pattern(1, title, 4, hits(four)), s.bar + b, 4)
                    put(if (end && next != null) pattern(1, "$title, ${if (into) "drop" else "fill"}", 4, hits(turnOf(r, four, into, swell))) else pattern(1, title, 4, hits(four)), s.bar + b + 4, 4)
                    for (l in made.layers) l.at(scene)?.let { notes ->
                        val gone = end && into && l.id == 2
                        put(pattern(l.id, nameOf(l, scene) + if (gone) ", drop" else "", LOOP, notes = if (gone) notes.dropped() else notes), s.bar + b, LOOP)
                    }
                }
            }
        }
    }
    val drums = Track(id = 1, name = "Drums", kind = TRACK_BEAT, samples = pads, gain = made.drumGain, clips = lanes[1].orEmpty(), effects = made.drumEffects, inputDevice = InputDevice.None, inputMode = INPUT_NONE, part = MixRole.Drums)
    val tracks = listOf(drums) + made.layers.filter { lanes[it.id] != null }.map { l -> Track(id = l.id, name = l.name, kind = TRACK_INSTRUMENT, sound = soundOf(l.sound), gain = l.gain, pan = l.pan, clips = lanes.getValue(l.id).sortedBy { it.start }, effects = l.effects, inputDevice = InputDevice.None, inputMode = INPUT_NONE, part = l.role) }
    val full = song.copy(tracks = tracks, patterns = patterns, nextTrackId = tracks.maxOf { it.id } + 1, nextClipId = clips + 1, nextPatternId = patterns.size + 1, nextSampleId = pads.size + 1)
    val sung = made.layers.first { it.id == 4 }.at(Scene.Hook).orEmpty().sortedBy { it.tick }
    return MadeBeat(full, r, key.name, chordNames(made.chords, key), sung.zipWithNext { a, b -> "${b.pitch - a.pitch}:${(b.tick - a.tick + S / 2) / S}" }.joinToString(" "), sections)
}

private fun nameOf(l: Layer, s: Scene): String = (when (l.id) { 2 -> "Bass"; 3 -> "Chords"; 4 -> "Melody"; else -> l.name }).let { if (l.plays[s] == null || s == Scene.Hook) it else when (s) { Scene.Outro -> "$it, end"; Scene.Lift -> "$it, more"; else -> "$it, verse" } }
