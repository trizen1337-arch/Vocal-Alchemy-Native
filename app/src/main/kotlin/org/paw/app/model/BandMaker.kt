package org.paw.app.model

// Beats that a band would play: rock, metal, country and R&B. The same idea as
// BeatMaker.kt, its dice, its recipes and what comes out of it, but written the
// way these are written: a riff that the drums and the bass follow, a guitar on
// each side, a strumming hand, chords that stay lying. Everything that sounds
// here is a recording (tools/recorded_sounds.py, tools/break_kit.py).

private const val S = TICKS_PER_QUARTER / 4
private const val B = 16

/** One player: what is played in the verse and in the hook, eight bars each. Nothing at all is a player who waits. */
private class Player(val id: Int, val sound: String, val role: MixRole, val verse: List<Note>, val hook: List<Note>, val effects: List<Effect>, val gain: Float, val pan: Float = 0f, val intro: Boolean = false, val name: String = sound)

private class Band(val chords: List<Chord>, val verse: List<Strike>, val hook: List<Strike>, val players: List<Player>, val drums: List<Effect>, val drumGain: Float = 0.8f)

private fun fx(id: String, vararg v: Float) = Effect("builtin:$id", v.toList())
private fun lowCut(hz: Float) = fx("paw_filter", 1f, hz, 0.707f)
private fun highCut(hz: Float) = fx("paw_filter", 0f, hz, 0.707f)

/** A hand: never quite on the line, and never twice the same way off it. The two guitars of a pair are two hands. */
private class Hand2(val r: BeatRecipe, val layer: BeatLayer, val who: String, val loose: Int) {
    fun note(step: Int, long: Float, pitch: Int, loud: Int, late: Int = 0): Note {
        val d = r.dice(layer, "$who $step ${pitch % 7}", big = true)
        val off = if (loose == 0) 0 else d.of(-loose..loose)
        return Note((step * S + late + off).coerceAtLeast(0), (long * S).toInt().coerceAtLeast(S / 3), pitch, (loud + d.of(9) - 4).coerceIn(20, 125))
    }
    fun chord(step: Int, long: Float, pitches: List<Int>, loud: Int, strum: Int = 0) = pitches.mapIndexed { i, p -> note(step, long, p, loud - i, i * strum) }
}

private fun strikes(r: BeatRecipe, what: String, write: (hit: (Place, Int, Int) -> Unit) -> Unit): List<Strike> {
    val out = ArrayList<Strike>()
    val d = r.dice(BeatLayer.Drums, "arm $what")
    write { p, step, loud -> out += Strike(p, (step * S + if (p == Place.Kick || p == Place.Snare) d.of(-3..3) else d.of(-6..6)).coerceAtLeast(0), (loud + d.of(7) - 3).coerceIn(8, 100)) }
    return out
}

private fun power(root: Int) = listOf(root, root + 7, root + 12)
private fun rootOf(c: Chord, key: Key, from: Int) = from + (c.root + key.root - from).mod(12)

// ---- metal ----

/** How the right hand digs in, in sixteenths of a bar. */
private val CHUGS = listOf(
    listOf(0, 2, 3, 4, 6, 7, 8, 10, 11, 12, 14, 15) to 8, listOf(0, 1, 2, 4, 5, 6, 8, 9, 10, 12, 13, 14) to 5, listOf(0, 2, 4, 6, 8, 10, 12, 14) to 4, (0 until 16).toList() to 4,
    listOf(0, 3, 6, 9, 12, 14) to 6, listOf(0, 1, 3, 4, 6, 8, 9, 11, 12, 14) to 5, listOf(0, 1, 2, 6, 7, 8, 12, 13) to 4, listOf(0, 3, 4, 7, 8, 11, 12) to 4, listOf(0, 1, 5, 6, 10, 11, 14) to 3,
)
/** Where it opens up, and which notes over the lowest string that takes: the dark ones. */
private val OPENS = listOf(listOf(12, 14) to 6, listOf(6, 14) to 4, listOf(10, 12, 14) to 4, listOf(8, 11, 14) to 5, listOf(3, 6) to 3, listOf(14) to 5, listOf(6, 12) to 4)
private val DARK = listOf(listOf(1, 3, 1), listOf(3, 1, 0), listOf(6, 5, 3), listOf(8, 7, 3), listOf(3, 5, 6), listOf(10, 8, 7), listOf(1, 6, 5), listOf(5, 3, 1))
private val METAL_HOOKS = listOf(listOf(0, 5, 2, 6) to 8, listOf(0, 2, 5, 6) to 5, listOf(0, 5, 6, 2) to 5, listOf(0, 3, 5, 6) to 5, listOf(0, 6, 5, 4) to 5, listOf(5, 6, 0, 0) to 4, listOf(0, 0, 5, 6) to 4)
private val RINGS = listOf(listOf(0, 6, 8, 14) to 5, listOf(0, 3, 6, 8, 11, 14) to 5, listOf(0, 8) to 3, listOf(0, 4, 8, 12) to 4, listOf(0, 6, 12) to 5, listOf(0, 3, 6, 10, 12) to 3)

