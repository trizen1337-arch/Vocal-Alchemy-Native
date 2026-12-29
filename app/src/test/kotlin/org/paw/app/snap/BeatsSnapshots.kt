package org.paw.app.snap

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.SongController
import org.paw.app.ui.BeatsTab
import org.paw.app.ui.MeterPanel
import org.paw.app.ui.SongMode
import org.paw.app.ui.SongPanel
import org.paw.app.ui.SongUi
import org.robolectric.annotation.Config

// The Beats mode on the demo song's beat track (id 5, pattern 1), and the
// pattern meter panel it opens.

class BeatsSnapshots : SnapshotBase() {

    private fun beatsUi() = SongUi().apply { openBeats(5, 1) }

    /** The demo kit grown to eight sounds, cut from the drum take, with a
     *  few steps for the new ones. */
    private fun eightSoundController(): SongController {
        val c = controller()
        for (name in listOf("Clap", "Rim", "Low tom", "Shaker", "Open hat")) {
            val id = c.sampleFromClip(3, 4, 5, name)!!
            c.setStep(1, id, (id * 3) % 14, true)
        }
        c.message = null
        return c
    }

    private fun click(text: String) {
        // The tabs come before the tools, which have a Pads of their own.
        compose.onAllNodesWithText(text).onFirst().performClick()
        compose.waitForIdle()
    }

    @Test fun beats_portrait() { songWith(controller(), beatsUi()); snap("beats-portrait") }

    @Test fun beats_pads_portrait() {
        songWith(controller(), beatsUi()); click("Pads"); snap("beats-pads-portrait")
    }

    @Test fun beats_kit_portrait() {
        songWith(controller(), beatsUi()); click("Sound"); snap("beats-kit-portrait")
    }

    @Test fun beats_eight_portrait() { songWith(eightSoundController(), beatsUi()); snap("beats-eight-portrait") }

    @Test fun beats_eight_pads_portrait() {
        songWith(eightSoundController(), beatsUi()); click("Pads"); snap("beats-eight-pads-portrait")
    }

    @Test fun beats_patterns_portrait() {
        val c = controller()
        c.newPattern(5, from = c.song.pattern(1))
        c.message = null
        songWith(c, beatsUi()); click("Groove"); snap("beats-patterns-portrait")
    }

    /** A placed pattern can't be deleted; its button says so. */
    @Test fun beats_patterns_in_use_portrait() {
        val c = controller()
        c.placePatternAt(5, 1, 0)
        c.message = null
        songWith(c, beatsUi()); click("Groove"); snap("beats-patterns-in-use-portrait")
    }

    /** Two sounds: the rows grow and pads fill the space under them. */
    @Test fun beats_two_portrait() {
        val c = controller()
        c.removeSample(5, c.song.track(5)!!.samples.last().id)
        c.message = null
        songWith(c, beatsUi()); snap("beats-two-portrait")
    }

    @Test fun beats_four_portrait() {
        val c = controller()
        c.sampleFromClip(3, 4, 5, "Clap")
        c.message = null
        songWith(c, beatsUi()); snap("beats-four-portrait")
    }

    @Test fun beats_five_portrait() {
        val c = controller()
        c.sampleFromClip(3, 4, 5, "Clap")
        c.sampleFromClip(3, 4, 5, "Rim")
        c.message = null
        songWith(c, beatsUi()); snap("beats-five-portrait")
    }

    /** After placing, the button moves on to the next free bar. */
    @Test fun beats_placed_portrait() {
        songWith(controller(), beatsUi())
        compose.onNodeWithText("Place at bar 6").performClick()
        compose.waitForIdle()
        // The next free bar is after the clip just placed, not on top of it.
        compose.onNodeWithText("Place at bar 7").assertExists()
        snap("beats-placed-portrait")
    }

    @Test fun beats_no_track_portrait() {
        songWith(emptyController(app), SongUi(SongMode.Beats)); snap("beats-no-track-portrait")
    }

