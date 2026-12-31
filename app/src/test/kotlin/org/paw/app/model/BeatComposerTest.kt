package org.paw.app.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Engine 2 of "Make a beat" (docs/beat-maker-v2.md, 7). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BeatComposerTest {
    private val kits = KitStore(ApplicationProvider.getApplicationContext<Context>())
    private fun make(r: BeatRecipe) = makeBeat(r, kits::kit)
    private fun plain(s: BeatStyle, seed: Int, length: BeatLength = BeatLength.Full, shape: Shape = Shape()) = BeatRecipe(s, seed, length = length, engine = 2, shape = shape)
    /** Every style, with everything that can be turned turned some way. */
    private fun some(each: Int): List<BeatRecipe> = BeatStyle.entries.flatMap { s -> (1..each).map { i ->
        plain(s, i * 1013, BeatLength.entries[i % 4], Shape(BeatMood.entries[i % 7], 1 + i % 5, 1 + i / 2 % 5, voice = Voice.entries[i % 3], scale = if (i % 6 == 0) Scale.entries[i % 12] else null,
            blend = if (i % 4 == 1) Blend(BeatStyle.entries[(s.ordinal + i) % 8], i * 13 % 101) else null, sky = if (i % 3 == 2) Sky(SkyRecipe.entries[i % 9], 40 + i % 61) else null)) } }

    /** What a layer plays, on what, and where. */
    private fun MadeBeat.heard(l: BeatLayer): Any = when (l) {
        BeatLayer.Drums -> listOf(1); BeatLayer.Bass -> listOf(2); BeatLayer.Melody -> listOf(4, 9); BeatLayer.Form -> return sections; else -> listOf(3, 5, 6, 7, 8, 10)
    }.mapNotNull { song.track(it) }.map { t -> listOf(t.id, t.sound, t.effects, t.clips.map { c -> listOf(c.start, c.length, song.pattern(c.pattern)!!.let { it.hits to it.notes }) }) } to song.tempoBpm

    @Test fun aNumberIsTheSameBeatEverywhere() {
        val lines = javaClass.getResource("/beats-v2.txt")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(lines.size >= 200)
        for (line in lines) { val (text, print) = line.split(" => "); assertEquals(text, print, make(beatRecipeOf(text)!!).fingerprint()) }
    }

    @Test fun everythingInItCanBePlayed() {
        for (r in some(24)) {
            val made = make(r); val s = made.song; val bars = made.sections.sumOf { it.bars }; val name = r.toText()
            assertTrue(name, s.tracks.size in 3..9 && s.tracks.all { it.part != null && it.clips.isNotEmpty() })
            assertEquals(name, s.patterns.map { it.id }.toSet(), s.tracks.flatMap { t -> t.clips.map { it.pattern!! } }.toSet())
            val pads = s.tracks[0].samples.map { it.id }.toSet(); assertTrue(pads.size <= 32)
            for (t in s.tracks) { assertTrue("$name ${t.name}: clips over each other", t.clips.zipWithNext { a, b -> a.end <= b.start }.all { it } && t.clips.last().end <= s.barStartFrame(bars)); assertTrue(t.clips.all { s.pattern(it.pattern)?.track == t.id }) }
            for (p in s.patterns) {
                assertTrue(name, p.hits.all { it.sample in pads && it.tick in 0 until p.lengthTicks && it.velocity > 0f && it.velocity <= 1f })
                assertTrue("$name ${p.name}", p.notes.all { it.tick >= 0 && it.length > 0 && it.tick + it.length <= p.lengthTicks && it.velocity in 1..127 })
                val t = s.track(p.track)!!; val sound = t.sound?.name ?: continue; val body = bodyOf(sound); if (sound == "Vinyl") continue
                assertTrue("$name ${p.name}: ${p.notes.map { it.pitch }.minOrNull()}..${p.notes.map { it.pitch }.maxOrNull()} on $sound", p.notes.all { it.pitch in body.low..body.high })
                // One voice is one voice; only what is tied, or an 808, runs into the next.
                if (body.mono) assertTrue("$name ${p.name}", p.notes.sortedBy { it.tick }.zipWithNext { a, b -> a.tick < b.tick && a.end - b.tick <= (if (sound.startsWith("Slide")) 480 else if (body.tied) 24 else 0) }.all { it })
                // A key is down once.
                for (same in p.notes.groupBy { it.pitch }.values) assertTrue("$name ${p.name}", same.sortedBy { it.tick }.zipWithNext { a, b -> a.end <= b.tick }.all { it })
            }
            // Two hands and two feet, and never both hats.
            for (p in s.patterns.filter { it.track == 1 }) for (at in p.hits.groupBy { it.tick / 30 }.values) { val places = at.map { h -> s.tracks[0].samples.first { it.id == h.sample }.let { x -> if (x.place >= 0) Place.entries[x.place] else Place.entries.first { it.title == "x" || x.name.startsWith(s.tracks[0].samples[it.ordinal].name) } } }
                assertTrue(name, Place.OpenHat !in places || (Place.Hat !in places && Place.Hat2 !in places)) }
        }
    }

    @Test fun theSameRecipeIsTheSameBeatAndTextIsTheRecipe() {
        for (r in some(12)) {
            val a = make(r); assertEquals(a.song, make(r).song)
            val text = r.toText(); assertEquals(r, beatRecipeOf(text)); assertEquals(text, beatRecipeOf(text)!!.toText())
        }
        val rolled = plain(BeatStyle.Trap, 5).lock(BeatLayer.Bass).another(9).renewed(BeatLayer.Melody, 12)!!.varied()
        assertEquals(rolled, beatRecipeOf(rolled.toText()))
        for (bad in listOf("", "deivox-beat 3;style=Trap;base=1,0,45,Full,Plain,3,3,-,-,-,-,None,-", "deivox-beat 2;style=Polka;base=1,0,45,Full,Plain,3,3,-,-,-,-,None,-", "deivox-beat 2;style=Trap", rolled.toText() + ";more=1", rolled.toText().replace("keep.Song", "keep.Sung"), "x".repeat(9000))) assertNull(bad, beatRecipeOf(bad))
        // The first engine's recipes have a line of text too.
        val old = BeatRecipe(BeatStyle.Rock, 7, 2, fresh = mapOf(BeatLayer.Drums to 3), bpm = 120, key = 4); assertEquals(old, beatRecipeOf(old.toText()))
    }

    @Test fun whatIsLockedNeverMoves() {
        for (s in BeatStyle.entries) for (l in BEAT_PARTS) {
            var r = plain(s, 311 + s.ordinal, shape = Shape(voice = Voice.entries[s.ordinal % 3], sky = if (s.ordinal % 2 == 0) Sky(SkyRecipe.Omega, 70) else null))
            val was = make(r).heard(l); r = r.lock(l); assertEquals(was, make(r).heard(l)); var moved = 0; val before = make(r).fingerprint()
            for (i in 1..14) {
                r = when (i % 5) { 0 -> r.another(i * 77); 1 -> r.renewed(BEAT_PARTS[i % 5], i * 91) ?: r; 2 -> r.varied(60); 3 -> r.shaped(r.shape.copy(mood = BeatMood.entries[i % 7], energy = 1 + i % 5, complexity = 1 + i % 4, voice = Voice.entries[i % 3])).let { (x, touches) -> assertNull(touches); x }; else -> r.another(i) }
                val b = make(r); assertEquals("$s $l after $i: ${r.toText()}", was, b.heard(l)); if (b.fingerprint() != before) moved++
            }
            assertTrue("$s $l: the rest is new", moved >= 10)
            assertNull(r.renewed(l, 5))
            // Letting go is nothing to hear.
            assertEquals(make(r).song, make(r.unlock(l)).song)
        }
        // Two locks, made at different times.
        var r = plain(BeatStyle.BoomBap, 5).lock(BeatLayer.Bass); r = r.another(6); val bass = make(r).heard(BeatLayer.Bass); r = r.lock(BeatLayer.Melody); val tune = make(r).heard(BeatLayer.Melody)
        repeat(20) { r = r.another(100 + it); assertEquals(bass, make(r).heard(BeatLayer.Bass)); assertEquals(tune, make(r).heard(BeatLayer.Melody)) }
    }

    @Test fun whatALockStandsOnIsAskedAbout() {
        val r = plain(BeatStyle.Lofi, 77).lock(BeatLayer.Melody)
        for (to in listOf(r.shape.copy(bpm = 91), r.shape.copy(key = (BeatPlan(r).root + 3) % 12), r.shape.copy(scale = Scale.Phrygian), r.shape.copy(sky = Sky(SkyRecipe.Evening)))) {
            val (same, ask) = r.shaped(to); assertEquals(r, same); assertNotNull(ask); assertEquals(setOf(BeatLayer.Melody), ask!!.locked)
            assertNotEquals(make(r).heard(BeatLayer.Melody), make(ask.recipe).heard(BeatLayer.Melody))
        }
        assertNotNull(r.shaped(r.shape, BeatLength.Long).second); assertEquals(r.length, r.shaped(r.shape, BeatLength.Long).first.length); assertNull(plain(BeatStyle.Lofi, 77).shaped(Shape(bpm = 75)).second)
    }

    @Test fun onlyWhatIsAskedForIsNew() {
        for (s in BeatStyle.entries) for (seed in listOf(3, 44)) {
            val r = plain(s, seed); val a = make(r); val tune = make(r.renewed(BeatLayer.Melody, 991)!!)
            for (l in BEAT_PARTS - BeatLayer.Melody) assertEquals("$s $l", a.heard(l), tune.heard(l)); assertNotEquals(a.heard(BeatLayer.Melody), tune.heard(BeatLayer.Melody))
            val low = make(r.renewed(BeatLayer.Bass, 991)!!); for (l in BEAT_PARTS - BeatLayer.Bass) assertEquals("$s $l", a.heard(l), low.heard(l))
            val drums = make(r.renewed(BeatLayer.Drums, 991)!!); assertEquals(a.heard(BeatLayer.Melody).toString().length > 0, true); assertNotEquals(a.heard(BeatLayer.Drums), drums.heard(BeatLayer.Drums)); assertEquals(a.chords, drums.chords)
        }
    }

    @Test fun nothingFromTheSkyIsNothing() {
        for (s in BeatStyle.entries) for (x in SkyRecipe.entries) { val r = plain(s, 21 + x.ordinal); assertEquals(make(r).song, make(r.copy(shape = Shape(sky = Sky(x, 0)))).song) }
        var other = 0; for (x in SkyRecipe.entries) for (n in 1..4) if (make(plain(BeatStyle.Trap, n)).song != make(plain(BeatStyle.Trap, n, shape = Shape(sky = Sky(x, 100)))).song) other++
        assertTrue("$other of 36", other >= 30)
    }

    @Test fun itIsSavedAndOpenedAsItWas() {
        for (r in some(6)) { val a = make(r); val song = a.song.withUids(); val back = songFromJson(song.toJson()); assertEquals(song, back); assertEquals(a.fingerprint(), a.copy(song = back).fingerprint()) }
    }

    // ---- the arithmetic ----

    @Test fun phasesAreExact() {
        for ((n, d) in listOf(3L to 1L, 7L to 3L, 112L to 5L, 128L * 9 to 54L, 1_048_575L to 1_048_573L)) {
            val c = Cycle(ratio(n, d)); val p = c.period
            for (k in listOf(0L, 1, 2, 63, 64, 9_999, 1_048_575)) { val (a, b) = c.at(k); assertEquals(java.math.BigInteger.valueOf(k).multiply(java.math.BigInteger.valueOf(p.den)), java.math.BigInteger.valueOf(c.turns(k)).multiply(java.math.BigInteger.valueOf(p.num)).add(java.math.BigInteger.valueOf(a))); assertEquals(p.num, b) }
        }
        // Three to a turn: a 32-bit phase is late by one after each turn. This isn't, after a million.
        assertEquals(0L, Cycle(ratio(3, 1)).at(3L * 349_525).first)
        assertEquals(Cycle(ratio(2, 3)), Cycle.ofFrequency(ratio(3, 2)))
    }

    @Test fun meetingsAreCountedOnce() {
        for (a in 2..17) for (b in a + 1..23) for (d in 1..3) {
            val x = Cycle(ratio(a.toLong(), d.toLong())); val y = Cycle(ratio(b.toLong(), 1)); if (x == y) continue
            // By hand: the difference of the two phases has gone round k times at k*a*b/|b*d-a|.
            val want = ArrayList<Int>(); var k = 0L; val num = a.toLong() * b; val den = abs(b * d - a).toLong(); while (true) { val s = (k * num + den - 1) / den; if (s >= 256) break; want += s.toInt(); k++ }
            assertEquals("$a/$d $b", want.distinct(), meetings(x, y, 256)); assertEquals(meetings(x, y, 256), meetings(y, x, 256))
        }
    }

    @Test fun tunedAsItIsSaid() {
        assertEquals(701.955, ratio(3, 2).cents, 0.001); assertEquals(386.314, ratio(5, 4).cents, 0.001); assertEquals(4 to -14, nearest(ratio(5, 4), (0..11).toList())); assertEquals(7 to 2, nearest(ratio(6, 2), (0..11).toList()))
        assertEquals(ratio(9, 8), (ratio(3, 2) * ratio(3, 2)).folded())
        // The seven planets, by the periods of Agol et al. 2021: how far each step is from the whole number, and all of them together.
        val days = listOf(1.510826, 2.421937, 4.049219, 6.101013, 9.207540, 12.352446, 18.772866); val whole = Relationships.trappist.ratios.map { it.num.toDouble() / it.den }
        val off = (0 until 6).map { i -> 1200 * kotlin.math.log2(days[i + 1] / days[i]) - 1200 * kotlin.math.log2(whole[i] / whole[i + 1]) }
        listOf(3.30, 5.42, 7.73, 10.57, 10.65, 22.67).zip(off).forEach { (a, b) -> assertEquals(a, b, 0.01) }; assertEquals(60.33, off.sum(), 0.01)
        for (x in SkyRecipe.entries) { assertTrue(x.about.isNotEmpty()); assertTrue(x.about.none { "better" in it || "heal" in it }) }
    }

    @Test fun aLoopIsDrawnWithItsOwnOdds() {
        // Small enough to count every way by hand.
        val rows = listOf(listOf(0, 3, 0, 1, 0, 0, 0), listOf(2, 0, 5, 0, 0, 0, 0), listOf(1, 0, 0, 4, 0, 0, 0), listOf(6, 0, 1, 0, 0, 0, 0)) + List(3) { listOf(1, 0, 0, 0, 0, 0, 0) }
        val m = Moves(listOf(5, 0, 2, 1, 0, 0, 0), rows, listOf(0, 1, 2, 3, 0, 0, 0)); val odds = HashMap<List<Int>, Long>()
        for (a in 0..6) for (b in 0..6) for (c in 0..6) for (e in 0..6) { val w = m.start[a].toLong() * rows[a][b] * rows[b][c] * rows[c][e] * m.open[e] * rows[e][a]; if (w > 0) odds[listOf(a, b, c, e)] = w }
        val all = odds.values.sum(); val got = HashMap<List<Int>, Int>(); val many = 60_000; for (i in 1..many) got.merge(sampleLoop(Dice(scramble(i)), m, m.start, m.open, 4)!!, 1, Int::plus)
        assertTrue(got.keys.all { it in odds }); for ((l, w) in odds) { val p = w.toDouble() / all; assertEquals("$l", p, (got[l] ?: 0).toDouble() / many, 4.5 * Math.sqrt(p * (1 - p) / many) + 1e-9) }
        assertNull(sampleLoop(Dice(1), m, listOf(0, 1, 0, 0, 0, 0, 0), listOf(0, 0, 0, 0, 5, 0, 0), 4))
        // The heaviest that is allowed stays inside a Long.
        val heavy = Moves(listOf(100, 0, 0, 0, 0, 0, 0), List(7) { listOf(100, 0, 0, 0, 0, 0, 0) }, List(7) { 5 }); assertEquals(List(8) { 0 }, sampleLoop(Dice(5), heavy, heavy.start, heavy.open, 8))
    }

    @Test fun aVoiceGetsRoom() {
        var less = 0; var all = 0
        for (s in BeatStyle.entries) for (seed in 1..6) {
            fun crowd(v: Voice): Int { val b = make(plain(s, seed, shape = Shape(voice = v))); return b.about!!.crowd ?: 0 }
            assertNull(make(plain(s, seed)).about!!.crowd)
            // The same beat with nobody expected, looked at with a rapper's ears.
            val open = make(plain(s, seed)); val rap = make(plain(s, seed, shape = Shape(voice = Voice.Rap)))
            fun busy(m: MadeBeat): Int { val verse = m.sections.first { it.name == "Verse" }; val at = m.song.barStartFrame(verse.bar + (verse.bars - 8)); return m.song.tracks.filter { it.id !in listOf(1, 2) }.sumOf { t -> t.clips.filter { it.start == at }.sumOf { c -> crowded(t.sound!!.name, m.song.pattern(c.pattern)!!.notes, Voice.Rap, 8) } } }
            all++; if (busy(rap) <= busy(open)) less++; assertTrue(crowd(Voice.Sung) in 0..100)
        }
        assertTrue("$less of $all", less >= all * 9 / 10)
        // What a pitch alone would get wrong: the same low note on a bright sound and on a round one.
        val low = Note(0, 960, 40, 100); assertTrue(crowding("Clav", low, Voice.Rap) > crowding("Sub bass", low, Voice.Rap) + 20)
    }

    @Test fun voicesMoveLessThanTheyDid() {
        var now = 0; var before = 0
        for (seed in 1..80) { val p = BeatPlan(plain(BeatStyle.Lofi, seed)); val spans = p.chords(p.blocks.first { it.scene == Scene2.Hook }); if (spans.size < 2) continue
            var h: List<Int>? = null; now += travel(spans.map { lead(it.chord.pcs, p.root, h, 62, false).also { v -> h = v } }); h = null; before += travel(spans.map { voice(it.chord, p.key, h, 62).also { v -> h = v } }) }
        assertTrue("$now, before $before", now <= before)
    }

    /** What belongs in a style, and what doesn't. A blend that somebody asks for is another matter. */
    @Test fun everyStyleKeepsToItsOwn() {
        val band = listOf(BeatStyle.Rock, BeatStyle.Metal, BeatStyle.Country); val seen = HashMap<BeatStyle, MutableSet<String>>()
        for (style in BeatStyle.entries) for (seed in 1..60) for (mood in listOf(BeatMood.Warm, BeatMood.Hard)) {
            val b = makeBeat(BeatRecipe(style, seed, engine = 2, length = BeatLength.Full, shape = Shape(mood = mood)), kits::kit); val name = "$style $seed $mood"
            seen.getOrPut(style) { sortedSetOf() } += b.song.tracks.mapNotNull { it.sound?.name }
            // A band is people with instruments in their hands: nothing computed, in the drums either.
            if (style in band) for (o in BeatEngine.origins(b)) assertTrue("$name: ${o.sound}", "computed" !in o.by)
            if (style == BeatStyle.Country) { val s = seen.getValue(style); assertTrue("$name: $s", s.all { it in listOf("Live acoustic", "Live electric", "Live fiddle", "Live steel", "Banjo", "Real piano", "Electric bass", "Double bass") })
                assertTrue(name, b.song.tracks.any { it.sound?.name == "Live acoustic" }) }
            // Eight-oh-eights are for the styles that are built on them.
            if (style !in listOf(BeatStyle.Trap, BeatStyle.Drill, BeatStyle.RnB)) assertTrue(name, b.song.tracks.none { it.sound?.name.orEmpty().contains("808") })
        }
        for (s in listOf("Banjo", "Live fiddle", "Live electric", "Live steel")) assertTrue(s, s in seen.getValue(BeatStyle.Country))
    }

    /** On the steel one string is pulled up while the others lie still, and nothing else in the app reads a velocity that way. */
    @Test fun oneStringBends() {
        val c = listOf(60, 64, 67).map { Note(0, 960, it, 91) } + listOf(60, 65, 69).map { Note(960, 960, it, 83) }
        val t = touched(c, "Live steel"); assertEquals(listOf(1, 1), t.groupBy { it.tick }.values.map { x -> x.count { it.velocity % 4 == 3 } })
        assertEquals(c.map { it.tick to it.pitch }, t.map { it.tick to it.pitch }); assertTrue(touched(c, "Live acoustic") === c)
    }
}
