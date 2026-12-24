package org.paw.app.snap

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import org.paw.app.model.TuneScale
import org.paw.app.model.shownEffects
import org.paw.app.model.tune
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeRight
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import org.junit.Test
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.VocalRack
import org.paw.app.ui.InspectorTab
import org.paw.app.ui.SongMode
import org.paw.app.ui.SongPanel
import org.paw.app.ui.SongUi
import org.robolectric.annotation.Config

// The panels that open over the song.

class PanelSnapshots : SnapshotBase() {

    private fun panel(p: SongPanel, mode: SongMode = SongMode.Tracks) = SongUi(mode).apply { open(p) }

    @Test fun inspector_portrait() { songWith(controller(), panel(SongPanel.Inspector(1))); snap("inspector-portrait") }

    @Test @Config(qualifiers = "+land")
    fun inspector_landscape() { songWith(controller(), panel(SongPanel.Inspector(1))); snap("inspector-landscape") }

    @Test fun inspector_fx_portrait() {
        songWith(controller(), panel(SongPanel.Inspector(1, InspectorTab.Fx))); snap("inspector-fx-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun inspector_fx_landscape() {
        songWith(controller(), panel(SongPanel.Inspector(1, InspectorTab.Fx))); snap("inspector-fx-landscape")
    }

    private fun rackScreen(): org.paw.app.SongController {
        val c = controller()
        assertTrue(c.applyVocalRack(2, VocalRack.CleanLead))
        songWith(c, panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        settle()
        return c
    }

    /** The compressor says how far it is turning the voice down right now. */
    @Test fun compressor_at_work_portrait() {
        rackScreen()
        ShadowEngine.readouts = listOf(4.2f, 0f)
        compose.onNodeWithTag("holding-2").performScrollTo()
        settle()
        compose.onAllNodesWithText("-4.2 dB").onFirst().assertExists()
        snap("compressor-portrait")
    }

    @Test fun rack_portrait() { rackScreen(); snap("rack-portrait") }

    /** His own mix: the EQ's Level, the opto's knobs and its two-way switch. */
    @Test fun south_wicked_portrait() {
        val c = rackScreen()
        compose.onNodeWithText("Change").performClick()
        compose.onNodeWithText("South Wicked").performScrollTo().performClick()
        settle()
        ShadowEngine.readouts = listOf(0.4f, 0f)
        compose.onNodeWithText("Squeeze").assertExists()
        compose.onNodeWithText("Limit").performScrollTo().performClick()
        settle()
        assertEquals(1f, c.song.track(2)!!.shownEffects[1].values[2])
        c.undo()
        settle()
        assertEquals(0f, c.song.track(2)!!.shownEffects[1].values[2])
        assertEquals("South Wicked", c.song.track(2)!!.rack!!.name)
        compose.onNodeWithText("Level").performScrollTo()
        compose.onNodeWithText("Limit").performScrollTo()
        settle()
        snap("south-wicked-portrait")
    }

    /** Echo by notes: the slider goes from note to note, and back to ms. */
    @Test fun echo_in_notes_portrait() {
        val c = rackScreen()
        compose.onNodeWithText("Change").performClick()
        compose.onNodeWithText("Cosmic vocals").performScrollTo().performClick()
        settle()
        fun echo() = c.song.track(2)!!.shownEffects.single { it.note != null || it.pluginId == org.paw.app.model.DELAY_ID }
        compose.onNodeWithText("Bounce").performScrollTo()
        compose.onNodeWithText("Counted in").performScrollTo()
        compose.onNodeWithText("1/8").assertExists()
        settle()
        snap("echo-in-notes-portrait")
        compose.onNodeWithText("ms").performClick()
        settle()
        assertEquals(null, echo().note)
        compose.onNodeWithText("Notes").performClick()
        settle()
        assertEquals(org.paw.app.model.NoteLength.Eighth, echo().note)
    }

    @Test fun slow_pan_portrait() {
        rackScreen()
        compose.onNodeWithText("Change").performClick()
        compose.onNodeWithText("Slow pan").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("0.25 Hz").performScrollTo()
        settle()
        snap("slow-pan-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun rack_landscape() { rackScreen(); snap("rack-landscape") }

    @Test fun rack_picker_portrait() {
        rackScreen()
        compose.onNodeWithText("Change").performClick()
        for (r in VocalRack.entries) compose.onNodeWithText(r.title).assertExists()
        compose.onNodeWithText("Slow pan").performScrollTo()
        snap("rack-picker-portrait")
    }

    @Test fun tune_portrait() {
        val c = rackScreen()
        compose.onNodeWithTag("tune-switch").performClick()
        c.setTune(2, c.song.track(2)!!.tune!!.copy(key = 9, scale = TuneScale.Minor))
        org.paw.app.snap.ShadowEngine.readouts = listOf(56.8f, 57f)
        settle()
        compose.onNodeWithText("Key: A minor").performClick()
        snap("tune-portrait")
        compose.onNodeWithContentDescription("Key D#").performClick()
        compose.onNodeWithContentDescription("Key Blues").performClick()
        settle()
        assertEquals(3, c.song.track(2)!!.tune!!.key)
        assertEquals(TuneScale.Blues, c.song.track(2)!!.tune!!.scale)
        compose.onNodeWithText("Key: D# blues").performClick()
        compose.onNodeWithTag("tune-Speed").performScrollTo().performTouchInput {
            down(center); moveBy(androidx.compose.ui.geometry.Offset(viewConfiguration.touchSlop + 2f, 0f))
            repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(width * 0.05f, 0f)) }
            up()
        }
        settle()
        assertTrue("${c.song.track(2)!!.tune}", c.song.track(2)!!.tune!!.speedMs < 6f)
        assertEquals("a slider moves nothing but itself", "D# blues", c.song.track(2)!!.tune!!.keyName)
        snap("tune-hard-portrait")
    }

    /** Depth by finger, Compare, saving and choosing, on the screen itself. */
    @Test fun rack_real_touch() {
        val c = rackScreen()
        compose.onNodeWithTag("rack-Depth").performTouchInput {
            down(center); moveBy(androidx.compose.ui.geometry.Offset(viewConfiguration.touchSlop + 2f, 0f))
            repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(width * 0.03f, 0f)) }
            up()
        }
        settle()
        val depth = c.song.track(2)!!.rack!!.depth
        assertTrue("$depth", depth > 0.75f && depth < 0.85f)
        compose.onNodeWithText("Compare dry").performClick()
        settle()
        assertEquals(2, c.comparing)
        compose.onNodeWithText("Hearing it dry").performClick()
        settle()
        assertEquals(null, c.comparing)
        compose.onNodeWithText("Change").performClick()
        compose.onNodeWithText("Doubles").performScrollTo().performClick()
        settle()
        assertEquals("Doubles", c.song.track(2)!!.rack!!.name)
        compose.onNodeWithTag("rack-card").assertIsDisplayed()
    }

