package org.paw.app.snap

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.SongController
import org.paw.app.model.Note
import org.paw.app.model.STARTER_FONT
import org.paw.app.model.Sound
import org.paw.app.ui.SongMode
import org.paw.app.ui.SongPanel
import org.paw.app.ui.SongUi
import org.robolectric.annotation.Config

// The keyboard, the notes and the sounds of an instrument track, looked at
// and touched on the real song screen.
class KeysSnapshots : SnapshotBase() {

    private lateinit var c: SongController
    private lateinit var ui: SongUi
    private var id = 0
    private var part = 0

    private val chords = listOf(listOf(57, 60, 64), listOf(53, 57, 60), listOf(48, 55, 64), listOf(55, 59, 62))
    private val song = chords.flatMapIndexed { bar, chord ->
        chord.map { Note(bar * 3840, 3600, it, 80) } + listOf(0, 1440, 2400, 2880).mapIndexed { i, t -> Note(bar * 3840 + t, 420, 69 + listOf(0, 3, 7, 5)[(i + bar) % 4], 70 + 14 * i) }
    }

    private fun open(notes: List<Note>? = song, bars: Int = 4, prepare: () -> Unit = {}) {
        c = demoController(app) { ShadowEngine.transport = 0; ShadowEngine.playheadFrame = 0 }
        ShadowEngine.fontPatches = org.json.JSONArray(
            (listOf("Piano", "Soft keys", "808") + org.paw.app.ui.InstrumentKind.entries.flatMap { it.sounds.toList() }).distinct()
                .mapIndexed { i, n -> org.json.JSONArray(listOf(0, i, n)) },
        ).toString()
        c.clearLoop()
        id = c.addInstrumentTrack(Sound(STARTER_FONT, 0, 1, "Soft keys"))
        if (notes != null) {
            part = c.newPart(id, bars)
            c.editNotes(part) { notes }
        }
        c.selectedClip = null
        c.message = null
        prepare()
        ui = SongUi()
        ui.openBeats(id)
        songWith(c, ui)
        settle()
        ShadowEngine.played.clear()
    }

    private fun notes() = c.song.pattern(part)!!.notes

    @Test fun keys_play_portrait() { open(); snap("keys-play-portrait") }

    @Test fun keys_notes_portrait() {
        open(); compose.onNodeWithText("Notes").performClick(); snap("keys-notes-portrait")
    }

    @Test @Config(qualifiers = "+land") fun keys_play_landscape() { open(); snap("keys-play-landscape") }

    @Test @Config(qualifiers = "+land") fun keys_notes_landscape() {
        open(); compose.onNodeWithText("Notes").performClick(); snap("keys-notes-landscape")
    }

    @Test fun keys_nothing_yet_portrait() {
        open(notes = null); compose.onNodeWithText("Notes").performClick(); snap("keys-nothing-yet-portrait")
        compose.onNodeWithText("Draw notes").performClick()
        settle()
        assertEquals(1, c.patternsFor(id).size)
        compose.onNodeWithTag("notes").assertIsDisplayed()
    }

    @Test fun song_with_instrument_portrait() {
        open()
        compose.runOnUiThread { ui.mode = SongMode.Tracks }
        snap("song-instrument-portrait")
    }

    @Test fun sounds_portrait() {
        open()
        compose.onNodeWithTag("sound").performClick()
        settle()
        snap("sounds-portrait")
        // A tap is the sound, heard and kept; the panel stays for the next one.
        compose.onNodeWithTag("sounds").performScrollToNode(androidx.compose.ui.test.hasText("808"))
        compose.onNodeWithText("808").performClick()
        settle()
        assertEquals("808", c.song.track(id)!!.sound!!.name)
        assertEquals(SongPanel.Sounds(id), ui.panel)
        assertTrue(ShadowEngine.played.toString(), 36 to 96 in ShadowEngine.played)
    }

    @Test fun missing_sound_portrait() {
        open(prepare = { c.setSound(id, Sound("0123456789ab", 0, 4, "Rhodes")); c.message = null })
        compose.onNodeWithText("Sounds").assertIsDisplayed()
        snap("keys-missing-sound-portrait")
    }

    // ---- fingers on the keyboard ----

    private fun keyboard(block: TouchInjectionScope.() -> Unit) { compose.onNodeWithTag("keyboard").performTouchInput(block); compose.waitForIdle() }

    /** White key [i] of the upper or lower row, near its near end. */
    private fun TouchInjectionScope.white(i: Int, upper: Boolean) = Offset(width * (i + 0.5f) / 7f, height * if (upper) 0.45f else 0.95f)

