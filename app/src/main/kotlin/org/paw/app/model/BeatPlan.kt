package org.paw.app.model

import kotlin.math.abs

// The plan of a beat, before a note of it is written: how fast, which notes,
// which sections and how much goes on in them, the chords, where the drums
// lean, and the few notes that every tune in it is made of. Every part reads
// this and none reads another part (docs/beat-maker-v2.md, 2).

internal const val STEP2 = TICKS_PER_QUARTER / 4
internal const val BAR2 = 16
internal const val LOOP2 = 128

internal enum class Scene2(val title: String, val busy: Int, val from: Int, val to: Int) {
    Intro("Intro", 28, 15, 40), Hook("Hook", 76, 80, 65), Verse("Verse", 44, 30, 45), Pre("Pre-hook", 58, 50, 85), Bridge("Bridge", 46, 35, 70), Break("Break", 14, 20, 60), Outro("Outro", 24, 30, 5)
}

/** Eight bars or four of one thing. @param nth the first, second, third of its kind @param half the second eight bars of a long one */
internal class Block(val scene: Scene2, val nth: Int, val half: Int, val bar: Int, val bars: Int, /** How much goes on, 0..100. */ val busy: Int, /** Tension at its start and its end. */ val from: Int, val to: Int, val next: Scene2?, /** The highest point of the whole. */ val peak: Boolean) {
    val steps get() = bars * BAR2
    /** What makes its notes: two blocks with the same one play the same. */
    val key: String get() = when (scene) { Scene2.Hook -> "Hook${minOf(nth, 2)}${if (peak) "!" else ""}"; Scene2.Verse -> "Verse$half${if (nth > 0) "b" else ""}"; else -> scene.name }
    fun tension(step: Int) = from + (to - from) * step / steps
    val sung get() = scene == Scene2.Verse || scene == Scene2.Pre
}

/** A chord for so long. [held] keeps its fourth back for the first half: it wants to fall. */
internal class Span(val step: Int, val long: Int, val chord: Chord, val held: Boolean = false) { val end get() = step + long }

/** The few notes a beat is about: where they fall in two bars, and by how many steps of the scale each goes on from the last. */
internal class Cell(val on: List<Int>, val by: List<Int>)

/** Who has the word in each two bars of eight. */
internal enum class Turn2 { Lead, Reply, Bass, Drums }

// ---- a loop of chords ----

/**
 * [n] chords that lead into each other and back to the first, drawn with exactly the odds that [m] gives, among all rows that begin as they
 * may, end on one of [end] and close. A move of weight nothing is never made. Null when there is none. The sums stay under 5 * 10^18 for up to
 * eight chords: starts add up to 100, each of at most eight moves to 100, and an end counts five.
 */
internal fun sampleLoop(d: Dice, m: Moves, start: List<Int>, end: List<Int>, n: Int): List<Int>? {
    require(n in 1..8)
    /** How much weight all the ways have from [at], with [left] more chords to come, that end well and close on [first]. */
    fun ways(first: Int): List<LongArray> { val all = ArrayList<LongArray>(); all += LongArray(7) { m.rows[it][first].toLong() * end[it] }
        repeat(n - 1) { val next = all.last(); all += LongArray(7) { a -> var sum = 0L; for (b in 0 until 7) sum += m.rows[a][b] * next[b]; sum } }; return all }
    val from = List(7) { ways(it) }
    val whole = (0 until 7).sumOf { start[it] * from[it][n - 1][it] }
    if (whole <= 0) return null
    var x = d.ofLong(whole); var first = 0
    for (s in 0 until 7) { val w = start[s] * from[s][n - 1][s]; if (x < w) { first = s; break }; x -= w }
    val out = arrayListOf(first)
    for (left in n - 2 downTo 0) {
        val at = out.last(); val w = LongArray(7) { m.rows[at][it] * from[first][left][it] }; var y = d.ofLong(w.sum())
        for (b in 0 until 7) { if (y < w[b]) { out += b; break }; y -= w[b] }
    }
    return out
}