    @Test fun beats_empty_kit_portrait() {
        val c = controller()
        val id = c.addBeatTrack(kit = null)
        songWith(c, SongUi().apply { openBeats(id) }); snap("beats-empty-kit-portrait")
    }

    @Test fun beats_no_pattern_portrait() {
        val c = controller()
        val id = c.sampleFromClip(3, 4, null, "Kick")!!
        c.message = null
        val track = c.song.tracks.first { t -> t.samples.any { it.id == id } }.id
        songWith(c, SongUi().apply { openBeats(track) }); snap("beats-no-pattern-portrait")
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun beats_desktop_rack_length_and_resolution() {
        val c = controller()
        val before = c.song.pattern(1)!!
        songWith(c, beatsUi())
        compose.onNodeWithTag("desktop-beat-grid").assertExists()
        compose.onNodeWithTag("pad-1").assertDoesNotExist()
        compose.onNodeWithTag("rack-add-bar").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(before.bars + 1, c.song.pattern(1)!!.bars)
        compose.onNodeWithTag("rack-more-steps").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(before.stepsPerBeat + 1, c.song.pattern(1)!!.stepsPerBeat)
        assertEquals(before.hits, c.song.pattern(1)!!.hits)
        snap("beats-desktop-rack")
        click("Pads")
        compose.onNodeWithTag("desktop-beat-grid").assertExists()
        compose.onNodeWithTag("pad-1").assertExists()
        click("Sound")
        compose.onNodeWithTag("desktop-beat-grid").assertExists()
        compose.onNodeWithTag("pad-Volume").assertExists()
        c.undo(); c.undo()
        compose.waitForIdle()
        assertEquals(before, c.song.pattern(1))
    }

    @Test @Config(qualifiers = "+land")
    fun beats_landscape() { songWith(controller(), beatsUi()); snap("beats-landscape") }

    @Test @Config(qualifiers = "+land")
    fun beats_eight_landscape() { songWith(eightSoundController(), beatsUi()); snap("beats-eight-landscape") }

    @Test @Config(qualifiers = "+land")
    fun beats_kit_landscape() {
        songWith(controller(), beatsUi()); click("Sound"); snap("beats-kit-landscape")
    }

    @Test fun meter_panel_portrait() {
        songWith(controller(), SongUi(SongMode.Beats).apply { openBeats(5, 1); open(SongPanel.Meter(1)) })
        snap("beats-meter-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun meter_panel_landscape() {
        songWith(controller(), SongUi(SongMode.Beats).apply { openBeats(5, 1); open(SongPanel.Meter(1)) })
        snap("beats-meter-landscape")
    }

    /** The panel on its own, whatever the panel host does with it. */
    @Test fun meter_panel_direct() {
        val c = controller()
        content { MeterPanel(c, SongUi(SongMode.Beats), 1) }
        snap("beats-meter-direct")
    }

    /** At the width the panel gets beside the workspace in landscape. */
    @Test @Config(qualifiers = "+land")
    fun meter_panel_direct_landscape() {
        val c = controller()
        content {
            androidx.compose.foundation.layout.Box(
                androidx.compose.ui.Modifier.width(340.dp).fillMaxHeight(),
            ) { MeterPanel(c, SongUi(SongMode.Beats), 1) }
        }
        snap("beats-meter-direct-landscape")
    }

    // ---- a whole kit ----

    private lateinit var ui: SongUi
    private var track = 0

    /** A new beat track with a kit on it and a beat to go with it. */
    private fun drums(tab: BeatsTab, kit: String = "trap-1"): SongController {
        val c = controller()
        track = c.addBeatTrack(kit)
        c.kits.kit(kit)!!.frames.forEachIndexed { i, n -> ShadowEngine.takeFrames["%02d.wav".format(i)] = n }
        val pads = c.song.track(track)!!.samples
        val p = c.newPattern(track)
        for ((pad, steps) in mapOf(0 to listOf(0, 7, 10), 1 to listOf(4, 12), 3 to listOf(0, 2, 4, 6, 8, 10, 12, 14), 7 to listOf(14), 8 to listOf(0, 10)))
            for (step in steps) c.setStep(p, pads[pad].id, step, true)
        c.message = null
        ui = SongUi().apply { openBeats(track, p); beatsTab = tab }
        songWith(c, ui)
        settle()
        return c
    }

    private fun pad(c: SongController, i: Int) = c.song.track(track)!!.samples[i]

    private fun turn(tag: String, dp: Float) {
        val knob = compose.onNodeWithTag(tag)
        runCatching { knob.performScrollTo() }
        knob.performTouchInput {
            down(center); moveBy(Offset(viewConfiguration.touchSlop + 2f, 0f))
            repeat(10) { moveBy(Offset(dp.dp.toPx() / 10, 0f)) }
            up()
        }
        settle()
    }

    @Test fun drums_steps_portrait() { drums(BeatsTab.Steps); snap("drums-steps-portrait") }

    @Test fun drums_pads_portrait() {
        val c = drums(BeatsTab.Pads)
        ShadowEngine.triggers.clear()
        val index = c.song.tracks.filter { it.id < track }.sumOf { it.samples.size }
        compose.onNodeWithTag("pad-${pad(c, 5).id}").performTouchInput { down(center) }
        compose.waitForIdle()
        assertEquals(listOf(index + 5 to 1f), ShadowEngine.triggers.toList())
        snap("drums-pads-portrait")
        compose.onNodeWithTag("pad-${pad(c, 5).id}").performTouchInput { up() }
        assertEquals(1, ShadowEngine.triggers.size)
        assertEquals(pad(c, 5).id, ui.beatsPad)
    }

    /** The green button sets the beat going, and what the fingers do joins it and is seen at once. Record is there too, for the voice. */
    @Test fun drums_playing_in_portrait() {
        val c = drums(BeatsTab.Pads)
        val p = c.patternsFor(track).single().id
        val before = c.song
        compose.onNodeWithTag("record").assertExists()
        assertTrue("no microphone here", c.micAway)
        compose.onNodeWithTag("beat-play").performClick()
        settle()
        assertEquals(track, c.recordingPads)
        ShadowEngine.previewPos = c.song.framesOf(4 * 240)
        settle()
        compose.onNodeWithTag("pad-${pad(c, 2).id}").performTouchInput { down(center); up() }
        settle()
        assertEquals(before.pattern(p)!!.hits.size + 1, c.song.pattern(p)!!.hits.size)
        compose.onNodeWithText("1 hit joined").assertExists()
        snap("drums-playing-in-portrait")
        compose.onNodeWithTag("beat-play").performClick()
        settle()
        assertEquals(null, c.recordingPads)
        assertEquals(null, c.previewing)
        c.undo()
        assertEquals(before.patterns, c.song.patterns)
        // The strip is the way to the steps.
        compose.onNodeWithTag("beat-strip").performClick()
        settle()
        assertEquals(BeatsTab.Steps, ui.beatsTab)
    }

    /** Horns and strings are two taps away, and can be played at once. */
    @Test fun drums_add_an_instrument_portrait() {
        val c = drums(BeatsTab.Pads)
        ShadowEngine.fontPatches = org.paw.app.model.STARTER_ORDER.withIndex().joinToString(",", "[", "]") { (i, n) -> "[0,$i,\"$n\"]" }
        compose.onNodeWithTag("add-played").performClick()
        settle()
        compose.onNodeWithText("Instrument").performClick()
        settle()
        val made = c.song.tracks.last()
        assertEquals(SongPanel.Sounds(made.id), ui.panel)
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Brass and winds").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Brass and winds")[0].performClick()
        settle()
        assertEquals("Brass hits", c.song.track(made.id)!!.sound!!.name)
        snap("sounds-kinds-portrait")
    }

    /** Played with nothing running, and kept. */
    @Test fun drums_keep_it_portrait() {
        val c = drums(BeatsTab.Pads)
        val had = c.song.patterns.size
        for (i in listOf(0, 3, 1, 3)) compose.onNodeWithTag("pad-${pad(c, i).id}").performTouchInput { down(center); up() }
        settle()
        compose.onNodeWithText("You played 4 hits").assertExists()
        snap("drums-keep-it-portrait")
        compose.onNodeWithTag("keep-jam").performClick()
        settle()
        assertEquals(had + 1, c.song.patterns.size)
        compose.onNodeWithTag("keep-jam").assertDoesNotExist()
        assertEquals(c.song.patterns.last().id, ui.beatsPattern)
    }

    @Test fun drums_sound_portrait() {
        val c = drums(BeatsTab.Sound)
        compose.onNodeWithTag("chip-${pad(c, 8).id}").performScrollTo().performClick()
        settle()
        val before = c.song
        turn("pad-Pitch", -25f)
        assertEquals(-6f, pad(c, 8).pitch, 1f)
        c.undo()
        assertEquals(before, c.song)
        turn("pad-Pitch", -25f)
        turn("pad-Out", 100f)
        assertTrue(pad(c, 8).fadeOut in 600f..900f)
        // The left end follows the finger that begins on its side.
        compose.onNodeWithTag("pad-wave").performScrollTo().performTouchInput {
            down(Offset(width * 0.1f, height / 2f)); moveBy(Offset(viewConfiguration.touchSlop + 1f, 0f))
            repeat(10) { moveBy(Offset(width * 0.02f, 0f)) }
            up()
        }
        settle()
        assertEquals(0.2f, pad(c, 8).from, 0.03f)
        compose.onNodeWithText("Reverse").performScrollTo().performClick()
        settle()
        assertTrue(pad(c, 8).reverse)
        c.message = null
        snap("drums-sound-portrait")
        // The sound as it was is a few steps back, one for each thing done.
        repeat(4) { c.undo() }
        assertEquals(before, c.song)
    }

    /** A pad as a record: the finger turns it, a quarter to the right is a quarter of a turn forwards, and the song stays as it was. */
    @Test fun pads_scratch_portrait() {
        val c = drums(BeatsTab.Sound)
        val before = c.song
        val index = c.song.tracks.filter { it.id < track }.sumOf { it.samples.size }
        fun told(what: Int) = ShadowEngine.deck.filter { it[0] == what.toFloat() }
        compose.onNodeWithTag("scratch").performScrollTo().performClick()
        settle()
        assertEquals(index.toFloat(), told(org.paw.app.DECK_ON).single()[1])
        ShadowEngine.deckPlace = 9_000; ShadowEngine.deckTurning = true
        compose.mainClock.advanceTimeBy(100); settle()
        compose.onNodeWithText("Stop").assertExists()
        // From the top round to the right, in ten steps.
        fun at(i: Int, w: Float, sign: Int = 1): Offset { val a = sign * i / 10f * Math.PI.toFloat() / 2; return Offset(w / 2 + w * 0.4f * kotlin.math.sin(a), w / 2 - w * 0.4f * kotlin.math.cos(a)) }
        compose.onNodeWithTag("scratch-platter").performTouchInput { down(at(0, width.toFloat())); for (i in 1..10) moveTo(at(i, width.toFloat())) }
        compose.waitForIdle()
        assertEquals(1, told(org.paw.app.DECK_GRAB).size)
        assertEquals(org.paw.app.ui.TURN_FRAMES / 4, told(org.paw.app.DECK_TURN).sumOf { it[2].toDouble() }.toFloat(), 30f)
        assertTrue(told(org.paw.app.DECK_LET_GO).isEmpty())
        // The other hand on Cut, while the first one holds the record.
        compose.onNodeWithTag("record-cut").performTouchInput { down(1, center) }
        compose.waitForIdle()
        snap("pads-scratch-portrait")
        compose.onNodeWithTag("record-cut").performTouchInput { up(1) }
        compose.onNodeWithTag("scratch-platter").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(1f, 0f), told(org.paw.app.DECK_CUT).map { it[2] })
        assertEquals(1, told(org.paw.app.DECK_LET_GO).size)
        ShadowEngine.deck.clear()
        compose.onNodeWithTag("scratch-platter").performTouchInput { down(at(0, width.toFloat())); for (i in 1..10) moveTo(at(i, width.toFloat(), -1)); up() }
        compose.waitForIdle()
        assertEquals(-org.paw.app.ui.TURN_FRAMES / 4, told(org.paw.app.DECK_TURN).sumOf { it[2].toDouble() }.toFloat(), 30f)
        ShadowEngine.deck.clear()
        compose.onNodeWithTag("scratch-platter").performMouseInput {
            moveTo(at(0, width.toFloat()))
            press()
            for (i in 1..10) moveTo(at(i, width.toFloat()))
            release()
        }
        compose.waitForIdle()
        assertEquals(1, told(org.paw.app.DECK_GRAB).size)
        assertEquals(org.paw.app.ui.TURN_FRAMES / 4, told(org.paw.app.DECK_TURN).sumOf { it[2].toDouble() }.toFloat(), 30f)
        assertEquals(1, told(org.paw.app.DECK_LET_GO).size)
        // Another pad, the motor, and away.
        compose.onNodeWithTag("record-${pad(c, 1).id}").performScrollTo().performClick(); settle()
        assertEquals(index + 1f, told(org.paw.app.DECK_ON).last()[1]); assertEquals(pad(c, 1).id, ui.beatsPad)
        compose.onNodeWithTag("record-spin").performScrollTo().performClick(); settle()
        assertEquals(0f, told(org.paw.app.DECK_MOTOR).last()[2])
        compose.onNodeWithContentDescription("Close the record").performScrollTo().performClick(); settle()
        assertEquals(1, told(org.paw.app.DECK_OFF).size)
        assertEquals(before, c.song)
    }

