package org.paw.app.snap

import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.BarvisHome
import org.paw.app.SongController
import org.paw.app.barvis.Act
import org.paw.app.barvis.Done
import org.paw.app.barvis.Ears
import org.paw.app.barvis.Kind
import org.paw.app.barvis.Miss
import org.paw.app.barvis.Step
import org.paw.app.barvis.Where
import org.paw.app.barvis.reply
import org.paw.app.barvis.spoken
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.ui.SongPanel
import org.paw.app.ui.SongScreen
import org.paw.app.ui.SongUi
import org.paw.app.ui.barvis
import org.paw.app.ui.whatNext

/** Writes down what it is told, as a phone would. */
class FakeEars(override val here: Boolean = true, override val note: String? = null) : Ears {
    var part: (String) -> Unit = {}; var done: (String) -> Unit = {}; var trouble: (String) -> Unit = {}
    var open = false
    override fun listen(part: (String) -> Unit, done: (String) -> Unit, trouble: (String) -> Unit) { this.part = part; this.done = { open = false; done(it) }; this.trouble = { open = false; trouble(it) }; open = true }
    override fun enough() { done("turn the voice up") }
    override fun stop() { open = false }
}

/** Barvis in a song: how he looks, what he does, and what he leaves alone. */
class BarvisSnapshots : SnapshotBase() {
    private val sent = ArrayList<Miss>()
    private val out = ArrayList<Step>()

    private fun song(c: SongController, ui: SongUi = SongUi(), ears: Ears? = FakeEars(), todo: List<Step> = emptyList()): SongUi {
        BarvisHome.last = null
        BarvisHome.context = androidx.test.core.app.ApplicationProvider.getApplicationContext()
        content { SongScreen(controller = c, onBack = {}, onOpenSettings = {}, ui = ui, elsewhere = { out += it; Done.Yes() }, todo = todo, names = listOf("Kay Lo"), ears = ears, onMiss = { sent += it }) }
        settle()
        return ui
    }
    private fun open() {
        compose.onNodeWithTag("menu").performClick(); settle()
        compose.onNodeWithTag("ask-barvis").performClick()
        compose.waitUntil(20_000) { BarvisHome.barvis != null }; settle()
    }
    private fun ask(line: String) {
        compose.onNodeWithTag("barvis-words").performTextReplacement(line)
        compose.onNodeWithTag("barvis-words").performImeAction(); settle()
    }

    @Test fun barvis_in_a_song() {
        val c = controller()
        val ui = song(c)
        compose.onNodeWithTag("menu").performClick(); settle(); snap("barvis-menu")
        compose.onNodeWithTag("ask-barvis").performClick(); compose.waitUntil(20_000) { BarvisHome.barvis != null }
        snap("barvis-song")
        ask("how do i tune my voice"); snap("barvis-answer")
        // Two things it could be: which line that is, a new training may change.
        val either = listOf("turn this track off", "cut the noise", "drums off or on", "go back", "make it bigger").first { l -> BarvisHome.barvis!!.reply(l, Where.Song).let { it.go.isEmpty() && it.buttons.size > 1 } }
        ask(either); snap("barvis-which")
        ask("what now"); snap("barvis-next")
        ask("delete this take")
        compose.onNodeWithText("That one is yours to tap. I'll show you where.").assertExists()
        assertNull("nothing opened by itself", ui.panel)
        // He goes away once something is done.
        val voice = c.song.tracks.first { it.kind == TRACK_AUDIO && !it.backing }
        c.selectedTrack = voice.id
        ask("turn this track up")
        assertTrue(compose.onAllNodesWithTag("barvis").fetchSemanticsNodes().isEmpty())
        assertTrue(c.song.track(voice.id)!!.gain > voice.gain)
        c.undo(); assertEquals(voice.gain, c.song.track(voice.id)!!.gain, 0.0001f)
        // "It" is the track that is chosen, also when nothing else is said.
        for ((slot, up) in listOf("up" to true, "down" to false)) { val d = compose.runOnIdle { c.barvis(Step(Act.Volume, slot), ui, {}) }; assertTrue("$d", d is Done.Yes); assertEquals(up, c.song.track(voice.id)!!.gain > voice.gain); compose.runOnIdle { c.undo() } }
        compose.runOnIdle { c.barvis(Step(Act.Mute, ""), ui, {}) }; assertTrue(c.song.track(voice.id)!!.mute)
        compose.runOnIdle { c.barvis(Step(Act.Mute, "on"), ui, {}) }; assertTrue(!c.song.track(voice.id)!!.mute)
    }

