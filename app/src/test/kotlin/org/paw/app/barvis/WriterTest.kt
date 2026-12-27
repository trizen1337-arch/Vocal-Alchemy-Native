package org.paw.app.barvis

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.model.Song
import org.paw.app.model.beatFacts

class WriterTest {
    private val w = Writer(File("src/main/assets/barvis/rhymes.txt").takeIf { it.exists() }?.readText() ?: File("app/src/main/assets/barvis/rhymes.txt").readText())
    private fun beat(bpm: Int, beats: Int = 4) = BeatFacts(bpm, beats, null, null, emptyList())

    @Test fun rhymesPeopleKnowComeFirst() {
        val r = w.rhymes("night")
        assertTrue(r.full.toString(), r.full.take(6).containsAll(listOf("right", "might")))
        assertFalse("night" in r.full || "nights" in r.full + r.near)
        assertTrue(w.rhymes("path").near.toString(), w.rhymes("path").near.isNotEmpty())
        assertTrue("right" !in w.rhymes("night", not = setOf("right")).full)
        assertTrue(w.rhymes("7").full.isEmpty())
    }

    @Test fun wordsAsTheyAreWritten() {
        assertEquals("hollering", w.plain("Hollerin’"))
        assertEquals("street", w.lastWord("City lights on the wet street,  "))
        assertNull(w.lastWord("  … "))
        assertEquals(8, w.syllables("Late night, city lights on the street"))
        // No list has it, and it still has a sound.
        assertEquals(2, w.syllables("Deivox"))
    }

    @Test fun aFasterBeatHoldsLess() {
        assertEquals(7..10, beat(140).room)
        assertEquals(11..16, beat(90).room)
        assertTrue(beat(300, 2).room.first < beat(300, 2).room.last)
        val long = "I been running through the city with my brothers since the summer of the year"
        assertEquals(1, w.fit("Late night, city lights on the street", beat(140))!!.bars)
        assertEquals(2, w.fit(long, beat(140))!!.bars)
        assertNull(w.fit("  ", beat(140)))
    }

    @Test fun aSongWithNothingInItStillHasATempo() {
        val f = Song(name = "Mine").beatFacts()
        assertEquals(emptyList<SongPart>() to null, f.parts to f.style)
        assertEquals("120 BPM", f.copy(bpm = 120).line)
    }
}
