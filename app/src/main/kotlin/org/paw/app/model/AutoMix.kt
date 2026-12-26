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

/** What a track is in the song, as far as its place in the mix goes. */
enum class MixRole(val title: String, /** Against the lead, in LU. */ val under: Float = 0f) {
    Lead("Lead"), Double("Double", 7f), Harmony("Harmony", 8f), AdLib("Ad-lib", 5f), Music("Beat"), Leave("Leave it");

    val voice: Boolean get() = this != Music && this != Leave
}

/**
 * How far the voice stands over the beat, in LU while both sound. Lead vocals
 * in charting songs have stood about 1 dB over the rest since the seventies,
 * and higher in rap (Gerdes and Siedenburg, JASA Express Letters 2023).
 */
enum class VoicePlace(val title: String, val over: Float) { In("In the beat", -1f), Even("Even", 1f), Front("Up front", 3f) }

/** What can be done to a track, each with a switch of its own. */
enum class MixStep { Effects, Level, Pan, Room }

/** A track on its own through its effects, with the fader at 0 dB. */
data class TrackTone(
    val lufs: Float,
    /** Power in each of [SongTone.BANDS_HZ] while it sounds. */
    val bandDb: List<Float>,
    /** Loudness of every three seconds from the song's start. */
    val stretches: List<Float>,
    /** A voice's level before its effects, in dBFS while it sounds. */
    val sungDb: Float = RACK_VOICE_DB,
)

