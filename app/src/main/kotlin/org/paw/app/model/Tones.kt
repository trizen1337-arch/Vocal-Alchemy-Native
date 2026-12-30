package org.paw.app.model

// How much room a part leaves for a voice. A low note on a bright sound is
// loud where words are, whatever its pitch says: so this goes by what each
// sound was measured to be (MeasuredTones.kt), at the height it is played.
// It is an estimate. Of the effects it knows only an amp, and it hasn't been held against
// real voices yet.

/** The app's bands in Hz, as in SongTone. */
private val HZ = listOf(25, 40, 63, 100, 160, 250, 400, 630, 1000, 1600, 2500, 4000, 6300, 10_000, 16_000)

internal class SoundTone(/** LUFS below nothing, at three heights */ val quiet: List<Int>, /** dB under that in each band, at three heights */ val under: List<List<Int>>)

private val TONES: Map<String, SoundTone> by lazy {
    MEASURED_TONES.trim().split('\n').associate { line ->
        val at = line.indexOf('='); val v = line.substring(at + 1).map { it.code - 40 }.chunked(HZ.size + 1)
        line.substring(0, at) to SoundTone(v.map { it[0] }, v.map { it.drop(1) })
    }
}
private val HEIGHTS = listOf(43, 60, 76)

/** After the name of a sound that was measured through a guitar amp. */
internal const val AMPED = ", amp"
internal fun heardAs(sound: String, chain: List<Effect>): String = if (chain.any { it.pluginId == "builtin:paw_amp" } && sound + AMPED in TONES) sound + AMPED else sound

internal fun toneOf(sound: String): SoundTone? = TONES[sound]

/** dB under full of [sound] at [pitch] in band [b]: between the two heights that were measured, moved along with the pitch from the nearer one. */
internal fun bandOf(sound: String, pitch: Int, velocity: Int, b: Int): Int {
    val t = toneOf(sound) ?: return 60
    val i = HEIGHTS.indices.minBy { kotlin.math.abs(HEIGHTS[it] - pitch) }
    // Four semitones are a band.
    val from = (b - (pitch - HEIGHTS[i] + 400) / 4 + 100).coerceIn(0, HZ.size - 1)
    return t.quiet[i] + t.under[i][from] + (100 - velocity).coerceAtLeast(-27) * 3 / 10
}

/** How much each band matters to being understood (rap) or heard as a tune (singing), 0..10. */
private fun weight(v: Voice, b: Int): Int = when (HZ[b]) { 250 -> if (v == Voice.Sung) 5 else 1; 400 -> if (v == Voice.Sung) 8 else 3; 630 -> if (v == Voice.Sung) 9 else 5; 1000 -> 8; 1600 -> 10; 2500 -> 10; 4000 -> if (v == Voice.Rap) 8 else 6; else -> 0 }

/** Where a voice stands in each of those bands, in dB under full, at the level that "Mix for me" leaves it: a plain long-term speech slope. Hand-set. */
private fun voiceAt(b: Int): Int = when (HZ[b]) { 250, 400, 630 -> 24; 1000 -> 28; 1600 -> 31; 2500 -> 34; 4000 -> 37; else -> 60 }

/** What one note takes from the voice, 0..300, weighted. As in the speech intelligibility index, a band is whole with 15 dB of voice over what else is there, and gone with 15 dB under it. */
internal fun crowding(sound: String, n: Note, v: Voice, gainDb: Int = 0): Int {
    var sum = 0; var all = 0
    for (b in HZ.indices) { val w = weight(v, b); if (w == 0) continue; all += w; sum += w * (voiceAt(b) + 15 - (bandOf(sound, n.pitch, n.velocity, b) - gainDb)).coerceIn(0, 30) }
    return sum * 10 / all
}

/** How crowded a part makes [bars] bars, 0..100: note by note, for as long as each sounds, notes together counting as the loudest and a little more. */
internal fun crowded(sound: String, notes: List<Note>, v: Voice, bars: Int, gainDb: Int = 0): Int {
    if (v == Voice.None || notes.isEmpty()) return 0
    val step = TICKS_PER_QUARTER / 4; val most = IntArray(bars * 16)
    for (n in notes) { val c = crowding(sound, n, v, gainDb); for (s in n.tick / step..((n.end - 1) / step)) if (s in most.indices) most[s] = maxOf(most[s], c) + minOf(most[s], c) / 8 }
    return (most.sum() / most.size).coerceAtMost(100)
}

/** For a word to a person. */
fun roomWord(crowd: Int): String = if (crowd < 15) "Plenty of room" else if (crowd < 32) "Room enough" else if (crowd < 55) "A bit busy" else "Crowded"