private fun metal(r: BeatRecipe, key: Key, bpm: Int): Band {
    val d = r.dice(BeatLayer.Chords, "riff", big = true)
    val low = 36 + (key.root - 36).mod(12)
    val a = d.pick(*CHUGS.toTypedArray()); val b = if (d.chance(45)) a else d.pick(*CHUGS.toTypedArray())
    val opens = List(2) { d.pick(*OPENS.toTypedArray()) }
    val dark = List(2) { d.pick(DARK) }
    // Four bars: the riff, the riff with a turn, the riff, and the turn that sends it round.
    class Bar(val chug: List<Int>, val open: List<Pair<Int, Int>>)
    val riff = listOf(Bar(a, emptyList()), Bar(b.filter { it < opens[0].first() }, opens[0].mapIndexed { i, s -> s to dark[0][i % 3] }), Bar(a, emptyList()), Bar(b.filter { it < opens[1].first() }, opens[1].mapIndexed { i, s -> s to dark[1][i % 3] }))
    val chords = d.pick(*METAL_HOOKS.toTypedArray()).map { chordOn(it, key, 3, false) }
    val ring = d.pick(*RINGS.toTypedArray())
    fun chugs(h: Hand2) = (0 until 8).flatMap { bar -> riff[bar % 4].chug.flatMap { s -> h.chord(bar * B + s, 0.8f, listOf(low, low + 7), if (s % 4 == 0) 112 else 98) } }
    fun opened(h: Hand2) = (0 until 8).flatMap { bar -> riff[bar % 4].open.let { o -> o.flatMapIndexed { i, (s, up) -> h.chord(bar * B + s, ((o.getOrNull(i + 1)?.first ?: B) - s) - 0.15f, power(low + up), 112) } } }
    fun ringing(h: Hand2) = (0 until 8).flatMap { bar -> ring.flatMapIndexed { i, s -> h.chord(bar * B + s, ((ring.getOrNull(i + 1) ?: B) - s) - 0.12f, power(rootOf(chords[bar % 4], key, low)), if (s == 0) 114 else 102) } }
    val L = Hand2(r, BeatLayer.Chords, "left", 7); val R = Hand2(r, BeatLayer.Chords, "right", 9); val bs = Hand2(r, BeatLayer.Bass, "bass", 4)
    val bassVerse = (0 until 8).flatMap { bar -> riff[bar % 4].let { x -> x.chug.map { bs.note(bar * B + it, 0.9f, low - 12, 104) } + x.open.mapIndexed { i, (s, up) -> bs.note(bar * B + s, ((x.open.getOrNull(i + 1)?.first ?: B) - s) - 0.1f, low - 12 + up, 110) } } }
    val bassHook = (0 until 8).flatMap { bar -> (0 until B step 2).map { bs.note(bar * B + it, 1.8f, rootOf(chords[bar % 4], key, low) - 12, if (it == 0) 112 else 100) } }

    val dr = r.dice(BeatLayer.Drums, "metal", big = true)
    val half = dr.chance(35)                       // the snare on three: heavier, and half as fast
    val feet = dr.pick(16 to if (bpm < 158) 5 else 1, 12 to 4, 8 to 4)
    val top = dr.pick(Place.Hat to 4, Place.Perc to 3, Place.OpenHat to 4); val topHook = dr.pick(Place.Crash to 5, Place.OpenHat to 3, Place.Perc to 3)
    val verse = strikes(r, "verse") { hit ->
        for (bar in 0 until 4) {
            val backs = if (half) listOf(8) else listOf(4, 12)
            for (s in riff[bar].chug + riff[bar].open.map { it.first }) if (s !in backs) hit(Place.Kick, bar * B + s, if (s % 4 == 0) 98 else 90)
            for (s in backs) hit(Place.Snare, bar * B + s, 99)
            for (s in 0 until B step 4) hit(top, bar * B + s, if (s == 0) 82 else 70)
            for ((s, _) in riff[bar].open.take(2)) hit(Place.Crash, bar * B + s, 66)
            r.dice(BeatLayer.Drums, "splash $bar").let { x -> if (x.chance(35)) hit(Place.Crash, bar * B + x.pick(listOf(0, 8)), 58) }
        }
    }
    val hook = strikes(r, "hook") { hit ->
        for (bar in 0 until 4) {
            val on = when (feet) { 16 -> (0 until 16).toList(); 12 -> (0 until 16).filter { it % 4 != 1 }; else -> (0 until 16 step 2).toList() }
            for (s in on) if (s != 4 && s != 12) hit(Place.Kick, bar * B + s, if (s % 4 == 0) 96 else 84)
            hit(Place.Snare, bar * B + 4, 99); hit(Place.Snare, bar * B + 12, 99)
            for (s in 0 until B step 4) hit(topHook, bar * B + s, if (s == 0) 78 else 64)
            if (topHook != Place.Crash && bar % 2 == 0) hit(Place.Crash, bar * B, 74)
            r.dice(BeatLayer.Drums, "accent $bar").let { x -> if (x.chance(40)) hit(x.pick(listOf(Place.Tom, Place.Snare, Place.Fx)), bar * B + x.pick(listOf(7, 14, 15)), 74) }
        }
    }
    val tune = melody(r, key, chords, B, 8).let { t -> val down = if (t.map { it.pitch }.average() > 74) 12 else 0; val h = Hand2(r, BeatLayer.Melody, "lead", 6); t.map { h.note(it.tick / S, it.length / S.toFloat(), it.pitch - down, 104) } }
    val wall = listOf(fx("paw_gain", 12f), lowCut(95f), fx("paw_amp", 8f, 2.5f, -2f, 2.5f, 2f, -9f), highCut(8200f))
    return Band(chords, verse, hook, listOf(
        Player(2, "Electric bass", MixRole.Bass, bassVerse, bassHook, listOf(fx("paw_comp", -26f, 5f, 8f, 90f, 5f), fx("paw_drive", 4f, 3500f, -3f)), 0.62f),
        Player(3, "Electric guitar", MixRole.Melody, opened(L), ringing(L), wall, 0.95f, -0.85f, name = "Guitar left"),
        Player(4, "Electric guitar", MixRole.Melody, emptyList(), tune, listOf(fx("paw_gain", 12f), lowCut(200f), fx("paw_amp", 6.5f, 0f, 3f, 1f, 1f, -9f), highCut(6500f), fx("paw_delay", (45_000f / bpm).coerceIn(20f, 2000f), 26f, 18f, 300f, 4500f, 50f, 1f), fx("paw_plate", 2f, 20f, 300f, 6500f, 100f, 18f)), 0.42f, name = "Lead guitar"),
        Player(5, "Electric guitar", MixRole.Melody, opened(R), ringing(R), wall, 0.95f, 0.85f, name = "Guitar right"),
        Player(6, "Palm mute", MixRole.Melody, chugs(L), emptyList(), wall, 1.2f, -0.85f, intro = true, name = "Chug left"),
        Player(7, "Palm mute", MixRole.Melody, chugs(R), emptyList(), wall, 1.2f, 0.85f, intro = true, name = "Chug right"),
    ), listOf(fx("paw_comp", -16f, 3f, 18f, 90f, 3f)))
}