    @Test @Config(qualifiers = "w360dp-h756dp-xxhdpi")
    fun drums_sound_small() { drums(BeatsTab.Sound); snap("drums-sound-small") }

    @Test @Config(qualifiers = "w360dp-h756dp-xxhdpi")
    fun drums_pads_small() { drums(BeatsTab.Pads); snap("drums-pads-small") }

    @Test @Config(qualifiers = "+land")
    fun drums_landscape() { drums(BeatsTab.Steps); snap("drums-landscape") }

    @Test @Config(qualifiers = "+land")
    fun drums_sound_landscape() { drums(BeatsTab.Sound); snap("drums-sound-landscape") }

    @Test fun kits_portrait() {
        val c = drums(BeatsTab.Pads)
        val steps = c.song.patterns
        compose.onNodeWithTag("kit").performClick()
        settle()
        compose.onNodeWithTag("kit-boom-bap-1").performClick()
        settle()
        assertEquals("kit/boom-bap-1/00.wav", pad(c, 0).take)
        assertEquals(steps, c.song.patterns)
        snap("kits-portrait")
    }

    @Test fun pad_sounds_portrait() {
        val c = drums(BeatsTab.Sound)
        compose.onNodeWithTag("chip-${pad(c, 1).id}").performClick()
        settle()
        compose.onNodeWithText("Change").performClick()
        settle()
        compose.onNodeWithTag("sound-drill-1-1").performScrollTo().performClick()
        settle()
        assertEquals("kit/drill-1/01.wav", pad(c, 1).take)
        snap("pad-sounds-portrait")
    }
}
