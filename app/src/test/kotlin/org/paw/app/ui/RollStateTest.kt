package org.paw.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.model.Note
import org.paw.app.model.Pattern

/** What of a roll is in view. That it is never drawn without a size is held by NotesOnPhoneTest and web/test/notes.js, where windows really draw. */
class RollStateTest {
    private fun part(vararg notes: Note) = Pattern(id = 1, name = "Part", track = 2, notes = notes.toList())

    @Test fun nothingIsReadyWithoutASize() {
        val r = RollState()
        assertFalse(r.ready)
        r.fit(part(), -46f, -24f, 24f, 72)
        assertFalse(r.ready)
        r.fit(part(), 366f, 500f, 24f, 72)
        assertTrue(r.ready)
    }

    /** A window dragged down to a sliver, or a keyboard over it, is no reason to fall over. */
    @Test fun aSliverOfAWindowIsNoTrouble() {
        for (h in listOf(1f, 12f, 40f, 59f, 61f)) RollState().also { r ->
            r.fit(part(Note(0, 480, 60, 100)), 5f, h, 24f, 72)
            assertTrue("$h", r.ready && r.top in 0f..128f && r.left >= 0f)
        }
    }

    @Test fun startsWhereTheNotesAre() {
        val p = part(Note(0, 480, 60, 100), Note(960, 480, 67, 100))
        val r = RollState().also { it.fit(p, 366f, 500f, 24f, 72) }
        assertEquals(0f, r.left, 0f)
        assertTrue(r.top > 67f && r.top - 500f / r.rowPx < 60f)
    }
}
