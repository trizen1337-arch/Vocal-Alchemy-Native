package org.paw.app.model

import kotlin.math.abs

// The players of engine 2. Each writes what it plays in one block of the plan
// and goes by the plan alone. What they write is first made of steps and then
// of a hand: how late, how hard, how long.

private const val S = STEP2
private const val B = BAR2

/** A note before anybody has touched it. */
private class Idea(val step: Int, val long: Int, val pitch: Int, val loud: Int, /** Runs into the next one. */ val tied: Boolean = false)

/** Played by somebody: on the wander of the band, with a lean of his own, louder ones a little sooner. */
private fun BeatPlan.played(n: BeatNode, who: String, ideas: List<Idea>, steps: Int, lag: Int = 0, body: Body? = null, touch: Int = 5): List<Note> {
    val out = ArrayList<Note>(ideas.size)
    for (i in ideas.groupBy { it.step to it.pitch }.values.map { same -> same.maxBy { it.long } }) {
        val d = of(n, "$who ${i.step % 64} ${i.pitch % 7}")
        val v = (i.loud + d.of(-touch..touch) + swell(i.step) * 9 / 100).coerceIn(18, 124)
        val crumb = if (g.loose == 0) 0 else d.of(-g.loose / 3..g.loose / 3)
        val at = (tick(i.step) + lag + crumb - (v - 90) / 12 * (if (g.loose == 0) 0 else 1)).coerceIn(0, steps * S - 40)
        val end = tick(minOf(i.step + i.long, steps)).coerceAtMost(steps * S)
        val gap = if (i.tied) -S / 10 else if (body?.short == true) S / 3 else S / 7
        out += Note(at, (end - at - gap).coerceIn(40, steps * S - at), i.pitch, v)
    }
    return out.groupBy { it.tick to it.pitch }.values.map { same -> same.maxBy { it.velocity } }.sortedWith(compareBy({ it.tick }, { it.pitch }))
}

private fun into(p: Int, low: Int, high: Int): Int { var x = p; while (x < low) x += 12; while (x > high) x -= 12; return if (x < low) x + 12 else x }

// ---- what a body can do ----

/** Puts right what nobody could play, and says how much that was: range, one voice for one voice, air, two hands, six strings. */
internal fun playable(notes: List<Note>, body: Body): Pair<List<Note>, Int> {
    var fixed = 0; val end = notes.maxOfOrNull { it.end } ?: 0
    var all = notes.map { n -> val p = into(n.pitch, body.low, body.high); if (p != n.pitch) fixed++; n.copy(pitch = p) }.distinctBy { it.tick to it.pitch }.sortedWith(compareBy({ it.tick }, { it.pitch }))
    // One key is down once.
    all = all.groupBy { it.pitch }.values.flatMap { same -> same.zipWithNext { a, b -> if (a.end > b.tick) a.copy(length = (b.tick - a.tick).coerceAtLeast(1)) else a } + same.last() }.sortedWith(compareBy({ it.tick }, { it.pitch }))
    if (body.mono) {
        val one = all.groupBy { it.tick }.values.map { c -> if (c.size > 1) fixed += c.size - 1; c.maxBy { it.pitch } }
        val over = if (body.tied) S / 10 else 0
        all = one.mapIndexed { i, n -> val next = one.getOrNull(i + 1)?.tick ?: Int.MAX_VALUE; if (n.end > next + over) { fixed++; n.copy(length = (next + over - n.tick).coerceAtLeast(40)) } else n }
    }
    if (body.breath > 0) {
        var since = all.firstOrNull()?.tick ?: 0
        all = all.mapIndexed { i, n -> val next = all.getOrNull(i + 1)
            if (i > 0 && n.tick - all[i - 1].end > S) since = n.tick
            if (next != null && next.tick - n.end < S && next.end - since > body.breath * S) { since = next.tick; fixed++; n.copy(length = (n.length - S * 3 / 2).coerceAtLeast(60)) } else n }
    }
    if (body.hands || body.strings > 0) {
        // What is struck together: a sixteenth or less apart.
        val groups = ArrayList<MutableList<Note>>(); for (n in all) { val g = groups.lastOrNull(); if (g != null && n.tick - g[0].tick <= S / 2) g += n else groups += arrayListOf(n) }
        all = groups.flatMap { g -> val s = g.sortedBy { it.pitch }
            if (body.strings > 0) { val top = s.last().pitch; val k = s.filter { top - it.pitch <= 31 }.takeLast(body.strings); fixed += s.size - k.size; k }
            else { val low = s.filter { it.pitch - s[0].pitch <= 14 }; val high = (s - low.toSet()).let { h -> h.filter { h.last().pitch - it.pitch <= 14 } }; fixed += s.size - low.size - high.size; low.takeLast(5) + high.takeLast(5) } }
    }
    return all.map { if (it.end > end) it.copy(length = (end - it.tick).coerceAtLeast(1)) else it }.sortedWith(compareBy({ it.tick }, { it.pitch })) to fixed
}

// ---- drums ----

/** How hard the end of a block turns over: by how far the tension has to go. 0 nothing, 3 everything stops. */
private fun turning(b: Block): Int = when { b.next == null || b.next == b.scene -> 1; b.next == Scene2.Hook -> 3; b.next == Scene2.Break || b.next == Scene2.Outro -> 1; else -> 2 }