// ---- the plan ----

internal class BeatPlan(val r: BeatRecipe) {
    val g = r.style.genre
    private fun dice(n: BeatNode, what: String, big: Boolean = false) = r.roll(n).dice(r.style, n, what, big)
    private fun shape(n: BeatNode) = r.roll(n).shape

    // ---- the song ----
    private val song = shape(BeatNode.Song); private val sd = dice(BeatNode.Song, "song", true)
    val gifts: Set<Gift> = song.blend?.takeIf { it.with != r.style }?.gifts.orEmpty()
    val other: Genre? = song.blend?.takeIf { gifts.isNotEmpty() }?.with?.genre
    private fun giving(x: Gift): Genre = if (x in gifts) other!! else g
    val said = ArrayList<String>()
    val sky: Sky? = song.sky?.takeIf { it.influence > 0 }
    val bpm: Int = song.bpm ?: sd.of(g.tempo).let { if (g.half) it / 2 * 2 else it }
    val root: Int = sd.of(12).let { song.key ?: it }
    val scale: Scale = run {
        val tilt = when (song.mood) { BeatMood.Dark, BeatMood.Tense -> listOf(Scale.Phrygian, Scale.Harmonic, Scale.Minor); BeatMood.Bright -> listOf(Scale.Major, Scale.Lydian, Scale.Mixolydian); BeatMood.Warm -> listOf(Scale.Dorian, Scale.Major); BeatMood.Dreamy -> listOf(Scale.Lydian, Scale.Dorian); else -> emptyList() }
        val drawn = sd.pick(*giving(Gift.Harmony).scales.map { (s, w) -> s to if (s in tilt) w * 3 / 2 else w }.toTypedArray())
        song.scale ?: sky?.recipe?.scale ?: drawn
    }
    val key = Key(root, scale.minor)
    val keyName: String get() = "${NOTE_NAMES[root]} ${when (scale) { Scale.Major -> "major"; Scale.Minor -> "minor"; else -> scale.title.lowercase() }}"
    val table: Table = sd.pick(*giving(Gift.Sounds).tables.map { (t, w) -> t to if (song.mood in t.moods) w * 4 else w }.toTypedArray())
    val bassSound: String = sd.pick(*g.basses.toTypedArray())
    val swing: Int = sd.of(g.swing)
    val late: Int = sd.of(g.late)
    val dust: Boolean = (if (Gift.Chain in gifts) other!! else g).style.let { it == BeatStyle.BoomBap || it == BeatStyle.Lofi }
    init {
        if (other != null) { said += "${other.style.title} gives the ${gifts.joinToString(", ") { it.title }}"; if (g.half != other.half && Gift.Tune in gifts) said += "its tunes are counted ${if (other.half) "twice as fast" else "at half the pace"}" }
        if (song.scale == null && sky?.recipe?.scale != null) said += "${sky.recipe.title} brings its own scale"
    }

