package org.paw.app.model

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

// "Mix for me": what a mix needs, worked out from what every track sounds like
// on its own. Only arithmetic here; MixDesk does the listening. What it comes
// to is ordinary faders, pans and effects, each of them one line that says why
// and can be taken back, and nothing the song could not have had by hand.

/**
 * How far the voice stands over the music against what the style does, in dB.
 */
enum class VoicePlace(val title: String, val over: Float) { In("In the beat", -2f), Even("Even", 0f), Front("Up front", 2f) }

/**
 * What a kind of music does with its parts. [over] is the voice over the rest in
 * dB(A) while both sound, measured in released songs from 1990 to 2020 for rap
 * 3.2, pop 2.7, rock 0.2 and country 3.9 (Gerdes and Siedenburg, JASA Express
 * Letters 2023); the others are ours. The parts are in LU against the whole mix.
 * In finished pop and rock, drums stand at -6.5, bass at -8.1 and the rest at -5
 * (Ward and others, WIMP 2017), and a kick at -13 with a spread of 4 between
 * songs (De Man and others, ISMIR 2014). From there each style leans its own way.
 */
enum class MixStyle(val title: String, val over: Float, private val kick: Float, private val snare: Float, private val hats: Float, private val drums: Float, private val bass: Float, private val melody: Float) {
    Rap("Rap", 3.2f, -8f, -11f, -18f, -6f, -7f, -8f),
    Trap("Trap and drill", 3.2f, -9f, -11f, -17f, -7f, -6f, -9f),
    BoomBap("Boom bap", 3.2f, -8f, -9f, -17f, -4.5f, -9f, -9f),
    RnB("R&B", 3f, -10f, -12f, -19f, -7.5f, -7.5f, -7f),
    Pop("Pop", 2.7f, -9.5f, -11f, -18f, -6.5f, -8f, -6f),
    Lofi("Lo-fi", 1f, -10f, -13f, -20f, -8f, -8.5f, -5f),
    Rock("Rock", 0.2f, -11f, -11f, -17f, -6.5f, -8.5f, -4.5f),
    Metal("Metal", -0.5f, -9f, -10f, -17f, -5.5f, -9f, -4.5f),
    Country("Country", 3.9f, -11.5f, -12f, -19f, -8f, -8.5f, -5.5f),
    Electronic("Electronic", 0.5f, -6.5f, -12f, -16f, -5f, -7f, -6.5f),
    House("House", 0.5f, -5.5f, -12f, -15f, -4.5f, -7.5f, -7f),
    Jazz("Jazz", 3f, -17f, -15f, -16f, -9.5f, -8f, -4.5f);

    fun part(role: MixRole): Float = when (role) {
        MixRole.Kick -> kick
        MixRole.Snare -> snare
        MixRole.Hats -> hats
        MixRole.Drums -> drums
        MixRole.Bass -> bass
        MixRole.Melody -> melody
        MixRole.Sounds -> -16f
        else -> -1.5f  // a whole beat, with parts laid over it
    }
}

/** What can be done to a track, each with a switch of its own. */
enum class MixStep { Effects, Level, Pan, Room }

data class MixChoice(
    val roles: Map<Int, MixRole>,
    val place: VoicePlace = VoicePlace.Even,
    val style: MixStyle = MixStyle.Rap,
    /** What was asked for in words. */
    val words: String = "",
    val off: Set<Pair<Int, MixStep>> = emptySet(),
) {
    fun has(track: Int, step: MixStep) = (track to step) !in off
    val wish: MixWish by lazy { readWish(words) }
}

/** One thing done to one track, in words. [on] is false for one that was taken back. */
data class MixMove(val track: Int, val step: MixStep, val what: String, val why: String, val on: Boolean = true)

data class MixPlan(
    val song: Song, val moves: List<MixMove>,
    /** Louder than the song was, in dB, going by its tracks. */
    val louderDb: Float = 0f,
) {
    val changes: Boolean get() = moves.any { it.on }
}

const val MAX_FADER_DB = 12f