/** Four bars from bar [from] of the block. */
internal fun BeatPlan.drumsIn(b: Block, from: Int, swell: Int): List<Strike> {
    val out = ArrayList<Strike>(); val shape = shaped(BeatNode.Drums); val full = b.scene == Scene2.Hook || b.busy >= 70; val base = from * B; val last = from + 4 >= b.bars
    val big = of(BeatNode.Drums, "kit", true); val rock = g.hats[0].first == Hats.Ride; val hard = when (shape.mood) { BeatMood.Hard -> 5; BeatMood.Dreamy, BeatMood.Warm -> -6; else -> 0 }
    fun hit(p: Place, step: Int, loud: Int, more: Int = 0) { if (step !in 0 until 64) return; val d = of(BeatNode.Drums, "arm ${p.name} $step"); val crumb = if (g.loose == 0) 0 else d.of(-g.loose / 3..g.loose / 3)
        val v = (loud + hard + d.of(-3..3) + swell(base + step) * 7 / 100).coerceIn(8, 100); out += Strike(p, (tick(step) + more + crumb).coerceAtLeast(0), v) }
    if (b.scene == Scene2.Intro || b.scene == Scene2.Outro || b.scene == Scene2.Break) {
        if (b.scene == Scene2.Outro) { hit(Place.Kick, 0, 96); hit(Place.Crash, 0, if (dust) 36 else 56); return out }
        if (b.scene == Scene2.Intro && !last) return out
        // Somebody keeps the time from the next room.
        if (rock) for (s in 0 until 48 step 4) hit(Place.Hat2, s, if (s % 16 == 0) 52 else 40) else if (big.chance(65) || b.scene == Scene2.Break) for (s in 0 until 56 step 2) hit(Place.Hat, s, if (s % 8 == 0) 50 else if (s % 4 == 0) 42 else 30)
        if (b.next != null) { if (rock) for ((i, s) in listOf(56, 58, 60, 61, 62, 63).withIndex()) hit(if (i < 2) Place.Tom else Place.Snare, s, 62 + i * 6) else out += Strike(Place.Fx, (64 * S - swell).coerceAtLeast(0), 60) }
        return out
    }
    val feet = if (full) kick else light
    // A verse that has gone on takes a breath: two beats without a foot.
    val hush = b.scene == Scene2.Verse && b.half == 1 && !rock
    for (s in feet) if (!(hush && s in 24 until 32)) hit(Place.Kick, s, if (s % 16 == 0) 98 else if (s % 2 != 0 && s + 1 in kick) 68 else 88)
    val soft = g.style == BeatStyle.Lofi && big.chance(45); val clap = big.chance(g.clap)
    for (two in 0 until 2) for (x in g.back) { val s = two * 32 + x; hit(if (soft) Place.Snare2 else Place.Snare, s, if (full) 97 else 91, late); if (clap && (full || b.half == 1 || b.scene == Scene2.Pre)) hit(Place.Clap, s, if (full) 84 else 66, late) }
    // Hardly there, only where the style has them, and never on a foot.
    val ghost = (g.ghosts.size * (3 + shape.complexity * 3)).coerceAtMost(48)
    for (two in 0 until 2) for (x in g.ghosts) { val s = two * 32 + x; val d = of(BeatNode.Drums, "ghost $s ${if (full) "h" else "v"}"); if (s !in kick && d.chance(ghost)) hit(Place.Snare2, s, (if (g.half) 44 else 22) + d.of(12)) }
    hats(b, full, big.of(100), ::hit)
    // One voice more: an even round that goes its own way across the bar, and is back every second one.
    val hand = big.pick(*g.hands.toTypedArray()); val wants = b.busy + (shape.complexity - 3) * 12
    if (spheres.isNotEmpty() && wants >= 40) { for ((i, line) in spheres.withIndex()) if (i == 0 || wants >= 70) for (s in line) if (s in base until base + 64 && (s - base) % 32 !in g.back) hit(if (i == 0) hand else Place.Rim, s - base, (if (i == 0) 50 else 42) + lean[s % 16] / 8) }
    else if (!rock && wants >= 60 || rock && wants >= 80) { val per = if (timeline.any { it >= 16 }) 32 else 16; for (at in 0 until 64 step per) for (x in timeline) { val s = at + x; if (s % 32 in g.back && hand != Place.Snap) continue; if (full || at % 32 == 0 || per == 32) hit(hand, s, (if (hand == Place.Shaker) 34 else 42) + lean[s % 16] / 7) } }
    if (from == 0) hit(Place.Crash, 0, if (dust) (if (full) 40 else 26) else if (full) 62 else 40)
    return turned(b, out, last, full, swell, ::hit)
}

private fun BeatPlan.hats(b: Block, full: Boolean, die: Int, hit: (Place, Int, Int, Int) -> Unit) {
    val shape = shaped(BeatNode.Drums); val big = of(BeatNode.Drums, "hats", true); val busy = b.busy + (shape.complexity - 3) * 10; val open = big.pick(if (g.half) listOf(2, 6, 10, 14, 14) else listOf(6, 14, 14, 10))
    val kind = big.pick(*(if (Gift.Percussion in gifts && other!!.half == g.half && other.hats[0].first != Hats.Ride) other.hats else g.hats).toTypedArray())
    for (bar in 0 until 4) {
        val at = bar * B; val d = of(BeatNode.Drums, "hats $bar ${b.key}"); val opens = full && (bar % 2 == 1 || busy > 85)
        when (kind) {
            Hats.Runs -> {
                val runs = HashMap<Int, Int>(); val many = if (busy < 45) d.of(0..1) else if (busy < 75) d.of(1..2) else d.of(1..3)
                // They run into the snare, out of it, or over the end of the line: where something is about to happen.
                repeat(many) { val x = d.pick(6 to 7, 14 to if (bar == 3) 9 else 6, 10 to 4, 2 to 2, 4 to 2, 12 to 3); runs[x] = d.pick(4 to 6, 3 to 5, 6 to 4, 8 to if (busy > 70) 2 else 0) }
                for (s in 0 until B) { if (runs.keys.any { s in it..it + 1 } || (opens && s == open)) continue; if (s % 2 != 0 && !(die < 14 && busy > 55)) continue; hit(Place.Hat, at + s, (if (s % 4 == 0) 78 else if (s % 2 == 0) 62 else 44) + d.of(8) - 4, 0) }
                for ((x, n) in runs.entries.sortedBy { it.key }) { val up = d.chance(60); for (i in 0 until n) hit(if (n > 4 && i % 2 == 1) Place.Hat2 else Place.Hat, at + x, (if (up) 40 + 42 * i / (n - 1) else 80 - 38 * i / (n - 1)), i * 2 * S / n) }
                if (opens) hit(Place.OpenHat, at + open, 58, 0)
            }
            Hats.Threes -> {
                val three = big.let { _ -> of(BeatNode.Drums, "threes", true).pick(listOf(0, 3, 6, 8, 11, 14) to 7, listOf(0, 3, 6, 9, 12, 14) to 4, listOf(0, 3, 6, 10, 12, 14) to 3, listOf(0, 2, 3, 6, 8, 11, 14) to 3) }
                val run = if (busy > 50) d.pick(-1 to 3, 6 to 3, 11 to 4, 14 to 5) else d.pick(-1 to 6, 14 to 3)
                for (s in three) if (s != run) hit(Place.Hat, at + s, (if (s == 0 || s == 8) 80 else 63) + d.of(10) - 5, 0)
                if (run >= 0) { val n = d.pick(3 to 6, 4 to 4, 6 to 2); for (i in 0 until n) hit(Place.Hat, at + run, 46 + 34 * i / (n - 1), i * 2 * S / n) }
                if (opens) hit(Place.OpenHat, at + open, 52, 0)
            }
            Hats.Ride -> { val loud = big.let { _ -> of(BeatNode.Drums, "top", true).pick(Place.OpenHat to 6, Place.Crash to 3, Place.Perc to 4) }; val by = if (full && loud != Place.Perc) 4 else if (busy < 35) 4 else 2
                for (s in 0 until B step by) hit(if (full) loud else Place.Hat, at + s, (if (s % 4 == 0) 74 else 54) - (if (full) 6 else 0), 0); if (!full && bar % 2 == 1) hit(Place.OpenHat, at + 14, 48, 0) }
            Hats.Train -> { for (s in 0 until B) if (s % 8 != 4) hit(Place.Snare2, at + s, if (s % 2 == 0) 33 else 23, 0); for (s in listOf(4, 12)) hit(Place.Hat2, at + s, 46, 0); if (full) for (s in 0 until B step 4) hit(Place.Perc, at + s, 50, 0) }
            Hats.Eighths -> {
                val between = ((busy - 40) / 3).coerceIn(2, 28)
                for (s in 0 until B) { if (opens && s == open) continue; if (s % 2 != 0 && !d.chance(between)) continue; if (dust && s % 2 == 0 && s % 4 != 0 && d.chance(4)) continue
                    hit(Place.Hat, at + s, 24 + lean[s] * 46 / 100 + d.of(8) - 4 - (if (g.style == BeatStyle.Lofi) 12 else 0), -4) }
                if (opens) hit(Place.OpenHat, at + open, if (dust) 38 else 50, -4)
            }
        }
    }
}