// ---- rock ----

private val ROCK_MAJOR = listOf(listOf(0, 4, 5, 3) to 7, listOf(0, 3, 4, 3) to 5, listOf(5, 3, 0, 4) to 6, listOf(0, 5, 3, 4) to 5, listOf(0, 0, 3, 4) to 5, listOf(0, 3, 0, 4) to 4, listOf(3, 0, 4, 5) to 3)
private val ROCK_MINOR = listOf(listOf(0, 5, 2, 6) to 7, listOf(0, 6, 5, 6) to 6, listOf(0, 2, 6, 3) to 5, listOf(0, 0, 5, 6) to 5, listOf(0, 3, 6, 2) to 3, listOf(5, 6, 0, 0) to 3)
private val ROCK_KICKS = listOf(listOf(0, 8) to 5, listOf(0, 7, 8) to 5, listOf(0, 8, 10) to 8, listOf(0, 2, 8, 10) to 4, listOf(0, 10) to 5, listOf(0, 6, 8, 10) to 3, listOf(0, 7, 10) to 4, listOf(0, 8, 14) to 3)
private val STRUMS = listOf(listOf(0, 2, 4, 6, 8, 10, 12, 14) to 6, listOf(0, 3, 6, 8, 10, 12, 14) to 5, listOf(0, 4, 6, 8, 12, 14) to 5, listOf(0, 6, 8, 14) to 3, listOf(0, 4, 6, 10, 12, 14) to 4)