private fun dbOf(gain: Float) = 20f * log10(gain.coerceAtLeast(1e-4f))
private fun gainOf(db: Float) = 10f.pow(db / 20f)
private fun List<Float>.median(): Float = sorted().let { if (size % 2 == 1) it[size / 2] else (it[size / 2 - 1] + it[size / 2]) / 2 }

private fun TrackTone.louder(db: Float) = if (db == 0f) this else copy(lufs = lufs + db, bandDb = bandDb.map { it + db }, stretches = stretches.map { it + db })

/** How much of it there is. LUFS hears little of an 808 that is all sub, a speaker does. */
private val TrackTone.heft: Float get() = maxOf(lufs, sumDb(bandDb))

/** What panning takes from a track's loudness, in dB: the far side goes down and the near one stays (Mix.h). */
private fun panLoss(pan: Float): Float = (1f - abs(pan).coerceAtMost(1f)).let { far -> 10f * log10((1f + far * far) / 2f) }

/** The effects for a voice that has none. A take that is bright already gets the softer ones. */
fun rackFor(role: MixRole, dry: TrackTone?): VocalRack = when (role) {
    MixRole.Double, MixRole.Harmony -> VocalRack.Doubles
    MixRole.AdLib -> VocalRack.SpaciousAdlibs
    else -> if (dry != null && dry.band(4000) + dry.band(6300) - dry.band(400) - dry.band(630) > BRIGHT_DB * 2) VocalRack.WarmLead else VocalRack.CleanLead
}
private const val BRIGHT_DB = -12f

private fun TrackTone.band(hz: Int) = bandDb[SongTone.BANDS_HZ.indexOf(hz.toFloat())]

/** Where words are understood. */
private val WORDS_HZ = listOf(1000, 1600, 2500, 4000)

private const val LEAST_DB = 0.8f    // less is no reason to touch a fader
private const val CLEAR_DB = 4f      // how far the beat stays under the words there
private const val MOST_ROOM_DB = 5f
private const val MOST_BASS_DB = 6f  // what the lows of a beat are let off for, at most
/** Between engineers mixing the same song a kick, a bass or the hats stand 3 to
 *  4 LU apart (De Man and others): that far off is taste, and stays. */
private const val TASTE_DB = 3f

/**
 * The song as it is, with [choice] done to it. [before] is how each track sounds
 * now, [heard] how it sounds with the effects it is to have; [dressed] are the
 * tracks that get effects, and which. [lowerDb] turns everything down together,
 * when the mix turned out to go over.
 */
