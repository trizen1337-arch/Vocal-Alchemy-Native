package org.paw.app.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Apart from TuneStyleTest because the songs' JSON is Android's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TuneStyleSavedTest {
    private val rack = VocalRack.CleanLead.rack()
    private val bare = Track(id = 1, name = "V").withRack(rack)
    private val key = Tune(key = 9, scale = TuneScale.Minor)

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

    @Test
    fun whatATrackIsInTheMixIsSaved() {
        val song = Song(name = "s", tracks = listOf(Track(id = 1, name = "Track 1", part = MixRole.Hats), Track(id = 2, name = "Track 2")))
        val json = JSONObject(song.toJson().toString())
        assertEquals(listOf(MixRole.Hats, null), songFromJson(json).tracks.map { it.part })
        json.getJSONArray("tracks").getJSONObject(0).put("part", "Tomorrow")
        assertNull(songFromJson(json).tracks[0].part)
    }
}
