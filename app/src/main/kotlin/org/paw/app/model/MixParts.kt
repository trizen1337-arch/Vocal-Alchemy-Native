package org.paw.app.model

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

// What every track is in the song, for "Mix for me": by what it was called, by
// the file it came in, and where neither says anything by how it sounds.

/** What a track is in the song, as far as its place in the mix goes. */
enum class MixRole(val title: String, /** Voices: how far under the lead, in LU. */ val under: Float = 0f) {
    Lead("Lead"), Double("Double", 7f), Harmony("Harmony", 8f), AdLib("Ad-lib", 5f),
    Beat("Whole beat"), Drums("Drums"), Kick("Kick"), Snare("Snare"), Hats("Hats"), Bass("Bass"), Melody("Melody"), Sounds("Sounds"),
    Leave("Leave it");

    val voice: Boolean get() = this <= AdLib
    val music: Boolean get() = !voice && this != Leave
}

/** A track on its own through its effects, with the fader at 0 dB. */
data class TrackTone(
    val lufs: Float,
    /** Power in each of [SongTone.BANDS_HZ] while it sounds. */
    val bandDb: List<Float>,
    /** Loudness of every three seconds from the song's start. */
    val stretches: List<Float>,
    /** A voice's level before its effects, in dBFS while it sounds. */
    val sungDb: Float = RACK_VOICE_DB,
    /** The sides against the middle, dB. A track in the middle alone is far below -20. */
    val sideDb: Float = 0f,
)

internal fun sumDb(all: List<Float>): Float = all.sumOf { 10.0.pow(it / 10.0) }.let { if (it <= 1e-12) -120f else (10 * log10(it)).toFloat() }

// How loud the ear takes each of the bands to be: K as in LUFS, and A, which
// leaves the lows out far more and is what the voice was measured with in the
// songs VoicePlace goes by.
private val K_DB = listOf(-11.1f, -6.3f, -3.4f, -1.8f, -1.1f, -0.8f, -0.7f, -0.6f, 0f, 1.6f, 2.9f, 3.3f, 3.3f, 3.4f, 3.4f)
private val A_DB = listOf(-44.8f, -34.5f, -26.2f, -19.1f, -13.2f, -8.7f, -4.8f, -1.9f, 0f, 1f, 1.3f, 1f, -0.1f, -2.5f, -6.7f)

/** From LUFS to dB(A), for something with these [bandDb]. */
internal fun aOverK(bandDb: List<Float>): Float =
    sumDb(bandDb.mapIndexed { i, v -> v + A_DB[i] }) - sumDb(bandDb.mapIndexed { i, v -> v + K_DB[i] })

// ---- by name ----

private val CHOPPED = listOf("chop")
private val VOICE_WORDS = listOf("voc", "vox", "voice", "verse", "acap", "accap", "singer", "singing", "rapper")
private val ADLIB_WORDS = listOf("ad lib", "adlib")
private val DOUBLE_WORDS = listOf("double", "dub", "stack")
private val HARMONY_WORDS = listOf("harmon", "choir", "backing", "background", "bgv")
private val BACKING_TRACK = listOf("backing track", "backing music", "background music")
private val LEAD_WORDS = listOf("lead", "main", "hook", "chorus", "bridge", "rap")
private val BEAT_WORDS = listOf("beat", "instrumental", "music", "minus one")

/** In the order they are looked for: a "808 kick" is a kick and a "bass drum" too. */
private val PART_WORDS = listOf(
    MixRole.Kick to listOf("kick", "bass drum", "bassdrum", "bd"),
    MixRole.Snare to listOf("snare", "clap", "rim", "snap", "sd"),
    MixRole.Hats to listOf("hat", "hihat", "hi hat", "hh", "cymbal", "shaker", "ride", "crash", "tamb", "perc", "conga", "bongo", "tom"),
    MixRole.Drums to listOf("drum", "breakbeat", "beatbox"),
    MixRole.Bass to listOf("808", "bass", "sub"),
    MixRole.Melody to listOf("melod", "piano", "key", "guitar", "gtr", "synth", "pad", "string", "organ", "clav", "rhodes", "horn", "brass",
        "trumpet", "sax", "flute", "bell", "pluck", "arp", "chord", "violin", "cello", "harp", "marimba", "sample", "strum"),
    MixRole.Sounds to listOf("sfx", "fx", "riser", "noise", "impact", "sweep", "foley", "vinyl", "atmos", "ambien", "transition"),
)