/** The end of four bars. What stands there makes way for it. */
private fun BeatPlan.turned(b: Block, four: List<Strike>, last: Boolean, full: Boolean, swell: Int, @Suppress("UNUSED_PARAMETER") hit: (Place, Int, Int, Int) -> Unit): List<Strike> {
    val how = if (last) turning(b) else 0; val d = of(BeatNode.Drums, "turn ${b.key} ${b.next} $last"); val shape = shaped(BeatNode.Drums)
    fun until(step: Int) = four.filter { it.tick < step * S - S / 3 }
    fun on(p: Place, step: Int, loud: Int, more: Int = 0) = Strike(p, tick(step) + more, loud)
    val rock = !g.half && !dust && g.style != BeatStyle.RnB
    if (how == 0) return if (d.chance(18 + shape.complexity * 6) && Turn2.Drums in turns) four + (if (g.half) listOf(on(Place.Snare2, 62, 48), on(Place.Snare2, 63, 60)) else if (rock) listOf(on(Place.Tom, 62, 70), on(Place.Tom, 63, 74)) else listOf(on(Place.Kick, 62, 80), on(Place.Snare2, 63, 40))) else four
    if (how == 1) return until(60) + (if (g.half) (0 until 4).map { on(Place.Snare2, 60, 44 + it * 10, it * S) } else if (rock) listOf(on(Place.Snare, 60, 92), on(Place.Tom, 62, 84), on(Place.Tom, 63, 88)) else listOf(on(Place.Snare, 60, 92, late), on(Place.Snare2, 62, 40), on(Place.Snare, 63, 62)))
    // Into a hook: the floor is pulled away, or a run up to it, and a cymbal that comes up behind.
    val up = if (how == 3 && swell < 64 * S && !rock) listOf(Strike(Place.Fx, 64 * S - swell, 60)) else emptyList()
    return up + if (rock) when (d.of(3)) {
        0 -> until(56) + listOf(56 to Place.Snare, 57 to Place.Snare, 58 to Place.Tom, 59 to Place.Tom, 60 to Place.Tom, 61 to Place.Low, 62 to Place.Low, 63 to Place.Low).mapIndexed { i, (s, p) -> on(p, s, 78 + i * 2) }
        1 -> until(60) + listOf(on(Place.Snare, 60, 96), on(Place.Kick, 60, 96), on(Place.Crash, 60, 74))
        else -> until(56) + listOf(56, 58, 60, 61, 62, 63).mapIndexed { i, s -> on(Place.Snare, s, 68 + i * 5) }
    } else if (g.half) when (d.of(if (how == 3) 5 else 3)) {
        0 -> until(60) + on(Place.Kick, 60, 92)
        1 -> until(57) + (0 until 6).map { on(Place.Snare2, 60, 42 + it * 8, it * 4 * S / 6) }
        2 -> until(56) + listOf(on(Place.Snare, 56, 96), on(Place.Snare2, 59, 60), on(Place.Snare2, 62, 72))
        3 -> until(52) + listOf(on(Place.Snare, 56, 98), on(Place.Clap, 56, 88))
        else -> until(48) + listOf(on(Place.Tom, 56, 66), on(Place.Tom, 59, 72), on(Place.Tom, 62, 80))
    } else when (d.of(4)) {
        0 -> until(60)
        1 -> until(58) + listOf(on(Place.Snare, 60, 92, late), on(Place.Snare, 63, 66))
        2 -> until(56) + listOf(on(Place.Kick, 56, 88), on(Place.Kick, 58, 84), on(Place.Snare, 60, 94, late))
        else -> until(61) + listOf(on(Place.Snare2, 62, 46), on(Place.Snare2, 63, 58))
    }
}

// ---- bass ----