private fun rock(r: BeatRecipe, key: Key, bpm: Int): Band {
    val d = r.dice(BeatLayer.Chords, "riff", big = true)
    val chords = d.pick(*(if (key.minor) ROCK_MINOR else ROCK_MAJOR).toTypedArray()).map { chordOn(it, key, 3, false) }
    val strum = d.pick(*STRUMS.toTypedArray())
    val push = d.pick(listOf(listOf(0), listOf(0, 6), listOf(0, 3, 6), listOf(0, 14), listOf(0, 3))) // where the verse lets a chord through
    fun at(bar: Int) = rootOf(chords[bar % 4], key, 40)
    fun open(h: Hand2, on: List<Int>, loud: Int) = (0 until 8).flatMap { bar -> on.flatMapIndexed { i, s -> h.chord(bar * B + s, ((on.getOrNull(i + 1) ?: B) - s) - 0.15f, power(at(bar)), if (s % 8 == 0) loud else loud - 14, strum = if (i % 2 == 0) 4 else 2) } }
    fun muted(h: Hand2) = (0 until 8).flatMap { bar -> (0 until B step 2).filter { it !in push }.flatMap { s -> h.chord(bar * B + s, 1.4f, listOf(at(bar), at(bar) + 7), if (s % 4 == 0) 100 else 90) } }
    fun through(h: Hand2) = (0 until 8).flatMap { bar -> push.flatMap { s -> h.chord(bar * B + s, if (s == 0) 1.9f else 1.6f, power(at(bar)), 104, strum = 3) } }
    val L = Hand2(r, BeatLayer.Chords, "left", 9); val R = Hand2(r, BeatLayer.Chords, "right", 12); val bs = Hand2(r, BeatLayer.Bass, "bass", 6)
    val walk = r.dice(BeatLayer.Bass, "line", big = true)
    val steady = walk.chance(65)
    val kick = r.dice(BeatLayer.Drums, "kick", big = true).let { k -> k.pick(*ROCK_KICKS.toTypedArray()) to k.pick(*ROCK_KICKS.toTypedArray()) }
    fun bass(full: Boolean) = (0 until 8).flatMap { bar ->
        val root = at(bar) - 12
        val next = at(bar + 1) - 12
        (if (steady || full) (0 until B step 2).toList() else listOf(0, 3, 6, 8, 11, 14)).let { on -> on.mapIndexed { i, s ->
            val lead = s == 14 && next != root && r.dice(BeatLayer.Bass, "step ${bar % 4}").chance(55)
            bs.note(bar * B + s, ((on.getOrNull(i + 1) ?: B) - s) - 0.25f, if (lead) next + (if (next > root) -2 else 2) else root, if (s % 8 == 0) 110 else 98)
        } }
    }
    val dr = r.dice(BeatLayer.Drums, "rock", big = true)
    val loudTop = dr.pick(Place.OpenHat to 6, Place.Crash to 3, Place.Perc to 4); val quiet = dr.pick(Place.Hat to 7, Place.Perc to 2)
    fun drums(what: String, full: Boolean) = strikes(r, what) { hit ->
        for (bar in 0 until 4) {
            val more = r.dice(BeatLayer.Drums, "more $bar").let { x -> if (x.chance(35)) listOf(x.pick(listOf(6, 10, 14))) else emptyList() }
            for (s in ((if (bar % 2 == 0) kick.first else kick.second) + more).distinct()) hit(Place.Kick, bar * B + s, if (s == 0) 98 else 90)
            for (s in listOf(4, 12)) hit(Place.Snare, bar * B + s, 98)
            val g = r.dice(BeatLayer.Drums, "ghost $bar")
            for (s in listOf(7, 9, 15)) if (!full && g.chance(20)) hit(Place.Snare2, bar * B + s, 26)
            for (s in 0 until B step if (full && loudTop != Place.Perc) 4 else 2) hit(if (full) loudTop else quiet, bar * B + s, (if (s % 4 == 0) 78 else 56) - if (full) 8 else 0)
            if (full && bar == 0) hit(Place.Crash, 0, 82)
        }
    }
    val tune = melody(r, key, chords, B, 8).let { t -> val down = if (t.map { it.pitch }.average() > 74) 12 else 0; val h = Hand2(r, BeatLayer.Melody, "lead", 8); t.map { h.note(it.tick / S, it.length / S.toFloat(), it.pitch - down, 102) } }
    val crunch = listOf(fx("paw_gain", 9f), lowCut(85f), fx("paw_amp", 5f, 1f, 1.5f, 1.5f, 2f, -6f), highCut(7800f), fx("paw_reverb", 30f, 50f, 8f, 8f))
    return Band(chords, drums("verse", false), drums("hook", true), listOf(
        Player(2, "Electric bass", MixRole.Bass, bass(false), bass(true), listOf(fx("paw_comp", -24f, 4f, 12f, 110f, 4f), fx("paw_drive", 1.5f, 4000f, -1f)), 0.7f),
        Player(3, "Electric guitar", MixRole.Melody, through(L), open(L, strum, 108), crunch, 0.85f, -0.8f, intro = true, name = "Guitar left"),
        Player(4, "Electric guitar", MixRole.Melody, emptyList(), tune, listOf(fx("paw_gain", 10f), lowCut(180f), fx("paw_amp", 4.5f, 0f, 3f, 1.5f, 1f, -7f), highCut(6500f), fx("paw_delay", (45_000f / bpm).coerceIn(20f, 2000f), 22f, 14f, 300f, 4500f, 40f, 1f), fx("paw_plate", 1.8f, 18f, 300f, 6500f, 100f, 16f)), 0.42f, name = "Lead guitar"),
        Player(5, "Electric guitar", MixRole.Melody, through(R), open(R, strum, 104), crunch, 0.85f, 0.8f, intro = true, name = "Guitar right"),
        Player(6, "Palm mute", MixRole.Melody, muted(L), emptyList(), crunch, 0.95f, -0.45f, name = "Muted guitar"),
    ), listOf(fx("paw_comp", -16f, 3f, 20f, 110f, 3f)))
}

// ---- country ----

private val COUNTRY_MAJOR = listOf(listOf(0, 3, 4, 0) to 7, listOf(0, 0, 3, 4) to 5, listOf(0, 3, 0, 4) to 6, listOf(0, 4, 5, 3) to 6, listOf(5, 3, 0, 4) to 4, listOf(0, 5, 3, 4) to 5, listOf(3, 4, 0, 0) to 3)
private val COUNTRY_MINOR = listOf(listOf(0, 6, 5, 6) to 5, listOf(0, 3, 0, 4) to 4, listOf(0, 2, 6, 0) to 4)

