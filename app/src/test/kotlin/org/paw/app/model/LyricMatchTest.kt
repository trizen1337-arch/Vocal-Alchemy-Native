package org.paw.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The timing of lines, after somebody worked on the words. */
class LyricMatchTest {
    private val sixteen = List(16) { "line number ${"zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen".split(' ')[it]} of the verse" }
    private fun song(lines: List<String>, timed: (Int) -> Boolean = { lines[it].isNotBlank() }) =
        Song(name = "x", lyrics = lines.joinToString("\n"), lyricCues = lines.indices.filter(timed).map { LyricCue(it, it * 48_000L) })
    /** Which second each line of the new text is timed at. */
    private fun Song.after(lines: List<String>): Map<Int, Long> {
        val m = matchCues(lines.joinToString("\n"))
        assertTrue("still a valid song", copy(lyrics = lines.joinToString("\n"), lyricCues = m.cues).validLyricCues())
        return m.cues.associate { it.line to it.start / 48_000 }
    }

    @Test fun changingTwoLinesKeepsEveryTiming() {
        val new = sixteen.toMutableList().also { it[1] = "something else entirely here"; it[14] = "and one more thing I said" }
        val s = song(sixteen); val m = s.matchCues(new.joinToString("\n"))
        assertEquals((0..15).associateWith { it.toLong() }, s.after(new))
        assertEquals(CueMatch(m.cues), m)
    }

    @Test fun linesPutInAndTakenOutMoveTheRest() {
        val s = song(sixteen)
        val new = sixteen.toMutableList().also { it.removeAt(12); it.add(5, "a new line in the middle"); it.add(0, "[Verse 1]") }
        val want = HashMap<Int, Long>(); for (i in 0..15) if (i != 12) want[new.indexOf(sixteen[i])] = i.toLong()
        assertEquals(want, s.after(new))
        val m = s.matchCues(new.joinToString("\n"))
        assertEquals(listOf(emptyList<Int>(), 1, 0), listOf(m.unclear, m.lost, m.lostUnclear))
    }

    @Test fun aHookIsKnownByWhatIsAroundIt() {
        val hook = listOf("we ride tonight", "we ride tonight", "until the morning light")
        val old = listOf("first verse one", "first verse two") + hook + listOf("", "second verse one", "second verse two") + hook
        val s = song(old)
        // Another hook at the end, a line changed in the first verse and one in the second.
        val new = listOf("first verse one", "first verse, but another") + hook + listOf("", "second verse one and more", "second verse two") + hook + listOf("", "bridge") + hook
        assertEquals(old.indices.filter { old[it].isNotBlank() }.associateWith { it.toLong() }, s.after(new))
        // Verse and hook change places around the first hook's lines: the second hook keeps its own.
        val without = old.drop(5)
        assertEquals(mapOf(1 to 6L, 2 to 7L, 3 to 8L, 4 to 9L, 5 to 10L), s.after(without))
    }

    @Test fun twiceTheSameWithNothingToTellThemApartIsUnclear() {
        // The one that stands beside the line it stood beside before.
        val beside = song(listOf("yeah", "one more")).matchCues("yeah\nyeah\none more")
        assertEquals(listOf(1, 2) to emptyList<Int>(), beside.cues.map { it.line } to beside.unclear)
        // Here it could be either: the timing stays until somebody says.
        val either = song(listOf("yeah")).matchCues("yeah\nsomething\nyeah")
        assertEquals(listOf(0) to listOf(0), either.cues.map { it.line } to either.unclear)
    }

    @Test fun aLineSaidAnotherWayKeepsItsTimeAndAnUnclearOneIsAskedAbout() {
        val s = song(listOf("I was walking down the street", "looking for a sign", "nobody ever came", "to say that it was mine"))
        // Half of the words are still there, though the lines around are gone.
        val m = s.matchCues("walking down that same old street\nsomething new\nanother thing\nto say that this is mine")
        assertEquals(mapOf(0 to 0L, 1 to 1L, 2 to 2L, 3 to 3L), m.cues.associate { it.line to it.start / 48_000 })
        assertEquals(listOf(1, 2), m.unclear)
        // Three lines became one: one keeps a guess, two have no line any more.
        val less = s.matchCues("I was walking down the street\ncompletely different")
        assertEquals(listOf(listOf(1), 2, 2), listOf(less.unclear, less.lost, less.lostUnclear))
        // Taken out is taken out: nothing unclear about that.
        val out = s.matchCues("I was walking down the street")
        assertEquals(listOf(emptyList<Int>(), 3, 0), listOf(out.unclear, out.lost, out.lostUnclear))
    }

    @Test fun aLongTextIsQuick() {
        val book = List(1_800) { "line $it of a very long text" }
        val s = song(book)
        val t = System.nanoTime()
        val new = book.toMutableList().also { it[10] = "changed"; it[1_790] = "changed too" }
        assertEquals(1_800, s.matchCues(new.joinToString("\n")).cues.size)
        assertTrue((System.nanoTime() - t) / 1e9 < 5)
    }
}