internal fun BeatPlan.bassIn(b: Block): List<Note> {
    if (b.scene == Scene2.Intro || b.scene == Scene2.Break) return emptyList()
    val shape = shaped(BeatNode.Bass); val spans = chords(b); val big = of(BeatNode.Bass, "line", true); val body = bodyOf(bassSound); val slides = bassSound.startsWith("Slide 808")
    val kind = if (slides) Under.Slides else big.pick(*g.under.filter { it.first != Under.Slides }.ifEmpty { listOf(Under.Leans to 1) }.toTypedArray()); val floor = if (slides) 28 else if (kind == Under.Drives || kind == Under.Locked) 28 else 29
    fun low(pc: Int) = floor + (pc + root - floor).mod(12)
    fun at(step: Int) = spans.lastOrNull { it.step <= step } ?: spans[0]
    if (b.scene == Scene2.Outro) return played(BeatNode.Bass, "end", listOf(Idea(0, 14, low(spans[0].chord.root), 100)), b.steps)
    val feet = (0 until b.steps).filter { it % 64 in (if (b.scene == Scene2.Hook || b.busy >= 70) kick else light) }; val short = big.chance(35); val steady = big.chance(65)
    val starts = spans.map { it.step }.toSet(); val out = ArrayList<Idea>()
    val on = when (kind) {
        Under.Drives -> (0 until b.steps step 2).filter { steady || b.scene == Scene2.Hook || it % 16 in listOf(0, 4, 6, 8, 10, 14) }
        Under.Locked -> if (b.sung) feet else if (g.hold == Hold3.Riff) (0 until b.steps step 2).toList() else feet
        Under.Steps -> if (swing > 57 || big.chance(25)) (0 until b.steps step 4).toList() else (0 until b.steps step 8).toList()
        else -> feet.filter { s -> s in starts || !of(BeatNode.Bass, "rest ${s % 64}").chance(if (slides) 14 else if (g.style == BeatStyle.Lofi) 30 else 16) }
    }.let { (it + starts).distinct().sorted() }
    on.forEachIndexed { i, s ->
        val d = of(BeatNode.Bass, "note ${s % LOOP2} ${b.key}"); val next = on.getOrNull(i + 1) ?: b.steps; val here = at(s); val then = at(next.coerceAtMost(b.steps - 1)).chord; val base = low(here.chord.root); val gap = next - s; val change = next in starts || next == b.steps
        val to = if (next == b.steps) low(chords(b)[0].chord.root) else low(then.root)
        when (kind) {
            Under.Slides -> {
                // At the end of a line it slides: up an octave, a fifth, or into what comes next.
                val high = s !in starts && gap <= 4 && d.chance(24); val p = if (high) base + 12 else if (s !in starts && d.chance(9)) low(here.chord.pcs[2]) else base
                val long = minOf(gap, if (short && s % 16 < 8 && next > s - s % 16 + 8) 8 - s % 16 else 14); val v = if (s in starts) 113 else 102
                val may = (if (g.style == BeatStyle.Drill) 78 else 44) + (shape.complexity - 3) * 9 + if (Turn2.Bass == turns[(s % LOOP2) / 32]) 20 else 0
                if (!high && gap >= 5 && (next % 32 == 0 || (next - 1) / 32 != s / 32) && d.chance(if (next % 64 == 0) may else may * 2 / 3)) {
                    val room = minOf(gap, 16); val go = s + room - if (room >= 10) d.pick(listOf(4, 6, 4)) else 3
                    val far = when (d.of(6)) { 0, 1 -> p + 12; 2 -> p + 7; 3 -> if (to > p) to else if (to + 12 - p <= 12) to + 12 else p + 7; 4 -> p + if (scale.minor) 3 else 4; else -> if (p - 5 >= 26) p - 5 else p + 7 }.coerceIn(24, 60).let { if (it == p) p - 5 else it }
                    out += Idea(s, go - s, p, v, tied = true); out += Idea(go, s + room - go, far, v)
                } else out += Idea(s, long.coerceAtLeast(1), p, v)
            }
            Under.Drives, Under.Locked -> { val lead = s == next - 2 && change && to != base && d.chance(50); val p = if (lead) to + (if (to > base) -2 else 2) else if (g.hold == Hold3.Riff && b.sung) base + riff(s) else base
                out += Idea(s, minOf(gap, if (kind == Under.Locked && b.sung) 2 else 4), p, 88 + lean[s % 16] / 5) }
            Under.Steps -> { val fifth = base.let { if (it + 7 <= 47) it + 7 else it - 5 }; val walk = on.size > 1 && on[1] - on[0] == 4; val tones = listOf(0, (here.chord.pcs[1] - here.chord.root).mod(12), 7, 9)
                val p = if (walk) base + (if (s / 16 % 2 == 0) tones[s % 16 / 4] else tones[(4 - s % 16 / 4) % 4] + if (s % 16 == 0) 12 else 0) else if (s % 16 == 0) base else fifth
                if (!walk && change && s % 16 == 8 && to != base && d.chance(55)) { val up = to > base; out += Idea(s, 3, fifth, 96); val line = (24..60).filter { (it - root).mod(12) in scale.chords }; (if (up) line.filter { it < to }.takeLast(2) else line.filter { it > to }.take(2).reversed()).forEachIndexed { k, x -> out += Idea(s + 4 + k * 2, 2, x, 94) } }
                else out += Idea(s, minOf(gap, if (walk) 4 else 7), p, if (s % 16 == 0) 106 else 98) }
            Under.Leans -> {
                val open = s !in starts; val word = turns[(s % LOOP2) / 32] == Turn2.Bass
                val p = when {
                    !open -> base
                    // A step away from where the next chord stands, from the scale or right beside it.
                    change && gap <= 6 && to != base && d.chance(38 + shape.complexity * 6) -> if (d.chance(30)) to + (if (d.chance(50)) 1 else -1) else (to - 4..to + 4).filter { it != to && abs(it - to) <= 2 && (it - root).mod(12) in scale.chords }.let { if (it.isEmpty()) base else d.pick(it) }
                    d.chance(if (word) 26 else 13) -> base + 12
                    d.chance(if (word) 34 else 14) -> low(here.chord.pcs[2]).let { if (it < base) it + 12 else it }
                    d.chance(if (word) 24 else 6) -> low(here.chord.pcs[3 % here.chord.pcs.size]).let { if (it < base) it + 12 else it }
                    else -> base
                }
                out += Idea(s, minOf(gap, if (s in starts) 7 else 5), p, if (!open) 110 else 92 + lean[s % 16] / 9)
                if (gap >= 6 && open.not() && shape.complexity >= 4 && d.chance(30) && (s + gap - 1) % 64 !in kick) out += Idea(s + gap - 1, 1, base, 56)  // a dead note on the way
            }
        }
    }
    val lag = if (g.loose == 0) 0 else late / 3
    // Before a hook the floor goes.
    val cut = if (b.next == Scene2.Hook && b.scene != Scene2.Hook && !g.hats.any { it.first == Hats.Ride }) b.steps - 8 else b.steps
    val all = out.filter { it.step < cut }.map { if (it.step + it.long > cut) Idea(it.step, cut - it.step, it.pitch, it.loud, false) else it }
    // An 808 that slides needs the two to overlap; the engine does the rest.
    val made = all.sortedBy { it.step }.mapIndexed { i, x -> val n = all.sortedBy { it.step }.getOrNull(i + 1); val at = (tick(x.step) + lag).coerceAtLeast(0); val v = x.loud + of(BeatNode.Bass, "touch ${x.step % LOOP2}").of(-3..3) + swell(x.step) * 5 / 100
        val end = if (x.tied && n != null) tick(n.step) + lag + S * 5 / 4 else tick(x.step + x.long) + lag - S / 7
        Note(at, (minOf(end, b.steps * S) - at).coerceAtLeast(40), x.pitch, v.coerceIn(30, 122)) }
    return if (slides) made else playable(made, body).first
}

/** What the riff of a verse does over its lowest string at a step: home nearly always, dark neighbours where it opens. */
private fun BeatPlan.riff(step: Int): Int { val d = of(BeatNode.Groove, "riff ${step / 32 % 2}", true); val open = listOf(d.pick(listOf(10, 12, 14)), 14); val dark = d.pick(listOf(1, 3), listOf(3, 1), listOf(6, 5), listOf(8, 7), listOf(3, 5), listOf(10, 8))
    return if (step % 32 < 16) 0 else (step % 16).let { s -> if (s >= open[0]) dark[if (s >= open[1]) 1 else 0].let { x -> if ((x).mod(12) in scale.chords) x else scale.chords.last { it <= x } } else 0 } }
private fun <T> Dice.pick(vararg all: List<T>): List<T> = all[of(all.size)]

// ---- chords ----

/** The chord as near to where the hand was as it gets. Whole numbers; the same voices never move further than they must. */
internal fun lead(pcs: List<Int>, root: Int, last: List<Int>?, middle: Int, parallel: Boolean): List<Int> {
    val tones = pcs.let { if (it.size > 4) it.drop(1) else it }.map { (it + root).mod(12) }; val n = tones.size; var best: List<Int>? = null; var cost = Int.MAX_VALUE
    for (turn in 0 until n) for (octave in -1..1) for (open in 0..1) {
        var p = middle - 7 + (tones[turn] - middle + 7).mod(12) + octave * 12
        val v = ArrayList<Int>(); for (i in 0 until n) { val pc = tones[(turn + i) % n]; while (p.mod(12) != pc) p++; v += p; p++ }
        // Opened up: the second voice from the top an octave down.
        if (open == 1) { if (n < 4) continue; v[n - 2] = v[n - 2] - 12; v.sort() }
        var c = abs(v.sum() - middle * n) * 3 / n
        if (last != null) { val k = minOf(n, last.size); for (i in 0 until k) c += abs(v[n - 1 - i] - last[last.size - 1 - i]) * 4
            if (!parallel && k == n) for (i in 0 until n) for (j in i + 1 until n) if ((v[j] - v[i]) % 12 == 7 && (last[j] - last[i]) % 12 == 7 && v[i] != last[i]) c += 6 }
        if (v[1] - v[0] == 1) c += 10; for (i in 0 until n - 1) if (v[i + 1] - v[i] == 1) c += 5
        if (v[0] < 50 && v[1] - v[0] < 5) c += 8
        if (v[n - 1] - v[0] > 19) c += 6
        if (c < cost) { cost = c; best = v }
    }
    return best!!
}