    // ---- the form ----
    val blocks: List<Block>; val sections: List<BeatSection>; val turns: List<Turn2>
    init {
        val roll = r.roll(BeatNode.Form); val d = dice(BeatNode.Form, "form", true)
        val words = d.pick(g.forms.getValue(roll.length)).split(' ')
        val scenes = words.map { w -> (when (w[0]) { 'I' -> Scene2.Intro; 'H' -> Scene2.Hook; 'V' -> Scene2.Verse; 'P' -> Scene2.Pre; 'B' -> Scene2.Bridge; 'D' -> Scene2.Break; else -> Scene2.Outro }) to w.drop(1).toInt() }
        val all = scenes.sumOf { it.second }; val out = ArrayList<Block>(); val names = ArrayList<BeatSection>(); val count = HashMap<Scene2, Int>(); var bar = 0
        // Where the top of it is: the last hook, or where a sky recipe puts it.
        val hooks = ArrayList<Int>(); run { var b = 0; for ((s, n) in scenes) { if (s == Scene2.Hook) hooks += b; b += n } }
        val top = if (sky.on(SkyTarget.Form, d) != null) hooks.minBy { abs(it * 1000 - all * 618) } else hooks.last()
        for ((i, x) in scenes.withIndex()) {
            val (s, n) = x; val nth = count[s] ?: 0; count[s] = nth + 1; names += BeatSection(s.title, bar, n)
            for (b in 0 until n step 8) {
                val peak = s == Scene2.Hook && bar == top && hooks.size > 1
                val busy = s.busy + (roll.shape.energy - 3) * 9 + (if (s == Scene2.Hook) nth * 5 else nth * 3) + (if (b > 0) 7 else 0) + if (peak) 8 else 0
                out += Block(s, nth, if (b > 0) 1 else 0, bar + b, minOf(8, n - b), busy.coerceIn(5, 100), s.from, s.to, if (b + 8 < n) s else scenes.getOrNull(i + 1)?.first, peak)
            }
            bar += n
        }
        blocks = out; sections = names
        val met = sky.on(SkyTarget.Interplay, d)
        turns = if (met != null) met.what.cycles(LOOP2).let { c -> val at = if (c.size > 1) meetings(c[0], c[1], LOOP2).map { it / 32 } else listOf(1); List(4) { if (it > 0 && it in at) Turn2.Reply else if (it == 3) Turn2.Drums else Turn2.Lead } }
        else d.pick(listOf(Turn2.Lead, Turn2.Reply, Turn2.Lead, Turn2.Drums) to 6, listOf(Turn2.Lead, Turn2.Lead, Turn2.Lead, Turn2.Reply) to 5, listOf(Turn2.Lead, Turn2.Bass, Turn2.Lead, Turn2.Reply) to 4, listOf(Turn2.Lead, Turn2.Reply, Turn2.Lead, Turn2.Reply) to 4, listOf(Turn2.Lead, Turn2.Lead, Turn2.Reply, Turn2.Drums) to 2)
    }

