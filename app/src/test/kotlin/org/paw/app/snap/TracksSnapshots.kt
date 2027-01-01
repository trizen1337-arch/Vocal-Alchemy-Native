package org.paw.app.snap

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Test
import org.paw.app.SongController
import org.paw.app.ui.SongUi
import org.robolectric.annotation.Config

// The Tracks mode: lanes, headers, ruler, clip bar, transport.

class TracksSnapshots : SnapshotBase() {

    /** A take from far off the mic, turned up as far as it goes, in tall
     *  lanes: where a waveform kept in few steps shows them all. */
    @Test fun song_quiet_take_portrait() {
        val c = emptyController(app)
        ShadowEngine.takeFrames["quiet.wav"] = 9L * c.song.sampleRate
        c.addTakeToTrack(2, "audio/quiet.wav", 0)
        c.setClipGain(2, c.song.track(2)!!.clips.single().id, 63f)
        c.selectedClip = null
        c.message = null
        val ui = org.paw.app.ui.SongUi().apply { edit.laneScale = 2.5f }
        songWith(c, ui)
        snap("song-quiet-take-portrait")
    }

    /** Everything there is to add, behind the plus. */
    @Test fun song_add_portrait() {
        val c = emptyController(app)
        val were = c.song.tracks.size
        songWith(c)
        compose.onNodeWithTag("add-track").performScrollTo().performClick()
        compose.onNodeWithTag("import-tracks").assertIsDisplayed()
        snap("song-add-portrait")
        compose.onNodeWithText("Voice").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("add-window").assertDoesNotExist()
        org.junit.Assert.assertEquals("a track more", were + 1, c.song.tracks.size)
    }

    @Test @Config(qualifiers = "+land")
    fun song_add_landscape() {
        songWith(emptyController(app), org.paw.app.ui.SongUi().apply { adding = true })
        compose.onNodeWithTag("import-tracks").assertIsDisplayed()
        snap("song-add-landscape")
    }

    /** What a tap on a track's sign offers. */
    @Test fun song_track_menu_portrait() {
        val c = controller()
        songWith(c)
        val names = c.song.tracks.map { it.name }
        compose.onNodeWithTag("track-menu-${c.song.tracks[0].id}").performClick()
        compose.onNodeWithText("Duplicate track").assertExists()
        compose.onNodeWithText("Move down").assertExists()
        snap("song-track-menu-portrait")
        compose.onNodeWithText("Move down").performClick()
        compose.waitForIdle()
        org.junit.Assert.assertEquals(listOf(names[1], names[0]) + names.drop(2), c.song.tracks.map { it.name })
    }

    @Test fun mixerDotsDuplicateTheChosenTrack() {
        val c = controller()
        val original = c.song.tracks[1]
        songWith(c, SongUi(org.paw.app.ui.SongMode.Mix))
        compose.onNodeWithTag("track-menu-${original.id}").performClick()
        compose.onNodeWithText("Export track as WAV").assertExists()
        snap("mix-track-actions")
        compose.onNodeWithText("Duplicate track").performClick()
        settle()
        org.junit.Assert.assertEquals(original.name + " copy", c.song.tracks[2].name)
    }

    @Test fun dotsChangeTrackColor() {
        val c = controller()
        songWith(c)
        snap("timeline-track-actions")
        compose.onNodeWithTag("track-menu-1").performClick()
        compose.onNodeWithText("Change color").performClick()
        compose.onNodeWithContentDescription("Mint").performClick()
        settle()
        org.junit.Assert.assertEquals(4, c.song.track(1)!!.colorIndex)
        c.undo()
        org.junit.Assert.assertNull(c.song.track(1)!!.colorIndex)
    }

    /** Stems that came in together. */
    @Test fun song_stems_portrait() {
        val c = emptyController(app)
        val stems = listOf("Night Shift_beat 92bpm.wav", "Night Shift_Lead.wav", "Night Shift_Hook.wav", "Night Shift_Ad-libs.wav")
        for (i in stems.indices) ShadowEngine.takeFrames["import_$i.wav"] = 40L * c.song.sampleRate
        c.placeTracks(stems.mapIndexed { i, n -> "audio/import_$i.wav" to n })
        org.junit.Assert.assertEquals("Beat", c.song.tracks.first().name)
        org.junit.Assert.assertTrue(c.song.tracks.first().backing)
        org.junit.Assert.assertEquals(listOf("Beat", "Lead", "Hook", "Ad-libs"), c.song.tracks.take(4).map { it.name })
        org.junit.Assert.assertTrue(c.song.tracks.flatMap { it.clips }.all { it.start == 0L })
        org.junit.Assert.assertEquals(92f, c.song.tempoBpm, 0.01f)
        songWith(c)
        snap("song-stems-portrait")
        c.undo()
        org.junit.Assert.assertTrue("one step back takes them all", c.song.tracks.all { it.clips.isEmpty() })
    }

