package org.paw.app.snap

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithContentDescription
import org.paw.app.model.TuneScale
import org.paw.app.model.shownEffects
import org.paw.app.model.tune
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import org.junit.Test
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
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

    /** Turns a knob by so much of a finger's way, to the right for more. */
    private fun turn(tag: String, by: Float) {
        val knob = compose.onNodeWithTag(tag)
        runCatching { knob.performScrollTo() }  // some stand where nothing scrolls
        knob.performTouchInput {
            down(center); moveBy(Offset(viewConfiguration.touchSlop + 2f, 0f))
            repeat(10) { moveBy(Offset(by.dp.toPx() / 10, 0f)) }
            up()
        }
        settle()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        settle()
    }

    private fun preset(name: String) {
        compose.onNodeWithText(name).performScrollTo().performClick()
        settle()
    }

    private fun rackScreen(): org.paw.app.SongController {
        val c = controller()
        c.selectedTrack = 2
        assertTrue(c.applyVocalRack(2, VocalRack.CleanLead))
        songWith(c, panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        settle()
        return c
    }

    /** The compressor says how far it is turning the voice down right now. */
    @Test fun compressor_at_work_portrait() {
        rackScreen()
        ShadowEngine.readouts = listOf(4.2f, 0f)
        tap("tile-2")
        compose.onNodeWithTag("holding-2").assertIsDisplayed()
        compose.onAllNodesWithText("-4.2 dB").onFirst().assertExists()
        snap("compressor-portrait")
    }

    @Test fun rack_portrait() { rackScreen(); snap("rack-portrait") }

    /** His own mix: the EQ's faders and Level, the opto's knobs and its two-way switch. */
    @Test fun south_wicked_portrait() {
        val c = rackScreen()
        preset("South Wicked")
        ShadowEngine.readouts = listOf(0.4f, 0f)
        tap("tile-1")
        compose.onNodeWithText("Squeeze").assertExists()
        compose.onNodeWithText("Limit").performScrollTo().performClick()
        settle()
        assertEquals(1f, c.song.track(2)!!.shownEffects[1].values[2])
        c.undo()
        settle()
        assertEquals(0f, c.song.track(2)!!.shownEffects[1].values[2])
        assertEquals("South Wicked", c.song.track(2)!!.rack!!.name)
        snap("opto-portrait")
        tap("tile-0")
        compose.onNodeWithText("Level").assertExists()
        snap("south-wicked-portrait")
    }

    /** Echo by notes: the knob goes from note to note, and back to ms. */
    @Test fun echo_in_notes_portrait() {
        val c = rackScreen()
        preset("Cosmic vocals")
        fun at() = c.song.track(2)!!.shownEffects.indexOfFirst { it.pluginId == org.paw.app.model.DELAY_ID }
        fun echo() = c.song.track(2)!!.shownEffects[at()]
        tap("tile-${at()}")
        compose.onNodeWithText("Bounce").assertExists()
        compose.onNodeWithText("1/8").assertExists()
        snap("echo-in-notes-portrait")
        turn("knob-${at()}-0", 200f / 9)
        assertEquals("one place further", org.paw.app.model.NoteLength.QuarterTriplet, echo().note)
        c.undo()
        settle()
        compose.onNodeWithText("ms").performScrollTo().performClick()
        settle()
        assertEquals(null, echo().note)
        compose.onNodeWithText("Notes").performClick()
        settle()
        assertEquals(org.paw.app.model.NoteLength.Eighth, echo().note)
    }

    @Test fun slow_pan_portrait() {
        val c = rackScreen()
        preset("Slow pan")
        tap("tile-${c.song.track(2)!!.shownEffects.indexOfFirst { it.pluginId == org.paw.app.model.TREMOLO_ID }}")
        compose.onNodeWithText("0.25 Hz").assertExists()
        snap("slow-pan-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun rack_landscape() { rackScreen(); snap("rack-landscape") }

    @Test fun rack_picker_portrait() {
        rackScreen()
        compose.onNodeWithContentDescription("All presets").performClick()
        for (r in VocalRack.entries) compose.onAllNodesWithText(r.title).onFirst().assertExists()
        snap("rack-picker-portrait")
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        compose.onNodeWithTag("rack-card").assertIsDisplayed()
    }

    /** Typed, understood out loud, made, renamed and saved like any other preset. */
    @Test fun say_the_sound_portrait() {
        val c = rackScreen()
        val before = c.song.track(2)!!
        compose.onNodeWithTag("say-the-sound").performClick()
        settle()
        snap("say-empty-portrait")
        compose.onNodeWithTag("say-words").performTextReplacement("cut 300 Hz by 3 dB, compressor 4:1, a little reverb, like Drake")
        settle()
        assertEquals(listOf("Cut 300 Hz by 3 dB", "Compressor: 4:1", "Reverb: a little"), compose.onAllNodesWithTag("say-heard").fetchSemanticsNodes().map { n -> n.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") { it.text } })
        compose.onNodeWithText("Not understood: drake").assertExists()
        snap("say-numbers-portrait")
        compose.onNodeWithTag("say-make").performScrollTo().performClick()
        settle()
        val made = c.song.track(2)!!
        assertEquals("EQ, compressor and reverb", made.rack!!.name)
        assertEquals(listOf("builtin:paw_picture_eq", "builtin:paw_comp", "builtin:paw_reverb"), made.shownEffects.map { it.pluginId })
        assertEquals(listOf(300f, -3f), made.shownEffects[0].values.slice(3..4))
        assertEquals(4f, made.shownEffects[1].values[1])
        snap("say-made-portrait")
        // Another mood from the same place; undo is one step each.
        compose.onNodeWithText("Change the words").performScrollTo().performClick()
        settle()
        compose.onNodeWithTag("say-words").performTextReplacement("dark and wide, louder")
        settle()
        snap("say-mood-portrait")
        compose.onNodeWithTag("say-make").performScrollTo().performClick()
        settle()
        val mood = c.song.track(2)!!
        assertEquals("Dark and wide", mood.rack!!.name)
        assertEquals("3 dB at the fader", made.gain * 1.4125f, mood.gain, 0.001f)
        c.undo()
        assertEquals(made, c.song.track(2)!!)
        c.redo()
        compose.onNodeWithText("Save as mine").performScrollTo().performClick()
        settle()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        settle() // This song has nowhere to keep it; RealSessionTest and SaySoundTest see to that.
        compose.onNodeWithText("Save as mine").assertExists()
        c.undo(); c.undo()
        assertEquals(before.effects, c.song.track(2)!!.effects)
        assertEquals(before.gain, c.song.track(2)!!.gain, 0.0001f)
    }

    @Test fun tune_portrait() {
        val c = rackScreen()
        compose.onNodeWithContentDescription("Tune").performClick()
        settle()
        compose.onNodeWithTag("tune-switch").performClick()
        c.setTune(2, c.song.track(2)!!.tune!!.copy(key = 9, scale = TuneScale.Minor))
        org.paw.app.snap.ShadowEngine.readouts = listOf(56.8f, 57f)
        settle()
        snap("tune-portrait")
        compose.onNodeWithText("Key: A minor").performClick()
        compose.onNodeWithContentDescription("Key D#").performClick()
        compose.onNodeWithContentDescription("Key Blues").performClick()
        settle()
        assertEquals(3, c.song.track(2)!!.tune!!.key)
        assertEquals(TuneScale.Blues, c.song.track(2)!!.tune!!.scale)
        snap("tune-keys-portrait")
        compose.onNodeWithText("Key: D# blues").performClick()
        compose.onNodeWithContentDescription("Feel Tight").performScrollTo().performClick()
        settle()
        assertEquals(18f, c.song.track(2)!!.tune!!.speedMs, 0.5f)
        turn("tune-Speed", 140f)
        assertTrue("${c.song.track(2)!!.tune}", c.song.track(2)!!.tune!!.speedMs < 6f)
        assertEquals("a knob moves nothing but itself", "D# blues", c.song.track(2)!!.tune!!.keyName)
    }

    /** A style is one tap, opens into its knobs, and plain tuning takes it off again. */
    @Test fun tune_styles_portrait() {
        val c = rackScreen()
        compose.onNodeWithContentDescription("Tune").performClick()
        settle()
        compose.onNodeWithTag("tune-switch").performClick()
        c.setTune(2, c.song.track(2)!!.tune!!.copy(key = 9, scale = TuneScale.Minor))
        settle()
        val plain = c.song.track(2)!!
        compose.onNodeWithContentDescription("Style Choir").performScrollTo().performClick()
        settle()
        fun pick() = c.song.track(2)!!.tuneStyle!!
        assertEquals(org.paw.app.model.TuneStyle.Choir, pick().style)
        assertEquals("the rack is none of it", plain.rack, c.song.track(2)!!.rack)
        snap("tune-style-portrait")
        compose.onNodeWithTag("tune-Voices").performScrollTo()
        turn("tune-Voices", 60f)
        assertTrue("${pick()}", pick().voices > 0.55f && pick().colour == 1f)
        turn("tune-Colour", -60f)
        assertTrue("${pick()}", pick().voices > 0.55f && pick().colour < 0.95f)
        snap("tune-style-knobs-portrait")
        c.undo(); c.undo()
        assertEquals("each turn is one step", org.paw.app.model.StylePick(org.paw.app.model.TuneStyle.Choir), pick())
        compose.onNodeWithContentDescription("Feel Hard").performScrollTo().performClick()
        settle()
        assertEquals(null, c.song.track(2)!!.tuneStyle)
        assertEquals(plain.shownEffects, c.song.track(2)!!.shownEffects)
    }

    /** Depth by finger, Compare, saving and choosing, on the screen itself. */
    @Test fun rack_real_touch() {
        val c = rackScreen()
        turn("rack-Depth", 60f)
        val depth = c.song.track(2)!!.rack!!.depth
        assertEquals(0.8f, depth, 0.02f)
        compose.onNodeWithTag("rack-Depth").performTouchInput { doubleClick() }
        settle()
        assertEquals("a double tap puts it back", 0.5f, c.song.track(2)!!.rack!!.depth)
        c.undo()
        settle()
        assertEquals("one turn is one step", depth, c.song.track(2)!!.rack!!.depth)
        compose.onNodeWithText("Compare dry").performClick()
        settle()
        assertEquals(2, c.comparing)
        compose.onNodeWithText("Hearing it dry").performClick()
        settle()
        assertEquals(null, c.comparing)
        preset("Doubles")
        assertEquals("Doubles", c.song.track(2)!!.rack!!.name)
        compose.onNodeWithTag("rack-card").assertIsDisplayed()
    }

    /** The number of a knob is typed. Its window is opened in TypingOnPhoneTest. */
    @Test fun a_knob_takes_a_typed_value() {
        val did = ArrayList<String>()
        content {
            androidx.compose.foundation.layout.Column {
                org.paw.app.ui.TypeCard("Pan", "L20", org.paw.app.ui.TypedPan, 0.4f, { did += "start" }, { did += "%.2f".format(it) }, { did += "commit" }, { did += "close" })
            }
        }
        settle()
        snap("type-a-value")
        compose.onNodeWithTag("typed").performTextReplacement("lots")
        compose.onNodeWithText("Set").assertIsNotEnabled()
        compose.onNodeWithText("Type a number").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("close"), did)
        compose.onNodeWithTag("typed").performTextReplacement("50")
        compose.onNodeWithTag("typed-sign").performClick()
        compose.onNodeWithText("R50").assertIsDisplayed()
        compose.onNodeWithText("Set").performClick()
        assertEquals("the way of one turn", listOf("close", "close", "start", "0.75", "commit"), did)
        // Where it stands already is no step.
        did.clear()
        compose.onNodeWithTag("typed").performTextReplacement("L20")
        compose.onNodeWithText("Set").performClick()
        assertEquals(listOf("close"), did)
    }

    /** A big knob is turned by its rim like a real one, a quarter round. */
    @Test fun the_rim_of_a_big_knob_turns() {
        val c = effectScreen(org.paw.app.model.LibraryEffect.Brighter)
        tap("tile-0")
        compose.onNodeWithTag("one-knob-0").performTouchInput {
            fun at(deg: Double) = center + Offset((width * 0.42 * kotlin.math.cos(Math.toRadians(deg))).toFloat(), (width * 0.42 * kotlin.math.sin(Math.toRadians(deg))).toFloat())
            down(at(180.0))
            for (d in 5..95 step 5) moveTo(at(180.0 + d))
            up()
        }
        settle()
        // 95 degrees less what it takes to tell a turn from a tap.
        val v = c.song.track(2)!!.shownEffects[0].values[0]
        assertTrue("$v", v in 50f + 60f / 2.7f..50f + 95f / 2.7f)
        assertTrue(c.canUndo)
        c.undo()
        assertEquals(50f, c.song.track(2)!!.shownEffects[0].values[0])
    }

    /** One fader up, then a curve drawn across all of them; each is one step. */
    @Test fun graphic_eq_faders() {
        val c = effectScreen(org.paw.app.model.LibraryEffect.GraphicEq)
        tap("tile-0")
        fun bands() = c.song.track(2)!!.shownEffects[0].values.take(8)
        compose.onNodeWithTag("bands-0").performTouchInput {
            down(Offset(width * (2.5f / 8), height * 0.45f)); moveBy(Offset(0f, -viewConfiguration.touchSlop - 2f))
            repeat(10) { moveBy(Offset(0f, -height * 0.02f)) }
            up()
        }
        settle()
        assertTrue("${bands()}", bands()[2] in 5f..10f && bands().filterIndexed { i, _ -> i != 2 }.all { it == 0f })
        val one = bands()
        compose.onNodeWithTag("bands-0").performTouchInput {
            down(Offset(width * 0.02f, height * 0.7f))
            repeat(48) { moveBy(Offset(width * 0.02f, -height * 0.012f)) }
            up()
        }
        settle()
        assertTrue("${bands()}", bands().zipWithNext().all { (a, b) -> b > a } && bands().first() < -5f && bands().last() > 5f)
        snap("graphic-eq-portrait")
        c.undo()
        assertEquals(one, bands())
        c.undo()
        assertTrue(bands().all { it == 0f })
    }

    /** The sheet over the timeline: up, down and away, along to another
     *  track, and closed by the button that opened it. */
    @Test fun the_sheet_moves() {
        val c = controller()
        c.selectedTrack = 2
        val ui = SongUi()
        songWith(c, ui)
        compose.onNodeWithContentDescription("Effects").performClick()
        settle()
        assertEquals(SongPanel.Inspector(2, InspectorTab.Fx), ui.panel)
        compose.onNodeWithTag("track-2").assertIsDisplayed()
        fun pull(dy: Float) {
            compose.onNodeWithTag("sheet-handle").performTouchInput {
                down(center); moveBy(Offset(0f, kotlin.math.sign(dy) * (viewConfiguration.touchSlop + 2f)))
                repeat(12) { moveBy(Offset(0f, dy.dp.toPx() / 12)) }
                up()
            }
            settle()
        }
        pull(-160f)
        assertTrue(ui.sheetTall)
        snap("sheet-tall-portrait")
        pull(150f)
        assertTrue(!ui.sheetTall && ui.panel != null)
        compose.onNodeWithTag("track-2").assertIsDisplayed()
        // Another track, from outside: the sheet goes along.
        compose.runOnUiThread { c.selectedTrack = 5 }
        settle()
        assertEquals(5, (ui.panel as SongPanel.Inspector).trackId)
        compose.runOnUiThread { c.selectedTrack = 2 }
        settle()
        compose.onNodeWithContentDescription("Effects").performClick()
        settle()
        assertEquals(null, ui.panel)
        compose.onNodeWithContentDescription("Tune").performClick()
        settle()
        pull(300f)
        assertEquals(null, ui.panel)
    }

    /** Every effect's card, to look at; none may lose a control. */
    @Test @Config(qualifiers = "w360dp-h2200dp-xhdpi")
    fun every_card() {
        val c = effectScreen()
        for (e in org.paw.app.model.LibraryEffect.entries) {
            compose.runOnUiThread { c.addEffect(2, c.plugin(e.id)!!) }
            settle()
            compose.onNodeWithTag("tile-0").performClick()
            settle()
            val ports = c.plugin(e.id)!!.ports.size
            val shown = (0 until ports).count { compose.onAllNodesWithTag("knob-0-$it").fetchSemanticsNodes().isNotEmpty() }
            if (e.kind == org.paw.app.model.EffectKind.OneKnob) compose.onNodeWithTag("one-knob-0").assertExists()
            else assertTrue("${e.title}: $shown of $ports", shown >= 1)
            compose.onNodeWithTag("effect-card").captureRoboImage("snapshots/card-%02d.png".format(e.ordinal))
            compose.runOnUiThread { c.removeEffect(2, 0) }
            settle()
        }
    }

    /** A smaller phone, with three buttons along its bottom. */
    @Test @Config(qualifiers = "w360dp-h756dp-xxhdpi")
    fun small_phone_portrait() {
        rackScreen()
        ShadowEngine.readouts = listOf(4.2f, 0f)
        snap("small-rack-portrait")
        tap("tile-2")
        snap("small-compressor-portrait")
        compose.onNodeWithContentDescription("Tune").performClick()
        settle()
        compose.onNodeWithTag("tune-switch").performClick()
        snap("small-tune-portrait")
        compose.onNodeWithContentDescription("Track").performClick()
        snap("small-track-portrait")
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
        turn("master-intensity", 40f)
        compose.onNodeWithText("70").assertExists()
        compose.onNodeWithText("EQ").performScrollTo().performClick()
        settle()
        turn("master-Highs", 60f)
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Apply").fetchSemanticsNodes().isNotEmpty() }
        settle()
        snap("mastering-eq-portrait")
        compose.onNodeWithText("Apply").performClick()
        settle()
        val m = c.song.master.mastering!!
        assertEquals(7, m.step)
        assertTrue("${m.high}", m.high in 2f..5f)
    }

    private fun mixing(tapped: Boolean = true): org.paw.app.SongController {
        val c = unmixedController(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        songWith(c, SongUi(SongMode.Mix).apply { mixingOpen = !tapped })
        if (tapped) compose.onNodeWithTag("mix-for-me").performClick()
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Keep it").fetchSemanticsNodes().isNotEmpty() }
        settle()
        return c
    }

    /** What it did stands there line by line, is taken back one by one, and is one step to undo. */
    @Test fun mix_for_me_portrait() {
        val c = mixing()
        val was = c.song
        snap("mix-for-me-portrait")
        compose.onNodeWithTag("mix-move-4-Level").performScrollTo()
        snap("mix-for-me-more-portrait")
        compose.onNodeWithTag("mix-move-5-Pan").performScrollTo().performTouchInput { click(centerRight - Offset(30f, 0f)) }
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Keep it").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("mix-role-3").performScrollTo().performClick()
        settle()
        snap("mix-for-me-role-portrait")
        compose.onNodeWithText("Leave it").performScrollTo().performClick()
        compose.waitUntil(8_000) { compose.onAllNodesWithText("Keep it").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Before").performClick()
        settle()
        compose.onNodeWithText("Your song as it was, as loud as the new mix").assertExists()
        assertEquals("nothing is on the song yet", was, c.song)
        compose.onNodeWithText("Keep it").performClick()
        settle()
        compose.onNodeWithText("Keep it").assertDoesNotExist()
        val now = c.song
        assertEquals("Clean lead", now.track(2)!!.rack!!.name)
        assertEquals("a pan taken back", 0f, now.track(5)!!.pan)
        assertEquals("a track left alone", was.track(3), now.track(3))
        assertTrue("${now.tracks.map { it.gain }}", now.track(1)!!.gain < 0.9f && now.track(2)!!.gain > 1.3f)
        c.undo()
        assertEquals(was.tracks, c.song.tracks)
    }

    /** A beat in its parts: each is known, goes to its place, and does what was asked for in words. */
    @Test fun mix_for_me_stems_portrait() {
        val c = stemsController(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        songWith(c, SongUi(SongMode.Mix).apply { mixingOpen = true })
        fun waitFor(text: String) { compose.waitUntil(8_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() } }
        fun heard() { waitFor("Keep it"); settle() }
        heard()
        snap("mix-for-me-stems-portrait")
        for (role in listOf("Kick", "Snare", "Hats", "Bass", "Lead")) compose.onNodeWithText(role).assertExists()
        assertEquals("told by its sound", 2, compose.onAllNodesWithText("Melody").fetchSemanticsNodes().size)
        compose.onNodeWithText("Softer hats").performScrollTo()
        settle()
        compose.onNodeWithText("Softer hats").performClick()
        waitFor("Hats down 3 dB")
        heard()
        compose.onNodeWithTag("mix-words").performTextReplacement("voice up, more reverb, make it sparkle, less strings")
        waitFor("Not understood: make it sparkle")
        heard()
        snap("mix-for-me-words-portrait")
        compose.onNodeWithTag("mix-role-6").performScrollTo().performClick()
        settle()
        snap("mix-for-me-parts-portrait")
        compose.onNodeWithTag("mix-role-6").performClick()
        compose.onNodeWithText("Keep it").performClick()
        settle()
        val now = c.song
        assertEquals(org.paw.app.model.MixRole.Melody, now.track(6)!!.part)
        assertTrue("no effects for a singer on a hat", now.track(3)!!.effects.isEmpty())
        assertTrue("${now.tracks.map { it.gain }}", now.track(3)!!.gain < 0.6f && now.track(7)!!.rack != null)
        assertTrue("the melodies apart", now.track(5)!!.pan * now.track(6)!!.pan < 0f)
        c.undo()
        assertEquals(null, c.song.track(6)!!.part)
    }

    @Test @Config(qualifiers = "+land")
    fun mix_for_me_landscape() { mixing(tapped = false); snap("mix-for-me-landscape") }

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
        compose.onNodeWithTag("mix-mastering").performClick()
        settle()
        assertEquals(false, c.song.master.mastering!!.on)
    }

    @Test fun inspector_fx_empty_portrait() {
        songWith(controller(), panel(SongPanel.Inspector(3, InspectorTab.Fx))); snap("inspector-fx-empty-portrait")
    }

    @Test fun inspector_fx_picker_portrait() {
        songWith(controller(), panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        compose.onNodeWithTag("add-effect").performScrollTo().performClick()
        settle()
        snap("inspector-fx-picker-portrait")
    }

    /** The list by kind, by a word and by star; a tap puts it in the chain. */
    @Test fun effects_browser_portrait() {
        val c = controller()
        songWith(c, panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        compose.onNodeWithTag("add-effect").performScrollTo().performClick()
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
        compose.onNodeWithTag("effect-card").assertExists()
    }

    @Test @Config(qualifiers = "+land")
    fun effects_browser_landscape() {
        songWith(controller(), panel(SongPanel.Inspector(2, InspectorTab.Fx)))
        compose.onNodeWithTag("add-effect").performScrollTo().performClick()
        settle()
        compose.onAllNodesWithText("One knob").onFirst().performScrollTo().performClick()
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
        tap("tile-0")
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
        snap("picture-eq-portrait")
        c.undo()
        assertEquals("one drag is one step back", before, c.song.track(2)!!.shownEffects[0].values)
    }

    @Test fun one_knob_and_harmony_portrait() {
        val c = effectScreen(org.paw.app.model.LibraryEffect.Brighter, org.paw.app.model.LibraryEffect.Harmony)
        tap("tile-0")
        turn("one-knob-0", 30f)
        assertEquals(65f, c.song.track(2)!!.shownEffects[0].values[0], 1f)
        snap("one-knob-portrait")
        tap("tile-1")
        compose.onNodeWithText("3rd up").assertExists()
        compose.onNodeWithText("Major").assertExists()
        snap("harmony-portrait")
        // Off, moved and gone again.
        compose.onNodeWithTag("effect-switch-1").performClick()
        settle()
        assertTrue(c.song.track(2)!!.shownEffects[1].bypass)
        compose.onNodeWithContentDescription("Move earlier").performScrollTo().performClick()
        settle()
        assertEquals(org.paw.app.model.HARMONY_ID, c.song.track(2)!!.shownEffects[0].pluginId)
        compose.onNodeWithText("Remove").performScrollTo().performClick()
        settle()
        assertEquals(1, c.song.track(2)!!.shownEffects.size)
    }

    @Test fun amp_and_gater_portrait() {
        val c = effectScreen(org.paw.app.model.LibraryEffect.Amp, org.paw.app.model.LibraryEffect.Gater)
        tap("tile-0")
        compose.onNodeWithText("Phone").performScrollTo().performClick()
        settle()
        assertEquals(3f, c.song.track(2)!!.shownEffects[0].values[4])
        snap("amp-portrait")
        tap("tile-1")
        compose.onNodeWithText("1/16").assertExists()
        snap("gater-portrait")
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
        // With no words yet it is a page to write on, with Record where it always is.
        compose.onNodeWithTag("lyrics-editor").assertIsDisplayed()
        compose.onNodeWithTag("record").assertIsDisplayed()
        compose.onNodeWithTag("lyrics-editor").performTextInput("Read while recording")
        compose.onNodeWithTag("lyrics-edit-toggle").performTouchInput { click() }
        compose.onNodeWithText("Read while recording").assertIsDisplayed()
        compose.onNodeWithTag("record").assertIsDisplayed()
        assertEquals("Read while recording", c.song.lyrics)
    }

    @Test fun record_from_lyrics_uses_selected_track() {
        val c = emptyController(app)
        c.setLyrics("One line")
        c.selectedTrack = 1
        songWith(c, panel(SongPanel.Lyrics))
        compose.onNodeWithTag("record").performTouchInput { click() }
        assertEquals(setOf(1), ShadowEngine.recordRequests.single())
        compose.onNodeWithTag("lyrics-reader").assertIsDisplayed()
    }

    /** Record used to throw people out of their words onto the pads when a beat was chosen. */
    @Test fun record_from_lyrics_with_a_beat_chosen_takes_the_voice_and_stays() {
        val c = emptyController(app)
        c.setLyrics("One line\nAnother line")
        val beat = c.addBeatTrack()
        c.selectedTrack = beat
        songWith(c, panel(SongPanel.Lyrics))
        snap("lyrics-over-a-beat-portrait")
        compose.onNodeWithTag("record").performTouchInput { click() }
        assertEquals(setOf(1), ShadowEngine.recordRequests.single())
        compose.onNodeWithTag("lyrics-reader").assertIsDisplayed()
    }

    @Test fun lyrics_empty_portrait() { val c = emptyController(app); c.setLyrics(""); songWith(c, panel(SongPanel.Lyrics)); snap("lyrics-empty-portrait") }

    /** Barvis beside somebody who writes: the beat, how the line sits on it, and a rhyme that goes in with a tap. */
    @Test fun barvis_helps_with_the_words_portrait() {
        val c = emptyController(app)
        org.paw.app.BarvisHome.context = app
        c.setLyrics("")
        songWith(c, panel(SongPanel.Lyrics))
        compose.onNodeWithTag("lyrics-editor").performTextInput("Late night, city lights on the wet street\nEverybody talking but nobody ")
        compose.onNodeWithTag("writer-open").performTouchInput { click() }
        compose.waitUntil(10_000) { org.paw.app.WriterHome.writer != null }
        compose.waitForIdle()
        compose.onNodeWithText("Rhymes with").assertExists()
        snap("barvis-writes-portrait")
        compose.onNodeWithTag("word-meet").performTouchInput { click() }
        assertEquals("Late night, city lights on the wet street\nEverybody talking but nobody meet", c.song.lyrics)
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

    /** A drag upwards on a small knob turns it, though the card can scroll. */
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun a_knob_beats_the_scrolling() {
        val c = rackScreen()
        val i = c.song.track(2)!!.shownEffects.indexOfFirst { it.pluginId == "builtin:paw_comp" }
        tap("tile-$i")
        fun ratio() = c.song.track(2)!!.shownEffects[i].values[1]
        val before = ratio()
        val knob = compose.onNodeWithTag("knob-$i-1").performScrollTo()
        val at = knob.fetchSemanticsNode().positionInRoot
        knob.performTouchInput {
            down(center); moveBy(Offset(0f, -viewConfiguration.touchSlop - 2f))
            repeat(10) { moveBy(Offset(0f, -4.dp.toPx())) }
            up()
        }
        settle()
        assertTrue("$before to ${ratio()}", ratio() > before * 1.2f)
        assertEquals(at, compose.onNodeWithTag("knob-$i-1").fetchSemanticsNode().positionInRoot)
    }

    @Test fun tempo_dial() {
        val c = controller()
        songWith(c, panel(SongPanel.Tempo))
        turn("tempo-dial", 20f)
        assertEquals(112f + 27f, c.song.tempoBpm, 1f)
        c.undo()
        assertEquals(112f, c.song.tempoBpm)
    }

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
