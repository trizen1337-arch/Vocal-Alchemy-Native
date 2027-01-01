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

    @Test fun aFailureKeepsTheEarlierResultAndStopsTheTail() {
        val ran = mutableListOf<Act>()
        val result = runSteps(listOf(Step(Act.SetTempo, "98"), Step(Act.Mute), Step(Act.Record)), {
            ran += it.act
            if (it.act == Act.SetTempo) Done.Yes("98 BPM.") else Done.Not("Which track?")
        })
        assertEquals("98 BPM. Which track?", (result as Done.Not).why)
        assertEquals(listOf(Act.SetTempo, Act.Mute), ran)
        val outside = runSteps(listOf(Step(Act.Undo), Step(Act.Feed)),
            { if (it.act == Act.Undo) Done.Yes("Undone.") else Done.Elsewhere },
            elsewhere = { Done.Not("Offline.") })
        assertEquals("Undone. Offline.", (outside as Done.Not).why)
    }

    @Test fun noDroppedTailOrUnexpectedRecording() {
        for (chain in listOf(listOf(Act.NewSong, Act.SetTempo, Act.Feed), listOf(Act.Record, Act.Play), listOf(Act.Retake, Act.Undo))) {
            val result = runSteps(chain.map { Step(it) }, { error("Unexpected dispatch") }, { error("Unexpected queue") })
            assertTrue(result is Done.Not)
        }
        assertTrue(unpacked("bad\t\nrecord\t").isEmpty())
    }

    @Test fun ambiguousProjectsAreNotOpened() {
        val songs = listOf("night one", "night two", "storm")
        assertNull(songs.songNamed("night") { it })
        assertNull((songs + "Storm").songNamed("storm") { it })
        assertEquals("storm", songs.songNamed("sto") { it })
        assertEquals("night one", songs.songNamed("") { it })
    }

    @Test fun uncertainTargetsAndUnsupportedAmountsCannotReachTheMixer() {
        fun reason(line: String, slot: String) = checkMixRequest(line, listOf(Step(Act.Volume, slot)))
        assertNotNull(reason("turn the voice down 6 dB", "voice down"))
        assertNotNull(reason("lower the quire track just a little bit please", "down"))
        assertNotNull(reason("turn guitar and bass down", "guitar down"))
        assertNull(reason("turn this track up", "up"))
        assertNull(reason("turn the beat down", "beat down"))
        assertTrue(runSteps(listOf(Step(Act.Mute, "beat"), Step(Act.Solo, "voice")), { error("unconfirmed edits") }) is Done.Not)
    }
}