data class MixChoice(
    val roles: Map<Int, MixRole>,
    val place: VoicePlace = VoicePlace.Even,
    val off: Set<Pair<Int, MixStep>> = emptySet(),
) {
    fun has(track: Int, step: MixStep) = (track to step) !in off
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
private fun sumDb(all: List<Float>): Float = all.sumOf { 10.0.pow(it / 10.0) }.let { if (it <= 1e-12) -120f else (10 * log10(it)).toFloat() }
private fun List<Float>.median(): Float = sorted().let { if (size % 2 == 1) it[size / 2] else (it[size / 2 - 1] + it[size / 2]) / 2 }

private val ADLIB_WORDS = listOf("ad lib", "adlib", "ad-lib")
private val DOUBLE_WORDS = listOf("double", "dub", "stack")
private val HARMONY_WORDS = listOf("harmon", "choir", "backing", "background", "bgv")
private val VOICE_WORDS = listOf("vocal", "vox", "voice", "verse", "acapella", "accapella")
private val LEAD_WORDS = VOICE_WORDS + listOf("lead", "main", "hook", "chorus", "bridge", "rap")
private val MUSIC_WORDS = listOf("beat", "drum", "808", "bass", "kick", "snare", "hat", "melody", "piano", "keys", "guitar", "synth", "pad", "string", "instrumental", "sample", "loop")

/** Whether a word of the name starts like one of [words]. */
private fun String.says(words: List<String>): Boolean = lowercase().let { n -> words.any { w -> Regex("(^|[^a-z])" + Regex.escape(w)).containsMatchIn(n) } }
private fun Track.namedMusic() = name.says(MUSIC_WORDS) && !name.says(VOICE_WORDS)

/** Somebody sings on it, as far as "Make room" elsewhere is concerned. */
val Track.isVoice: Boolean get() = kind == TRACK_AUDIO && !backing && !namedMusic()

/** Takes part in the mix: something on it, and to be heard. */
private val Track.sounds: Boolean get() = clips.isNotEmpty() && !mute && gain > 0.001f

private fun TrackTone.louder(db: Float) = if (db == 0f) this else copy(lufs = lufs + db, bandDb = bandDb.map { it + db }, stretches = stretches.map { it + db })

/** What panning takes from a track's loudness, in dB: the far side goes down and the near one stays (Mix.h). */
private fun panLoss(pan: Float): Float = (1f - abs(pan).coerceAtMost(1f)).let { far -> 10f * log10((1f + far * far) / 2f) }

/** What each track seems to be, from its name, its rack and where it sounds. */
fun guessRoles(song: Song): Map<Int, MixRole> {
    val roles = LinkedHashMap<Int, MixRole>()
    val open = ArrayList<Track>()
    for (t in song.tracks) {
        if (!t.sounds) continue
        val rack = t.rack?.name?.let { n -> VocalRack.entries.find { n.startsWith(it.title) } }
        roles[t.id] = when {
            t.kind != TRACK_AUDIO || t.backing -> MixRole.Music
            // "Lead guitar" is no singer, "lead vocal loop" is one.
            t.name.says(ADLIB_WORDS) -> MixRole.AdLib
            t.name.says(DOUBLE_WORDS) -> MixRole.Double
            t.name.says(HARMONY_WORDS) -> MixRole.Harmony
            t.namedMusic() -> MixRole.Music
            t.name.says(LEAD_WORDS) -> MixRole.Lead
            rack == VocalRack.Doubles -> MixRole.Double
            rack != null && (rack == VocalRack.SpaciousAdlibs || rack.description.startsWith("Ad-libs")) -> MixRole.AdLib
            rack != null -> MixRole.Lead
            else -> { open += t; MixRole.Lead }
        }
    }
    // The rest are told apart by where they are: what runs along under a longer
    // take is its double, what stands alone is another part of the lead.
    fun covers(a: Track, b: Track): Float {
        val both = b.clips.sumOf { c -> a.clips.maxOfOrNull { (minOf(it.end, c.end) - maxOf(it.start, c.start)).coerceAtLeast(0) } ?: 0L }
        return both / b.clips.sumOf { it.length }.coerceAtLeast(1).toFloat()
    }
    val leads = song.tracks.filter { roles[it.id] == MixRole.Lead && it !in open }.toMutableList()
    for (t in open.sortedByDescending { x -> x.clips.sumOf { it.length } }) {
        if (leads.any { covers(it, t) > 0.6f }) roles[t.id] = MixRole.Double else leads += t
    }
    return roles
}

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
    val moves = ArrayList<MixMove>()
    fun role(t: Track) = if (heard[t.id] == null) MixRole.Leave else choice.roles[t.id] ?: MixRole.Leave
    val leads = song.tracks.filter { role(it) == MixRole.Lead }.sortedByDescending { t -> heard.getValue(t.id).stretches.count { it > -50f } }
    val helpers = song.tracks.filter { role(it).voice && role(it) != MixRole.Lead }
    val music = song.tracks.filter { role(it) == MixRole.Music }
    val now = song.tracks.associate { it.id to dbOf(it.gain) }

    // ---- left and right ----
    val pans = HashMap<Int, Float>()
    fun spread(which: MixRole, alone: Float, places: List<Float>) {
        val t = song.tracks.filter { role(it) == which }
        if (t.any { abs(it.pan) > 0.02f }) return  // somebody has been there
        if (t.size == 1) { if (alone != 0f) pans[t[0].id] = alone } else t.forEachIndexed { i, x -> pans[x.id] = places[i % places.size] }
    }
    spread(MixRole.Double, 0f, listOf(-0.7f, 0.7f, -0.4f, 0.4f))
    spread(MixRole.Harmony, -0.3f, listOf(-0.5f, 0.5f, -0.25f, 0.25f))
    spread(MixRole.AdLib, 0.35f, listOf(0.45f, -0.45f, 0.25f, -0.25f))

    // Off the middle a track is quieter, so its fader makes up for it.
    val tones = heard.mapValues { (id, tone) -> tone.louder(panLoss(pans[id]?.takeIf { choice.has(id, MixStep.Pan) } ?: song.track(id)?.pan ?: 0f)) }
    val was = before.mapValues { (id, tone) -> tone.louder(panLoss(song.track(id)?.pan ?: 0f)) }

    // ---- level ----
    val stretches = tones.values.maxOfOrNull { it.stretches.size } ?: 0
    fun at(tone: TrackTone, s: Int) = tone.stretches.getOrElse(s) { -120f }
    fun together(tracks: List<Track>, with: Map<Int, TrackTone>, db: Map<Int, Float>, s: Int) =
        sumDb(tracks.mapNotNull { t -> with[t.id]?.let { at(it, s) + db.getValue(t.id) } })
    // How far each lead is over the beat with its own fader at 0 dB, where it sings.
    val over = leads.associate { t ->
        val tone = tones.getValue(t.id)
        val both = (0 until stretches).filter { at(tone, it) > tone.lufs - 8f }.map { at(tone, it) - together(music, tones, now, it) }.filter { it < 60f }
        t.id to when {
            music.isEmpty() -> null
            both.size >= 2 -> both.median()
            else -> tone.lufs - sumDb(music.map { tones.getValue(it.id).lufs + now.getValue(it.id) })
        }
    }

    val all = song.tracks.filter { role(it) != MixRole.Leave }
    fun loud(with: Map<Int, TrackTone>, db: Map<Int, Float>): Float {
        val each = (0 until stretches).map { together(all, with, db, it) }.filter { it > -60f }
        if (each.isEmpty()) return sumDb(all.mapNotNull { t -> with[t.id]?.let { it.lufs + db.getValue(t.id) } })
        val mean = sumDb(each) - 10f * log10(each.size.toFloat())
        return each.filter { it > mean - 10f }.let { sumDb(it) - 10f * log10(it.size.toFloat()) }
    }

    /** Every fader, in dB. [held] ones stay where they are and the rest goes by them. */
    fun levels(held: Set<Int>): Map<Int, Float> {
        val db = HashMap(now)
        if (leads.isEmpty()) return db
        fun set(beat: Float) {  // how far the beat's faders move, all together
            for (t in music) if (t.id !in held) db[t.id] = now.getValue(t.id) + beat
            val first = leads.first()
            for (t in leads) if (t.id !in held) db[t.id] =
                over[t.id]?.let { beat + choice.place.over - it } ?: (now.getValue(first.id) + beat + tones.getValue(first.id).lufs - tones.getValue(t.id).lufs)
            val lead = tones.getValue(first.id).lufs + db.getValue(first.id)
            for (t in helpers) if (t.id !in held) db[t.id] = lead - role(t).under - tones.getValue(t.id).lufs
        }
        val heldMusic = music.any { it.id in held }
        val heldLead = leads.firstOrNull { it.id in held && over[it.id] != null }
        val beat = when {
            heldMusic -> 0f
            heldLead != null -> now.getValue(heldLead.id) - choice.place.over + over.getValue(heldLead.id)!!
            // As loud as it was, so that only the balance changes.
            else -> { set(0f); loud(was, now) - loud(tones, db) }
        }
        set(beat)
        val moved = (leads + helpers + music).filter { it.id !in held }
        val down = maxOf(lowerDb, moved.maxOfOrNull { db.getValue(it.id) - MAX_FADER_DB } ?: 0f, 0f)
        for (t in moved) db[t.id] = Math.round((db.getValue(t.id) - down) * 10f) / 10f
        return db
    }
    val held = song.tracks.filter { !choice.has(it.id, MixStep.Level) }.map { it.id }.toSet()
    // A beat that would hardly move stays where it is, and the voices go by that.
    val still = levels(emptySet()).let { all -> if (lowerDb == 0f && music.all { abs(all.getValue(it.id) - now.getValue(it.id)) < LEAST_DB }) music.map { it.id }.toSet() else emptySet() }
    val ideal = levels(still)
    val levels = if (held.isEmpty()) ideal else levels(held + still)

    // ---- room in the beat ----
    // Going by where everything should stand: taking one fader back brings up nothing new.
    val room = HashMap<Int, Effect>()
    if (leads.isNotEmpty() && music.isNotEmpty()) {
        fun band(tracks: List<Track>, hz: Int) = sumDb(tracks.map { tones.getValue(it.id).band(hz) + ideal.getValue(it.id) })
        val lead = leads.first()
        val covers = WORDS_HZ.map { hz -> hz to band(music, hz) - (tones.getValue(lead.id).band(hz) + ideal.getValue(lead.id)) }
        val need = (covers.map { it.second }.sortedDescending().take(2).average().toFloat() + CLEAR_DB).coerceIn(0f, MOST_ROOM_DB)
        val amount = Math.round(need * 2f) / 2f
        if (amount >= 1f) {
            val weights = covers.map { (hz, db) -> hz to (db + CLEAR_DB + 2f).coerceAtLeast(0f) }
            val center = exp(weights.sumOf { (hz, w) -> w * ln(hz.toDouble()) } / weights.sumOf { it.second.toDouble() }).toFloat()
            val from = leads.minOf { tones.getValue(it.id).sungDb } - 12f
            val loudest = music.maxOf { t -> WORDS_HZ.maxOf { tones.getValue(t.id).band(it) } + ideal.getValue(t.id) }
            for (t in music) if (WORDS_HZ.maxOf { tones.getValue(t.id).band(it) } + ideal.getValue(t.id) > loudest - 12f)
                room[t.id] = Effect(MAKE_ROOM_ID, listOf(amount, Math.round(center / 10f) * 10f, Math.round(from).toFloat().coerceIn(-70f, 0f)))
        }
    }

    // ---- put together ----
    val sat = leads.associate { t -> t.id to over[t.id]?.let { it + now.getValue(t.id) } }
    val next = song.tracks.map { old ->
        val part = role(old)
        fun move(step: MixStep, what: String, why: String): Boolean = choice.has(old.id, step).also { moves += MixMove(old.id, step, what, why, it) }
        var t = old
        racks[old.id]?.let { rack ->
            if (move(MixStep.Effects, "${rack.title} effects", rackWhy(part, rack)) && dressed[old.id] != null) t = dressed.getValue(old.id)
        }
        val change = ideal.getValue(old.id) - now.getValue(old.id)
        // With other effects the fader's old place says nothing.
        if (part != MixRole.Leave && (abs(change) >= LEAST_DB || (t !== old && abs(change) >= 0.1f)))
            if (move(MixStep.Level, levelWords(change), levelWhy(part, change, sat[old.id], choice.place, t !== old))) t = t.copy(gain = gainOf(levels.getValue(old.id)))
        if (part != MixRole.Leave && lowerDb > 0f && t.gain == old.gain && choice.has(old.id, MixStep.Level)) t = t.copy(gain = gainOf(levels.getValue(old.id)))
        pans[old.id]?.let { p ->
            if (move(MixStep.Pan, if (p < 0) "To the left" else "To the right", if (part == MixRole.AdLib) "Out of the lead's way" else "Around the lead instead of on top of it")) t = t.copy(pan = p)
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

private fun hzWords(hz: Float) = "%.1f kHz".format(hz / 1000f)

private fun levelWords(change: Float) = "%.1f dB %s".format(abs(change), if (change > 0) "up" else "down")

private fun rackWhy(role: MixRole, rack: VocalRack) = when {
    rack == VocalRack.WarmLead -> "It had none, and your take is bright already"
    role == MixRole.Double -> "It had none. Thin and tight, to sit under the lead"
    role == MixRole.Harmony -> "It had none. Thin and tight, to sit behind the lead"
    role == MixRole.AdLib -> "It had none. Small and far back"
    else -> "It had none. Tidy lows, even level, a little presence"
}

private fun levelWhy(role: MixRole, change: Float, sat: Float?, place: VoicePlace, dressed: Boolean): String = when (role) {
    MixRole.Lead -> when {
        dressed -> "To stand right with its effects on"
        sat == null -> "As loud as the other lead"
        sat < -0.5f && sat < place.over -> "It sat %.0f dB under the beat".format(-sat)
        sat > place.over -> "It stood %.0f dB over the beat".format(sat)
        else -> "To bring it out of the beat"
    }
    MixRole.Double, MixRole.Harmony -> if (change < 0) "Felt more than heard" else "So it thickens the lead"
    MixRole.AdLib -> "A step behind the lead"
    else -> if (change < 0) "So the voice doesn't have to shout" else "So the song stays as loud"
}
