package org.paw.app.model

// Engine 2: a plan, its players, and an ordinary song made of what they play.
// docs/beat-maker-v2.md is the contract.

private const val S = STEP2

private fun eq(low: Float, mid: Float, hz: Float, high: Float) = Effect("builtin:paw_eq3", listOf(low, mid, hz, high))
/** Pads that come again a hair higher and lower: a hand that taps the same thing eight times a bar never hits it twice the same. Only these two,
 *  so that a kick and a snare stay one row each for somebody who edits them. */
private val AGAIN = listOf(Place.Hat, Place.Snare2)

internal fun compose(r: BeatRecipe, kitOf: (String) -> Kit?): MadeBeat {
    val p = BeatPlan(r); val g = p.g; val t = p.table
    val kit = kitOf(if (g.style == BeatStyle.RnB && p.bassSound == "Electric bass") "boom-bap-2" else g.kit) ?: error("No kit ${g.kit}")
    val live = g.loose > 0; val pads = kit.sounds.indices.map { kit.pad(it + 1, it) }
    val twins = if (live) AGAIN.flatMapIndexed { i, x -> pads[x.ordinal].let { a -> listOf(a.copy(id = 17 + i * 2, name = "${a.name} b", pitch = 0.22f, gain = 0.97f, place = -1), a.copy(id = 18 + i * 2, name = "${a.name} c", pitch = -0.25f, gain = 0.98f, place = -1)) } } else emptyList()
    val swell = ((kit.frames[Place.Fx.ordinal] * p.bpm * TICKS_PER_QUARTER + 2_879_999) / 2_880_000).toInt()

    val song = Song(name = r.name, tempoBpm = p.bpm.toFloat()); val patterns = ArrayList<Pattern>(); val lanes = HashMap<Int, MutableList<Clip>>(); var clips = 0
    fun pattern(track: Int, name: String, bars: Int, hits: List<Hit> = emptyList(), notes: List<Note> = emptyList()): Pattern? {
        if (hits.isEmpty() && notes.isEmpty()) return null
        val end = bars * BAR2 * S; val tidy = notes.filter { it.tick < end }.map { it.copy(length = minOf(it.length, end - it.tick)) }.sortedWith(compareBy({ it.tick }, { it.pitch }))
        patterns.firstOrNull { it.track == track && it.bars == bars && it.hits == hits && it.notes == tidy }?.let { return it }
        val same = patterns.count { it.track == track && (it.name == name || it.name.startsWith("$name ") && it.name.drop(name.length + 1).toIntOrNull() != null) }
        return Pattern(id = patterns.size + 1, name = if (same > 0) "$name ${same + 1}" else name, track = track, bars = bars, hits = hits, notes = tidy).also { patterns += it }
    }
    fun put(x: Pattern?, bar: Int, bars: Int) { if (x == null) return; val at = song.barStartFrame(bar); lanes.getOrPut(x.track) { mutableListOf() } += Clip(id = ++clips, take = "", srcStart = 0, length = song.barStartFrame(bar + bars) - at, start = at, pattern = x.id) }
    fun hits(all: List<Strike>): List<Hit> {
        val took = IntArray(16)
        return limbs(all.filter { it.tick < 64 * S }.groupBy { it.place to it.tick }.values.map { same -> same.maxBy { it.loud } }).sortedWith(compareBy({ it.tick }, { it.place.ordinal })).map { x ->
            val i = AGAIN.indexOf(x.place); val turn = if (live && i >= 0) took[x.place.ordinal]++ % 3 else 0
            Hit(if (turn == 0) x.place.ordinal + 1 else 16 + i * 2 + turn, x.tick, x.loud / 100f) }
    }

    // Who sits where. A sound given by another style brings what it is played through.
    class Chair(val seat: Seat, val sound: String, val play: Play, val chain: List<Effect>, val name: String)
    val sd = p.of(BeatNode.Song, "seats", true); val shape = p.shaped(BeatNode.Song); val mood = shape.mood
    val lends = Gift.Sounds in p.gifts; val wood = g.seats.none { it.sounds.isEmpty() }
    val chairs = g.seats.mapNotNull { s ->
        val sound = if (s.sounds.isNotEmpty()) sd.pick(*s.sounds.toTypedArray()) else if (s.id == 3) t.chords else t.bed
        if (sound.isEmpty()) return@mapNotNull null
        val play = if (sound == "Banjo") Play.Roll else if (s.sounds.isNotEmpty()) s.play else if (s.id == 3) t.play.let { x -> if (x == Play.Ring || x == Play.Chop && !p.dust) (if (g.half) Play.Push else Play.Lazy) else x } else s.play
        var chain = if (lends && sound == "Electric guitar" && s.sounds.isEmpty()) leadChain(ROCKS, sound, p.bpm, false).dropLast(2) else s.chain(p.bpm)
        // Room for words: a shallow dip where they are, on what plays under them. For the whole song, and small.
        if (shape.voice != Voice.None && s.who != "needle") chain = chain + if (shape.voice == Voice.Rap) eq(0f, -2.5f, 2400f, 0f) else eq(0f, -2f, 1500f, 0f)
        if (mood == BeatMood.Dark && s.id == 3) chain = chain + highCut2(6200f)
        Chair(s, sound, play, chain, s.name ?: if (s.who == "needle") "Vinyl" else sound)
    }
    val leadSound = t.lead; val replySound = if (wood && !lends) "" else t.reply
    val spans = p.chords(p.blocks.first { it.scene == Scene2.Hook }).let { x -> if (x.last().end < LOOP2) x + x.map { Span(it.step + LOOP2 / 2, it.long, it.chord, it.held) } else x }
    val middle = bodyOf(leadSound).middle + when (p.shaped(BeatNode.Melody).mood) { BeatMood.Dark -> -3; BeatMood.Bright -> 2; else -> 0 }
    val tune = Tune2(p, spans, middle, "tune"); val away = p.blocks.firstOrNull { it.scene == Scene2.Bridge }?.let { Tune2(p, p.chords(it), middle, "bridge", turned = true) }

    for (b in p.blocks) {
        val title = b.scene.title + (if (b.scene == Scene2.Hook && b.nth > 0) (if (b.peak) ", most" else ", more") else if (b.half == 1) ", second half" else "")
        for (four in 0 until b.bars step 4) put(pattern(1, if (four + 4 >= b.bars && b.next != null) "$title, turn" else title, 4, hits(p.drumsIn(b, four, swell))), b.bar + four, 4)
        fun part(id: Int, name: String, notes: List<Note>) = put(pattern(id, if (b.scene == Scene2.Hook && b.nth == 0) name else "$name, ${title.lowercase()}", b.bars, notes = notes), b.bar, b.bars)
        part(2, "Bass", p.bassIn(b))
        for (c in chairs) part(c.seat.id, if (c.seat.id == 3) "Chords" else c.name, p.seatIn(c.seat, c.sound, c.play, b))
        part(4, "Melody", p.tuneIn(b, leadSound, tune, away))
        if (replySound.isNotEmpty()) part(9, replySound, p.replyIn(b, replySound, tune))
        // The same music from the next room. The door opens with the drums.
        if (!wood && b.scene == Scene2.Intro) chairs.first { it.seat.id == 3 }.let { c -> part(10, "${c.name}, far", p.chordsBy(c.seat, c.sound, c.play, b)) }
    }
    val dust = p.dust; val hard = mood == BeatMood.Hard
    fun track(id: Int, name: String, sound: String, gain: Float, pan: Float, fx: List<Effect>, role: MixRole) = lanes[id]?.let { l -> Track(id = id, name = name, kind = TRACK_INSTRUMENT, sound = soundOf(sound), gain = gain, pan = pan, clips = l.sortedBy { it.start }, effects = fx, inputDevice = InputDevice.None, inputMode = INPUT_NONE, part = role) }
    val side = if (sd.chance(50)) 1 else -1
    // Who has the bottom: an 808 keeps it, any other bass leaves the last of it to the kick.
    val bassFx = (if (p.bassSound.startsWith("Slide 808") && !g.half) listOf(Effect("builtin:paw_tape", listOf(2.5f, 0f, 0f, 0f))) else g.bassChain) + if (p.bassSound.startsWith("Slide 808") || p.bassSound == "Sub bass") emptyList() else listOf(lowCut2(38f))
    val tracks = listOfNotNull(
        Track(id = 1, name = "Drums", kind = TRACK_BEAT, samples = pads + twins, gain = g.drumGain, clips = lanes[1].orEmpty(), effects = g.drumChain, inputDevice = InputDevice.None, inputMode = INPUT_NONE, part = MixRole.Drums),
        track(2, if (p.bassSound.startsWith("Slide 808")) p.bassSound.removePrefix("Slide ") else p.bassSound, p.bassSound, g.bassGain, 0f, bassFx, MixRole.Bass),
        track(4, if (leadSound == "Electric guitar" || leadSound == "Live electric") "Lead guitar" else leadSound, leadSound, (if (leadSound == "Electric guitar" && g.style != BeatStyle.Country) 0.42f else 0.7f) * bodyOf(leadSound).lift, 0f, leadChain(if (leadSound == "Electric guitar" && !wood) ROCKS else g, leadSound, p.bpm, false), MixRole.Melody),
    ) + chairs.mapNotNull { c -> track(c.seat.id, c.name, c.sound, c.seat.gain * (if (c.seat.sounds.isEmpty()) bodyOf(c.sound).lift else 1f), c.seat.pan, c.chain, c.seat.role) } + listOfNotNull(
        track(9, replySound, replySound, (if (dust) 0.42f else 0.5f) * bodyOf(replySound).lift, 0.28f * side, leadChain(g, replySound, p.bpm, true), MixRole.Sounds),
        chairs.firstOrNull { it.seat.id == 3 }?.let { c -> track(10, "${c.name}, far", c.sound, 0.72f * bodyOf(c.sound).lift, 0f, farChain(dust), MixRole.Sounds) })
    check(tracks.size > 1 || hard)
    val full = song.copy(tracks = tracks, patterns = patterns, nextTrackId = 11, nextClipId = clips + 1, nextPatternId = patterns.size + 1, nextSampleId = pads.size + twins.size + 1)
    return MadeBeat(full, r, p.keyName, chordNames(p.shown, p.key), tune.line.zipWithNext { a, b -> "${b.pitch - a.pitch}:${b.step - a.step}" }.joinToString(" "), p.sections, BeatAbout(p.said, p.scale, p.cents, if (shape.voice == Voice.None) null else crowdOf(full, p)))
}