    /** A line he got wrong leaves only with a yes, and once. */
    @Test fun barvis_learns_only_with_a_yes() {
        song(controller()); open()
        ask("how do i tune my voice")
        compose.onNodeWithTag("barvis-miss").performScrollTo().performClick(); settle(); snap("barvis-miss")
        compose.onNodeWithText("No").performClick(); settle()
        assertEquals(0, sent.size)
        ask("how do i tune my voice")
        compose.onNodeWithTag("barvis-miss").performScrollTo().performClick(); settle()
        compose.onNodeWithText("Send it").performClick(); settle()
        assertEquals(listOf("how do i tune my voice"), sent.map { it.line })
        compose.onNodeWithText("Thank you. He learns from it").assertExists()
    }

    @Test fun barvis_listens_while_the_button_is_lit() {
        val c = controller(); val ears = FakeEars()
        song(c, ears = ears); open()
        assertTrue("never by himself", !ears.open)
        compose.onNodeWithTag("barvis-mic").performClick(); settle()
        assertTrue(ears.open)
        compose.runOnIdle { ears.part("how do I cut") }; snap("barvis-listening")
        compose.runOnIdle { ears.done("how do I cut the start") }; settle()
        compose.onNodeWithText("Cut, move and fade").assertExists()
        compose.onNodeWithTag("barvis-mic").performClick(); settle()
        compose.runOnIdle { ears.trouble("I didn't hear anything. Try again, or type") }; settle()
        compose.onNodeWithText("I didn't hear anything. Try again, or type").assertExists()
        compose.onNodeWithTag("barvis-mic").performClick(); settle()
        compose.onNodeWithContentDescription("Close Barvis").performClick(); settle()
        assertTrue("lets go of the microphone", !ears.open)
    }

    /** The page opens on what was wished for, and Say it on what was said. */
    @Test fun barvis_takes_the_words_along() {
        val c = controller(); val ui = song(c)
        compose.runOnIdle { c.barvis(Step(Act.SaySound, "dark with a little echo"), ui, {}) }; settle()
        val voice = c.song.tracks.first { it.kind == TRACK_AUDIO && !it.backing }
        val made = c.song.track((ui.panel as SongPanel.Inspector).trackId)!!
        if ((ui.panel as SongPanel.Inspector).say == null) assertTrue("${voice.name} had none", made.effects.isNotEmpty())
        // Now it has some, so they stay until the button is tapped.
        compose.runOnIdle { c.barvis(Step(Act.SaySound, "old radio"), ui, {}) }; settle(); snap("barvis-say")
        assertEquals("old radio", (ui.panel as SongPanel.Inspector).say)
        assertEquals(made.effects, c.song.track(made.id)!!.effects)
        for ((line, wish) in listOf("mix it but keep the voice up" to "keep the voice up", "barvis can you mix this song for me please" to null, "mix this, softer hats and more space" to "softer hats and more space", "Mix for me" to null)) {
            compose.runOnIdle { ui.mixWish = null; c.barvis(Step(Act.MixForMe, line), ui, {}); ui.mixingOpen = false }
            assertEquals(line, wish, ui.mixWish)
        }
    }

    /** Every act has an answer in a song, none throws, and nothing that is theirs is done. */
    @Test fun barvis_knows_every_door() {
        val c = controller(); val ui = song(c)
        for (a in Act.entries) for (slot in listOf("", "voice", "voice up", "off", "92", "banjo down", "dark")) {
            val before = c.song
            val d = compose.runOnIdle { c.barvis(Step(a, slot), ui, {}) }
            assertEquals("$a “$slot”: $d", a.inSong || a == Act.WhatNow, d != Done.Elsewhere)
            // Keys want an instrument: with none, one comes in, and one Undo takes it out.
            if (a == Act.Keys && before.tracks.none { it.kind == TRACK_INSTRUMENT }) { assertEquals(before.tracks.size + 1, c.song.tracks.size); assertTrue((d as Done.Yes).say!!.contains("Undo")); compose.runOnIdle { c.undo() } }
            if (a.kind == Kind.Yours || a.kind == Kind.Go) assertEquals("$a “$slot” changed the song", before.tracks.map { it.clips }, c.song.tracks.map { it.clips })
            compose.runOnIdle { c.stopAll(); ui.close(); ui.mixingOpen = false; ui.masteringOpen = false }
        }
    }

