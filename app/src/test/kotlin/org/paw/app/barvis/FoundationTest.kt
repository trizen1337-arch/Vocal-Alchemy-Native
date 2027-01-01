package org.paw.app.barvis

import org.junit.Assert.*
import org.junit.Test

class FoundationTest {
    @Test fun pluginsFollowTheHostAndNeverLaunch() {
        var windows = false
        val b = Barvis { windows }
        for (enabled in listOf(false, true, false)) {
            windows = enabled
            for (where in Where.entries) {
                val r = b.reply("can I use vst3", where)
                assertEquals("cant:Plugins", r.took)
                assertEquals(enabled, "Keys → VST3" in r.text)
                assertTrue(r.go.isEmpty() && r.buttons.isEmpty())
            }
        }
    }

    @Test fun aNameOrRoleMustIdentifyOneTrack() {
        val tracks = listOf(10 to "Flute", 12 to "Keys", 13 to "keys", 18 to "Audio")
        fun find(w: String, selected: Int = 10, voices: Set<Int> = emptySet()) =
            tracks.target(w, selected, { it.first }, { it.second }) { it.first in voices }?.first
        assertNull(find("keys", voices = setOf(10)))
        assertNull(find("voice"))
        assertNull(find("voice", voices = setOf(10, 12)))
        assertNull(find("=missing", voices = setOf(10)))
        assertNull(find("", 99))
        assertEquals(18, find("", 18))
        assertEquals(10, find("=flute"))
        assertEquals(12, find("voice", voices = setOf(12)))
    }

    @Test fun namedMixDoesNotDropUnrecognizedNames() {
        val b = Barvis()
        assertEquals(Step(Act.Mute, "=night sky"), b.reply("mute Night Sky", Where.Song).go.single())
        assertEquals(Step(Act.Volume, "=blue piano down"), b.reply("turn Blue Piano down", Where.Song).go.single())
        assertNull(explicitMix("turn this track up"))
        assertNull(explicitMix("turn my voice up"))
    }

    @Test fun noVocalAssignmentFromUnidentifiedAudioOrInstrumentals() {
        for (music in listOf(true, false)) {
            val n = nextInSong(false, false, music)
            assertFalse(n.why.contains("voice"))
            assertEquals(listOf(Act.Play, Act.Mixer), n.ways.flatMap { it.second }.map { it.act })
        }
    }
}
