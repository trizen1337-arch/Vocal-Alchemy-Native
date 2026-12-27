package org.paw.app.social

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.CypherPlan
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CypherNoteTest {
    private val plan = CypherPlan("y_1", "Friday round", 90.4f, 4, 16)

    @Test fun `a song remembers its cypher, and only the voice by itself is the verse`() {
        val dir = File.createTempFile("song", "").apply { delete(); mkdirs() }
        SongNote.write(dir, null, Goal.Verse(plan))
        val goal = SongNote.read(dir).second
        assertEquals(Goal.Verse(plan), goal)
        assertEquals(goal, goal.forFile(File("Take 2026-12-27 verse.wav")))
        assertEquals(goal, goal.forFile(File("Take 2026-12-27 (2) verse.wav")))
        assertNull(goal.forFile(File("Take 2026-12-27.wav")))
        // Another take can follow.
        SongNote.reached(File(dir, "mixdowns/x verse.wav"))
        assertEquals(goal, SongNote.read(dir).second)
        SongNote.write(dir, null, Goal.Cypher(plan))
        assertEquals(Goal.Cypher(plan), SongNote.read(dir).second.forFile(File("x.wav")))
        SongNote.reached(File(dir, "mixdowns/x.wav"))
        assertNull(SongNote.read(dir).second)
        dir.deleteRecursively()
    }
}