private fun country(r: BeatRecipe, key: Key, bpm: Int): Band {
    val d = r.dice(BeatLayer.Chords, "riff", big = true)
    val chords = d.pick(*(if (key.minor) COUNTRY_MINOR else COUNTRY_MAJOR).toTypedArray()).map { chordOn(it, key, 3, false) }
    var hand: List<Int>? = null
    val shapes = chords.map { c -> voice(c, key, hand, 59).also { hand = it }.let { it + (it[0] + 12) } }
    fun root(bar: Int) = rootOf(chords[bar % 4], key, 40)
    fun fifth(bar: Int) = root(bar).let { if (it >= 45) it - 5 else it + 7 }
    val ups = d.pick(listOf(listOf(6, 14), listOf(6), listOf(14), listOf(6, 10, 14), listOf(2, 6, 14)))
    val st = Hand2(r, BeatLayer.Chords, "strum", 8)
    // The thumb on the low strings, the fingers down across the high ones, and up again on the way back.
    fun strum(full: Boolean) = (0 until 8).flatMap { bar ->
        val v = shapes[bar % 4]
        listOf(st.note(bar * B, 3.6f, root(bar), 104), st.note(bar * B + 8, 3.6f, fifth(bar), 98)) + st.chord(bar * B + 4, 1.9f, v, 96, 11) + st.chord(bar * B + 12, 1.9f, v, 98, 11) +
            (if (full) ups + 10 else ups).distinct().filter { it == ups[0] || !r.dice(BeatLayer.Chords, "up $bar $it").chance(22) }.flatMap { s -> st.chord(bar * B + s, 1.4f, v.takeLast(3).reversed(), 72, 8) }
    }
    val bs = Hand2(r, BeatLayer.Bass, "bass", 7)
    val runs = r.dice(BeatLayer.Bass, "runs", big = true).chance(70)
    val bass = (0 until 8).flatMap { bar ->
        val from = root(bar) - 12; val to = root(bar + 1) - 12
        val line = key.scale.map { 28 + (it + key.root - 28).mod(12) }.flatMap { listOf(it, it + 12) }.sorted()
        // Into another chord it walks, a step at a time.
        val steps = if (from < to) line.filter { it in (to - 6) until to }.takeLast(3) else line.filter { it in (to + 1)..(to + 6) }.take(3).reversed()
        if (runs && from != to && steps.size == 3 && bar % 2 == 1) listOf(bs.note(bar * B, 6f, from, 110)) + steps.mapIndexed { i, p -> bs.note(bar * B + 10 + i * 2, 1.7f, p, 98) }
        else listOf(bs.note(bar * B, 6.5f, from, 110), bs.note(bar * B + 8, 6.5f, fifth(bar) - 12, 102))
    }
    val dr = r.dice(BeatLayer.Drums, "country", big = true)
    val train = bpm >= 100 && dr.chance(65)
    val stick = dr.chance(45); val more = dr.chance(45); val shake = dr.chance(50)
    fun drums(what: String, full: Boolean) = strikes(r, what) { hit ->
        for (bar in 0 until 4) {
            hit(Place.Kick, bar * B, 92); hit(Place.Kick, bar * B + 8, 88)
            if (more && bar % 2 == 1) hit(Place.Kick, bar * B + 10, 78)
            r.dice(BeatLayer.Drums, "push $bar").let { x -> if (x.chance(35)) hit(Place.Kick, bar * B + x.pick(listOf(6, 14)), 72) }
            if (train) {
                // The snare never stops, like wheels on a rail; two and four are where it leans.
                for (s in 0 until B) if (s % 8 != 4) hit(Place.Snare2, bar * B + s, if (s % 2 == 0) 34 else 24)
                for (s in listOf(4, 12)) { hit(Place.Snare, bar * B + s, if (full) 90 else 76); hit(Place.Hat2, bar * B + s, 46) }
                if (full) for (s in 0 until B step 4) hit(Place.Perc, bar * B + s, 50)
            } else {
                for (s in listOf(4, 12)) hit(if (stick && !full) Place.Rim else Place.Snare, bar * B + s, if (full) 95 else 88)
                for (s in 0 until B step 2) hit(if (full) Place.Perc else Place.Hat, bar * B + s, if (s % 4 == 0) 68 else 48)
            }
            if (full && shake) for (s in listOf(4, 12)) hit(Place.Snap, bar * B + s, 52)
            if (full && bar == 0) hit(Place.Crash, 0, 66)
        }
    }
    val pick = r.dice(BeatLayer.Song, "sounds", big = true)
    val fiddle = pick.chance(55)
    val raw = melody(r, key, chords, B, 8)
    val lh = Hand2(r, BeatLayer.Melody, "lead", 9)
    val tune = raw.map { lh.note(it.tick / S, it.length / S.toFloat(), it.pitch - if (!fiddle && raw.map { n -> n.pitch }.average() > 74) 12 else 0, 100) }
    // The other guitar picks the chord apart, on the bright strings.
    val roll = d.pick(listOf(listOf(0, 2, 1, 3, 2, 1, 3, 2), listOf(3, 1, 2, 0, 3, 1, 2, 1), listOf(0, 1, 2, 3, 2, 3, 1, 2)))
    val ph = Hand2(r, BeatLayer.Chords, "picks", 8)
    fun picks(loud: Int) = (0 until 8).flatMap { bar -> roll.mapIndexed { i, k -> ph.note(bar * B + i * 2, 1.8f, shapes[bar % 4][k], if (i % 4 == 0) loud else loud - 14) } }
    val twang = listOf(fx("paw_gain", 6f), lowCut(140f), fx("paw_comp", -24f, 4f, 6f, 120f, 4f), fx("paw_amp", 1.6f, -1f, 0f, 3f, 1f, -2f), fx("paw_delay", 115f, 12f, 10f, 250f, 4500f, 0f, 0f), fx("paw_spring", 1.6f, 3500f, 10f))
    val bow = listOf(lowCut(180f), fx("paw_plate", 1.8f, 20f, 300f, 7000f, 100f, 18f))
    return Band(chords, drums("verse", false), drums("hook", true), listOf(
        Player(2, "Electric bass", MixRole.Bass, bass, bass, listOf(fx("paw_comp", -22f, 3.5f, 14f, 120f, 3f), highCut(3500f)), 0.72f),
        Player(3, "Acoustic guitar", MixRole.Melody, strum(false), strum(true), listOf(lowCut(90f), fx("paw_comp", -22f, 3f, 12f, 120f, 3f), fx("paw_plate", 1.2f, 12f, 250f, 8000f, 100f, 9f)), 0.95f, -0.35f, intro = true),
        Player(4, if (fiddle) "Fiddle" else "Electric guitar", MixRole.Melody, emptyList(), tune, if (fiddle) bow else twang, if (fiddle) 0.5f else 0.7f, name = if (fiddle) "Fiddle" else "Lead guitar"),
        Player(5, "Electric guitar", MixRole.Sounds, picks(84), picks(92), twang, 0.42f, 0.5f, name = "Picked guitar"),
    ), listOf(fx("paw_comp", -16f, 2.2f, 22f, 110f, 2f)))
}