fun mixPlan(
    song: Song, choice: MixChoice, before: Map<Int, TrackTone>, heard: Map<Int, TrackTone>,
    dressed: Map<Int, Track> = emptyMap(), racks: Map<Int, VocalRack> = emptyMap(), lowerDb: Float = 0f,
): MixPlan {
    val wish = choice.wish
    val style = choice.style
    val moves = ArrayList<MixMove>()
    fun role(t: Track) = if (heard[t.id] == null) MixRole.Leave else choice.roles[t.id] ?: MixRole.Leave
    val leads = song.tracks.filter { role(it) == MixRole.Lead }.sortedByDescending { t -> heard.getValue(t.id).stretches.count { it > -50f } }
    val helpers = song.tracks.filter { role(it).voice && role(it) != MixRole.Lead }
    val music = song.tracks.filter { role(it).music }
    val now = song.tracks.associate { it.id to dbOf(it.gain) }
    /** Asked for in words to stay as they are. */
    val left = song.tracks.filter { role(it) in wish.hold }.map { it.id }.toSet()

    // ---- left and right ----
    val pans = HashMap<Int, Float>()
    fun spread(which: List<Track>, alone: Float, places: List<Float>) {
        val t = which.filter { it.id !in left }
        when {
            // Somebody has been there: only what was asked for.
            t.any { abs(it.pan) > 0.02f } -> if (wish.width != 1f) for (x in t) if (abs(x.pan) > 0.02f) pans[x.id] = x.pan * wish.width
            t.size == 1 -> if (alone != 0f) pans[t[0].id] = alone * wish.width
            else -> t.forEachIndexed { i, x -> pans[x.id] = places[i % places.size] * wish.width }
        }
    }
    spread(helpers.filter { role(it) == MixRole.Double }, 0f, listOf(-0.7f, 0.7f, -0.4f, 0.4f))
    spread(helpers.filter { role(it) == MixRole.Harmony }, -0.3f, listOf(-0.5f, 0.5f, -0.25f, 0.25f))
    spread(helpers.filter { role(it) == MixRole.AdLib }, 0.35f, listOf(0.45f, -0.45f, 0.25f, -0.25f))
    // In the beat only what stands in the middle by itself, and never the lows.
    fun small(t: Track) = heard.getValue(t.id).let { it.sideDb < -20f && sumDb(it.bandDb.take(5)) < sumDb(it.bandDb) - 6f }
    if (music.none { abs(it.pan) > 0.02f } || wish.width != 1f) {
        spread(music.filter { role(it) == MixRole.Melody && small(it) }, 0f, listOf(-0.4f, 0.4f, -0.65f, 0.65f, -0.2f, 0.2f))
        spread(music.filter { role(it) == MixRole.Hats && small(it) }, 0.2f, listOf(0.35f, -0.35f, 0.6f, -0.6f))
    }
    for ((id, p) in pans.toMap()) pans[id] = (Math.round(p * 100f) / 100f).coerceIn(-1f, 1f)

    // Off the middle a track is quieter, so its fader makes up for it.
    val tones = heard.mapValues { (id, tone) -> tone.louder(panLoss(pans[id]?.takeIf { choice.has(id, MixStep.Pan) } ?: song.track(id)?.pan ?: 0f)) }
    val was = before.mapValues { (id, tone) -> tone.louder(panLoss(song.track(id)?.pan ?: 0f)) }

    // ---- level ----
    val stretches = tones.values.maxOfOrNull { it.stretches.size } ?: 0
    fun at(tone: TrackTone, s: Int) = tone.stretches.getOrElse(s) { -120f }
    fun together(tracks: List<Track>, with: Map<Int, TrackTone>, db: Map<Int, Float>, s: Int) =
        sumDb(tracks.mapNotNull { t -> with[t.id]?.let { at(it, s) + db.getValue(t.id) } })

    // The parts of the beat against each other. What carries a song, its drums,
    // bass and first melody, says where the rest belongs.
    val first = music.filter { role(it) == MixRole.Melody }.maxByOrNull { t -> tones.getValue(t.id).let { it.heft + now.getValue(t.id) + 10f * log10(1f + it.stretches.count { s -> s > -50f }) } }
    val carries = music.filter { role(it) in listOf(MixRole.Beat, MixRole.Drums, MixRole.Kick, MixRole.Snare, MixRole.Bass) || it == first }.ifEmpty { music }
    val goal = music.associate { t ->
        // Several of a kind at the same time share its place.
        val mine = tones.getValue(t.id)
        val alike = music.filter { role(it) == role(t) }
        val sounding = (0 until stretches).filter { at(mine, it) > mine.lufs - 10f }
        val many = if (sounding.isEmpty()) alike.size.toFloat() else sounding.map { s -> alike.count { o -> tones.getValue(o.id).let { at(it, s) > it.lufs - 10f } }.coerceAtLeast(1) }.average().toFloat()
        t.id to style.part(role(t)) - (10f * log10(many)).coerceAtMost(6f)
    }
    /** How far each part is from where the style has it, going by the ones that carry the song. */
    fun astray(db: Map<Int, Float>): Map<Int, Float> {
        val off = music.associate { t -> t.id to tones.getValue(t.id).heft + db.getValue(t.id) - goal.getValue(t.id) }
        val mid = carries.map { off.getValue(it.id) }.median()
        return off.mapValues { it.value - mid }
    }
    /** One guitar left and one right are one wall: what is done to one is done to the other. */
    val twin = music.associate { t -> t.id to music.firstOrNull { o -> o.id != t.id && role(o) == role(t) && abs(t.pan) > 0.3f && abs(o.pan + t.pan) < 0.02f && t.sound != null && o.sound == t.sound } }
    /** The beat's faders with its parts in order. [held] ones don't move. */
    fun parts(held: Set<Int>): Map<Int, Float> {
        val db = HashMap(now)
        if (music.size < 2) return db
        val taste = (if (music.size == 2) TASTE_DB / 2 else TASTE_DB) + 0.06f
        for (round in 0 until 8) {
            val far = astray(db)
            var moved = false
            for (t in music) {
                val other = twin[t.id]?.takeIf { it.id !in held }
                val by = far.getValue(t.id).let { if (other == null) it else (it + far.getValue(other.id)) / 2 }
                if (t.id in held) continue
                // A quiet layer is quiet for a reason: it only comes up from where nobody hears it.
                val to = when {
                    by > taste -> 0f
                    t in carries || other in carries -> if (by < -taste) 0f else continue
                    role(t) == MixRole.Sounds || by > -9f -> continue
                    else -> -6f
                }
                db[t.id] = db.getValue(t.id) + to - by
                moved = true
            }
            if (!moved) break
        }
        return db
    }
    val weigh = tones.mapValues { aOverK(it.value.bandDb) }
    /** How far each lead is over the beat in dB(A) with its own fader at 0 dB, where it sings. */
    fun over(db: Map<Int, Float>): Map<Int, Float?> = leads.associate { t ->
        if (music.isEmpty()) return@associate t.id to null
        val tone = tones.getValue(t.id)
        fun by(weight: Map<Int, Float>): Float {
            val beat = music.associate { it.id to db.getValue(it.id) + (weight[it.id] ?: 0f) }
            val both = (0 until stretches).filter { at(tone, it) > tone.lufs - 8f }.map { at(tone, it) - together(music, tones, beat, it) }.filter { it < 60f }
            return (weight[t.id] ?: 0f) + if (both.size >= 2) both.median() else tone.lufs - sumDb(music.map { tones.getValue(it.id).lufs + beat.getValue(it.id) })
        }
        // Next to a beat that is nearly all 808 hardly anything would do.
        t.id to minOf(by(weigh), by(emptyMap()) + MOST_BASS_DB)
    }

    val all = song.tracks.filter { role(it) != MixRole.Leave }
    fun loud(with: Map<Int, TrackTone>, db: Map<Int, Float>): Float {
        val each = (0 until stretches).map { together(all, with, db, it) }.filter { it > -60f }
        if (each.isEmpty()) return sumDb(all.mapNotNull { t -> with[t.id]?.let { it.lufs + db.getValue(t.id) } })
        val mean = sumDb(each) - 10f * log10(each.size.toFloat())
        return each.filter { it > mean - 10f }.let { sumDb(it) - 10f * log10(it.size.toFloat()) }
    }

    val target = style.over + choice.place.over + wish.of(MixRole.Lead)
    /** Every fader, in dB. [held] ones stay where they are and the rest goes by them. */
    fun levels(held: Set<Int>): Map<Int, Float> {
        val db = HashMap(now)
        val base = parts(held)
        val over = over(base)
        fun set(beat: Float) {  // how far the beat's faders move, all together
            for (t in music) if (t.id !in held) db[t.id] = base.getValue(t.id) + beat + wish.of(role(t))
            val main = leads.firstOrNull() ?: return
            for (t in leads) if (t.id !in held) db[t.id] =
                over[t.id]?.let { beat + target - it } ?: (now.getValue(main.id) + beat + tones.getValue(main.id).lufs - tones.getValue(t.id).lufs)
            val lead = tones.getValue(main.id).lufs + db.getValue(main.id)
            for (t in helpers) if (t.id !in held) db[t.id] = lead - role(t).under + wish.of(role(t)) - tones.getValue(t.id).lufs
        }
        val heldLead = leads.firstOrNull { it.id in held && over[it.id] != null }
        var beat = when {
            music.any { it.id in held } -> 0f
            heldLead != null -> now.getValue(heldLead.id) - target + over.getValue(heldLead.id)!!
            // As loud as it was, so that only the balance changes.
            else -> { set(0f); loud(was, now) - loud(tones, db) }
        }
        // One that would hardly move stays where it is, and the rest goes by that.
        if (heldLead == null && abs(beat) < if (music.size > 2) 3f else if (music.size > 1) 1.5f else LEAST_DB) beat = 0f
        set(beat)
        val moved = (leads + helpers + music).filter { it.id !in held && (leads.isNotEmpty() || role(it).music) }
        // Lower is the same mix, that much quieter, or it would peak somewhere else than was measured.
        val down = lowerDb + maxOf(moved.maxOfOrNull { db.getValue(it.id) - MAX_FADER_DB } ?: 0f, 0f)
        for (t in moved) db[t.id] = Math.round((db.getValue(t.id) - down) * 10f) / 10f
        return db
    }
    val held = song.tracks.filter { !choice.has(it.id, MixStep.Level) }.map { it.id }.toSet()
    val ideal = levels(left)
    val levels = if (held.isEmpty()) ideal else levels(held + left)

    // ---- room in the beat ----
    // Going by where everything should stand: taking one fader back brings up nothing new.
    // Drums keep their crack, and the bass isn't where the words are.
    val room = HashMap<Int, Effect>()
    val soft = music.filter { role(it) == MixRole.Beat || role(it) == MixRole.Melody }.filter { it.id !in left }
    if (leads.isNotEmpty() && soft.isNotEmpty()) {
        fun band(tracks: List<Track>, hz: Int) = sumDb(tracks.map { tones.getValue(it.id).band(hz) + ideal.getValue(it.id) })
        val lead = leads.first()
        val covers = WORDS_HZ.map { hz -> hz to band(soft, hz) - (tones.getValue(lead.id).band(hz) + ideal.getValue(lead.id)) }
        val need = (covers.map { it.second }.sortedDescending().take(2).average().toFloat() + CLEAR_DB).coerceIn(0f, MOST_ROOM_DB) + wish.clear
        val amount = Math.round(need * 2f) / 2f
        if (amount >= 1f) {
            val weights = covers.map { (hz, db) -> hz to (db + CLEAR_DB + 2f).coerceAtLeast(0.01f) }
            val center = exp(weights.sumOf { (hz, w) -> w * ln(hz.toDouble()) } / weights.sumOf { it.second.toDouble() }).toFloat()
            val from = leads.minOf { tones.getValue(it.id).sungDb } - 12f
            val loudest = soft.maxOf { t -> WORDS_HZ.maxOf { tones.getValue(t.id).band(it) } + ideal.getValue(t.id) }
            for (t in soft) if (WORDS_HZ.maxOf { tones.getValue(t.id).band(it) } + ideal.getValue(t.id) > loudest - 12f)
                room[t.id] = Effect(MAKE_ROOM_ID, listOf(amount, Math.round(center / 10f) * 10f, Math.round(from).toFloat().coerceIn(-70f, 0f)))
        }
    }

    // ---- put together ----
    val sat = over(now).let { o -> leads.associate { t -> t.id to o[t.id]?.let { it + now.getValue(t.id) } } }
    val stray = if (music.size < 2) emptyMap() else astray(now)
    val placed = parts(left)
    val next = song.tracks.map { old ->
        val part = role(old)
        fun move(step: MixStep, what: String, why: String): Boolean = choice.has(old.id, step).also { moves += MixMove(old.id, step, what, why, it) }
        // What only its sound or somebody's tap could tell is kept with the track.
        var t = if (part == MixRole.Leave || old.knownAs(part)) old else old.copy(part = part)
        val rack = racks[old.id]
        val spaced = dressed[old.id]?.rack?.space?.minus(old.rack?.space ?: 0f)
        if (rack != null) {
            if (move(MixStep.Effects, "${rack.title} effects", rackWhy(part, rack)) && dressed[old.id] != null) t = dressed.getValue(old.id).copy(part = t.part)
        } else if (dressed[old.id] != null && spaced != null)
            if (move(MixStep.Effects, if (spaced > 0f) "More space" else "Drier", "You asked for it")) t = dressed.getValue(old.id).copy(part = t.part)
        val change = ideal.getValue(old.id) - now.getValue(old.id)
        val dressedNow = t.effects !== old.effects
        // With other effects the fader's old place says nothing.
        if (part != MixRole.Leave && old.id !in left && (abs(change) >= LEAST_DB || (dressedNow && abs(change) >= 0.1f))) {
            val why = when {
                wish.of(part) != 0f -> "You asked for it"
                part.music && abs(placed.getValue(old.id) - now.getValue(old.id)) >= LEAST_DB -> partWhy(stray[old.id] ?: 0f, style)
                else -> levelWhy(part, change, sat[old.id], target, dressedNow)
            }
            if (move(MixStep.Level, levelWords(change), why)) t = t.copy(gain = gainOf(levels.getValue(old.id)))
        }
        if (part != MixRole.Leave && old.id !in left && lowerDb > 0f && t.gain == old.gain && choice.has(old.id, MixStep.Level)) t = t.copy(gain = gainOf(levels.getValue(old.id)))
        pans[old.id]?.takeIf { abs(it - old.pan) > 0.01f }?.let { p ->
            val why = when {
                abs(old.pan) > 0.02f -> "You asked for it"
                part == MixRole.AdLib -> "Out of the lead's way"
                part == MixRole.Hats -> "A step out of the middle"
                part.music -> "Each melody in a place of its own"
                else -> "Around the lead instead of on top of it"
            }
            if (move(MixStep.Pan, if (p < 0) "To the left" else "To the right", why)) t = t.copy(pan = p)
        }
        val had = old.shownEffects.indexOfFirst { it.pluginId == MAKE_ROOM_ID }
        room[old.id]?.let { fx ->
            val same = had >= 0 && abs(old.shownEffects[had].values[0] - fx.values[0]) < 1f && !old.shownEffects[had].bypass
            if (!same && move(MixStep.Room, "Makes room for your voice", "Up to %.0f dB around %s, only while you're on the mic".format(fx.values[0], hzWords(fx.values[1]))))
                t = t.withShownEffects(t.shownEffects.filterNot { it.pluginId == MAKE_ROOM_ID } + fx)
        }
        t
    }
    val louder = if (all.isEmpty()) 0f else loud(tones, next.associate { it.id to dbOf(it.gain) }) - loud(was, now)
    return MixPlan(song.copy(tracks = next), moves, louder)
}