/** How far the voices of a row of chords go altogether, for a test and a report. */
internal fun travel(row: List<List<Int>>): Int = row.zipWithNext { a, b -> val k = minOf(a.size, b.size); (0 until k).sumOf { abs(a[a.size - 1 - it] - b[b.size - 1 - it]) } }.sum()

/** What a seat plays, or nothing where he sits out. */
internal fun BeatPlan.seatIn(s: Seat, sound: String, play: Play, b: Block): List<Note> {
    val hook = b.scene == Scene2.Hook || b.scene == Scene2.Bridge || b.scene == Scene2.Outro
    if (s.who == "needle") return played(BeatNode.Chords, "needle", listOf(Idea(0, b.steps, 60, 100)), b.steps, touch = 0)
    if (b.scene == Scene2.Intro || (b.scene == Scene2.Break && s.id != 3)) return if (b.scene == Scene2.Intro && g.harmonies && (s.id == 3 || (s.hook.not() && s.id == 6))) chordsBy(s, sound, play, b) else emptyList()
    if (hook && !s.hook || !hook && !s.verse || b.busy < s.from && b.scene != Scene2.Bridge) return emptyList()
    if (b.scene == Scene2.Outro && s.id != 3) return emptyList()
    return chordsBy(s, sound, play, b)
}