    @Test fun barvis_goes_on_when_the_song_is_open() {
        val c = controller()
        c.stopAll()
        song(c, todo = listOf(Step(Act.SetTempo, "92"), Step(Act.Click, "on")))
        compose.waitUntil(10_000) { c.song.tempoBpm == 92f }
        // And out of it, with all that comes after.
        open(); ask("open the feed")
        assertEquals(listOf(Act.Feed), out.map { it.act })
    }

    @Test fun barvis_says_what_a_song_needs() {
        val empty = emptyController(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        assertEquals(listOf("Add a beat", "Make drums", "Record"), empty.whatNext()!!.ways.map { it.first })
        assertTrue(controller().whatNext()!!.ways.isNotEmpty())
    }

    @Test fun barvis_does_not_guess_or_mutate_another_track() {
        val c = controller()
        val ui = song(c)
        compose.runOnIdle {
            c.renameTrack(2, "Audio")
            c.selectedTrack = 2
            val before = c.song
            assertTrue(c.barvis(Step(Act.Volume, "voice up"), ui, {}) is Done.Not)
            assertTrue(c.barvis(Step(Act.Autotune, "on"), ui, {}) is Done.Not)
            assertTrue(c.barvis(Step(Act.Analyze, "vocals"), ui, {}) is Done.Not)
            assertEquals(before, c.song)
            c.renameTrack(2, "Bass")
            val duplicate = c.song
            assertTrue(c.barvis(Step(Act.Mute, "bass"), ui, {}) is Done.Not)
            c.selectedClip = 2 to 99999
            assertTrue(c.barvis(Step(Act.Chop), ui, {}) is Done.Not)
            c.selectedTrack = 99999
            assertTrue(c.barvis(Step(Act.Solo), ui, {}) is Done.Not)
            assertEquals(duplicate, c.song)
        }
    }

    @Test fun barvis_keeps_undo_and_rejects_invalid_settings() {
        val c = controller()
        val ui = song(c)
        compose.runOnIdle {
            fun doIt(act: Act, slot: String = "") = c.barvis(Step(act, slot), ui, {})
            val before = c.song
            assertTrue(doIt(Act.CountIn, "4") is Done.Not)
            assertTrue(doIt(Act.SetTempo, "NaN") is Done.Not)
            assertTrue(doIt(Act.Volume, "voice") is Done.Not)
            assertEquals(before, c.song)
            assertTrue(doIt(Act.Mute, "voice") is Done.Yes)
            assertTrue(c.song.track(2)!!.mute)
            assertTrue(doIt(Act.Undo) is Done.Yes)
            assertEquals(before.track(2)!!.mute, c.song.track(2)!!.mute)
        }
    }

    @Test fun spoken_confirmation_does_not_follow_a_changed_selection() {
        val c = controller()
        val ears = FakeEars()
        song(c, ears = ears)
        open()
        compose.runOnIdle { c.selectedTrack = 2 }
        compose.onNodeWithTag("barvis-mic").performClick()
        val before = c.song
        compose.runOnIdle { ears.done("turn this track up") }
        settle()
        val label = BarvisHome.barvis!!.spoken("turn this track up", Where.Song).buttons.single().label
        compose.runOnIdle { c.selectedTrack = 3 }
        compose.onNodeWithText(label).performScrollTo().performClick()
        settle()
        compose.onNodeWithText("The song or selection changed. Ask again.").assertExists()
        assertEquals(before, c.song)
    }

    @Test fun studio_button_resumes_help_without_replaying_the_action() {
        val c = controller()
        val ears = FakeEars()
        val ui = song(c, ears = ears)
        fun toggle() {
            compose.onNodeWithTag("studio-barvis").performClick()
            settle()
        }
        toggle()
        compose.waitUntil(20_000) { BarvisHome.barvis != null }
        assertTrue(!ears.open)
        ask("how do i tune my voice")
        val label = BarvisHome.barvis!!.reply("how do i tune my voice", Where.Song).buttons.single().label
        compose.onNodeWithText(label).performScrollTo().performClick()
        settle()
        assertTrue(ui.panel is SongPanel.Inspector)
        compose.onNodeWithText("Tune your voice").assertExists()
        compose.onNodeWithTag("barvis-minimize").performScrollTo().performClick()
        settle()
        assertTrue(!ui.barvisOpen)
        compose.runOnIdle { ui.close() }
        toggle()
        compose.onNodeWithText("Tune your voice").assertExists()
        assertNull(ui.panel)
        assertTrue(!ears.open)
        compose.onNodeWithContentDescription("Close Barvis").performScrollTo().performClick()
        settle()
        assertNull(ui.barvisHelp)
    }
}