private fun partWhy(stray: Float, style: MixStyle): String {
    val style = if (style == MixStyle.RnB) style.title else style.title.lowercase()
    return if (stray > 0) "It stood %.0f dB over its usual place in %s".format(stray, style) else "It got lost, %.0f dB under its usual place in %s".format(-stray, style)
}

private fun hzWords(hz: Float) = "%.1f kHz".format(hz / 1000f)

private fun levelWords(change: Float) = "%.1f dB %s".format(abs(change), if (change > 0) "up" else "down")

private fun rackWhy(role: MixRole, rack: VocalRack) = when {
    rack == VocalRack.WarmLead -> "It had none, and your take is bright already"
    role == MixRole.Double -> "It had none. Thin and tight, to sit under the lead"
    role == MixRole.Harmony -> "It had none. Thin and tight, to sit behind the lead"
    role == MixRole.AdLib -> "It had none. Small and far back"
    else -> "It had none. Tidy lows, even level, a little presence"
}

private fun levelWhy(role: MixRole, change: Float, sat: Float?, target: Float, dressed: Boolean): String = when (role) {
    MixRole.Lead -> when {
        dressed -> "To stand right with its effects on"
        sat == null -> "As loud as the other lead"
        sat < -0.5f && sat < target -> "It sat %.0f dB under the beat".format(-sat)
        sat > target -> "It stood %.0f dB over the beat".format(sat)
        else -> "To bring it out of the beat"
    }
    MixRole.Double, MixRole.Harmony -> if (change < 0) "Felt more than heard" else "So it thickens the lead"
    MixRole.AdLib -> "A step behind the lead"
    else -> if (change < 0) "So the voice doesn't have to shout" else "So the song stays as loud"
}
