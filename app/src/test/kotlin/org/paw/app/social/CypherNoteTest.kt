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

    @Test fun a_song_made_together_is_ones_own_once_it_is_out() {
        val dir = File(System.getProperty("java.io.tmpdir"), "together-${System.nanoTime()}").apply { mkdirs() }
        SongNote.write(dir, null, Goal.Shared("o_1", "Late train"))
        assertEquals(Goal.Shared("o_1", "Late train"), SongNote.read(dir).second)
        org.paw.app.model.SharedLink("o_1", "Late train", yours = false).write(dir)
        SongNote.reached(File(dir, "mixdowns/x.wav"))
        assertEquals("o_1", org.paw.app.model.SharedLink.of(dir)?.id)
        org.paw.app.model.SharedLink("o_1", "Late train", yours = true).write(dir)
        SongNote.reached(File(dir, "mixdowns/x.wav"))
        assertNull(org.paw.app.model.SharedLink.of(dir))
        dir.deleteRecursively()
    }
}