// ---- R&B ----

private val SLOW_KICKS = listOf(listOf(0, 7, 10) to 7, listOf(0, 3, 10) to 6, listOf(0, 10, 11) to 5, listOf(0, 6, 10) to 5, listOf(0, 7, 14) to 4, listOf(0, 2, 10) to 4, listOf(0, 9, 10) to 3)
private val TOUCH = listOf(listOf(0, 10) to 6, listOf(0, 7, 14) to 4, listOf(0, 6) to 4, listOf(0) to 4, listOf(0, 3, 10) to 4, listOf(2, 10) to 2)

private fun rnb(r: BeatRecipe, key: Key, bpm: Int): Band {
    val d = r.dice(BeatLayer.Chords, "riff", big = true)
    val chords = d.pick(*(if (key.minor) MINOR_LOOPS else MAJOR_LOOPS).toTypedArray()).map { chordOn(it, key, 4, false) }
    val grip = d.pick(*GRIPS.toTypedArray())
    val touch = List(2) { d.pick(*TOUCH.toTypedArray()) }
    val swing = d.of(0..5) * S / 50 * 2
    fun late(s: Int) = if (s % 2 == 1) swing else 0
    val kh = Hand2(r, BeatLayer.Chords, "keys", 7)
    fun keys(top: Boolean) = (0 until 8).flatMap { bar -> touch[bar % 2].let { on -> on.flatMapIndexed { i, s ->
        val v = gripped(chords[bar % 4], key, grip)
        kh.chord(bar * B + s, ((on.getOrNull(i + 1) ?: B) - s) - 0.2f, if (i == 0) v else v.takeLast(3), if (i == 0) 92 else 76, 9)
    } } + if (top && bar % 2 == 1) listOf(kh.note(bar * B + 14, 1.6f, gripped(chords[bar % 4], key, grip).last() + 5 - 3, 74)) else emptyList() }
    val dr = r.dice(BeatLayer.Drums, "slow", big = true)
    val kick = List(2) { dr.pick(*SLOW_KICKS.toTypedArray()) }
    val snap = dr.chance(60); val rim = dr.chance(45)
    val bk = r.dice(BeatLayer.Bass, "line", big = true); val follow = List(2) { bk.pick(*SLOW_KICKS.toTypedArray()) }
    val bs = Hand2(r, BeatLayer.Bass, "bass", 5)
    val bass = (0 until 8).flatMap { bar -> val on = follow[bar % 2]; val low = 29 + (chords[bar % 4].root + key.root - 29).mod(12)
        on.mapIndexed { i, s -> bs.note(bar * B + s, ((on.getOrNull(i + 1) ?: B) - s).coerceAtMost(7) - 0.3f, if (i == on.lastIndex && i > 0 && bk.chance(25)) low + 12 else low, if (i == 0) 108 else 96, late(s)) } }
    fun drums(what: String, full: Boolean) = strikes(r, what) { hit ->
        for (bar in 0 until 4) {
            for (s in kick[bar % 2]) hit(Place.Kick, bar * B + s, if (s == 0) 96 else 86)
            for (s in listOf(4, 12)) { hit(Place.Clap, bar * B + s, 84); if (snap) hit(Place.Snap, bar * B + s, 72) else if (full) hit(Place.Snare, bar * B + s, 78) }
            val g = r.dice(BeatLayer.Drums, "hats $bar")
            for (s in 0 until B step 2) hit(Place.Hat, bar * B + s, if (s % 4 == 0) 66 else 50)
            for (s in listOf(3, 7, 11, 15)) if (g.chance(if (full) 45 else 22)) hit(Place.Hat, bar * B + s, 36)
            if (rim) for (s in listOf(3, 11)) if (bar % 2 == 1 || s == 11) hit(Place.Rim, bar * B + s, 44)
            if (full && bar % 2 == 1) hit(Place.OpenHat, bar * B + 14, 46)
            if (full) for (s in 0 until B step 2) hit(Place.Shaker, bar * B + s, if (s % 4 == 2) 44 else 30)
        }
    }
    val pick = r.dice(BeatLayer.Song, "sounds", big = true)
    val keySound = pick.pick("Rhodes" to 6, "Real piano" to 3, "Jazz guitar" to 3)
    val lead = pick.pick("Alto sax" to 4, "Jazz guitar" to 3, "Muted trumpet" to 3).let { if (it == keySound) "Alto sax" else it }
    val low = pick.pick("Sub bass" to 4, "Electric bass" to 5)
    val sh = Hand2(r, BeatLayer.Chords, "bows", 6)
    val pad = (0 until 8).flatMap { bar -> val v = gripped(chords[bar % 4], key, GRIPS[0].first); listOf(v[1] + 12, v[3] + 12).map { sh.note(bar * B, 15.6f, it, 72) } }
    return Band(chords, drums("verse", false), drums("hook", true), listOf(
        Player(2, low, MixRole.Bass, bass, bass, if (low == "Sub bass") listOf(fx("paw_tape", 2.5f, 0f, 0f, 0f)) else listOf(fx("paw_comp", -22f, 3.5f, 14f, 120f, 3f), highCut(1800f)), if (low == "Sub bass") 0.62f else 0.72f),
        Player(3, keySound, MixRole.Melody, keys(false), keys(true), listOf(lowCut(120f), highCut(6500f), fx("paw_chorus", 0.5f, 35f, 28f), fx("paw_plate", 2f, 20f, 250f, 6500f, 100f, 18f)), if (keySound == "Rhodes") 0.72f else 0.9f, intro = true),
        Player(4, lead, MixRole.Melody, emptyList(), answers(r, key, chords, 8), listOf(lowCut(200f), highCut(6500f), fx("paw_delay", (45_000f / bpm).coerceIn(20f, 2000f), 25f, 16f, 300f, 4000f, 60f, 1f), fx("paw_plate", 2.6f, 25f, 300f, 6000f, 100f, 26f)), 0.6f),
        Player(5, "Soul strings", MixRole.Sounds, emptyList(), pad, listOf(lowCut(260f), highCut(5000f), fx("paw_plate", 2.8f, 20f, 300f, 6000f, 100f, 26f)), 0.5f),
    ), listOf(fx("paw_comp", -16f, 2f, 20f, 110f, 2f)))
}