    // ---- the chords ----
    private val row = scale.chords
    private fun stack(degree: Int, size: Int) = List(size) { row[(degree + 2 * it) % 7] }
    /** A fifth that is too small to stand on. */
    private fun shaky(degree: Int) = stack(degree, 3).let { (it[2] - it[0]).mod(12) != 7 }
    val drone: Boolean; val loop: List<Int>; val slot: Int; private val main: List<Span>; private val away: List<Span>; private val lift: List<Span>
    /** How far a just or a measured tuning would lie from the keys that are played, in cents: said, not heard. */
    val cents: List<Pair<String, Int>>
    init {
        val shape = shape(BeatNode.Harmony); val d = dice(BeatNode.Harmony, "walk", true); val small = dice(BeatNode.Harmony, "colour"); val giver = giving(Gift.Harmony)
        val known = giver.loops.getValue(scale.minor); val m = giver.moves.without((0 until 7).filter { shaky(it) }.toSet())
        val asked = sky.on(SkyTarget.Harmony, d)
        drone = g.hold == Hold3.Drone || asked?.turn == SkyTurn.Grammar
        fun firm(all: List<Int>) = all.mapIndexed { i, x -> if (!shaky(x)) x else listOf((x + 2) % 7, (x + 5) % 7, 0).first { y -> !shaky(y) && y != all.getOrNull(i - 1) } }
        val spot = d.chance(25 + shape.complexity * 9)
        loop = when {
            drone -> listOf(0, 0, 0, 0)
            asked != null -> asked.what.ratios.map { nearest(it, row).first }.let { all -> firm((listOf(0) + all.filter { it != 0 }.distinct() + all + listOf(3, 4)).distinct().take(4).let { if (it.size < 4) it + 0 else it }) }
            spot -> (0 until 12).mapNotNull { sampleLoop(d, m, m.start, m.open, 4) }.filter { it.toSet().size > 1 }.maxByOrNull { l -> l.toSet().size * 3 - l.zipWithNext().count { it.first == it.second } * 2 + if (l[0] == 0) 3 else 0 } ?: firm(d.pick(*known.toTypedArray()))
            else -> firm(d.pick(*known.toTypedArray()))
        }
        val told = sky.on(SkyTarget.Phrases, d)
        // About as long as is comfortable at this pace: a chord of under a second and a half is hurried, one of over seven stands still.
        val felt = if (g.half) bpm / 2 else bpm
        slot = d.pick(*giver.slots.map { (s, w) -> val ms = s * 15_000 / felt; s to if (ms < 1500 || ms > 7500) (w + 3) / 4 else w }.toTypedArray())
        val size = if (shape.complexity <= 1) 3 else (d.of(giver.size) + if (shape.complexity >= 5 || (shape.mood == BeatMood.Dreamy && giver.size.first > 3)) 1 else 0).coerceAtMost(5)
        val lead = scale == Scale.Minor && !drone && d.chance(55)
        fun chord(x: Int, more: Int = 0) = stack(x, (size + more).coerceIn(3, 5)).toMutableList().let { if (lead && x == 4) it[1] = 11; Chord(x, it) }
        fun spans(degrees: List<Int>, each: Int, from: Int = 0) = degrees.mapIndexed { i, x -> Span(from + i * each, each, chord(x)) }
        /** The last chord of the second time round turns it back to the first. */
        fun turned(l: List<Int>): Int { val w = List(7) { m.rows[l[l.size - 2]][it] * m.open[it] * m.rows[it][l[0]] }; return if (w.sum() == 0) l.last() else small.pick(*w.mapIndexed { i, x -> i to x }.filter { it.second > 0 }.toTypedArray()) }
        val held = !drone && size >= 3 && small.chance(10 + shape.complexity * 9)
        fun hung(all: List<Span>) = if (!held || all.size < 3) all else all.mapIndexed { i, s -> if (i == all.lastIndex && s.long >= 8 && (s.chord.pcs[1] - s.chord.root).mod(12) in 3..4) Span(s.step, s.long, s.chord, held = true) else s }
        val times = LOOP2 / (4 * slot)
        // Five and three, or whatever the row says, instead of four and four.
        main = if (drone) listOf(Span(0, LOOP2, Chord(0, listOf(0, 7, 0 + if (scale.minor) 3 else 4)))) else if (told != null && times == 1) { val cut = listOf(40, 24, 40, 24); var at = 0; hung(loop.mapIndexed { i, x -> Span(at, cut[i], chord(x)).also { at += cut[i] } }) }
        else hung((0 until times).flatMap { t -> spans(if (t == times - 1 && times > 1) loop.dropLast(1) + turned(loop) else loop, slot, t * 4 * slot) })
        val from = m.start.mapIndexed { i, _ -> if (i == loop[0] || shaky(i)) 0 else if (i == 3 || i == 5) 30 else if (i == 1 || i == 6) 12 else 0 }
        val else4 = if (drone) null else sampleLoop(d, m, from, m.open, 4)
        away = if (else4 == null) main else spans(else4 + else4.dropLast(1) + turned(else4), 16)
        // Into a hook the chords come twice as fast, and the last one hangs.
        val up = else4 ?: loop
        lift = if (drone) main else spans(listOf(up[0], up[1]), 16) + spans(listOf(up[2], up[3]), 8, 32) + Span(48, 16, chord(up.last().let { x -> if (m.open[x] > 0) x else 4 }.let { if (shaky(it)) 6 else it }), held = true)
        cents = sky?.recipe?.bindings?.firstOrNull { it.target == SkyTarget.Tuning }?.what?.ratios?.map { "${it.folded()}" to nearest(it, (0..11).toList()).second }?.distinct().orEmpty()
    }
    fun chords(b: Block): List<Span> = (when (b.scene) { Scene2.Pre -> lift; Scene2.Bridge -> away; else -> main }).filter { it.step < b.steps }.map { if (it.end > b.steps) Span(it.step, b.steps - it.step, it.chord, it.held) else it }
    val shown: List<Chord> get() = main.map { it.chord }.take(4)

