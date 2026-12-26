package org.paw.app.model

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TuneStyleTest {
    private val rack = VocalRack.CleanLead.rack()
    private val bare = Track(id = 1, name = "V").withRack(rack)
    private val key = Tune(key = 9, scale = TuneScale.Minor)
    private fun voices(t: Track) = t.effects.first { it.pluginId == HARMONY_ID }.values

    /** What stands beside the tuning is neither seen as the rack's nor lost with it. */
    @Test
    fun aStyleSitsBetweenTheTuningAndTheRack() {
        for (s in TuneStyle.entries) {
            val t = bare.withTune(key, StylePick(s))
            assertEquals(s.name, key, t.tune)
            assertEquals(s.name, bare.shownEffects, t.shownEffects)
            assertEquals(s.name, t.effects, listOf(key.toEffect()) + StylePick(s).effects(key) + rack.effects())
            assertEquals("another rack", StylePick(s).effects(key), t.withRack(VocalRack.Doubles.rack()).effects.drop(1).take(StylePick(s).effects(key).size))
            assertEquals("off and gone", bare.effects, t.withTune(null).effects)
            assertEquals("plain again", bare.withTune(key), t.withTune(key, null))
            assertTrue("the switch turns all of it off", t.withTune(key.copy(on = false)).let { x -> x.tuneSlot.all { it.bypass } && x.shownEffects.none { it.bypass } })
        }
    }

    @Test
    fun theSingersGoWithTheKey() {
        val t = bare.withTune(key, StylePick(TuneStyle.Third))
        assertEquals(listOf(9f, TuneScale.Minor.ordinal.toFloat(), 2f, 0f), voices(t).take(4))
        assertEquals(listOf(2f, 0f, 2f), voices(t.withTune(key.copy(key = 2, scale = TuneScale.All))).let { listOf(it[0], it[1], 2f) })
        fun octave(s: TuneScale) = voices(bare.withTune(key.copy(scale = s), StylePick(TuneStyle.Octaves))).subList(2, 4)
        for ((s, n) in listOf(TuneScale.All to 12f, TuneScale.Major to 7f, TuneScale.MajorFive to 5f, TuneScale.Blues to 6f, TuneScale.Harmonic to 7f)) assertEquals(listOf(-n, n), octave(s))
    }

    @Test
    fun itIsSavedAndAnOlderAppsSongStillOpens() {
        val pick = StylePick(TuneStyle.Choir, voices = 0.75f, colour = 0.5f)
        val song = Song(name = "s", tracks = listOf(bare.withTune(key, pick)))
        val back = songFromJson(JSONObject(song.toJson().toString()))
        assertEquals(pick, back.tracks[0].tuneStyle)
        assertEquals(song.tracks[0].effects, back.tracks[0].effects)
        assertEquals(rack, back.tracks[0].rack)
        // A style from a newer version is a row of ordinary effects.
        val strange = JSONObject(song.toJson().toString()).also { it.getJSONArray("tracks").getJSONObject(0).getJSONObject("tuneStyle").put("name", "Tomorrow") }
        val t = songFromJson(strange).tracks[0]
        assertNull(t.tuneStyle)
        assertEquals(song.tracks[0].effects, t.effects)
    }

    /** The styles as the check on the sound reads them. Writes the file anew with STYLES=write. */
    @Test
    fun theSoundCheckKnowsEveryStyle() {
        val now = TuneStyle.entries.joinToString("\n", postfix = "\n") { s ->
            s.name + ";" + (listOf(key.copy(speedMs = s.speedMs).toEffect()) + StylePick(s).effects(key)).joinToString(";") { "${it.pluginId}:${it.values.joinToString(",")}" }
        }
        val file = listOf(File("src/test/resources/tune_styles.txt"), File("app/src/test/resources/tune_styles.txt")).first { it.parentFile.isDirectory }
        if (System.getenv("STYLES") == "write") file.writeText(now)
        assertEquals(file.readText(), now)
    }
}