// ---- the whole thing ----

/** The last bar before something new: down the toms, or everybody holds still for a beat. */
private fun turn(r: BeatRecipe, bars: List<Strike>): List<Strike> {
    val d = r.dice(BeatLayer.Drums, "fill")
    val last = 3 * B * S
    fun until(step: Int) = bars.filter { it.tick < last + step * S - S / 2 }
    fun on(p: Place, step: Int, loud: Int) = Strike(p, last + step * S, loud)
    if (r.style == BeatStyle.RnB) return if (d.chance(50)) until(12) + on(Place.Clap, 12, 84) else until(14) + on(Place.Kick, 14, 80)
    return when (d.of(4)) {
        0 -> until(8) + listOf(8 to Place.Snare, 9 to Place.Snare, 10 to Place.Tom, 11 to Place.Tom, 12 to Place.Tom, 13 to Place.Low, 14 to Place.Low, 15 to Place.Low).mapIndexed { i, (s, p) -> on(p, s, 78 + i * 2) }
        1 -> until(12) + listOf(12 to Place.Tom, 13 to Place.Tom, 14 to Place.Low, 15 to Place.Low).map { (s, p) -> on(p, s, 90) }
        2 -> until(12) + listOf(on(Place.Snare, 12, 96), on(Place.Kick, 12, 96), on(Place.Crash, 12, 76))
        else -> until(10) + listOf(10, 12, 13, 14, 15).mapIndexed { i, s -> on(Place.Snare, s, 70 + i * 6) }
    }
}