    // ---- the groove ----
    /** Four bars of kick, and what a verse leaves of it. */
    val kick: List<Int>; val light: List<Int>
    /** Where the style leans, for each sixteenth of a bar, 0..100. */
    val lean: List<Int>
    private val drift: IntArray
    init {
        val shape = shape(BeatNode.Groove); val d = dice(BeatNode.Groove, "kick", true); val small = dice(BeatNode.Groove, "kick turn"); val many = shape.complexity + (shape.energy - 3) / 2
        fun pick(all: List<Pair<List<Int>, Int>>, not: List<Int>? = null): List<Int> { val mid = if (g.two) 5 else 3; val want = mid + (many - 3).coerceIn(-1, 1)
            return d.pick(*all.filter { it.first != not }.map { (l, w) -> l to if (many == 3) w * 2 else if ((many > 3 && l.size >= want) || (many < 3 && l.size <= want)) w * 5 else w }.toTypedArray()) }
        val a = pick(g.kicks); val b = pick(g.answers, a); val c = pick(g.answers, b)
        val back = g.back.toSet()
        kick = (if (g.two) a + (if (small.chance(45)) a.dropLast(1) + b.last() else b).map { it + 32 }
        else { val again = if (small.chance(15 + many * 8)) a + small.pick(listOf(5, 11, 13, 14)) else a; val end = when (small.of(4)) { 0 -> b; 1 -> b + 14; 2 -> c; else -> c.filter { it != 10 } + 11 }
            a + b.map { it + 16 } + again.map { it + 32 } + end.map { it + 48 } }).distinct().sorted().filter { it % 32 !in back }
        light = kick.filter { it % 16 == 0 || it % 32 in a || !small.chance(45) }
        val strong = if (g.half) listOf(100, 20, 40, 25, 62, 20, 45, 30, 92, 20, 40, 25, 60, 20, 50, 30) else listOf(100, 20, 45, 25, 80, 20, 45, 30, 88, 20, 48, 25, 78, 20, 45, 30)
        val here = IntArray(16).also { for (k in kick) it[k % 16]++ }
        lean = List(16) { (strong[it] + here[it] * 8).coerceAtMost(100) }
        // One slow wander that everybody hears and follows, and is home again when the four bars are over.
        val w = dice(BeatNode.Groove, "drift"); var x = 0; drift = IntArray(64) { i -> x = x * 3 / 4 + if (g.loose == 0) 0 else w.of(-g.loose / 2..g.loose / 2); x * (if (i > 56) 64 - i else 8) / 8 }
    }
    /** The step in ticks as it is played: swung, and with the wander of the band. */
    fun tick(step: Int): Int {
        val at = step * STEP2
        val swung = if (swing == 50) 0 else if (g.shuffle) { val q = step % 4; val by = (swing - 50) * 4 * STEP2 / 100; if (q == 2) by else if (q != 0) by / 2 else 0 } else if (step % 2 != 0) (swing - 50) * STEP2 * 2 / 100 else 0
        return at + swung + drift[step % 64]
    }
    val timeline: List<Int>; /** Notes that a sky recipe lays over the drums, over eight bars; empty without one. */ val spheres: List<List<Int>>
    init {
        val d = dice(BeatNode.Groove, "timeline", true); val giver = if (Gift.Percussion in gifts) other!! else g
        val line = d.pick(giver.timelines.ifEmpty { listOf(euclid(3, 16, 2)) }); val turn = sky.on(SkyTarget.Rhythm, d)
        timeline = line; spheres = turn?.what?.cycles(LOOP2)?.map { it.hits(LOOP2) }?.filter { it.size in 5..40 }?.sortedBy { it.size }?.take(2).orEmpty()
    }
    /** -100..100: a slow wave from the sky on how hard things are played, 0 without one. */
    fun swell(step: Int, t: SkyTarget = SkyTarget.Expression): Int = waves[t]?.wave(step % LOOP2) ?: 0
    private val waves: Map<SkyTarget, Cycle> = listOf(SkyTarget.Expression, SkyTarget.Modulation).mapNotNull { t -> sky.on(t, dice(BeatNode.Groove, "wave ${t.name}", true))?.let { b -> val x = b.what.ratios.first().folded(); t to Cycle(ratio(64 * x.num, x.den)) } }.toMap()