/** "02_HiHat1" as "hi hat": words apart, numbers gone but for the 808. */
internal fun mixWords(name: String): String =
    Regex("808|[a-z]+").findAll(name.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase()).joinToString(" ") { it.value }

private fun String.says(words: List<String>): Boolean {
    val joined = replace(" ", "")
    // "leadguitar" has no gap. Only longer words are looked for inside others.
    return words.any { w -> startsWith(w) || contains(" $w") || (w.length >= 5 && ' ' !in w && w in joined) }
}

/** What a name says a track is, or null when it says nothing. */
fun roleNamed(name: String): MixRole? {
    val n = mixWords(name)
    val sung = n.says(VOICE_WORDS)
    val part = PART_WORDS.firstOrNull { n.says(it.second) }?.first
    return when {
        n.says(CHOPPED) -> MixRole.Melody
        n.says(ADLIB_WORDS) -> MixRole.AdLib
        part != null && !sung -> part  // "Lead guitar" is no singer, "lead vocal loop" is one
        n.says(BACKING_TRACK) -> MixRole.Beat
        n.says(DOUBLE_WORDS) -> MixRole.Double
        n.says(HARMONY_WORDS) -> MixRole.Harmony
        sung -> MixRole.Lead
        n.says(BEAT_WORDS) -> MixRole.Beat
        n.says(LEAD_WORDS) -> MixRole.Lead
        else -> null
    }
}

private val IMPORTED = Regex("^(?:audio/)?import_(?:edit-)?(.*?)\\.wav$")

/** What the files on a track were called where they came from; empty for what was recorded here. */
private fun Track.cameAs(): List<String> = clips.map { IMPORTED.find(it.take)?.groupValues?.get(1) }.let { all -> if (all.any { it == null }) emptyList() else all.filterNotNull().distinct() }

/** What is known about a track without hearing it, or null. */
private fun Track.roleKnown(): MixRole? = part ?: when {
    kind == TRACK_BEAT -> roleNamed(name)?.takeIf { it in MixRole.Drums..MixRole.Hats || it == MixRole.Bass } ?: MixRole.Drums
    kind == TRACK_INSTRUMENT -> listOf(name, sound?.name.orEmpty()).firstNotNullOfOrNull { n -> roleNamed(n)?.takeIf { it.music && it != MixRole.Beat } } ?: MixRole.Melody
    // Set to be sung to: the beat, unless it is called one of its parts.
    backing -> roleNamed(name)?.takeIf { it.music } ?: MixRole.Beat
    else -> roleNamed(name) ?: rackRole() ?: cameAs().firstNotNullOfOrNull { roleNamed(it) }
}

private fun Track.rackRole(): MixRole? {
    val rack = rack?.name?.let { n -> VocalRack.entries.find { n.startsWith(it.title) } } ?: return null
    return when {
        rack == VocalRack.Doubles -> MixRole.Double
        rack == VocalRack.SpaciousAdlibs || rack.description.startsWith("Ad-libs") -> MixRole.AdLib
        else -> MixRole.Lead
    }
}

/** Whether it would be taken for [role] without having it written down. */
internal fun Track.knownAs(role: MixRole): Boolean = roleKnown() == role

/** Somebody sings on it, as far as "Make room" elsewhere is concerned. */
val Track.isVoice: Boolean get() = kind == TRACK_AUDIO && (roleKnown()?.voice ?: true)

/** Takes part in the mix: something on it, and to be heard. */
private val Track.sounds: Boolean get() = clips.isNotEmpty() && !mute && gain > 0.001f

/** [unsure] are the tracks that only their sound can tell: see [hearRoles]. */
data class MixCast(val roles: Map<Int, MixRole>, val unsure: Set<Int> = emptySet())

