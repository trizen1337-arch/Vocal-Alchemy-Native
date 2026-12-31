package org.paw.app.model

// All that anything outside needs to know of the beat maker: a page of the app,
// or one day a tool that makes them by the hundred. Text in, a song out, and
// what can be said about it. No price, no shop, no upload (docs/beat-maker-v2.md, 6).

/** Whose a sound is. */
data class Origin(val sound: String, val by: String, val licence: String) {
    /** Somebody has to be named wherever it goes. */
    val credit: Boolean get() = licence.startsWith("CC BY")
}

/** How much two beats have in common, each 0..100. Alike is a reason to listen to both, and unlike proves nothing. */
data class Likeness(val drums: Int, val tune: Int, val chords: Int) { val twins: Boolean get() = listOf(drums >= 80, tune >= 70, chords == 100).count { it } >= 2 }

object BeatEngine {
    /** Goes up when a recipe of engine 2 may come to another beat than before. A tool writes it down beside the recipe. */
    const val VERSION = 1

    fun make(text: String, kitOf: (String) -> Kit?): MadeBeat? = beatRecipeOf(text)?.let { makeBeat(it, kitOf) }

    /** A print for each part, so that a change of one is seen as that. */
    fun prints(b: MadeBeat): Map<String, String> = b.song.tracks.groupBy { t -> when (t.id) { 1 -> "Drums"; 2 -> "Bass"; 4, 9 -> "Melody"; else -> "Chords" } }.mapValues { (_, tracks) ->
        var h = 0; fun add(n: Int) { h = scramble(h xor n) + 1 }
        for (t in tracks) { add(t.id); add(t.sound?.program ?: -1); for (c in t.clips) { add((c.start / 16).toInt()); b.song.pattern(c.pattern)?.let { p -> for (x in p.hits) { add(x.sample); add(x.tick) }; for (n in p.notes) { add(n.tick); add(n.length); add(n.pitch); add(n.velocity) } } } }
        h.toUInt().toString()
    }

    private fun MadeBeat.inHook(track: Int): List<Pattern> { val at = song.barStartFrame(hook.bar); return song.track(track)?.clips.orEmpty().filter { it.start == at }.mapNotNull { song.pattern(it.pattern) } }
    private fun MadeBeat.hits(shift: Int): Set<Int> { val pads = song.tracks[0].samples.associate { it.id to if (it.place >= 0) it.place else if (it.name.startsWith("Soft") || it.name.startsWith("Snare")) Place.Snare2.ordinal else Place.Hat.ordinal }
        return inHook(1).flatMap { p -> p.hits.map { h -> pads.getValue(h.sample) * 1000 + (((h.tick + 120) / 240 + shift).mod(64)) } }.toSet() }
    private fun share(a: Set<Any>, b: Set<Any>): Int = if (a.isEmpty() && b.isEmpty()) 0 else (a intersect b).size * 100 / (a union b).size
    /** What every beat of a style shares (the snare, the first kick) is taken out before the drums are held against each other. */
    fun likeness(a: MadeBeat, b: MadeBeat): Likeness {
        val same = (a.hits(0) intersect b.hits(0)).filter { it / 1000 in listOf(Place.Snare.ordinal, Place.Clap.ordinal, Place.Crash.ordinal) || it == 0 }.toSet()
        val drums = (-1..1).maxOf { s -> share(a.hits(s) - same, b.hits(0) - same) }
        fun rows(m: MadeBeat) = m.print.split(' ').windowed(3).map { it.joinToString() }.toSet()
        fun loop(m: MadeBeat): String { val roots = m.chords.split(' ').map { c -> NOTE_NAMES.indexOf(c.take(if (c.getOrNull(1) == '#') 2 else 1)) to c.drop(if (c.getOrNull(1) == '#') 2 else 1) }; return roots.joinToString { (r, k) -> "${(r - roots[0].first).mod(12)}$k" } }
        return Likeness(drums, share(rows(a), rows(b)), if (loop(a) == loop(b)) 100 else 0)
    }

    /** Whose every sound in it is, drums too. What isn't in the list has no licence that this knows of, and says so. */
    fun origins(b: MadeBeat): List<Origin> = b.song.tracks.flatMap { t -> if (t.sound != null) listOf(originOf(t.sound.name)) else t.samples.map { it.take.removePrefix(KIT_PREFIX).substringBefore('/') }.distinct().map { kitOrigin(it) } }.distinct()

    fun originOf(sound: String): Origin { val at = STARTER_ORDER.indexOf(sound)
        return when {
            sound == "Beatbox Keys" -> Origin(sound, "Alejandro Delgado, Amateur Vocal Percussion Dataset (doi:10.5281/zenodo.3250230)", "CC BY 4.0")
            at < 0 -> Origin(sound, "unknown", "none")
            at < 54 || sound in listOf("Slide 808", "Slide 808 dirty", "Round bass", "Analog pluck", "Night pad", "Dark choir", "Vinyl") -> Origin(sound, "Deivox, computed", "own")
            sound == "Rhodes" -> Origin(sound, "jRhodes3d, Jeffrey Learman", "CC BY 4.0")
            sound in listOf("Double bass", "Alto sax", "Jazz guitar", "Electric guitar", "Palm mute", "Acoustic guitar", "Electric bass", "Slide bass", "Pedal steel", "Steel bend", "Live acoustic", "Live electric", "Live steel") -> Origin(sound, "Karoryfer Samples", "CC0 1.0")
            sound == "Banjo" -> Origin(sound, "Ganjo, itsclipping", "CC0 1.0")
            else -> Origin(sound, "Versilian Studios", "CC0 1.0")
        } }
    private fun kitOrigin(kit: String): Origin = when (kit) {
        HUMAN_BODY_KIT -> Origin(kit, "D. Smolken / Karoryfer Samples", "CC0 1.0")
        BEATBOX_KIT -> Origin(kit, "Alejandro Delgado, Amateur Vocal Percussion Dataset (doi:10.5281/zenodo.3250230)", "CC BY 4.0")
        "boom-bap-2", "studio-1", "heavy-1" -> Origin(kit, "Virtuosity Drums", "CC0 1.0"); "trap-2", "drill-2", "lofi-2", "rnb-1" -> Origin(kit, "Virtuosity Drums, Versilian Studios, and Deivox, computed", "CC0 1.0")
        "trap-1", "boom-bap-1", "drill-1", "lofi-1", "analog-1", "club-1", "live-1", "hands-1" -> Origin(kit, "Deivox, computed", "own"); else -> Origin(kit, "unknown", "none") }
    /** Nothing in it but what somebody may sell, as far as the list knows. */
    fun clear(b: MadeBeat): Boolean = origins(b).none { it.licence == "none" }
}