    @Test fun song_portrait() { songWith(controller()); snap("song-portrait") }

    @Test @Config(qualifiers = "+land")
    fun song_landscape() { songWith(controller()); snap("song-landscape") }

    /** Guitar's first clip selected: the clip bar over the transport. */
    @Test fun song_selected_portrait() {
        val c = controller(); c.selectedClip = 1 to 1; c.selectedTrack = 1
        songWith(c); snap("song-selected-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun song_selected_landscape() {
        val c = controller(); c.selectedClip = 1 to 1; c.selectedTrack = 1
        songWith(c); snap("song-selected-landscape")
    }

    /** The beat track's pattern clip selected. */
    @Test fun song_pattern_selected_portrait() {
        val c = controller(); c.selectedClip = 5 to 5; c.selectedTrack = 5
        songWith(c); showBeatLane(); snap("song-pattern-selected-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun song_pattern_selected_landscape() {
        val c = controller(); c.selectedClip = 5 to 5; c.selectedTrack = 5
        songWith(c); showBeatLane(); snap("song-pattern-selected-landscape")
    }

    /** The pattern chooser swapped into the clip bar. */
    @Test fun song_pattern_chooser_portrait() {
        val c = controller(); c.selectedClip = 5 to 5; c.selectedTrack = 5
        songWith(c); showBeatLane()
        compose.onNodeWithText("Groove ▾").performClick()
        snap("song-pattern-chooser-portrait")
    }

    /** An audio clip with takes under it: every action at once, two rows. */
    @Test fun song_clip_stacked_portrait() {
        val c = stackedController(); c.selectedClip = 1 to c.song.track(1)!!.clips.last().id
        songWith(c)
        snap("song-clip-stacked-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun song_clip_stacked_landscape() {
        val c = stackedController(); c.selectedClip = 1 to c.song.track(1)!!.clips.last().id
        songWith(c)
        snap("song-clip-stacked-landscape")
    }

    /** The older takes under a newer one, from the clip bar. */
    @Test fun song_clip_takes_portrait() {
        val c = stackedController(); c.selectedClip = 1 to c.song.track(1)!!.clips.last().id
        songWith(c)
        openTool("Takes under this")
        snap("song-clip-takes-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun song_clip_takes_landscape() {
        val c = stackedController(); c.selectedClip = 1 to c.song.track(1)!!.clips.last().id
        songWith(c)
        openTool("Takes under this")
        snap("song-clip-takes-landscape")
    }

    /** The beat lane selected with nothing on it: the ghost offers the pattern. */
    @Test fun song_beat_lane_ghost_portrait() {
        val c = demoController(app) { ShadowEngine.playheadFrame = 48000L * 11 }
        c.selectedTrack = 5
        songWith(c); showBeatLane(); snap("song-beat-ghost-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun song_beat_lane_ghost_landscape() {
        val c = demoController(app) { ShadowEngine.playheadFrame = 48000L * 11 }
        c.selectedTrack = 5
        songWith(c); showBeatLane(); snap("song-beat-ghost-landscape")
    }

    private fun recordingController() = demoController(app) {
        org.paw.app.RecordingService.state = org.paw.app.RecordingService.State.Up
        ShadowEngine.transport = org.paw.app.TRANSPORT_RECORDING
        ShadowEngine.recording = true
        ShadowEngine.recStartFrame = 48000L * 2
        ShadowEngine.recFrames = (48000L * 3.5).toLong()
        ShadowEngine.playheadFrame = (48000L * 5.5).toLong()
        ShadowEngine.meters = ShadowEngine.meters + (1 to 0.94f)
    }

    @Test fun song_recording_portrait() { songWith(recordingController()); snap("song-recording-portrait") }

    @Test @Config(qualifiers = "+land")
    fun song_recording_landscape() { songWith(recordingController()); snap("song-recording-landscape") }

    @Test fun song_empty_portrait() { songWith(emptyController(app)); snap("song-empty-portrait") }

    @Test @Config(qualifiers = "+land")
    fun song_empty_landscape() { songWith(emptyController(app)); snap("song-empty-landscape") }

    /** The clip's own volume and timing. */
    @Test fun song_clip_level_portrait() {
        val c = controller(); c.selectedClip = 1 to 1; c.selectedTrack = 1
        songWith(c)
        openTool("Volume")
        snap("song-clip-level-portrait")
    }

    @Test @Config(qualifiers = "+land")
    fun song_clip_level_landscape() {
        val c = controller(); c.selectedClip = 1 to 1; c.selectedTrack = 1
        songWith(c)
        openTool("Volume")
        snap("song-clip-level-landscape")
    }

    /** A new vocal session: the beat is the first thing it asks for. */
    @Test fun song_vocal_session_portrait() {
        ShadowEngine.reset()
        val store = org.paw.app.model.ProjectStore(app)
        val s = store.createVocalSession(org.paw.app.model.InputDevice.Mic).copy(name = "Vocal Session")
        val c = SongController(app, store, store.dirFor(s.name), s)
        c.start()
        songWith(c)
        compose.onNodeWithText("+ Add beat").assertExists()
        snap("song-vocal-session-portrait")
        c.stop()
    }

    @Test @Config(qualifiers = "+land")
    fun song_vocal_session_landscape() {
        ShadowEngine.reset()
        val store = org.paw.app.model.ProjectStore(app)
        val s = store.createVocalSession(org.paw.app.model.InputDevice.Mic).copy(name = "Vocal Session")
        val c = SongController(app, store, store.dirFor(s.name), s)
        c.start()
        songWith(c)
        snap("song-vocal-session-landscape")
        c.stop()
    }

    @Test fun song_export_menu_portrait() {
        val c = demoController(app) { ShadowEngine.mixdownError = "" }
        songWith(c)
        compose.onNodeWithTag("share").performClick()
        compose.onNodeWithText("Post to Deivox").assertExists()
        compose.onNodeWithText("Stems, one WAV per track or group").assertExists()
        compose.onNodeWithText("Post to Deivox").performClick()
        compose.waitUntil(timeoutMillis = 5_000) { c.lastExport != null }
        org.junit.Assert.assertTrue(c.lastExport!!.forPost)
        org.junit.Assert.assertEquals("wav", c.lastExport!!.file.extension)
    }

    @Test fun song_message_portrait() {
        val c = controller(); c.message = "Recording dropped 480 frames"
        songWith(c); snap("song-message-portrait")
    }

    @Test fun song_crowded_portrait() { songWith(crowdedController(app)); snap("song-crowded-portrait") }

    @Test @Config(qualifiers = "+land")
    fun song_crowded_landscape() { songWith(crowdedController(app)); snap("song-crowded-landscape") }

    @Test fun song_playhead_offscreen_portrait() {
        val c = demoController(app) { ShadowEngine.playheadFrame = 48000L * 40 }
        songWith(c); snap("song-playhead-offscreen-portrait")
    }

    /** The clock and the ruler in minutes and seconds. */
    @Test fun song_clock_time_portrait() {
        val c = demoController(app) { ShadowEngine.playheadFrame = (48000L * 6.4).toLong() }
        songWith(c, SongUi().apply { clockAsTime = true }); snap("song-clock-time-portrait")
    }

    /** A 7/8 song: bars of seven eighths on the ruler, the grid and the clock. */
    @Test fun song_seven_eight_portrait() {
        val c = demoController(app) { ShadowEngine.playheadFrame = (48000L * 6.4).toLong() }
        c.setMeter(7, 8)
        songWith(c); snap("song-seven-eight-portrait")
    }

    /** Zoomed in close enough for the ruler to number the beats. */
    @Test fun song_zoomed_in_portrait() {
        val c = demoController(app) { ShadowEngine.playheadFrame = (48000L * 2.2).toLong() }
        songWith(c)
        compose.onNodeWithTag("lanes").performTouchInput {
            // Two fingers on two different tracks, as a hand does it.
            pinch(Offset(width * 0.6f, 200f), Offset(width * 0.4f, 160f), Offset(width * 0.7f, 420f), Offset(width * 0.95f, 480f))
        }
        snap("song-zoomed-in-portrait")
    }

    /** Everything the menu offers for a clip of audio. */
    @Test fun song_clip_menu_portrait() {
        val c = controller(); c.selectedClip = 1 to 1; c.selectedTrack = 1
        songWith(c)
        compose.onNodeWithContentDescription("More").performClick()
        for (item in listOf("Volume", "Normalize", "Transpose", "Time-stretch", "Shift", "Fade", "Clean noise", "Reverse"))
            compose.onNodeWithText(item).assertExists()
    }

    private fun openTool(name: String) {
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText(name).performScrollTo().performClick()
        compose.onNodeWithTag("tool-page").assertExists()
    }

    private fun toolSnap(name: String, tool: String) {
        val c = controller(); c.selectedClip = 1 to 1; c.selectedTrack = 1
        songWith(c); openTool(tool); snap(name)
    }

    @Test fun song_clip_fade_portrait() = toolSnap("song-clip-fade-portrait", "Fade")
    @Test fun song_clip_shift_portrait() = toolSnap("song-clip-shift-portrait", "Shift")
    @Test fun song_clip_pitch_portrait() = toolSnap("song-clip-pitch-portrait", "Transpose")
    @Test fun song_clip_stretch_portrait() = toolSnap("song-clip-stretch-portrait", "Time-stretch")

    /** The demo's beat track is the last lane, below the fold at full lane height. */
    private fun showBeatLane() {
        // The insets first: they shrink the viewport, and a scroll made
        // before them would stop short of the end.
        applyPhoneInsets()
        compose.waitForIdle()
        val scrollers = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().indices
        for (i in scrollers) {
            compose.onAllNodes(hasScrollAction())[i]
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        }
        compose.waitForIdle()
    }

    /**
     * The demo song with Guitar's first take recorded over twice: two newer
     * clips stacked on clip 1, the newest selected.
     */
    private fun stackedController(): SongController {
        val c = controller()
        val take = c.song.track(1)!!.clips.first().take
        c.addTakeToTrack(1, take, 24000L)
        c.addTakeToTrack(1, take, 48000L)
        return c
    }

    @Test fun beat_found_portrait() {
        val c = controller()
        java.io.File(c.projectDir, "audio").mkdirs()
        java.io.File(c.projectDir, "audio/new_beat.wav").writeBytes(ByteArray(200))
        ShadowEngine.takeFrames["new_beat.wav"] = 960_000
        ShadowEngine.tempos["new_beat.wav"] = floatArrayOf(92.5f, 0.8f)
        ShadowEngine.keys["new_beat.wav"] = floatArrayOf(9f, 1f, 440f, 0.9f)
        songWith(c)
        settle()
        compose.runOnUiThread { c.placeBeat("audio/new_beat.wav") }
        for (i in 0 until 100) { Thread.sleep(20); settle(); if (c.beatFound != null) break }
        settle()
        snap("beat-found-portrait")
        compose.onNodeWithText("Use 92.5").performClick()
        settle()
        org.junit.Assert.assertEquals(92.5f, c.song.tempoBpm)
    }

    @Test fun sung_open_portrait() {
        val c = controller()
        java.io.File(c.projectDir, "played").mkdirs()
        java.io.File(c.projectDir, "played/take_new.wav").writeBytes(ByteArray(200))
        ShadowEngine.takeFrames["take_new_t2.wav"] = 480_000
        ShadowEngine.takeFrames["take_new.wav"] = 480_000
        songWith(c)
        settle()
        ShadowEngine.recordResult = longArrayOf(0, 0, 1, 1, 2, 480_000) to arrayOf("/any/audio/take_new_t2.wav")
        for (i in 0 until 100) { Thread.sleep(20); settle(); if (c.sungOpen != null) break }
        settle()
        snap("sung-open-portrait")
        compose.onNodeWithText("Remove the beat").performClick()
        settle()
        org.junit.Assert.assertEquals(null, c.sungOpen)
    }

    /** Beside Effects a finger can slip: a finished take only makes way after a yes. */
    @Test fun retake_asks_first() {
        val c = emptyController(app)
        ShadowEngine.takeFrames["take_r_t1.wav"] = 96_000
        songWith(c)
        settle()
        val voice = c.song.tracks.first { it.kind == org.paw.app.model.TRACK_AUDIO }.id
        ShadowEngine.recordResult = longArrayOf(0, 0, 1, 1, voice.toLong(), 96_000) to arrayOf("/any/audio/take_r_t1.wav")
        for (i in 0 until 100) { Thread.sleep(20); settle(); if (c.canRetake) break }
        fun clips() = c.song.track(voice)!!.clips.size
        org.junit.Assert.assertEquals(1, clips())
        compose.onNodeWithContentDescription("Retake").performClick(); settle()
        compose.onNodeWithText("Record it again?").assertIsDisplayed()
        org.junit.Assert.assertEquals(1, clips())
        compose.onNodeWithText("Keep this take").performClick(); settle()
        compose.onNodeWithText("Record it again?").assertDoesNotExist()
        org.junit.Assert.assertEquals(1, clips())
        compose.onNodeWithContentDescription("Retake").performClick(); settle()
        compose.onNodeWithText("Record again").performClick(); settle()
        org.junit.Assert.assertEquals(0, clips())
        compose.runOnUiThread { c.undo() }; settle()
        org.junit.Assert.assertEquals(1, clips())
    }
}