/** What each track seems to be, before any of it is heard. */
fun castOf(song: Song): MixCast {
    val roles = LinkedHashMap<Int, MixRole>()
    val open = ArrayList<Track>()
    val unsure = HashSet<Int>()
    for (t in song.tracks) {
        if (!t.sounds) continue
        val known = t.roleKnown()
        // What was sung in here is a voice. What was brought in may be anything.
        val sungHere = t.cameAs().isEmpty()
        roles[t.id] = known ?: if (sungHere) MixRole.Lead else MixRole.Melody
        if (known == null) if (sungHere) open += t else unsure += t.id
    }
    placeVoices(song, roles, open)
    return MixCast(roles, unsure)
}

/** Voices nobody named are told apart by where they are: what runs along under
 *  a longer take is its double, what stands alone is another part of the lead. */
private fun placeVoices(song: Song, roles: MutableMap<Int, MixRole>, open: List<Track>) {
    fun covers(a: Track, b: Track): Float {
        val both = b.clips.sumOf { c -> a.clips.maxOfOrNull { (minOf(it.end, c.end) - maxOf(it.start, c.start)).coerceAtLeast(0) } ?: 0L }
        return both / b.clips.sumOf { it.length }.coerceAtLeast(1).toFloat()
    }
    val leads = song.tracks.filter { roles[it.id] == MixRole.Lead && it !in open }.toMutableList()
    for (t in open.sortedByDescending { x -> x.clips.sumOf { it.length } }) {
        if (leads.any { covers(it, t) > 0.6f }) roles[t.id] = MixRole.Double else { roles[t.id] = MixRole.Lead; leads += t }
    }
}

/**
 * The same with the ones it was unsure of told by their sound. One of those is
 * taken for a singer only if the song has no other, or it sounds like the one
 * it has: a guitar with a vocal's effects on it is the worse mistake, and a
 * tap puts either right.
 */
fun hearRoles(song: Song, cast: MixCast, tones: Map<Int, TrackTone>): Map<Int, MixRole> {
    val roles = LinkedHashMap(cast.roles)
    val sung = ArrayList<Track>()
    val known = song.tracks.filter { it.id in roles && it.id !in cast.unsure && roles[it.id]!!.voice }.mapNotNull { tones[it.id] }
    for (t in song.tracks) {
        if (t.id !in cast.unsure) continue
        val tone = tones[t.id]
        val role = tone?.let(::roleHeard) ?: MixRole.Melody
        if (role == MixRole.Lead && (known.isEmpty() || known.any { it.alike(tone!!) < 5f })) sung += t
        roles[t.id] = if (role == MixRole.Lead) MixRole.Melody else role
    }
    placeVoices(song, roles, sung)
    return roles
}

/** How far apart two sounds are where voices live, in dB. */
private fun TrackTone.alike(o: TrackTone): Float {
    val d = (5..11).map { bandDb[it] - o.bandDb[it] }
    val mean = d.average().toFloat()
    return d.map { abs(it - mean) }.average().toFloat()
}

/** By its sound alone. Lead stands for "could be a voice". */
internal fun roleHeard(tone: TrackTone): MixRole {
    val all = sumDb(tone.bandDb)
    fun share(from: Int, until: Int) = sumDb(tone.bandDb.subList(from, until)) - all
    val low = share(0, 4); val body = share(6, 9); val bite = share(9, 12); val air = share(12, 15)
    return when {
        // Down to where only the lows are: a drum has a click on top of them.
        low > -3f && bite > -19f -> if (air > -15f && tone.sideDb > -12f) MixRole.Drums else MixRole.Kick
        low > -3f -> MixRole.Bass
        low < -15f && air > -5.5f -> MixRole.Hats
        low < -15f && air > -10f && bite > -8f && tone.sideDb < -20f -> MixRole.Snare
        // A mouth has a body, some bite and a little air, and stands in the middle.
        low < -14f && body > -4f && bite in -20f..-5f && air in -34f..-10f && tone.sideDb < -9f -> MixRole.Lead
        else -> MixRole.Melody
    }
}
