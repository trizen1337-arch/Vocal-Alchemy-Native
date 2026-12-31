package org.paw.app.model

import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

// What the beat maker tells the parts of Deivox that find music: one small note
// about a beat it made (docs/listener-radio/CONTRACTS.md, "made"). The server
// works out what it means from the recipe. "Share as a beat" in the beat maker
// sends it along (BeatRoom.share), once the beat is up.

/** One bar of [track]'s first four in the hook, sixteen steps: 'x' where something of [places] is hit. Null for a beat that isn't in four. */
private fun MadeBeat.barsOf(track: Track, places: Set<Place>): List<String>? {
    if (song.beatsPerBar != 4 || track.samples.isEmpty()) return null
    val pads = track.samples.filter { s -> if (s.place >= 0) Place.entries.getOrNull(s.place) in places else places.any { s.name.startsWith(it.title) } }.map { it.id }.toSet()
    val at = song.barStartFrame(hook.bar); val pattern = track.clips.firstOrNull { it.start == at }?.let { song.pattern(it.pattern) } ?: return null
    val steps = pattern.hits.filter { it.sample in pads }.map { (it.tick + 120) / 240 % (pattern.bars * 16) }.toSet()
    return (0 until minOf(pattern.bars, 4)).map { bar -> (0 until 16).joinToString("") { if (bar * 16 + it in steps) "x" else "." } }.takeIf { l -> l.any { 'x' in it } }
}

fun BeatEngine.note(b: MadeBeat): JSONObject = JSONObject().apply {
    put("v", 1); put("recipe", b.recipe.toText()); put("engine", VERSION)
    put("bpm", (b.song.tempoBpm * 100).roundToInt() / 100.0); put("key", b.key); put("meter", "${b.song.beatsPerBar}/4")
    b.about?.crowd?.let { put("crowd", it) }
    put("sections", JSONArray(b.sections.map { s -> JSONObject().put("name", s.name).put("bar", s.bar).put("bars", s.bars) }))
    put("sounds", JSONArray(b.song.tracks.mapNotNull { it.sound?.name }.distinct()))
    put("prints", JSONObject().also { o -> prints(b).forEach { (k, v) -> o.put(k, v) } }); put("clear", clear(b))
    b.song.track(1)?.let { t ->
        val drums = JSONObject()
        b.barsOf(t, setOf(Place.Kick, Place.Kick2))?.let { drums.put("kick", JSONArray(it)) }
        b.barsOf(t, setOf(Place.Snare, Place.Clap, Place.Rim))?.let { drums.put("snare", JSONArray(it)) }
        if (drums.length() > 0) put("drums", drums)
    }
}