internal fun BeatPlan.chordsBy(s: Seat, sound: String, how: Play, b: Block): List<Note> {
    val shape = shaped(BeatNode.Chords); val body = bodyOf(sound); val d = of(BeatNode.Chords, "hand ${if (s.who == "right") "left" else s.who}", true); val spans = chords(b); val out = ArrayList<Idea>()
    val voice = shape.voice; val low = b.sung && voice != Voice.None
    // A voice wants the middle: in a verse the hand goes down a little and plays less.
    val middle = s.middle + (when (shape.mood) { BeatMood.Dark -> -4; BeatMood.Bright -> 4; BeatMood.Dreamy -> 2; else -> 0 }) - if (low) 4 else 0
    val play = if (b.scene == Scene2.Break || (low && voice == Voice.Rap && how in listOf(Play.Pulse, Play.Push) && shape.complexity < 4)) Play.Hold else how
    val loud = (when (play) { Play.Hold -> 76; Play.Chug, Play.Ring -> 104; Play.Strum -> 94; else -> 86 }) + (b.busy - 60) / 8 - (if (low) 6 else 0) + (if (shape.mood == BeatMood.Hard) 6 else 0)
    var hand: List<Int>? = null; val row = spans.map { x -> lead(if (s.id == 5 && x.chord.pcs.size > 3) x.chord.pcs.drop(1) else x.chord.pcs, root, hand, middle, g.parallel).also { hand = it } }
    val order = d.pick(listOf(0, 1, 2, 3, 4, 3, 2, 1), listOf(0, 2, 1, 3, 2, 4, 3, 1), listOf(0, 1, 3, 1, 2, 1, 4, 1), listOf(0, 3, 2, 4, 1, 3, 2, 3), listOf(0, 2, 3, 4, 2, 3, 1, 2))
    // The hand falls where the kick doesn't, or right with it: decided once.
    val gaps = (0 until B).filter { it % 32 !in g.back && it !in kick.map { k -> k % 16 } && lean[it] >= 25 }; val with = d.chance(45)
    val push = (listOf(0) + (if (with) kick.filter { it in 1 until 16 } else gaps.filter { it in listOf(3, 6, 7, 10, 11, 14) }).let { c -> if (c.isEmpty()) listOf(6, 10) else c }.let { c -> List(1 + shape.complexity / 2) { d.pick(c) } }).distinct().sorted()
    val lazy = List(2) { d.pick(listOf(0, 10), listOf(0, 6, 10), listOf(0, 7), listOf(0, 3, 10), listOf(0, 6, 11), listOf(0, 8, 14), listOf(0, 10, 13)) }
    val strum = d.pick(listOf(0, 2, 4, 6, 8, 10, 12, 14), listOf(0, 3, 6, 8, 10, 12, 14), listOf(0, 4, 6, 8, 12, 14), listOf(0, 6, 8, 14), listOf(0, 4, 6, 10, 12, 14)); val lick = d.pick(listOf(10, 11, 14), listOf(6, 7, 10), listOf(11, 12, 14), listOf(7, 10, 13))
    val rolls = of(BeatNode.Chords, "roll", true).pick(listOf(0, 1, 3, 0, 1, 3, 2, 3), listOf(1, 0, 3, 1, 0, 3, 1, 2), listOf(2, 1, 3, 2, 1, 3, 2, 0), listOf(0, 2, 1, 3, 0, 2, 1, 3))
    val chop = d.pick(listOf(0, 6, 10, 16, 22, 26), listOf(0, 3, 6, 10, 16, 19, 22, 26), listOf(0, 10, 16, 26), listOf(0, 6, 12, 16, 22, 28), listOf(0, 4, 10, 16, 20, 26), listOf(0, 7, 10, 16, 23, 26), listOf(0, 8, 14, 16, 24, 30)); val shapes3 = List(3) { d.of(3) }
    fun chord(step: Int, long: Int, v: List<Int>, l: Int, tied: Boolean = false) { for ((i, p) in v.withIndex()) out += Idea(step, long, p, l - (v.size - 1 - i) * 2, tied) }
    val low0 = if (g.hold == Hold3.Riff) 36 else 40
    fun power(c: Chord) = (low0 + (c.root + root - low0).mod(12)).let { listOf(it, it + 7, it + 12) }
    for ((n, x) in spans.withIndex()) {
        val v = row[n]; val c = x.chord; val wave = swell(x.step, SkyTarget.Modulation) * 12 / 100
        // The fourth where the third would be, until it falls.
        val fourth = if (x.held && play in listOf(Play.Hold, Play.Pulse, Play.Push, Play.Lazy)) { val t = (c.pcs[1] + root).mod(12); val f = (c.root + 5 + root).mod(12); v.map { if (it.mod(12) == t) it + (f - t).mod(12) else it }.distinct() } else null
        fun at(step: Int) = if (fourth != null && step < x.step + x.long / 2) fourth else v
        when (play) {
            Play.Hold -> if (fourth != null) { chord(x.step, x.long / 2, fourth, loud + wave, true); chord(x.step + x.long / 2, x.long - x.long / 2, v, loud - 4 + wave) } else chord(x.step, x.long, v, loud + wave, body.tied)
            Play.Pick -> { val r = into(c.root + root, middle - 14, middle - 3); val t = (c.pcs[1] - c.root).mod(12); val o = if (s.who == "clean") (v + (v[0] + 12)) else listOf(r, r + (c.pcs[2] - c.root).mod(12), r + 12, r + 12 + t, r + 12 + (c.pcs[2] - c.root).mod(12))
                for (k in 0 until x.long step 2) { if (low && k % 8 == 6 && voice == Voice.Rap) continue; out += Idea(x.step + k, if (k % 16 == 0) 6 else 3, o[order[k / 2 % 8] % o.size], loud + lean[(x.step + k) % 16] / 7 - 9) } }
            Play.Pulse -> for (k in 0 until x.long step 4) chord(x.step + k, 3, at(x.step + k), loud - if (k % 16 == 0) 0 else if (k % 8 == 0) 5 else 11)
            Play.Push -> for (at0 in 0 until x.long step B) push.forEachIndexed { i, p -> if (at0 + p < x.long) chord(x.step + at0 + p, minOf(push.getOrNull(i + 1) ?: B, x.long - at0) - p, at(x.step + at0 + p), loud - if (i == 0) 0 else 9) }
            Play.Lazy -> for (at0 in 0 until x.long step B) { val bar = (x.step + at0) / B; val t = of(BeatNode.Chords, "touch ${bar % 8}"); val on = (if (bar % 4 == 3 && t.chance(50)) lazy[1] + 14 else lazy[bar % 2]).distinct().filter { it < x.long - at0 }
                on.forEachIndexed { i, p -> chord(x.step + at0 + p, (on.getOrNull(i + 1) ?: minOf(B, x.long - at0)) - p, if (i == 0) at(x.step + at0) else at(x.step + at0 + p).takeLast(if (i % 2 == 1) 2 else 3), if (i == 0) loud else loud - 14) }
                if (body.hands && t.chance(70) && !low) out += Idea(x.step + at0, minOf(7, x.long - at0), into(c.root + root, 43, 54), loud - 24) }
            Play.Ring -> { val riff = b.scene != Scene2.Verse; for (at0 in 0 until x.long step B) if (!riff) chord(x.step + at0, 2, power(c), loud) else { val on = strum.filter { it < x.long - at0 }; on.forEachIndexed { i, p -> chord(x.step + at0 + p, (on.getOrNull(i + 1) ?: minOf(B, x.long - at0)) - p, power(c), if (p % 8 == 0) loud + 4 else loud - 8) } } }
            Play.Chug -> for (k in 0 until x.long) { val step = x.step + k; val dig = if (g.hold == Hold3.Riff) step % 64 in kick || step % 4 == 0 else step % 2 == 0
                if (dig) { val base = if (g.hold == Hold3.Riff) into(root, 31, 42) + riff(step) else power(c)[0]; chord(step, 1, if (g.hold == Hold3.Riff && riff(step) != 0) listOf(base, base + 7, base + 12) else listOf(base, base + 7), if (step % 4 == 0) loud + 4 else loud - 8) } }
            Play.Strum -> for (at0 in 0 until x.long step B) { val r = into(c.root + root, 40, 51); val f = if (r >= 45) r - 5 else r + 7
                out += Idea(x.step + at0, 4, r, loud + 6); if (at0 + 8 < x.long) out += Idea(x.step + at0 + 8, 4, f, loud); chord(x.step + at0 + 4, 2, v, loud); if (at0 + 12 < x.long) chord(x.step + at0 + 12, 2, v, loud + 2)
                for (u in listOf(6, 10, 14)) if (at0 + u < x.long && of(BeatNode.Chords, "up ${(x.step + at0) / B % 4} $u").chance(if (b.busy > 60) 62 else 36)) chord(x.step + at0 + u, 1, v.takeLast(3), loud - 24) }
            Play.Off -> for (at0 in 0 until x.long step B) { val bar = (x.step + at0) / B
                if (s.who == "guitar") { if (bar % 2 == 1) lick.forEachIndexed { i, p -> if (at0 + p < x.long) { val top = v.last() - i * 2; val a = snap(top); out += Idea(x.step + at0 + p, if (i == 2) 3 else 1, a, loud - i * 4); out += Idea(x.step + at0 + p, if (i == 2) 3 else 1, snap(a - 4), loud - 4 - i * 4) } } }
                else for (p in listOf(2, 6, 10, 14)) if (at0 + p < x.long && (p != 14 || bar % 2 == 0)) chord(x.step + at0 + p, 1, v, loud - if (p % 8 == 2) 0 else 6) }
            // Thumb, first and middle finger, never the same string twice in a row, in threes against the four, and the short string on top ringing through it.
            Play.Roll -> { val high = into(c.root + root + 7, 67, 78).let { h -> if (h > body.high) h - 12 else h }; val strings = listOf(v[0], v[1 % v.size], v[2 % v.size], high); val slow = b.sung || b.busy < 62
                for (k in 0 until x.long step (if (slow) 2 else 1)) { val i = (x.step + k) / (if (slow) 2 else 1) % 8; out += Idea(x.step + k, 2, strings[rolls[i]], loud + (if (i in listOf(0, 3, 6)) 6 else -5) - (if (rolls[i] == 3) 8 else 0)) } }
            Play.Chop -> { val from = x.step / 32 * 32; for (two in from until x.end step 32) chop.forEachIndexed { i, p -> val step = two + p; if (step in x.step until x.end) { val end = minOf(two + (chop.getOrNull(i + 1) ?: 32), x.end); val part = (if (p % 16 == 0) 0 else shapes3[i % 3]); chord(step, end - step, when (part) { 0 -> v; 1 -> v.takeLast(3); else -> v.takeLast(2) }, loud + 4 - part * 7) } } }
        }
    }
    val lag = (if (g.loose == 0) 0 else 6) + if (s.who == "right") 5 else 0
    val notes = played(BeatNode.Chords, s.who.ifEmpty { "hand" }, out, b.steps, lag, body)
    // Fingers don't land at once.
    val roll = if (play == Play.Strum) 10 else if (body.strings > 0) 5 else if (body.hands || play == Play.Hold) 7 else 0
    val spread = notes.groupBy { it.tick / (S / 2) }.values.flatMap { c -> c.sortedBy { it.pitch }.let { all -> if (play == Play.Strum && (c.minOf { it.tick } + S / 2) / S % 4 == 2) all.reversed() else all }.mapIndexed { i, n -> val by = i * roll; n.copy(tick = (n.tick + by).coerceAtMost(b.steps * S - 40), length = (n.length - by).coerceAtLeast(40)) } }
    return touched(roomed(playable(spread, body).first, if (g.harmonies) sound + AMPED else sound, b, shape.voice), sound)
}

/** Which notes come from under themselves. In the font (tools/live_sounds.py) a velocity that leaves 3 when divided by 4 starts low and is pulled up: on
 *  the steel one string of a chord while the others lie still, and on both where a line jumps up to something that stays. Nobody else reads it. */
internal fun touched(notes: List<Note>, sound: String): List<Note> {
    if (sound != "Live steel" && sound != "Live fiddle") return notes
    val row = notes.sortedWith(compareBy({ it.tick }, { it.pitch })); val out = ArrayList<Note>(); var i = 0; var last: List<Note> = emptyList()
    while (i < row.size) {
        val c = row.drop(i).takeWhile { it.tick - row[i].tick <= S / 2 }; i += c.size
        val stays = c.maxOf { it.length } >= 3 * S; val fresh = last.isEmpty() || c.map { it.pitch }.toSet() != last.map { it.pitch }.toSet()
        val which = when { !stays || !fresh -> -1; c.size >= 3 -> 1; c.size == 2 -> 0; last.isEmpty() || c[0].pitch > last.maxOf { it.pitch } -> 0; else -> -1 }
        c.forEachIndexed { k, n -> val v = n.velocity.coerceIn(4, 126); out += n.copy(velocity = if (k == which) v / 4 * 4 + 3 else if (v % 4 == 3) v - 1 else v) }
        last = c
    }
    return out
}