/** The verses, or the hook where there is none, as somebody would hear them who has to sing over them: every part at the fader it has here. */
private fun crowdOf(song: Song, p: BeatPlan): Int {
    val bars = p.blocks.filter { it.sung }.ifEmpty { p.blocks.filter { it.scene == Scene2.Hook } }; val v = p.shaped(BeatNode.Song).voice; if (bars.isEmpty()) return 0
    return bars.sumOf { b -> val at = song.barStartFrame(b.bar)
        minOf(100, song.tracks.filter { it.id != 1 }.sumOf { t -> t.clips.filter { it.start == at }.sumOf { c -> crowded(heardAs(t.sound!!.name, t.effects), song.pattern(c.pattern)!!.notes, v, b.bars, kotlin.math.floor(8.7 * kotlin.math.ln(t.gain.toDouble()) + 0.5).toInt()) } }) } / bars.size
}

/** The style whose amp a borrowed guitar brings along. */
private val ROCKS: Genre get() = BeatStyle.Rock.genre

/** A drummer has two hands and two feet: of what falls together the quietest goes. An open hat ends a closed one. */
internal fun limbs(all: List<Strike>): List<Strike> = all.groupBy { it.tick / 30 }.values.flatMap { at ->
    val open = at.any { it.place == Place.OpenHat }; val hats = if (open) at.filter { it.place != Place.Hat && it.place != Place.Hat2 } else at
    val feet = hats.filter { it.place == Place.Kick || it.place == Place.Fx }; val hands = (hats - feet.toSet()).sortedByDescending { it.loud }
    // A clap and a snap are laid over a snare by the producer, not by the drummer.
    val over = hands.filter { it.place == Place.Clap || it.place == Place.Snap || it.place == Place.Shaker }
    feet + (hands - over.toSet()).take(2) + over
}