    @Test fun everyFingerHasItsOwnKey() {
        open()
        keyboard { down(1, white(0, false)) }
        keyboard { down(2, white(2, false)) }
        keyboard { down(3, white(4, true)) }
        assertEquals(listOf(48, 52, 67), ShadowEngine.played.map { it.first })
        assertTrue("low on the key is loud", ShadowEngine.played.all { it.second > 100 })
        snap("keys-held-portrait")
        // One slides on to the next key; the others stay down.
        keyboard { moveTo(2, white(3, false)) }
        assertEquals(listOf(52 to 0, 53), ShadowEngine.played.drop(3).let { listOf(it[0], it[1].first) })
        keyboard { up(1); up(2); up(3) }
        assertEquals(setOf(48, 53, 67), ShadowEngine.played.takeLast(3).onEach { assertEquals(0, it.second) }.map { it.first }.toSet())
        // A black key, high up on it, softly.
        ShadowEngine.played.clear()
        keyboard { click(Offset(width / 7f, height * 0.52f)) }
        assertEquals(49, ShadowEngine.played.first().first)
        assertTrue(ShadowEngine.played.first().second < 65)
        // An octave up.
        compose.onNodeWithContentDescription("Octave up").performClick()
        ShadowEngine.played.clear()
        keyboard { click(white(0, false)) }
        assertEquals(60, ShadowEngine.played.first().first)
    }

    /** Away from the keys there is nothing to play, so Record takes the voice and stays on its page. */
    @Test fun recordFromTheTracksIsForTheVoice() {
        open(notes = null)
        compose.runOnUiThread { ui.mode = SongMode.Tracks }
        compose.waitForIdle()
        compose.onNodeWithTag("record").performClick()
        settle()
        assertEquals(SongMode.Tracks, ui.mode)
        assertEquals(null, c.recordingNotes)
    }

    @Test fun recordOnTheKeysTakesWhatIsPlayed() {
        open(notes = null)
        compose.onNodeWithTag("record").performClick()
        settle()
        assertEquals(SongMode.Beats, ui.mode)
        assertEquals(id, c.recordingNotes)
        assertTrue(ShadowEngine.recordRequests.isEmpty())
        ShadowEngine.playheadFrame = 30_000
        settle()
        keyboard { down(white(0, false)) }
        ShadowEngine.playheadFrame = 50_000
        settle()
        keyboard { up() }
        snap("keys-recording-portrait")
        compose.onNodeWithTag("record").performClick()
        settle()
        assertEquals(null, c.recordingNotes)
        assertEquals(1, c.patternsFor(id).single().notes.size)
    }

    // ---- fingers on the notes ----

    private val gutter = 46 * 2.625f
    private val ruler = 24 * 2.625f
    private val row = 24 * 2.625f

    /** Where the editor has [tick] and [pitch] on an empty bar it just opened. */
    private fun TouchInjectionScope.at(tick: Int, pitch: Int): Offset {
        val rows = (height - ruler) / row
        return Offset(gutter + (width - gutter) * tick / 3840f, ruler + (60 + rows / 2 - pitch - 0.5f) * row)
    }

    private fun roll(block: TouchInjectionScope.() -> Unit) { compose.onNodeWithTag("notes").performTouchInput(block); settle() }

    private fun TouchInjectionScope.drag(from: Offset, to: Offset) {
        down(from)
        for (i in 1..20) moveTo(from + (to - from) * (i / 20f), delayMillis = 16)
        up()
    }

    @Test fun notesAreDrawnMovedStretchedAndDeleted() {
        open(notes = emptyList(), bars = 1)
        compose.onNodeWithText("Notes").performClick()
        settle()
        roll { click(at(1000, 62)) }
        // On the sixteenth it was put in, not the nearest line.
        assertEquals(listOf(Note(960, 240, 62, 100)), notes())
        assertTrue(ShadowEngine.played.toString(), 62 to 100 in ShadowEngine.played)
        // Up a fifth and a beat later.
        roll { drag(at(1080, 62), at(2060, 67)) }
        assertEquals(listOf(Note(1920, 240, 67, 100)), notes())
        // Chosen now. Its end pulled to the bar line; a short one is only ever
        // moved, so it is made longer from what is drawn next.
        compose.onNodeWithContentDescription("Choose none").performClick()
        roll { click(at(100, 60)) }
        assertEquals(2, notes().size)
        c.editNotes(part) { n -> n.map { if (it.pitch == 67) it.copy(length = 960) else it } }
        settle()
        roll { drag(at(2860, 67), at(3820, 67)) }
        assertEquals(Note(1920, 1920, 67, 100), notes().last())
        compose.onNodeWithContentDescription("Delete notes").performClick()
        settle()
        assertEquals(listOf(Note(0, 240, 60, 100)), notes())
        // Every one of these is a step back.
        c.undo()
        assertEquals(2, notes().size)
        c.undo()
        assertEquals(960, notes().last().length)
    }

    @Test fun twoFingersZoomAndNothingMoves() {
        open(notes = listOf(Note(960, 960, 60)), bars = 4)
        compose.onNodeWithText("Notes").performClick()
        settle()
        val was = c.song
        roll {
            down(1, Offset(400f, 700f)); down(2, Offset(700f, 720f))
            for (i in 1..20) { updatePointerTo(1, Offset(400f - 10 * i, 700f)); updatePointerTo(2, Offset(700f + 15 * i, 720f)); move() }
            up(1); up(2)
        }
        roll { drag(Offset(800f, 300f), Offset(500f, 420f)) }
        assertEquals(was, c.song)
        // A chosen note, and then a tap beside it only lets it go.
        compose.onNodeWithText("All").performClick()
        compose.onNodeWithContentDescription("Delete notes").assertIsDisplayed()
        roll { click(Offset(width - 40f, height - 40f)) }
        assertEquals(was, c.song)
        compose.onNodeWithText("Tap to add a note").assertIsDisplayed()
    }
}