/** The nearest note of the scale, downwards first. */
internal fun BeatPlan.snap(p: Int): Int = listOf(0, -1, 1, -2, 2, -3, 3).first { (p + it - root).mod(12) in scale.steps } + p

/** In a verse with somebody on it: softer until there is room, by what this sound was measured to put where words are. */
private fun roomed(notes: List<Note>, sound: String, b: Block, v: Voice): List<Note> {
    if (v == Voice.None || !b.sung) return notes
    var all = notes; repeat(3) { if (crowded(if (toneOf(sound) != null) sound else sound.removeSuffix(AMPED), all, v, b.bars) <= 12) return all; all = all.map { it.copy(velocity = (it.velocity - 8).coerceAtLeast(30)) } }
    return all
}

// ---- the tune ----

private class Sung2(val step: Int, val long: Int, val at: Int, val loud: Int = 0, val tied: Boolean = false)

/** The tune of eight bars in the plan's chords: the motif, what becomes of it, and an end. Null dice names nothing: the hook's own is "tune". */
internal class Tune2(val plan: BeatPlan, private val spans: List<Span>, private val middle: Int, private val what: String, turned: Boolean = false) {
    private val scale = plan.scale; private val steps = scale.steps; private val n = steps.size; private val shape = plan.shaped(BeatNode.Melody)
    private val base = plan.root + 12 * ((middle - 3 - plan.root + 6).floorDiv(12))
    private fun chord(step: Int) = spans.last { it.step <= step }
    /** The tones of a chord that nothing in it rubs against. */
    private fun calm(c: Chord): List<Int> = c.pcs.filter { p -> c.pcs.none { (p - it).mod(12) in listOf(1, 11) } }.ifEmpty { c.pcs.take(3) }
    fun pitch(at: Int, c: Chord): Int { val s = steps[at.mod(n)]; return base + 12 * at.floorDiv(n) + if (s == 10 && 11 in c.pcs && 11 !in steps) 11 else s }
    private fun rests(at: Int, c: Chord) = (pitch(at, c) - plan.root).mod(12) in calm(c)
    private fun home(at: Int, c: Chord): Int = (0..4).firstNotNullOfOrNull { k -> listOf(at - k, at + k).firstOrNull { rests(it, c) } } ?: at
    private val allowUp = scale.up; private val allowDown = scale.down

    private fun lay(c: Cell, from: Int, start: Int): List<Sung2> { var at = start; return c.on.mapIndexed { i, s -> at += c.by[i]; Sung2(from + s, ((c.on.getOrNull(i + 1) ?: 32) - s).coerceAtMost(plan.g.long), at) } }
    private val long = plan.g.long
    /** One way that the motif could go on through eight bars. */
    private fun one(d: Dice, flip: Boolean): List<Sung2> {
        val a = plan.cell.let { c -> if (flip) Cell(c.on, c.by.map { -it }) else c }; val b = plan.answer; val s = d.pick(0 to 3, 2 to 5, 4 to 5, n to 2) + if (flip) 2 else 0
        val first = lay(a, 0, s)
        fun again(two: Int, by: Int) = lay(a, two * 32, s + by)
        fun ended(two: Int, by: Int = 0) = again(two, by).let { l -> l.dropLast(1) + l.last().let { Sung2(it.step, it.long, it.at + d.pick(listOf(-2, -1, 1, 2))) } }
        /** Only its head, and then air. */
        fun cut(two: Int, by: Int) = again(two, by).let { l -> l.take((l.size + 1) / 2).let { h -> h.dropLast(1) + Sung2(h.last().step, long, h.last().at) } }
        /** Its head twice as slow. */
        fun slow(two: Int) = lay(a, 0, s).take(4).filter { it.step * 2 < 32 }.map { Sung2(two * 32 + it.step * 2, minOf(it.long * 2, long * 2), it.at) }
        fun other(two: Int) = lay(b, two * 32, first.last().at + d.of(3) - 1)
        val up = d.pick(0 to 4, 1 to 3, -1 to 3, 2 to 2, -2 to 1)
        val units = d.pick(listOf(first, ended(1), again(2, up), other(3)), listOf(first, other(1), first.map { Sung2(it.step + 64, it.long, it.at) }, ended(3)), listOf(first, again(1, up), again(2, up * 2), slow(3)), listOf(first, cut(1, 0), again(2, up), other(3)), listOf(first, ended(1), other(2), cut(3, 0)), listOf(first, other(1), again(2, 0), slow(3)))
        // Where the word is somebody else's, only the head is said.
        return units.flatMapIndexed { i, u -> if (i > 0 && plan.turns[i] != Turn2.Lead && u.size > 3) u.take(maxOf(2, u.size / 2)) else u }.filter { it.step < LOOP2 }
    }
    private fun settle(l: List<Sung2>, d: Dice): List<Sung2> {
        val out = ArrayList<Sung2>()
        for ((i, x) in l.withIndex()) {
            val c = chord(x.step); val next = l.getOrNull(i + 1); val gap = (next?.step ?: LOOP2) - x.step; var at = x.at
            // The way up and the way down, where the scale has two.
            val before = out.lastOrNull()?.at
            if (allowUp != null && before != null && at > before) while (steps[at.mod(n)] !in allowUp) at++
            if (allowDown != null && before != null && at < before) while (steps[at.mod(n)] !in allowDown) at--
            val leans = x.long >= 4 || x.step % 16 == 0 || i == l.lastIndex || (before != null && abs(at - before) > 2)
            if (leans && !(allowUp != null)) at = home(at, c.chord)
            // Held over from the chord before, and falling into this one.
            if (before != null && x.step == c.step && x.step > 0 && x.long >= 6 && shape.complexity >= 3 && out.last().step + out.last().long >= x.step - 4 && !rests(before, c.chord) && rests(before - 1, c.chord) && d.chance(30 + shape.complexity * 6)) {
                out += Sung2(x.step, 3, before, 5, true); out += Sung2(x.step + 3, x.long - 3, before - 1, -5); continue
            }
            out += Sung2(x.step, minOf(x.long, gap), at)
            // A step in between two notes a third apart, light, off the beat.
            if (next != null && gap >= 4 && abs(next.at - at) == 2 && shape.complexity >= 4 && d.chance(38)) { out[out.lastIndex] = Sung2(x.step, minOf(x.long, gap - 2), at); out += Sung2(next.step - 2 + next.step % 2, 2, (at + next.at) / 2, -14, true) }
        }
        return out.filter { it.step < LOOP2 }.distinctBy { it.step }.sortedBy { it.step }
    }
    private fun good(t: List<Sung2>): Int {
        if (t.size < 5) return -999
        val at = t.map { it.at }; val by = at.zipWithNext { a, b -> b - a }; var s = 0; val top = at.max(); val wide = pitch(top, spans[0].chord) - pitch(at.min(), spans[0].chord)
        s -= abs(wide - 10) * 2 + (wide - 17).coerceAtLeast(0) * 5
        s += by.count { abs(it) in 1..2 } * 14 / by.size
        s -= by.zipWithNext().count { it.first == 0 && it.second == 0 } * 5 + by.count { abs(it) > 4 } * 4
        s -= t.count { x -> val c = chord(x.step).chord; x.long >= 3 && c.pcs.any { ((pitch(x.at, c) - plan.root) - it).mod(12) in listOf(1, 11) } } * 6
        s += at.toSet().size.coerceAtMost(6) * 2 - at.count { it == top }.coerceAtMost(5) * 2
        // The top of it stands late, and not at the very end.
        val peak = t.first { it.at == top }.step; s -= abs(peak - 76) / 12
        s += if (rests(at.last(), chord(t.last().step).chord)) 5 else 0
        s -= abs(at.average().let { kotlin.math.floor(it + 0.5).toInt() } - 3) * 2
        s -= by.windowed(4).count { w -> w.all { it > 0 } || w.all { it < 0 } } * 5
        val want = when (shape.complexity) { 1 -> 14; 2 -> 17; 3 -> 21; 4 -> 25; else -> 30 }; s -= abs(t.size - want) / 2
        return s
    }
    val line: List<Sung2Out>
    init {
        val d = plan.of(BeatNode.Melody, what, true)
        line = List(36) { settle(one(d, turned), d) }.maxBy(::good).map { Sung2Out(it.step, it.long, pitch(it.at, chord(it.step).chord), it.loud, it.tied) }
    }
}
internal class Sung2Out(val step: Int, val long: Int, val pitch: Int, val loud: Int, val tied: Boolean)