    // ---- the motif ----
    val cell: Cell; val answer: Cell
    init {
        val shape = shape(BeatNode.Motif); val d = dice(BeatNode.Motif, "cell", true); val giver = giving(Gift.Tune)
        // A tune that is counted at another pace is turned into this one's.
        val rows = giver.phrases.map { p -> if (giver.half == g.half) p else if (giver.half) p.map { it / 2 }.distinct() else p.filter { it < 16 }.map { it * 2 } }.filter { it.size >= 3 }
        val lots = (shape.complexity - 3) * 2 + when (shape.mood) { BeatMood.Dreamy -> -2; BeatMood.Tense -> 1; else -> 0 }
        val told = sky.on(SkyTarget.Melody, d)?.takeIf { it.turn == SkyTurn.Contour }
        fun rhythm(not: List<Int>? = null): List<Int> { val all = rows.filter { it != not }; return d.pick(*all.map { p -> p to (if (lots > 0) p.size * p.size else if (lots < 0) 400 / (p.size * p.size) else 10).coerceAtLeast(1) }.toTypedArray()) }
        fun moves(n: Int): List<Int> { var leapt = 0; return List(n) { i -> if (i == 0) 0 else { val by = if (leapt != 0) -leapt * d.pick(1 to 5, 2 to 2) else if (shape.mood == BeatMood.Tense) d.pick(0 to 14, 1 to 24, -1 to 28, 2 to 6, -2 to 7) else d.pick(0 to 6, 1 to 23, -1 to 26, 2 to 10, -2 to 11, 4 to 4, 3 to 5, -3 to 3); leapt = if (abs(by) > 2) by / abs(by) else 0; by } } }
        fun worth(m: List<Int>): Int { var at = 0; val all = m.map { at += it; at }; val wide = all.max() - all.min(); return -abs(wide - 4) * 3 + m.drop(1).count { abs(it) in 1..2 } * 2 - m.drop(1).zipWithNext().count { it.first == 0 && it.second == 0 } * 5 - all.count { it == all.max() } + (if (m.drop(1).any { it > 0 } && m.any { it < 0 }) 3 else -3) }
        val a = rhythm(); val b = rhythm(a)
        cell = Cell(a, if (told != null) told.what.ratios.let { x -> val s = x.map { it.folded().cents }; val p = s.map { v -> s.count { it < v } }; a.indices.map { i -> if (i == 0) 0 else (p[i % p.size] - p[(i - 1) % p.size]).coerceIn(-3, 3) } } else List(16) { moves(a.size) }.maxBy(::worth))
        answer = Cell(b, List(16) { moves(b.size) }.maxBy(::worth))
    }

    // ---- what the parts ask ----
    fun of(n: BeatNode, what: String, big: Boolean = false): Dice = dice(n, what, big)
    fun shaped(n: BeatNode): Shape = shape(n)
}

/** Without some chords: nothing goes there and nothing comes from there. */
private fun Moves.without(out: Set<Int>): Moves = if (out.isEmpty()) this else Moves(start.mapIndexed { i, w -> if (i in out) 0 else w },
    rows.mapIndexed { i, r -> if (i in out) List(7) { if (it == i) 1 else 0 } else r.mapIndexed { j, w -> if (j in out) 0 else w }.let { if (it.sum() == 0) List(7) { j -> if (j == 0 && 0 !in out) 1 else 0 } else it } },
    open.mapIndexed { i, w -> if (i in out) 0 else w }.let { if (it.sum() == 0) List(7) { i -> if (i in out) 0 else 1 } else it }, home.mapIndexed { i, w -> if (i in out) 0 else w }.let { if (it.sum() == 0) List(7) { i -> if (i in out) 0 else 1 } else it })