internal fun makeBand(r: BeatRecipe, kitOf: (String) -> Kit?): MadeBeat {
    val style = r.style
    val whole = r.dice(BeatLayer.Song, "song", big = true)
    val bpm = r.bpm ?: whole.of(style.tempo)
    val key = Key(r.key ?: whole.of(12), whole.chance(when (style) { BeatStyle.Metal -> 100; BeatStyle.Rock -> 45; BeatStyle.Country -> 8; else -> 82 }))
    val band = when (style) { BeatStyle.Metal -> metal(r, key, bpm); BeatStyle.Rock -> rock(r, key, bpm); BeatStyle.Country -> country(r, key, bpm); else -> rnb(r, key, bpm) }

    val form = r.dice(BeatLayer.Form, "form", big = true)
    val plan = if (r.length == BeatLength.Short) listOf("Intro" to 4, "Hook" to 8, "Verse" to 8, "Hook" to 8)
    else listOf("Intro" to form.pick(listOf(4, 8)), "Verse" to 16, "Hook" to 8, "Verse" to 16, "Hook" to 8, "Verse" to 8, "Hook" to form.pick(listOf(8, 16)), "Outro" to 4)
    val sections = plan.mapIndexed { i, (name, bars) -> BeatSection(name, plan.take(i).sumOf { it.second }, bars) }
    val kit = kitOf(style.kit) ?: error("No kit ${style.kit}")
    val pads = kit.sounds.indices.map { kit.pad(it + 1, it) }

    val song = Song(name = r.name, tempoBpm = bpm.toFloat())
    val made = ArrayList<Pattern>()
    val lanes = HashMap<Int, MutableList<Clip>>()
    var clips = 0
    fun pattern(track: Int, name: String, bars: Int, hits: List<Hit> = emptyList(), notes: List<Note> = emptyList()): Pattern? =
        if (hits.isEmpty() && notes.isEmpty()) null else Pattern(id = made.size + 1, name = name, track = track, bars = bars, hits = hits, notes = notes.map { it.copy(length = minOf(it.length, bars * B * S - it.tick)) }.filter { it.length > 0 }.sortedWith(compareBy({ it.tick }, { it.pitch }))).also { made += it }
    fun hits(all: List<Strike>) = all.filter { it.tick < 4 * B * S }.groupBy { it.place to it.tick }.values.map { same -> same.maxBy { it.loud } }
        .sortedWith(compareBy({ it.tick }, { it.place.ordinal })).map { Hit(it.place.ordinal + 1, it.tick, it.loud / 100f) }
    fun put(p: Pattern?, bar: Int, bars: Int) {
        if (p == null || bars <= 0) return
        val at = song.barStartFrame(bar)
        lanes.getOrPut(p.track) { mutableListOf() } += Clip(id = ++clips, take = "", srcStart = 0, length = song.barStartFrame(bar + bars) - at, start = at, pattern = p.id)
    }
    val verse = pattern(1, "Verse", 4, hits(band.verse)); val verseTurn = pattern(1, "Verse, fill", 4, hits(turn(r, band.verse)))
    val hook = pattern(1, "Hook", 4, hits(band.hook)); val hookTurn = pattern(1, "Hook, fill", 4, hits(turn(r, band.hook)))
    // Four bars with the band: sticks on the hat, and a run into the first beat.
    val count = pattern(1, "Intro", 4, hits(if (style == BeatStyle.RnB) band.verse.filter { it.place == Place.Hat || it.place == Place.Rim } else turn(r, (0 until 16).map { Strike(Place.Hat2, it * 4 * S, 44) })))
    val played = band.players.associateWith { p ->
        val same = p.verse === p.hook || p.verse == p.hook
        val name = when (p.id) { 3 -> "Chords"; 4 -> "Melody"; 2 -> "Bass"; else -> p.name }
        val h = pattern(p.id, name, 8, notes = p.hook)
        (if (same) h else pattern(p.id, "$name, verse", 8, notes = p.verse)) to h
    }
    for ((n, s) in sections.withIndex()) {
        val before = sections.getOrNull(n + 1) != null
        when (s.name) {
            "Hook", "Verse" -> {
                val full = s.name == "Hook"
                for (b in 0 until s.bars step 4) put(if (b + 4 >= s.bars && before) (if (full) hookTurn else verseTurn) else if (full) hook else verse, s.bar + b, 4)
                for (p in band.players) put(played.getValue(p).let { if (full) it.second else it.first }, s.bar, s.bars)
            }
            "Intro" -> { put(count, s.bar + s.bars - 4, 4); for (p in band.players) if (p.intro) put(played.getValue(p).first, s.bar, s.bars) }
            else -> for (p in band.players) if (p.id != 4) put(played.getValue(p).second, s.bar, s.bars)
        }
    }
    val drums = Track(id = 1, name = "Drums", kind = TRACK_BEAT, samples = pads, gain = band.drumGain, clips = lanes[1].orEmpty(), effects = band.drums, inputDevice = InputDevice.None, inputMode = INPUT_NONE, part = MixRole.Drums)
    val tracks = listOf(drums) + band.players.map { p ->
        Track(id = p.id, name = p.name, kind = TRACK_INSTRUMENT, sound = soundOf(p.sound), gain = p.gain, pan = p.pan, clips = lanes[p.id].orEmpty().sortedBy { it.start }, effects = p.effects, inputDevice = InputDevice.None, inputMode = INPUT_NONE, part = p.role)
    }
    val used = tracks.flatMap { t -> t.clips.mapNotNull { it.pattern } }.toSet()
    val full = song.copy(tracks = tracks, patterns = made.filter { it.id in used }, nextTrackId = tracks.maxOf { it.id } + 1, nextClipId = clips + 1, nextPatternId = made.size + 1, nextSampleId = pads.size + 1)
    val tune = band.players.first { it.id == 4 }.hook.sortedBy { it.tick }
    return MadeBeat(full, r, key.name, chordNames(band.chords, key), tune.zipWithNext { a, b -> "${b.pitch - a.pitch}:${(b.tick - a.tick + S / 2) / S}" }.joinToString(" "), sections)
}