/** The tune in a block: whole in a hook, in pieces under a verse, turned over in a bridge. */
internal fun BeatPlan.tuneIn(b: Block, sound: String, tune: Tune2, bridge: Tune2?): List<Note> {
    val shape = shaped(BeatNode.Melody); val body = bodyOf(sound); val v = shape.voice
    val all = when (b.scene) { Scene2.Intro -> return emptyList(); Scene2.Outro -> tune.line.filter { it.step < 32 }; Scene2.Bridge -> (bridge ?: tune).line; else -> tune.line }.filter { it.step < b.steps }
    val kept = when (b.scene) {
        // Under a voice only what falls between the lines.
        Scene2.Verse -> { if (b.half == 0 && (v != Voice.None || of(BeatNode.Melody, "alone", true).chance(45))) return emptyList()
            val odd = if (b.half == 1) 0 else 1; all.filter { it.step / 32 % 2 == odd && (v == Voice.None || it.step % 32 >= 14) } }
        Scene2.Pre -> if (v != Voice.None) return emptyList() else all.filter { it.step % 32 < 16 }
        Scene2.Break -> all.filter { it.step < 64 }
        else -> all
    }
    val more = b.scene == Scene2.Hook && b.nth > 0; val loud = 88 + (b.busy - 70) / 6 - (if (b.sung) 9 else 0) + if (g.harmonies) 10 else 0
    val low = kept.minOfOrNull { it.pitch } ?: 0; val span = ((kept.maxOfOrNull { it.pitch } ?: 0) - low).coerceAtLeast(1)
    val ideas = kept.flatMapIndexed { i, x ->
        val next = kept.getOrNull(i + 1); val tied = body.tied && next != null && next.step - x.step <= x.long + 1 && abs(next.pitch - x.pitch) <= 4 || x.tied
        val l = loud + x.loud + lean[x.step % 16] / 9 - 7 + (x.pitch - low) * 7 / span
        val me = Idea(x.step, x.long, x.pitch, l, tied)
        // The second time somebody sings along, a third or a sixth under it, on what is long.
        if (more && (b.peak || g.harmonies) && !body.mono && x.long >= 4) listOf(me, Idea(x.step, x.long, snap(x.pitch - if ((x.pitch - root).mod(12) in listOf(0, 7)) 8 else 4), l - 14, tied)) else listOf(me)
    }
    val notes = played(BeatNode.Melody, "tune", ideas, b.steps, if (g.loose == 0) 0 else 8, body)
    return touched(roomed(playable(notes, body).first, sound, b, v), sound)
}

/** Another one answers with the end of what was said, where nobody plays; and where the tune lies still, a line that goes the other way. */
internal fun BeatPlan.replyIn(b: Block, sound: String, tune: Tune2): List<Note> {
    val shape = shaped(BeatNode.Melody); val body = bodyOf(sound); val v = shape.voice
    if (b.scene !in listOf(Scene2.Hook, Scene2.Verse, Scene2.Bridge) || (b.sung && (b.half == 0 || v == Voice.Rap))) return emptyList()
    val d = of(BeatNode.Melody, "answer", true); val spans = chords(b); val here = tune.line.filter { it.step < b.steps }; val out = ArrayList<Idea>(); val pace = if (g.half) 2 else if (dust) 2 else 1; val centre = body.middle
    fun at(step: Int) = spans.last { it.step <= step }.chord
    fun calm(c: Chord) = c.pcs.filter { p -> c.pcs.none { (p - it).mod(12) in listOf(1, 11) } }.ifEmpty { c.pcs.take(3) }
    for (two in 0 until b.steps / 32) {
        if (turns[two] == Turn2.Lead && b.busy < 88) continue
        val from = two * 32; val on = here.filter { it.step in from until from + 32 }; val last = on.lastOrNull(); val start = if (last == null) from else maxOf(last.step + pace * 2, from + 14)
        val room = from + 32 - start; if (room < pace * 3) continue
        // Its last steps, turned over: said back.
        val said = on.takeLast(4).zipWithNext { x, y -> x.pitch - y.pitch }.ifEmpty { listOf(-2, -2) }; val many = minOf(said.size + 1, room / pace, 4); val c = at(start)
        var p = into(calm(c)[d.of(calm(c).size)] + root, centre - 5, centre + 6)
        for (i in 0 until many) { val end = i == many - 1; val step = start + i * pace
            if (i > 0) p = snap(p + said[(i - 1) % said.size].coerceIn(-5, 5)); if (end) p = (0..6).firstNotNullOf { k -> listOf(p - k, p + k).firstOrNull { (it - root).mod(12) in calm(at(step)) } }
            out += Idea(step, if (end) minOf(room - i * pace, 8) else pace, p, 80 - i * 3) }
    }
    if (b.peak || b.scene == Scene2.Bridge) {
        // Thirds and sevenths, a step at a time, against the way the tune goes.
        var p = centre - 7; val busy = out.map { it.step / 16 }.toSet()
        for (x in spans) { if (x.step / 16 in busy) continue; val guide = listOfNotNull(x.chord.pcs.getOrNull(1), x.chord.pcs.getOrNull(3) ?: x.chord.pcs.getOrNull(2)); val t = here.filter { it.step in x.step until x.end }; val rises = t.isNotEmpty() && t.last().pitch > t.first().pitch
            p = guide.flatMap { g0 -> (-1..1).map { into(g0 + root, 36, 47) + 24 + it * 12 } }.minBy { q -> abs(q - p) * 3 + abs(q - centre + 6) + if ((q > p) == rises) 2 else 0 }; out += Idea(x.step, minOf(x.long, 14), p, 66, body.tied) }
    }
    return touched(playable(played(BeatNode.Melody, "answer", out.sortedBy { it.step }, b.steps, if (g.loose == 0) 0 else 10, body), body).first, sound)
}