    private fun mastering(open: Boolean = true): org.paw.app.SongController {
        val c = controller()  // which starts the engine's stand-in afresh
        ShadowEngine.mixdownError = ""
        ShadowEngine.mixLufs = -21.4
        ShadowEngine.takeFrames["master-bus.wav"] = 60L * 48_000
        if (open) {
            songWith(c, SongUi().apply { masteringOpen = true })
            compose.waitUntil(8_000) { compose.onAllNodesWithText("Apply").fetchSemanticsNodes().isNotEmpty() }
            settle()
        }
        return c
    }

    @Test fun mastering_real_touch_from_master_fx() {
        val c = mastering(open = false)
        val original = c.song.master
        songWith(c, panel(SongPanel.Inspector(MASTER_TRACK_ID, InspectorTab.Fx)))
        compose.onNodeWithText("Mastering").performTouchInput { click() }
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Apply").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Tape").performScrollTo().performTouchInput { click() }
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Apply").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(original, c.song.master)
        settle()
        snap("mastering-portrait")
        compose.onNodeWithText("Apply").performTouchInput { click() }
        settle()
        assertEquals(org.paw.app.model.MasterStyle.Tape, c.song.master.mastering!!.style)
        compose.onNodeWithText("Apply").assertDoesNotExist()
    }

    /** The intensity, the three bands and a song to match. */
    @Test fun mastering_eq_and_reference_portrait() {
        val c = mastering()
        compose.onNodeWithTag("master-intensity").performTouchInput { swipeRight(startX = width * 0.5f, endX = width * 0.75f) }
        settle()
        compose.onNodeWithText("70").assertExists()
        compose.onNodeWithText("EQ").performScrollTo().performClick()
        settle()
        compose.onNodeWithTag("master-Highs").performScrollTo().performTouchInput { swipeRight(startX = width * 0.5f, endX = width * 0.8f) }
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Apply").fetchSemanticsNodes().isNotEmpty() }
        settle()
        snap("mastering-eq-portrait")
        compose.onNodeWithText("Apply").performClick()
        settle()
        val m = c.song.master.mastering!!
        assertEquals(7, m.step)
        assertTrue("${m.high}", m.high in 2f..5f)
    }

    @Test @Config(qualifiers = "+land")
    fun mastering_landscape() {
        mastering()
        compose.onNodeWithText("Balanced").assertExists()
        snap("mastering-landscape")
    }

    @Test fun mix_mastered_portrait() {
        val c = mastering(open = false)
        songWith(c, SongUi(SongMode.Mix).apply { masteringOpen = true })
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Apply").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Apply").performClick()
        settle()
        compose.onNodeWithText("Balanced · 50").assertIsDisplayed()
        compose.onNodeWithText("FX ${org.paw.app.model.Mastering.UNITS}").assertDoesNotExist()
        snap("mix-mastered-portrait")
        compose.onNodeWithText("On").performClick()
        settle()
        assertEquals(false, c.song.master.mastering!!.on)
    }

    @Test fun inspector_fx_empty_portrait() {
        songWith(controller(), panel(SongPanel.Inspector(3, InspectorTab.Fx))); snap("inspector-fx-empty-portrait")
    }

    @Test fun inspector_fx_picker_portrait() {
        songWith(controller(), panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        compose.onNodeWithText("+ Add effect").performScrollTo().performClick()
        settle()
        snap("inspector-fx-picker-portrait")
    }

    /** The list by kind, by a word and by star; a tap puts it in the chain. */
    @Test fun effects_browser_portrait() {
        val c = controller()
        songWith(c, panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        compose.onNodeWithText("+ Add effect").performScrollTo().performClick()
        settle()
        compose.onAllNodesWithText("Starred").onFirst().performClick()
        settle()
        compose.onNodeWithText("De-esser").assertExists()
        compose.onNodeWithText("Drive").assertDoesNotExist()
        compose.onNodeWithText("All").performClick()
        settle()
        compose.onNodeWithContentDescription("Star Plate reverb").performScrollTo().performClick()
        settle()
        assertTrue("builtin:paw_plate" in c.starredEffects)
        compose.onAllNodesWithText("Grit").onFirst().performScrollTo().performClick()
        settle()
        compose.onNodeWithText("Crusher").assertExists()
        compose.onNodeWithText("Plate reverb").assertDoesNotExist()
        snap("effects-kind-portrait")
        compose.onNodeWithText("Grit").performClick()
        compose.onNodeWithTag("effect-search").performTextInput("echo")
        settle()
        compose.onNodeWithText("Delay").assertExists()
        snap("effects-search-portrait")
        compose.onNodeWithText("Delay").performClick()
        settle()
        assertEquals(org.paw.app.model.DELAY_ID, c.song.track(2)!!.shownEffects.last().pluginId)
        compose.onNodeWithText("+ Add effect").assertExists()
    }

    @Test @Config(qualifiers = "+land")
    fun effects_browser_landscape() {
        songWith(controller(), panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        compose.onNodeWithText("+ Add effect").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("One knob").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("Brighter").assertIsDisplayed()
        snap("effects-browser-landscape")
    }

    private fun effectScreen(vararg which: org.paw.app.model.LibraryEffect): org.paw.app.SongController {
        val c = controller()
        songWith(c, panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        settle()
        c.song.track(2)!!.shownEffects.indices.forEach { _ -> c.removeEffect(2, 0) }
        for (e in which) c.addEffect(2, c.plugin(e.id)!!)
        settle()
        return c
    }

    @Test fun picture_eq_portrait() {
        val c = effectScreen(org.paw.app.model.LibraryEffect.PictureEq)
        ShadowEngine.scopeOn = true
        c.setEffectValue(2, 0, 4, -5f)
        c.setEffectValue(2, 0, 13, 4f)
        settle()
        compose.onNodeWithTag("picture-eq").performScrollTo()
        // The point at 1 kHz, up and to the right.
        val before = c.song.track(2)!!.shownEffects[0].values
        compose.onNodeWithTag("picture-eq").performTouchInput {
            val x = width * (kotlin.math.ln(1000f / 20f) / kotlin.math.ln(1000f)); val y = height / 2f
            down(androidx.compose.ui.geometry.Offset(x, y))
            repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(width * 0.02f, -height * 0.02f)) }
            up()
        }
        settle()
        val after = c.song.track(2)!!.shownEffects[0].values
        assertEquals(1000f * Math.pow(1000.0, 0.16).toFloat(), after[6], 60f)
        assertEquals(5.8f, after[7], 0.4f)
        assertEquals(before.filterIndexed { i, _ -> i != 6 && i != 7 }, after.filterIndexed { i, _ -> i != 6 && i != 7 })
        repeat(20) { compose.mainClock.advanceTimeBy(50) }
        compose.onNodeWithText("Remove").performScrollTo()
        snap("picture-eq-portrait")
        c.undo()
        assertEquals("one drag is one step back", before, c.song.track(2)!!.shownEffects[0].values)
    }

    @Test fun one_knob_and_harmony_portrait() {
        val c = effectScreen(org.paw.app.model.LibraryEffect.Brighter, org.paw.app.model.LibraryEffect.Harmony)
        compose.onNodeWithText("3rd up").assertExists()
        compose.onNodeWithText("Major").assertExists()
        compose.onNodeWithTag("one-knob-0").performScrollTo().performTouchInput { swipeRight(startX = width * 0.5f, endX = width * 0.7f) }
        settle()
        assertTrue(c.song.track(2)!!.shownEffects[0].values[0] > 55f)
        compose.onNodeWithText("Second voice").performScrollTo()
        snap("harmony-portrait")
    }

    @Test fun amp_and_gater_portrait() {
        val c = effectScreen(org.paw.app.model.LibraryEffect.Amp, org.paw.app.model.LibraryEffect.Gater)
        compose.onNodeWithText("Phone").performScrollTo().performClick()
        settle()
        assertEquals(3f, c.song.track(2)!!.shownEffects[0].values[4])
        compose.onNodeWithText("1/16").assertExists()
        compose.onNodeWithText("Counted in").performScrollTo()
        snap("amp-gater-portrait")
    }

    @Test fun inspector_input_focus_portrait() {
        songWith(crowdedController(app), panel(SongPanel.Inspector(3, focusInput = true)))
        snap("inspector-input-focus-portrait")
    }

    @Test fun inspector_mic_portrait() { songWith(controller(), panel(SongPanel.Inspector(4))); snap("inspector-mic-portrait") }

    @Test fun inspector_beat_portrait() { songWith(controller(), panel(SongPanel.Inspector(5))); snap("inspector-beat-portrait") }

    @Test fun inspector_master_portrait() {
        songWith(controller(), panel(SongPanel.Inspector(MASTER_TRACK_ID))); snap("inspector-master-portrait")
    }

    @Test fun inspector_crowded_portrait() {
        songWith(crowdedController(app), panel(SongPanel.Inspector(1))); snap("inspector-crowded-portrait")
    }

    @Test fun takes_portrait() {
        val c = controller(); c.selectedTrack = 2
        // A placed take has an original time to go back to.
        c.addTakeToTrack(2, "audio/take_20260805-143950_t2.wav", 20L * c.song.sampleRate)
        songWith(c, panel(SongPanel.Takes)); snap("takes-portrait")
    }

    /** The ▾ on a row lists every audio track to add the take to. */
    @Test fun takes_chooser_portrait() {
        songWith(controller(), panel(SongPanel.Takes))
        compose.onAllNodesWithText("▾")[0].performClick()
        snap("takes-chooser-portrait")
    }

    /** Two tracks with one name keep separate groups. */
    @Test fun takes_same_names_portrait() {
        val c = controller()
        c.renameTrack(2, "Guitar")
        c.message = null
        songWith(c, panel(SongPanel.Takes)); snap("takes-same-names-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun takes_landscape() { songWith(controller(), panel(SongPanel.Takes)); snap("takes-landscape") }

    private fun assertImportTouchOpensPicker() {
        songWith(emptyController(app), panel(SongPanel.Takes))
        compose.onNodeWithText("Import").performTouchInput { click() }
        val launched = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, launched.intent.action)
        assertEquals("*/*", launched.intent.type)
        assertTrue(launched.intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
    }

    @Test fun takes_import_touch_portrait() = assertImportTouchOpensPicker()

    @Test @Config(qualifiers = "+land")
    fun takes_import_touch_landscape() = assertImportTouchOpensPicker()

    private fun verifyLyricsWorkspace() {
        val c = emptyController(app)
        c.setLyrics("")
        songWith(c)
        compose.onNodeWithTag("lyrics-tab").performTouchInput { click() }
        compose.onNodeWithTag("lyrics-reader").assertIsDisplayed()
        compose.onNodeWithTag("record").assertIsDisplayed()
        compose.onNodeWithTag("lyrics-edit-toggle").performTouchInput { click() }
        compose.onNodeWithTag("lyrics-editor").performTextInput("Read while recording")
        compose.onNodeWithTag("lyrics-edit-toggle").performTouchInput { click() }
        compose.onNodeWithText("Read while recording").assertIsDisplayed()
        compose.onNodeWithTag("record").assertIsDisplayed()
        assertEquals("Read while recording", c.song.lyrics)
    }

    @Test fun record_from_lyrics_uses_selected_track() {
        val c = emptyController(app)
        c.selectedTrack = 1
        songWith(c, panel(SongPanel.Lyrics))
        compose.onNodeWithTag("record").performTouchInput { click() }
        assertEquals(setOf(1), ShadowEngine.recordRequests.single())
        compose.onNodeWithTag("lyrics-reader").assertIsDisplayed()
    }

    @Test fun lyrics_workspace_portrait() = verifyLyricsWorkspace()

    @Test @Config(qualifiers = "+land")
    fun lyrics_workspace_landscape() = verifyLyricsWorkspace()

    @Test fun takes_empty_portrait() { songWith(emptyController(app), panel(SongPanel.Takes)); snap("takes-empty-portrait") }

    @Test fun setup_portrait() { songWith(controller(), panel(SongPanel.Setup)); snap("setup-portrait") }

    @Test fun lyrics_portrait() {
        val c = controller()
        c.setLyrics("First line of the verse\nand the second after it\n\nthen the hook")
        songWith(c, panel(SongPanel.Lyrics)); snap("lyrics-portrait")
    }

    @Test fun tempo_portrait() { songWith(controller(), panel(SongPanel.Tempo)); snap("tempo-portrait") }

    @Test fun tempo_click_on_portrait() {
        val c = controller()
        c.setClick(true)
        c.setMeter(7, 8)
        songWith(c, panel(SongPanel.Tempo)); snap("tempo-click-on-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun tempo_landscape() { songWith(controller(), panel(SongPanel.Tempo)); snap("tempo-landscape") }

    @Test fun io_portrait() { songWith(controller(), panel(SongPanel.Io)); snap("io-portrait") }

    @Test fun io_bluetooth_portrait() {
        val c = controller()
        c.setOutputRoute("bt:WH-1000XM4")
        c.openStreams(7, 9, org.paw.app.model.InputDevice.Usb("M-Track Duo"), "bt:WH-1000XM4")
        songWith(c, panel(SongPanel.Io)); snap("io-bluetooth-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun io_landscape() { songWith(controller(), panel(SongPanel.Io)); snap("io-landscape") }

    @Test fun sample_to_kit_portrait() {
        val c = controller(); c.selectedClip = 1 to 1
        songWith(c, panel(SongPanel.SampleToKit(1, 1))); snap("sample-to-kit-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun sample_to_kit_landscape() {
        val c = controller(); c.selectedClip = 2 to 3
        songWith(c, panel(SongPanel.SampleToKit(2, 3))); snap("sample-to-kit-landscape")
    }

    @Test fun meter_portrait() { songWith(controller(), panel(SongPanel.Meter(1), SongMode.Beats)); snap("meter-portrait") }
}
