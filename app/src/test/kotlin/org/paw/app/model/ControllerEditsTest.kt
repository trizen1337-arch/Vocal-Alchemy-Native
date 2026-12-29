package org.paw.app.model

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.SongController
import org.paw.app.snap.ShadowEngine
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

// Drives the controller against the shadow engine, for the edit rules that
// live there rather than in the model: what undo covers, arming across
// devices, and the pattern and take operations.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowEngine::class])
class ControllerEditsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var c: SongController
    private val duo = InputDevice.Usb("M-Track Duo")

    private fun song() = Song(
        name = "Edits",
        tracks = listOf(
            Track(id = 1, name = "Guitar", inputDevice = duo, inputMode = INPUT_CH1),
            Track(id = 2, name = "Vox", inputDevice = duo, inputMode = INPUT_CH2),
            Track(id = 3, name = "Room", inputDevice = InputDevice.Mic, inputMode = INPUT_CH1, inputPicked = true),
            Track(
                id = 4, name = "Beats 1", kind = TRACK_BEAT, inputDevice = InputDevice.None, inputMode = INPUT_NONE,
                samples = listOf(Sample(1, "Kick", "audio/k.wav", 0, 4800)),
                clips = listOf(Clip(id = 1, take = "", srcStart = 0, length = 96000, start = 0, pattern = 1)),
            ),
            Track(id = 5, name = "Beats 2", kind = TRACK_BEAT, inputDevice = InputDevice.None, inputMode = INPUT_NONE),
        ),
        patterns = listOf(Pattern(id = 1, name = "Groove", track = 4, hits = listOf(Hit(1, 0)))),
        nextTrackId = 6, nextClipId = 2, nextPatternId = 2, nextSampleId = 2,
        tempoBpm = 120f,
    )

    @Before
    fun setUp() {
        ShadowEngine.reset()
        org.paw.app.RecordingService.state = org.paw.app.RecordingService.State.Down
        val store = ProjectStore(context)
        val dir = store.dirFor("Edits")
        dir.deleteRecursively()
        store.save(dir, song())
        c = SongController(context, store, dir, song())
        c.inputOptions = listOf(InputOption(duo, "M-Track Duo"), InputOption(InputDevice.Mic, "Phone mic"))
        c.start()
        c.openStreams(7, 8, duo, "usb:M-Track Duo")
    }

    @Test fun lyricsSurviveAudioUndoAndProjectReopen() {
        val lyrics = "[Verse 1]\nWords on a page — rhythm and soul.\n\n[Hook]\nKeep the original spacing."
        c.renameTrack(1, "Lead")
        c.setLyrics(lyrics)
        c.undo()
        assertEquals("Guitar", c.song.track(1)?.name)
        assertEquals(lyrics, c.song.lyrics)
        c.redo()
        assertEquals("Lead", c.song.track(1)?.name)
        assertEquals(lyrics, c.song.lyrics)
        // Old manifests open with an empty lyric sheet; new ones keep all text.
        val json = c.song.toJson()
        assertEquals(lyrics, songFromJson(json).lyrics)
        json.remove("lyrics")
        assertEquals("", songFromJson(json).lyrics)
        c.stop()
        assertEquals(lyrics, ProjectStore(context).load(c.projectDir)?.lyrics)
    }

    @After
    fun tearDown() = c.letGo()

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))

    @Test
    fun timingLostWithTheWordsComesBackWithUndo() {
        val verse = List(8) { "line $it is what I say" }
        c.setLyrics(verse.joinToString("\n")); c.wordsDone()
        for (i in verse.indices) assertTrue(c.setLyricCue(i, i * 48_000L))
        // Two lines far apart: nothing is asked and nothing is lost.
        c.setLyrics(verse.toMutableList().also { it[1] = "other words"; it[6] = "and others here" }.joinToString("\n")); c.wordsDone()
        assertEquals(8, c.song.lyricCues.size); assertNull(c.timingAsked)
        c.setLyrics(verse.joinToString("\n")); c.wordsDone()
        // Taken out and written in again before it is done: the same line.
        c.setLyrics(verse.drop(3).joinToString("\n")); assertEquals(5, c.song.lyricCues.size)
        c.setLyrics(verse.joinToString("\n")); c.wordsDone()
        assertEquals(8, c.song.lyricCues.size)
        // A verse written anew: the timing stays until somebody says, and one step back brings it all.
        c.setLyrics((listOf("completely new", "not the same at all") + verse.drop(4)).joinToString("\n")); c.wordsDone()
        assertEquals(listOf(0, 1) to 2, c.timingAsked!!.let { it.unclear to it.lost })
        assertEquals(6, c.song.lyricCues.size)
        c.dropTiming(); assertEquals(4, c.song.lyricCues.size); assertNull(c.timingAsked)
        c.undo(); assertEquals(6, c.song.lyricCues.size)
        c.undo(); assertEquals(verse.joinToString("\n"), c.song.lyrics); assertEquals(List(8) { it * 48_000L }, c.song.lyricCues.map { it.start })
        c.redo(); assertEquals(6, c.song.lyricCues.size); assertTrue(c.song.lyrics.startsWith("completely new"))
        // Any other step leaves the words alone.
        c.renameTrack(1, "Voice"); c.setLyrics(c.song.lyrics + "\nmore"); c.wordsDone(); c.undo()
        assertTrue(c.song.lyrics.endsWith("more"))
    }

    @Test
    fun vocalSessionTemplateIsIndependentAndSaved() {
        val store = ProjectStore(context)
        val session = store.createVocalSession(InputDevice.Mic)
        val second = store.createVocalSession(InputDevice.Mic)
        try {
            assertNotEquals(session.name, second.name)
            assertEquals(listOf("Beat", "Lead", "Doubles", "Ad-libs"), session.tracks.map { it.name })
            assertEquals(InputDevice.None, session.track(1)?.inputDevice)
            assertEquals(listOf(2), session.tracks.filter { it.armed }.map { it.id })
            assertTrue(session.tracks.none { it.monitor || it.clips.isNotEmpty() })
            assertEquals(VocalRack.CleanLead.rack(), session.track(2)?.rack)
            assertEquals(VocalRack.SpaciousAdlibs.rack().effects(), session.track(4)?.effects)
            assertEquals("builtin:paw_limiter", session.master.effects.single().pluginId)
            assertEquals(session, store.load(store.dirFor(session.name)))
        } finally {
            store.dirFor(session.name).deleteRecursively()
            store.dirFor(second.name).deleteRecursively()
        }
    }

    @Test
    fun measuringTheSongChangesNothing() = runBlocking {
        val saved = c.song
        assertEquals(-18.2, c.measureSong().getOrThrow().lufs!!, .001)
        assertEquals(saved.master.effects.map { it.pluginId }, ShadowEngine.mixdownMasterIds)
        ShadowEngine.measureResponse = "a take is missing"
        assertTrue(c.measureSong().isFailure)
        assertEquals(saved, c.song)
        assertFalse(c.canUndo)
        assertFalse(c.measuring)
    }

    private fun mix(lufs: Double = -24.0) {
        ShadowEngine.mixdownError = ""
        ShadowEngine.mixLufs = lufs
        ShadowEngine.takeFrames["master-bus.wav"] = 60L * 48_000
    }

    private fun desk() = c.openMasterDesk()!!.also { d -> until("mastered") { d.found != null } }

    /** Every choice is heard and none is on the song until Apply. */
    @Test
    fun aMasterIsTriedOnTheRunningBusAndAppliedAsOneUndo() {
        mix()
        until("effects scanned") { c.catalog.isNotEmpty() }
        val before = c.song
        val d = desk()
        assertEquals(before, c.song)
        assertEquals(-24f, d.mixLufs!!, 0.01f)
        assertEquals(d.found!!.mastering.effects(), ShadowEngine.chains[MASTER_TRACK_ID])
        d.choose(d.choice.copy(style = MasterStyle.Tape, step = 7, low = 2f))
        assertFalse(d.ready)
        assertFalse(d.apply())
        until("found") { d.found != null }
        assertEquals(1, ShadowEngine.mixdownBits.size - ShadowEngine.mixdownFrames.size)
        val tape = d.found!!.mastering
        assertEquals(tape.targetLufs, tape.lufs!!, 0.3f)
        assertEquals(tape.effects(), ShadowEngine.chains[MASTER_TRACK_ID])
        // Back to one that was found before: no second search.
        d.choose(d.choice.copy(style = MasterStyle.Balanced, step = 5, low = 0f))
        assertNotNull(d.found)
        d.choose(d.choice.copy(style = MasterStyle.Tape, step = 7, low = 2f))
        assertEquals(tape, d.found!!.mastering)
        assertEquals(before, c.song)
        assertFalse(c.canUndo)
        assertTrue(d.apply())
        d.close()
        assertEquals(tape.copy(heard = c.mixPrint()), c.song.master.mastering)
        assertEquals(c.song.master.effects, ShadowEngine.chains[MASTER_TRACK_ID])
        assertEquals(before.tracks, c.song.tracks)
        assertEquals(c.song.master, songFromJson(c.song.toJson()).master)
        assertFalse(c.measuring)
        c.undo()
        assertEquals(before.master, c.song.master)
        assertFalse(c.canUndo)
        c.redo()
        assertEquals(MasterStyle.Tape, c.song.master.mastering!!.style)
    }

    @Test
    fun closingTheDeskBringsTheSongsOwnMasterBack() {
        mix()
        until("effects scanned") { c.catalog.isNotEmpty() }
        val d = desk()
        assertNotEquals(c.song.master.effects, ShadowEngine.chains[MASTER_TRACK_ID].orEmpty())
        d.close()
        assertEquals(c.song.master.effects, ShadowEngine.chains[MASTER_TRACK_ID].orEmpty())
        d.choose(d.choice.copy(step = 9))
        assertEquals(c.song.master.effects, ShadowEngine.chains[MASTER_TRACK_ID].orEmpty())
        // While it is still looking, too.
        val e = c.openMasterDesk()!!
        assertTrue(c.measuring)
        e.close()
        assertFalse(c.measuring)
        assertNull(c.song.master.mastering)
    }

    /** The musician's own master effects stay, before the mastering. */
    @Test
    fun theMastersOwnEffectsStayAndTheFaderCantLiftThePeaks() {
        mix()
        until("effects scanned") { c.catalog.isNotEmpty() }
        c.addEffect(MASTER_TRACK_ID, c.plugin("builtin:paw_chorus")!!)
        c.updateTrack(MASTER_TRACK_ID) { it.copy(gain = 1.8f) }
        desk().run { assertTrue(apply()); close() }
        assertEquals(1f, c.song.master.gain)
        assertEquals(listOf("builtin:paw_chorus"), c.song.master.shownEffects.map { it.pluginId })
        assertEquals(1 + Mastering.UNITS, c.song.master.effects.size)
        c.addEffect(MASTER_TRACK_ID, c.plugin("builtin:paw_eq3")!!)
        assertEquals(listOf("builtin:paw_chorus", "builtin:paw_eq3"), c.song.master.shownEffects.map { it.pluginId })
        assertEquals(MAXIMIZER_ID, c.song.master.effects.last().pluginId)
        assertEquals(c.song.master.effects.map { it.copy(note = null) }, ShadowEngine.chains[MASTER_TRACK_ID])
        // Off is off for all of it, and nothing else.
        c.switchMastering(false)
        assertEquals(listOf(false, false) + List(Mastering.UNITS) { true }, c.song.master.effects.map { it.bypass })
        assertEquals(c.song.master.effects.map { it.copy(note = null) }, ShadowEngine.chains[MASTER_TRACK_ID])
        c.undo()
        assertTrue(c.song.master.mastering!!.on)
    }

    /** A song that is mastered opens with it; one that has changed since is heard again. */
    @Test
    fun aMasterIsForTheMixItWasMadeFor() {
        mix()
        desk().run { apply(); close() }
        val renders = ShadowEngine.mixdownBits.size
        c.renameTrack(1, "Another name")
        val same = c.openMasterDesk()!!
        assertNotNull(same.found)
        assertFalse(same.changed || same.outdated || same.ready)
        same.close()
        assertEquals(renders, ShadowEngine.mixdownBits.size)
        c.updateTrack(1) { it.copy(gain = 2f) }
        val other = desk()
        assertTrue(other.outdated && other.ready)
        assertTrue(ShadowEngine.mixdownBits.size > renders)
        assertTrue(other.apply())
        other.close()
        assertFalse(c.openMasterDesk()!!.also { it.close() }.outdated)
    }

    @Test
    fun aMixThatStaysOverTheCeilingIsNeverApplied() {
        mix()
        ShadowEngine.measureResponse = ShadowEngine.measureResponse.replace("-2.8", "-0.4")
        val d = c.openMasterDesk()!!
        until("refused") { d.error != null }
        assertNull(d.found)
        assertFalse(d.ready || d.apply())
        assertNull(c.song.master.mastering)
        ShadowEngine.measureResponse = ShadowEngine.measureResponse.replace("-0.4", "-1.3")
        d.retry()
        until("found") { d.found != null }
        assertTrue(d.ready)
        d.close()
    }

    /** Sung to a song that its effects make late, a take is that late too;
     *  what counts is how late the song was when the take began. */
    @Test
    fun aTakeIsPlacedByTheSongItWasSungTo() {
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        fun placed(late: Int, then: Int = late): Long {
            ShadowEngine.takeFrames["take_s_t1.wav"] = 96000
            ShadowEngine.songLate = late
            val asked = ShadowEngine.recordRequests.size
            c.selectedTrack = 1
            c.toggleRecord()
            until("recording") { ShadowEngine.recordRequests.size > asked }
            ShadowEngine.songLate = then
            ShadowEngine.recordResult = longArrayOf(480_000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_s_t1.wav")
            until("placed") { c.song.track(1)!!.clips.any { it.take == "audio/take_s_t1.wav" } }
            val clip = c.song.track(1)!!.clips.single { it.take == "audio/take_s_t1.wav" }
            // Where in the song the take's first frame belongs.
            val at = clip.start - clip.srcStart
            c.undo()
            until("gone") { c.song.track(1)!!.clips.none { it.take == "audio/take_s_t1.wav" } }
            return at
        }
        val plain = placed(0)
        assertEquals(plain - 291, placed(291))
        assertEquals(plain - 73, placed(73, then = 500))
    }

    @Test
    fun nothingIsMasteredDuringATake() {
        val original = c.song
        ShadowEngine.recording = true
        assertNull(c.openMasterDesk())
        assertEquals(original, c.song)
        ShadowEngine.recording = false
    }

    @Test
    fun applyingVocalRackIsOneUndoStepAndDoesNotChangeLyricsOrClips() {
        val old = c.song.track(2)!!
        c.setLyrics("Keep these words")
        assertTrue(c.applyVocalRack(2, VocalRack.WarmLead))
        assertEquals(VocalRack.WarmLead.rack().effects(), c.song.track(2)?.effects)
        assertEquals(old.clips, c.song.track(2)?.clips)
        c.undo()
        assertEquals(old.effects, c.song.track(2)?.effects)
        assertEquals("Keep these words", c.song.lyrics)
    }

    @Test
    fun undoLeavesArmMonitorAndLoopSwitchAlone() {
        c.setLoopRegion(0, 96000)
        c.renameTrack(1, "Lead")
        c.setArmed(1, true)
        c.setMonitor(1, true)
        c.setLoopEnabled(false)
        c.undo()
        assertEquals("Guitar", c.song.track(1)!!.name)
        assertTrue(c.song.track(1)!!.armed)
        assertTrue(c.song.track(1)!!.monitor)
        assertFalse(c.song.loopEnabled)
        c.undo()
        assertEquals(0L, c.song.loopEnd)
        assertFalse(c.canUndo)
    }

    @Test
    fun loopRegionRulesHold() {
        c.setLoopRegion(0, 1000)
        assertNotNull(c.message)
        assertFalse(c.canUndo)
        c.setLoopEnabled(true)
        assertFalse(c.song.loopEnabled)
        c.setLoopRegion(48000, 144000)
        assertTrue(c.song.loopEnabled)
        c.clearLoop()
        assertEquals(0L, c.song.loopEnd)
        assertFalse(c.song.loopEnabled)
        c.undo()
        assertEquals(144000L, c.song.loopEnd)
    }

    @Test
    fun aRecordingIsItsOwnUndoStep() {
        c.renameTrack(1, "Lead")
        ShadowEngine.takeFrames["take_x_t1.wav"] = 96000
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_x_t1.wav")
        idle()
        val placed = c.song.track(1)!!.clips.single()
        assertEquals("audio/take_x_t1.wav", placed.take)
        assertEquals(placed.start, c.originalStartOf("audio/take_x_t1.wav"))
        c.undo()
        assertTrue(c.song.track(1)!!.clips.isEmpty())
        assertEquals("Lead", c.song.track(1)!!.name)
        // The take still knows where it went.
        assertEquals(placed.start, c.originalStartOf("audio/take_x_t1.wav"))
        c.undo()
        assertEquals("Guitar", c.song.track(1)!!.name)
    }

    @Test
    fun ordinaryRecordUsesOnlySelectedAudioTrackAndUndoKeepsOldTake() {
        ShadowEngine.takeFrames["take_old_t2.wav"] = 96000
        c.addTakeToTrack(2, "audio/take_old_t2.wav", 0)
        c.selectedTrack = 2
        c.setArmed(1, true)
        c.toggleRecord()
        assertFalse(c.song.track(1)!!.armed)
        assertTrue(c.song.track(2)!!.armed)
        assertEquals(setOf(2), ShadowEngine.recordRequests.single())
        ShadowEngine.takeFrames["take_vocal_t2.wav"] = 96000
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 2, 96000) to arrayOf("/any/audio/take_vocal_t2.wav")
        idle()
        assertEquals(listOf("audio/take_old_t2.wav", "audio/take_vocal_t2.wav"), c.song.track(2)!!.clips.map { it.take })
        c.undo()
        assertEquals(listOf("audio/take_old_t2.wav"), c.song.track(2)!!.clips.map { it.take })
        assertNotNull(c.originalStartOf("audio/take_vocal_t2.wav"))
    }

    @Test
    fun selectedMasterIsNeverARecordingDestination() {
        c.selectedTrack = MASTER_TRACK_ID
        c.toggleRecord()
        assertEquals(1, c.selectedTrack)
        assertEquals(setOf(1), ShadowEngine.recordRequests.single())
    }

    @Test
    fun stopNeverRetargetsAnAlreadyActiveRecording() {
        c.setArmed(1, true)
        ShadowEngine.recording = true
        // Deliberately do not wait for the UI poll; engine is already rolling.
        c.selectedTrack = 2
        c.toggleRecord()
        assertTrue(c.song.track(1)!!.armed)
        assertFalse(c.song.track(2)!!.armed)
        assertTrue(ShadowEngine.recordRequests.isEmpty())
        assertFalse(ShadowEngine.recording)
    }

    @Test
    fun advancedRecordRetainsMultipleExplicitlyArmedTracks() {
        c.setArmed(1, true)
        c.setArmed(2, true)
        c.selectedTrack = 3
        c.toggleRecord(armedOnly = true)
        assertEquals(setOf(1, 2), ShadowEngine.recordRequests.single())
    }

    @Test
    fun recordWaitsForSelectedTracksActualInputBeforeStarting() {
        c.selectedTrack = 3 // phone mic; currently USB
        c.toggleRecord()
        assertTrue(c.startingRecord)
        assertTrue(ShadowEngine.recordRequests.isEmpty())
        c.openStreams(9, 8, InputDevice.Mic, "usb:M-Track Duo")
        assertFalse(c.startingRecord)
        assertEquals(setOf(3), ShadowEngine.recordRequests.single())
        c.openStreams(9, 8, InputDevice.Mic, "usb:M-Track Duo")
        assertEquals(1, ShadowEngine.recordRequests.size)
    }

    @Test
    fun cancelledInputSwitchCannotStartCaptureLater() {
        c.selectedTrack = 3
        c.toggleRecord()
        assertTrue(c.startingRecord)
        c.toggleRecord()
        assertFalse(c.startingRecord)
        c.openStreams(9, 8, InputDevice.Mic, "usb:M-Track Duo")
        assertTrue(ShadowEngine.recordRequests.isEmpty())
    }

    @Test
    fun armingAnotherDeviceDisarmsTheOthers() {
        c.setArmed(1, true)
        c.setArmed(2, true)
        assertTrue(c.song.track(1)!!.armed && c.song.track(2)!!.armed)
        assertNull(c.message)
        c.setArmed(3, true)
        assertTrue(c.song.track(3)!!.armed)
        assertFalse(c.song.track(1)!!.armed || c.song.track(2)!!.armed)
        assertEquals("Guitar, Vox disarmed: Room records from the phone mic", c.message)
        assertFalse(c.canUndo)
    }

    @Test
    fun meterDrivesTheClickAndTheBeatGrid() {
        c.setMeter(7, 8)
        assertEquals(7, c.song.beatsPerBar)
        assertEquals(8, c.song.beatUnit)
        assertEquals(240f to 7, ShadowEngine.metronome)
        assertEquals(12000L, c.framesPerBeat)
        c.setTempo(90f)
        assertEquals(180f to 7, ShadowEngine.metronome)
        c.undo()
        assertEquals(120f, c.song.tempoBpm)
        c.undo()
        assertEquals(4, c.song.beatUnit)
        c.setCountIn(4)
        assertEquals(2, c.song.countInBars)
    }

    @Test
    fun patternsBelongToTheirTrack() {
        val id = c.newPattern(5)
        assertTrue(c.song.track(5)!!.clips.isEmpty())
        assertEquals(listOf(id), c.patternsFor(5).map { it.id })
        c.placePatternAt(4, id, 1)
        assertTrue(c.song.track(4)!!.clips.none { it.pattern == id })
        c.placePatternAt(5, id, 2)
        val clip = c.song.track(5)!!.clips.single()
        assertEquals(192000L, clip.start)
        assertEquals(5 to clip.id, c.selectedClip)
        assertEquals(5, c.selectedTrack)
        c.renamePattern(id, "  Fill  ")
        assertEquals("Fill", c.song.pattern(id)!!.name)
    }

    @Test
    fun variationsRepeatsAndDeletes() {
        val variation = c.makeVariation(4, 1)
        assertNotEquals(1, variation)
        assertEquals("Groove 2", c.song.pattern(variation)!!.name)
        assertEquals(4, c.song.pattern(variation)!!.track)
        assertEquals(variation, c.song.track(4)!!.clips.single().pattern)
        val again = c.makeVariation(4, 1)
        assertEquals("Groove 3", c.song.pattern(again)!!.name)

        // The original is free now and can go; a pattern in use cannot.
        assertTrue(c.deletePattern(1))
        val inUse = c.song.track(4)!!.clips.single().pattern!!
        assertFalse(c.deletePattern(inUse))
        assertNotNull(c.message)

        c.setPatternRepeats(4, 1, 3)
        val clip = c.song.track(4)!!.clips.single()
        assertEquals(3 * 96000L, clip.length)
        assertEquals(3, c.patternRepeats(clip))
        assertEquals(1, c.patternRepeats(clip.copy(length = 1000)))
        assertEquals(2, c.patternRepeats(clip.copy(length = 97000)))
        assertEquals(1, c.patternRepeats(clip.copy(length = 96001)))
    }

    @Test
    fun patternLayoutKeepsTheStepLength() {
        c.setPatternLayout(1, 7, 8, 2, 4, listOf(3, 2, 2))
        val p = c.song.pattern(1)!!
        assertEquals(listOf(7, 8, 2, 2), listOf(p.beats, p.unit, p.bars, p.stepsPerBeat))
        assertEquals(listOf(3, 2, 2), p.grouping)
        c.setPatternLayout(1, 5, 8, 1, 2, listOf(4, 4))
        assertEquals(defaultGrouping(5), c.song.pattern(1)!!.grouping)
    }

    @Test fun deletingAnOverdubClearsOnlyItsWindowOnThisTrack() {
        ShadowEngine.takeFrames["long.wav"] = 96000
        ShadowEngine.takeFrames["short.wav"] = 24000
        c.addTakeToTrack(1, "audio/long.wav", 0)
        c.addTakeToTrack(1, "audio/short.wav", 24000)
        c.addTakeToTrack(2, "audio/long.wav", 0)
        val before = c.song
        c.deleteClip(1, before.track(1)!!.clips.last().id)
        val clips = c.song.track(1)!!.clips
        assertEquals(listOf(0L, 48000L), clips.map { it.start })
        assertEquals(listOf(0L, 48000L), clips.map { it.srcStart })
        assertEquals(listOf(24000L, 48000L), clips.map { it.length })
        assertNotEquals(clips.first().uid, clips.last().uid)
        assertEquals(before.track(2), c.song.track(2))
        c.undo()
        assertEquals(before.track(1), c.song.track(1))
    }

    @Test fun duplicateBeatOwnsItsClipsPatternsAndPads() {
        val id = c.duplicateTrack(4)!!
        val copy = c.song.track(id)!!
        val pattern = c.song.pattern(copy.clips.single().pattern)!!
        assertEquals(id, pattern.track)
        assertNotEquals(1, pattern.id)
        assertNotEquals(1, copy.samples.single().id)
        assertEquals(copy.samples.single().id, pattern.hits.single().sample)
        assertEquals(c.song, songFromJson(c.song.toJson()))
        c.undo()
        assertNull(c.song.track(id))
    }

    @Test fun stoppingRecordAlsoStopsTheBacking() {
        ShadowEngine.recording = true
        ShadowEngine.transport = org.paw.app.TRANSPORT_RECORDING
        c.toggleRecord()
        assertFalse(ShadowEngine.recording)
        assertEquals(org.paw.app.TRANSPORT_STOPPED, ShadowEngine.transport)
    }

    @Test fun trackExportUsesOnlyTheSelectedStrip() = runBlocking {
        ShadowEngine.mixdownError = ""
        ShadowEngine.takeFrames["voice.wav"] = 48000
        c.addTakeToTrack(2, "audio/voice.wav", 0)
        c.updateTrack(2) { it.copy(mute = true, colorIndex = 3) }
        val before = c.song
        assertEquals(before, songFromJson(before.toJson()))
        val file = c.exportMixdown(org.paw.app.ExportKind.Wav24, trackId = 2)
        assertTrue(file!!.name.endsWith("Vox.wav"))
        assertTrue(c.lastExport!!.trackOnly)
        assertEquals(24, ShadowEngine.mixdownBits.last())
        assertTrue(ShadowEngine.mixdownTracks.any { it.startsWith("Vox ") })
        assertTrue(ShadowEngine.mixdownTracks.none { it.startsWith("Guitar ") || it.startsWith("Beats") })
        assertEquals(before, c.song)
    }

    @Test fun directPostUsesTheFinishedMixOnly() = runBlocking {
        ShadowEngine.mixdownError = "failed"
        assertNull(c.exportMixdown(forPost = true))
        assertNull(c.lastExport)
        assertTrue(ProjectStore(context).mixdownDir(c.projectDir).listFiles()!!.isEmpty())
        ShadowEngine.mixdownError = ""
        val file = c.exportMixdown(forPost = true)
        assertNotNull(c.message, file)
        assertTrue(file!!.isFile)
        assertEquals(file, c.lastExport?.file)
        assertTrue(c.lastExport!!.forPost)
    }

    @Test
    fun clipsStackInListOrder() {
        ShadowEngine.takeFrames["a.wav"] = 96000
        c.addTakeToTrack(1, "audio/a.wav", 0)
        c.addTakeToTrack(1, "audio/a.wav", 48000)
        c.addTakeToTrack(1, "audio/a.wav", 200000)
        val (first, second, far) = c.song.track(1)!!.clips
        assertEquals(listOf(first), c.clipsUnder(1, second.id))
        assertTrue(c.clipsUnder(1, far.id).isEmpty())
        assertEquals(0L, c.originalStartOf("audio/a.wav"))
        c.bringClipToTop(1, first.id)
        assertEquals(listOf(second, far, first), c.song.track(1)!!.clips)
        assertEquals(listOf(second), c.clipsUnder(1, first.id))
    }

    @Test
    fun samplesGoWhereTheyAreSent() {
        ShadowEngine.takeFrames["a.wav"] = 96000
        c.addTakeToTrack(1, "audio/a.wav", 0)
        val clipId = c.song.track(1)!!.clips.single().id
        val tracksBefore = c.song.tracks.size
        val onNew = c.sampleFromClip(1, clipId, null, "Snare")!!
        assertEquals(tracksBefore + 1, c.song.tracks.size)
        val newTrack = c.song.tracks.last()
        assertEquals(onNew, newTrack.samples.single().id)
        c.undo()
        assertEquals(tracksBefore, c.song.tracks.size)
        val onFive = c.sampleFromClip(1, clipId, 5, "Hat")!!
        c.renameSample(5, onFive, "Closed hat")
        assertEquals("Closed hat", c.song.track(5)!!.samples.single().name)
        assertNull(c.sampleFromClip(1, clipId, 2, "x"))
        assertEquals(4, c.firstBeatTrack())
    }

    @Test
    fun ideasGetUniqueNamesAndOneTrack() {
        val store = ProjectStore(context)
        val a = store.createIdea(duo, armed = true)
        val b = store.createIdea(null, armed = false)
        assertTrue(a.name.startsWith("Idea "))
        assertNotEquals(a.name, b.name)
        assertEquals(a.name, store.load(store.dirFor(a.name))!!.name)
        assertEquals(listOf("Track 1"), a.tracks.map { it.name })
        assertTrue(a.tracks[0].armed)
        assertEquals(duo, a.tracks[0].inputDevice)
        assertFalse(b.tracks[0].armed)
        assertEquals(InputDevice.Mic, b.tracks[0].inputDevice)
        store.dirFor(a.name).deleteRecursively()
        store.dirFor(b.name).deleteRecursively()
    }

    // ---- never lose a take ----

    @Test
    fun recordNeverLandsOnTheBeat() {
        ShadowEngine.takeFrames["import_beat.wav"] = 96000
        c.addTakeToTrack(2, "audio/import_beat.wav", 0)
        c.setBacking(2, true)
        c.selectedTrack = 2
        c.setArmed(1, true)
        c.toggleRecord()
        assertEquals(setOf(1), ShadowEngine.recordRequests.single())
        assertEquals(1, c.selectedTrack)
    }

    /** Where a clip's audio came from doesn't make its track the beat. */
    @Test
    fun anImportedVocalCanBeSungOver() {
        ShadowEngine.takeFrames["import_guest_verse.wav"] = 96000
        c.addTakeToTrack(2, "audio/import_guest_verse.wav", 0)
        c.selectedTrack = 2
        c.toggleRecord()
        assertEquals(setOf(2), ShadowEngine.recordRequests.single())
    }

    @Test
    fun songsFromBeforeTheRoleGetItRight() {
        fun saved(t: Track): Track {
            val o = Song(name = "s", tracks = listOf(t)).toJson()
            o.getJSONArray("tracks").getJSONObject(0).remove("backing")
            return songFromJson(o).tracks.single()
        }
        val file = Clip(id = 1, take = "audio/import_x.wav", srcStart = 0, length = 9_000, start = 0)
        val beat = Track(id = 1, name = "Beat", inputDevice = InputDevice.None, inputMode = INPUT_NONE, clips = listOf(file))
        assertTrue(saved(beat).backing)
        assertFalse(saved(beat.copy(inputDevice = InputDevice.Mic, inputMode = INPUT_CH1)).backing)
        assertFalse(saved(beat.copy(clips = listOf(file.copy(take = "audio/take_x_t1.wav")))).backing)
        // Once said, it stays said, whatever is on the track.
        val said = Song(name = "s", tracks = listOf(beat.copy(backing = false), beat.copy(id = 2, clips = emptyList(), backing = true)))
        assertEquals(listOf(false, true), songFromJson(said.toJson()).tracks.map { it.backing })
    }

    // Robolectric notes that a service was asked for and never runs it, which
    // is just what a phone that refuses it looks like.
    @Test
    fun aTakeWithoutItsServiceWarnsAndEndsWhenTheAppIsLeft() {
        ShadowEngine.recordToggle = 1
        c.selectedTrack = 1
        c.toggleRecord()
        ShadowEngine.transport = 2
        ShadowEngine.recording = true
        idle()
        assertFalse(c.takeNeedsScreen)
        repeat(12) { idle() }
        assertTrue(c.takeNeedsScreen)
        assertEquals(0, ShadowEngine.stops)
        c.hidden = true
        idle()
        assertEquals(1, ShadowEngine.stops)
        assertTrue(c.message!!.contains("Recording stopped"))
        idle()
        assertFalse(c.takeNeedsScreen)
    }

    @Test
    fun aProtectedTakeGoesOnOffScreen() {
        ShadowEngine.recordToggle = 1
        c.selectedTrack = 1
        c.toggleRecord()
        org.paw.app.RecordingService.state = org.paw.app.RecordingService.State.Up
        ShadowEngine.transport = 2
        ShadowEngine.recording = true
        c.hidden = true
        repeat(15) { idle() }
        assertFalse(c.takeNeedsScreen)
        assertEquals(0, ShadowEngine.stops)
        // Android takes the service away in the middle of it.
        org.paw.app.RecordingService.state = org.paw.app.RecordingService.State.Down
        idle()
        assertEquals(1, ShadowEngine.stops)
    }

    @Test
    fun stemsAreAllAsLongAsTheSongTogether() = runBlocking {
        take("a.wav", 96_000)
        c.addTakeToTrack(1, "audio/a.wav", 0)
        c.addTakeToTrack(2, "audio/a.wav", 48_000)
        ShadowEngine.mixdownError = ""
        ShadowEngine.measureResponse = ShadowEngine.measureResponse.replace("48000", "211337")
        val zip = c.exportMixdown(org.paw.app.ExportKind.Stems)
        assertNotNull(c.message, zip)
        assertEquals(listOf(211_337L, 211_337L, 211_337L), ShadowEngine.mixdownFrames)
        java.util.zip.ZipFile(zip!!).use { z -> assertEquals(3, z.size()) }
        // One that comes out short is an error, not a stem.
        ShadowEngine.mixdownShortBy = 1
        assertNull(c.exportMixdown(org.paw.app.ExportKind.Stems))
        assertTrue(c.message!!.contains("wrong length"))
    }

    @Test
    fun onlyASongThatOpensBecomesTheBackup() {
        val store = ProjectStore(context)
        val dir = store.dirFor("Backup")
        try {
            store.save(dir, song().copy(lyrics = "first"))
            store.save(dir, song().copy(lyrics = "second"))
            val main = java.io.File(dir, "project.json")
            // Ends like a manifest, and even parses, but is no song.
            for (bad in listOf("{ torn in the middle }", "{\"name\":\"x\"}", "", "{}")) {
                main.writeText(bad)
                assertEquals("first", store.load(dir)!!.lyrics)
                store.save(dir, song().copy(lyrics = "third"))
                assertEquals("third", store.load(dir)!!.lyrics)
                main.writeText("gone")
                assertEquals("after [$bad]", "first", store.load(dir)!!.lyrics)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aTakeSungRightIntoThePhoneGetsTheBoostThatFits() {
        c.selectedTrack = 3
        c.openStreams(9, 8, InputDevice.Mic, "phone")
        c.setMicBoost(16f)
        c.setArmed(3, true)
        c.toggleRecord()
        ShadowEngine.takeFrames["take_loud_t3.wav"] = 96000
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 3, 96000) to arrayOf("/any/audio/take_loud_t3.wav")
        until("less boost") { c.message.orEmpty().contains("less boost") }
        val clip = c.song.track(3)!!.clips.single()
        assertTrue("${clip.gain}", clip.gain in 0.5f..2f)
        assertEquals(clip.gain, c.song.takeGains[clip.take]!!, 1e-6f)
        assertEquals(clip.gain, ShadowEngine.clipGainsOf[3]!!.single(), 1e-6f)
    }

    // ---- microphones that come and go ----

    private val samson = InputDevice.Usb("Samson Q2U")
    private val withSamson = listOf(InputOption(samson, "Samson Q2U"), InputOption(InputDevice.Mic, "Phone mic"))
    private val phoneOnly = listOf(InputOption(InputDevice.Mic, "Phone mic"))

    /** What MainActivity does when a device comes or goes: tell, then open. */
    private fun SongController.connected(options: List<InputOption>) {
        inputOptions = options
        val input = options.first().device
        openStreams(if (input == InputDevice.Mic) 9 else 7, 8, input, if (input == InputDevice.Mic) org.paw.app.PHONE_SPEAKER else "usb:Samson Q2U")
    }

    @Test
    fun everyTrackGoesOverToAMicrophoneThatIsPluggedInAndBack() {
        val store = ProjectStore(context)
        val s = store.createVocalSession(InputDevice.Mic)
        val v = SongController(context, store, store.dirFor(s.name), s)
        try {
            v.start()
            v.connected(phoneOnly)
            val sings = v.song.tracks.filter { it.inputDevice != InputDevice.None }
            assertEquals(3, sings.size)
            assertTrue(sings.all { v.effectiveMode(it) == INPUT_CH1 })
            v.message = null
            v.connected(withSamson)
            assertTrue(sings.all { v.inputOf(it) == samson && v.effectiveMode(it) == INPUT_CH1 })
            assertEquals("Recording from Samson Q2U now", v.message)
            // Record goes to it at once, with nothing to set.
            ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
            v.selectedTrack = 3
            v.toggleRecord()
            assertFalse(v.startingRecord)
            assertEquals(setOf(3), ShadowEngine.recordRequests.single())
            v.connected(phoneOnly)
            assertTrue(sings.all { v.inputOf(it) == InputDevice.Mic && v.effectiveMode(it) == INPUT_CH1 })
            // Nothing about it is an edit, and the song says what it said.
            assertEquals(s.tracks.map { it.inputDevice }, v.song.tracks.map { it.inputDevice })
        } finally {
            v.stop()
            store.dirFor(s.name).deleteRecursively()
        }
    }

    @Test
    fun anOldSongFollowsWhateverItWasSetTo() {
        for (saved in listOf(InputDevice.Mic, InputDevice.AnyUsb, samson, duo)) {
            val t = Track(id = 1, name = "Lead", inputDevice = saved, inputMode = INPUT_CH1)
            assertEquals("$saved", samson, t.inputFrom(withSamson))
            assertEquals("$saved", InputDevice.Mic, t.inputFrom(phoneOnly))
        }
        // Two at once: the one it was recorded with.
        val both = listOf(InputOption(duo, "M-Track Duo")) + withSamson
        assertEquals(samson, Track(id = 1, name = "Lead", inputDevice = samson).inputFrom(both))
        assertEquals(InputDevice.None, Track(id = 1, name = "Beat", inputDevice = InputDevice.None, inputMode = INPUT_NONE).inputFrom(both))
    }

    @Test
    fun anInputPickedOverThePluggedOneStays() {
        c.inputOptions = withSamson
        c.setInput(1, InputDevice.Mic, INPUT_CH1)
        assertTrue(c.song.track(1)!!.inputPicked)
        assertEquals(InputDevice.Mic, c.inputOf(c.song.track(1)!!))
        assertEquals(c.song, songFromJson(c.song.toJson()))
        // Back on the one it would have had: it follows again.
        c.setInput(1, samson, INPUT_CH1)
        assertFalse(c.song.track(1)!!.inputPicked)
        c.inputOptions = phoneOnly
        assertEquals(InputDevice.Mic, c.inputOf(c.song.track(1)!!))
        // The only one there is isn't a choice against another.
        c.setInput(1, InputDevice.Mic, INPUT_CH1)
        assertFalse(c.song.track(1)!!.inputPicked)
        c.inputOptions = withSamson
        assertEquals(samson, c.inputOf(c.song.track(1)!!))
    }

    @Test
    fun aMicrophonePulledOutEndsTheTakeAndThePhoneDoesNotGoOnWithIt() {
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        c.selectedTrack = 1
        c.toggleRecord()
        ShadowEngine.recording = true
        idle()
        c.connected(phoneOnly)
        ShadowEngine.recording = false
        ShadowEngine.recEndReason = org.paw.app.REC_END_ROUTE
        ShadowEngine.takeFrames["take_quiet_t1.wav"] = 96000
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_quiet_t1.wav")
        idle()
        assertEquals(1, c.song.track(1)!!.clips.size)
        assertEquals(1, ShadowEngine.recordRequests.size)
        assertTrue(c.message.orEmpty(), c.message.orEmpty().contains("input was disconnected"))
    }

    @Test
    fun micTakesKeepTheirBoostOnTheClip() {
        c.selectedTrack = 3
        c.openStreams(9, 8, InputDevice.Mic, "phone")
        c.setMicBoost(20f)
        c.setArmed(3, true)
        c.toggleRecord()
        ShadowEngine.takeFrames["take_quiet_t3.wav"] = 96000
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 3, 96000) to arrayOf("/any/audio/take_quiet_t3.wav")
        idle()
        val clip = c.song.track(3)!!.clips.single()
        assertEquals(10f, clip.gain, 1e-4f)
        assertEquals(listOf(10f), ShadowEngine.clipGainsOf[3])
        // Turning the boost down later leaves the take as it was sung.
        c.setMicBoost(0f)
        assertEquals(10f, c.song.track(3)!!.clips.single().gain, 1e-4f)
        c.setClipGain(3, clip.id, 2f)
        assertEquals(2f, c.song.track(3)!!.clips.single().gain)
        c.splitClip(3, clip.id, clip.start + 48000)
        assertEquals(listOf(2f, 2f), c.song.track(3)!!.clips.map { it.gain })
        // Placed again it comes back at the level it was recorded for.
        c.addTakeToTrack(3, clip.take, 0)
        assertEquals(10f, c.song.track(3)!!.clips.last().gain, 1e-4f)
        assertEquals(c.song, songFromJson(c.song.toJson()))
    }

    @Test
    fun undoBringsBackADeletedRecording() {
        val dir = c.projectDir
        val file = java.io.File(dir, "audio/take_a_t1.wav").apply { writeBytes(ByteArray(500)) }
        ShadowEngine.takeFrames["take_a_t1.wav"] = 96000
        c.addTakeToTrack(1, "audio/take_a_t1.wav", 0)
        val id = c.song.track(1)!!.clips.single().id
        c.deleteClip(1, id)
        assertTrue(c.deleteRecording(c.allTakes().single { it.name == "take_a_t1.wav" }))
        assertFalse(file.exists())
        assertEquals(1, c.trashedCount())
        c.undo()
        assertEquals(1, c.song.track(1)!!.clips.size)
        assertTrue(file.exists())
        assertEquals(0, c.trashedCount())
    }

    @Test
    fun emptyingTheTrashDropsUndoStepsThatNeedIt() {
        java.io.File(c.projectDir, "audio/take_a_t1.wav").writeBytes(ByteArray(500))
        ShadowEngine.takeFrames["take_a_t1.wav"] = 96000
        c.renameTrack(2, "Kept")
        c.addTakeToTrack(1, "audio/take_a_t1.wav", 0)
        c.deleteClip(1, c.song.track(1)!!.clips.single().id)
        assertTrue(c.deleteRecording(c.allTakes().single { it.name == "take_a_t1.wav" }))
        c.emptyTrash()
        assertEquals(0, c.trashedCount())
        while (c.canUndo) {
            c.undo()
            assertTrue(c.song.track(1)!!.clips.isEmpty())
        }
        assertEquals("Vox", c.song.track(2)!!.name)
    }

    @Test
    fun anOlderSaveNeverLandsOnANewerOne() {
        val store = ProjectStore(context)
        val dir = store.dirFor("Order")
        try {
            val first = ProjectStore.nextSave()
            val second = ProjectStore.nextSave()
            assertTrue(store.save(dir, song().copy(lyrics = "new"), second))
            assertFalse(store.save(dir, song().copy(lyrics = "old"), first))
            assertEquals("new", store.load(dir)!!.lyrics)
            // A manifest cut short does not push out the good backup.
            store.save(dir, song().copy(lyrics = "newer"))
            val main = java.io.File(dir, "project.json")
            main.writeText(main.readText().take(200))
            assertTrue(store.opensFromBackup(dir))
            assertEquals("new", store.load(dir)!!.lyrics)
            store.save(dir, song().copy(lyrics = "newest"))
            main.writeText("{")
            assertEquals("new", store.load(dir)!!.lyrics)
            assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun everyTrackAndClipHasItsOwnIdentity() {
        ShadowEngine.takeFrames["a.wav"] = 96000
        c.addTakeToTrack(1, "audio/a.wav", 0)
        val clip = c.song.track(1)!!.clips.single()
        c.duplicateClip(1, clip.id)
        c.splitClip(1, clip.id, 48000)
        val uids = c.song.tracks.map { it.uid } + c.song.tracks.flatMap { t -> t.clips.map { it.uid } } + c.song.uid
        assertTrue(uids.none { it.isEmpty() })
        assertEquals(uids.size, uids.toSet().size)
        assertEquals(clip.uid, c.song.track(1)!!.clips.first { it.id == clip.id }.uid)
        assertEquals(c.song, songFromJson(c.song.toJson()).withUids())
    }

    // ---- the loop ----

    @Test
    fun theBeatGoesInAtBarOneAndRecordStaysOnTheVocal() {
        val store = ProjectStore(context)
        val s = store.createVocalSession(InputDevice.Mic)
        val v = SongController(context, store, store.dirFor(s.name), s)
        try {
            v.start()
            v.openStreams(9, 8, InputDevice.Mic, "phone")
            v.selectedTrack = 2
            v.seek(480000)
            ShadowEngine.takeFrames["import_Night_drive_140bpm.wav"] = 4_800_000
            v.placeBeat("audio/import_Night_drive_140bpm.wav")
            assertEquals(4, v.song.tracks.size)
            val beat = v.song.track(1)!!.clips.single()
            assertEquals(0L, beat.start)
            assertEquals(140f, v.song.tempoBpm)
            assertEquals(2, v.selectedTrack)
            v.toggleRecord()
            assertEquals(setOf(2), ShadowEngine.recordRequests.single())
            v.undo()
            assertTrue(v.song.track(1)!!.clips.isEmpty())
            assertEquals(120f, v.song.tempoBpm)
        } finally {
            v.stop()
            store.dirFor(s.name).deleteRecursively()
        }
    }

    @Test
    fun aSongWithoutABackingTrackGetsOneOnTop() {
        ShadowEngine.takeFrames["import_x.wav"] = 96000
        c.placeBeat("audio/import_x.wav")
        assertEquals("Beat", c.song.tracks.first().name)
        assertEquals(1, c.selectedTrack)
        c.undo()
        assertEquals("Guitar", c.song.tracks.first().name)
    }

    @Test
    fun fiveHandsFreePassesTrimLatencyAndBecomeOneUndoStep() {
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        ShadowEngine.songLate = 120
        val words = VocalPhrase(96_000, 192_000)
        c.recordLyric(2, words, 5)
        val frames = ShadowEngine.recordLimit
        assertEquals(480_600L, frames)
        ShadowEngine.takeFrames["take_five.wav"] = frames
        ShadowEngine.recordLoop = longArrayOf(words.start, words.end)
        ShadowEngine.recordResult = longArrayOf(words.start, 0, 1, 1, 2, frames) to arrayOf("/any/audio/take_five.wav")
        idle()
        val clips = c.song.track(2)!!.clips
        assertEquals(5, clips.size)
        assertEquals(List(5) { 600L + it * words.length }, clips.map { it.srcStart })
        assertTrue(clips.all { it.start == words.start && it.end == words.end })
        assertEquals(0, c.passGoal)
        c.undo()
        assertTrue(c.song.track(2)!!.clips.isEmpty())
    }

    @Test
    fun aLoopedTakeBecomesOneStackedClipPerPass() {
        c.setLoopRegion(96000, 192000)
        ShadowEngine.takeFrames["take_l_t1.wav"] = 288480
        ShadowEngine.recordLoop = longArrayOf(96000, 192000)
        ShadowEngine.recordResult = longArrayOf(96000, 0, 1, 1, 1, 288480) to arrayOf("/any/audio/take_l_t1.wav")
        idle()
        val clips = c.song.track(1)!!.clips
        assertEquals(3, clips.size)
        assertEquals(1 to clips.last().id, c.selectedClip)
        assertEquals(2, c.clipsUnder(1, clips.last().id).size)
        assertEquals(listOf(96000L, 96000L), clips.drop(1).map { it.length })
        c.undo()
        assertTrue(c.song.track(1)!!.clips.isEmpty())
    }

    @Test
    fun retakeGoesBackToWhereTheTakeStarted() {
        ShadowEngine.takeFrames["take_r_t1.wav"] = 96000
        c.selectedTrack = 1
        c.setArmed(1, true)
        assertFalse(c.canRetake)
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_r_t1.wav")
        idle()
        assertTrue(c.canRetake)
        ShadowEngine.playheadFrame = 144000
        c.retake()
        assertTrue(c.song.track(1)!!.clips.isEmpty())
        assertEquals(48000L, ShadowEngine.playheadFrame)
        assertEquals(setOf(1), ShadowEngine.recordRequests.single())
        c.undo()
        assertEquals("audio/take_r_t1.wav", c.song.track(1)!!.clips.single().take)
    }

    @Test
    fun retakeDuringATakeEndsItAndStartsOver() {
        ShadowEngine.takeFrames["take_r_t1.wav"] = 96000
        c.selectedTrack = 1
        c.setArmed(1, true)
        ShadowEngine.recording = true
        c.retake()
        assertEquals(1, ShadowEngine.stops)
        assertTrue(ShadowEngine.recordRequests.isEmpty())
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_r_t1.wav")
        idle()
        assertEquals(1, ShadowEngine.recordRequests.size)
        assertTrue(c.song.track(1)!!.clips.isEmpty())
    }

    @Test
    fun headphonesMidTakeCarryOnAsANewTakeInTime() {
        val prefs = org.paw.app.AppPrefs.of(context)
        prefs.setMeasuredLatency("usb:M-Track Duo|${duo.serialize()}", 480)
        prefs.setMeasuredLatency("bt:Buds|${duo.serialize()}", 9600)
        try {
            ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
            c.selectedTrack = 1
            c.toggleRecord()
            assertEquals(1, ShadowEngine.recordRequests.size)
            ShadowEngine.recording = true
            idle()
            // Bluetooth headphones connect: the activity reopens on them, the
            // engine ends the take as a route change, the poll collects it.
            c.openStreams(7, 9, duo, "bt:Buds")
            ShadowEngine.recording = false
            ShadowEngine.recEndReason = org.paw.app.REC_END_ROUTE
            ShadowEngine.takeFrames["take_a_t1.wav"] = 96000
            ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_a_t1.wav")
            idle()
            // Placed with the delay of the route it was sung through, not the
            // Bluetooth one that is open now.
            assertEquals(48000L - 480, c.song.track(1)!!.clips.single().start)
            // And the singer carries on, as a new take from the same spot.
            assertEquals(2, ShadowEngine.recordRequests.size)
            assertEquals(setOf(1), ShadowEngine.recordRequests.last())
            assertTrue(c.message.orEmpty().contains("carries on as a new take"))
        } finally {
            prefs.setMeasuredLatency("usb:M-Track Duo|${duo.serialize()}", 480)
        }
    }

    /** Two pieces of news about one take: neither wipes out the other. */
    @Test
    fun aHotTakeThatCarriesOnSaysBoth() {
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        c.selectedTrack = 1
        c.toggleRecord()
        ShadowEngine.recording = true
        idle()
        c.openStreams(7, 9, duo, "bt:Buds")
        ShadowEngine.recording = false
        ShadowEngine.recEndReason = org.paw.app.REC_END_ROUTE
        ShadowEngine.takeFrames["take_hot_t1.wav"] = 96000
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_hot_t1.wav")
        until("both said") { c.message.orEmpty().let { "carries on as a new take" in it && "limit of the input" in it } }
    }

    @Test
    fun aTakeTheUserStoppedDoesNotCarryOn() {
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        c.selectedTrack = 1
        c.toggleRecord()
        ShadowEngine.takeFrames["take_b_t1.wav"] = 96000
        ShadowEngine.recEndReason = org.paw.app.REC_END_ASKED
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_b_t1.wav")
        idle()
        assertEquals(1, c.song.track(1)!!.clips.size)
        assertEquals(1, ShadowEngine.recordRequests.size)
    }

    @Test
    fun unpluggedHeadphonesWithHearYourselfStopRatherThanHowl() {
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        c.selectedTrack = 1
        c.setMonitor(1, true)
        c.toggleRecord()
        c.openStreams(7, 1, duo, org.paw.app.PHONE_SPEAKER)
        ShadowEngine.takeFrames["take_c_t1.wav"] = 96000
        ShadowEngine.recEndReason = org.paw.app.REC_END_ROUTE
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_c_t1.wav")
        idle()
        assertEquals(1, c.song.track(1)!!.clips.size)
        assertEquals(1, ShadowEngine.recordRequests.size)
        assertTrue(c.message.orEmpty().contains("howl"))
    }

    @Test
    fun aTimingTestMovesTheTakesAfterIt() {
        ShadowEngine.latencyResult = 2400
        c.runLatencyTest()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val until = realMillis() + 2000
        while (c.latencyTesting && realMillis() < until) { idle(); Thread.sleep(10) }
        assertFalse(c.latencyTesting)
        c.setLatencyTrim(10)
        ShadowEngine.takeFrames["take_l_t1.wav"] = 96000
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_l_t1.wav")
        idle()
        val clip = c.song.track(1)!!.clips.single()
        assertEquals(48000L - 2400 - 480, clip.start)
        c.nudgeClip(1, clip.id, -5)
        assertEquals(48000L - 2400 - 480 - 240, c.song.track(1)!!.clips.single().start)
        c.setLatencyTrim(0)
        org.paw.app.AppPrefs.of(context).setMeasuredLatency("usb:M-Track Duo|${duo.serialize()}", 480)
    }

    /** Waits for the sampler's own thread to push a bank. */
    private fun awaitBank(): Int {
        val until = realMillis() + 2000
        while (ShadowEngine.bankSize < 0 && realMillis() < until) {
            idle()
            Thread.sleep(10)
        }
        return ShadowEngine.bankSize
    }

    @Test
    fun openingASongLoadsItsKit() {
        assertEquals(1, awaitBank())
    }

    @Test
    fun reopeningAfterStopLoadsTheKitAgain() {
        awaitBank()
        c.stop()
        ShadowEngine.bankSize = -1
        c.start()
        assertEquals(1, awaitBank())
    }

    @Test
    fun placingSkipsPastClipsAlreadyThere() {
        // At 120 bpm in 4/4 a bar is 96000 frames; Groove's clip fills bar 1.
        assertEquals(1, c.freeBarFor(4, 1))
        c.placePattern(4, 1)
        assertEquals(2, c.song.track(4)!!.clips.size)
        assertEquals(96000L, c.song.track(4)!!.clips.last().start)
        assertEquals(2, c.freeBarFor(4, 1))
    }

    @Test
    fun stackedPatternClipsCollapseToOne() {
        val beat = song().track(4)!!
        val stacked = beat.copy(clips = beat.clips + (2..10).map { beat.clips[0].copy(id = it) })
        val cleaned = song().withTrack(stacked).withoutStackedPatterns()
        assertEquals(1, cleaned.track(4)!!.clips.size)
        // A clip of the same pattern somewhere else stays.
        val moved = beat.copy(clips = beat.clips + beat.clips[0].copy(id = 2, start = 96000))
        assertEquals(2, song().withTrack(moved).withoutStackedPatterns().track(4)!!.clips.size)
    }

    // ---- racks ----

    private fun rack(track: Int = 2) = c.song.track(track)!!.rack!!

    /** The engine plays what the song says. */
    private fun assertInStep(track: Int = 2) = assertEquals(
        c.song.track(track)!!.effects.map { it.copy(note = null) }, ShadowEngine.chains[track])

    @Test
    fun depthMovesTheRunningChainAndIsOneStepToUndo() {
        c.applyVocalRack(2, VocalRack.CleanLead)
        assertInStep()
        val before = c.song.track(2)!!
        c.previewRack(2, 0.9f, 0.5f)
        assertEquals(before, c.song.track(2))
        assertNotEquals(before.effects, ShadowEngine.chains[2])
        c.setRack(2, 1f, 0.5f)
        assertInStep()
        assertEquals(before.rack!!.base.first(), c.song.track(2)!!.effects.first())
        // Back over a preview that went elsewhere and was let go at the start.
        c.previewRack(2, 0.1f, 0.2f)
        c.setRack(2, 0.5f, 0.5f)
        assertInStep()
        c.undo()
        assertInStep()
        c.undo()
        assertEquals(before, c.song.track(2))
        assertInStep()
        assertEquals(c.song, songFromJson(c.song.toJson()))
    }

    @Test
    fun anEditByHandIsTheRacksNewFullStrength() {
        until("effects scanned") { c.catalog.isNotEmpty() }
        c.applyVocalRack(2, VocalRack.CleanLead)
        val shown = c.song.track(2)!!.shownEffects
        c.setEffectState(2, 1, bypass = true, mix = shown[1].mix)
        assertEquals("a switch leaves Depth alone", 0.5f, rack().depth)
        assertTrue(c.song.track(2)!!.effects[1].bypass)
        c.beginGesture()
        c.setEffectValue(2, 0, 1, 95f)
        assertInStep()
        assertEquals(1f, rack().depth)
        assertEquals("Clean lead, changed", rack().name)
        assertEquals(shown.drop(2), c.song.track(2)!!.shownEffects.drop(2))
        c.removeEffect(2, 1)
        c.moveEffect(2, 0, 1)
        c.addEffect(2, c.plugin("builtin:paw_chorus")!!)
        assertInStep()
        // The trim stays last and out of sight.
        assertEquals("builtin:paw_gain", c.song.track(2)!!.effects.last().pluginId)
        assertEquals("builtin:paw_chorus", c.song.track(2)!!.shownEffects.last().pluginId)
        assertEquals("Clean lead, changed", rack().name)
    }

    /** At arm's length a phone hears a voice near -65: brought only part of the
     *  way to the level the racks are set for, no compressor ever acted. */
    @Test
    fun aVeryQuietTakeStillReachesTheCompressors() {
        take("far_t2.wav", 480_000)
        ShadowEngine.voiceLevels["far_t2.wav"] = -66f
        ShadowEngine.peak = 0.0022f
        c.applyVocalRack(2, VocalRack.CleanLead)
        c.addTakeToTrack(2, "audio/far_t2.wav", 0)
        until("matched") { c.song.track(2)!!.clips.single().gain > 2f }
        assertEquals(46.0, 20 * kotlin.math.log10(c.song.track(2)!!.clips.single().gain.toDouble()), 0.05)
        assertTrue(c.message, c.message!!.contains("turned up by 46 dB"))
        // And the slider can hold such a level without letting it drop.
        c.setClipGain(2, c.song.track(2)!!.clips.single().id, 400f)
        assertEquals(400f, c.song.track(2)!!.clips.single().gain)
    }

    @Test
    fun takesAreBroughtToOneLevelUnlessSetByHand() {
        take("hot_t2.wav", 480_000); take("quiet_t2.wav", 480_000); take("own_t2.wav", 480_000); take("noise_t2.wav", 480_000)
        ShadowEngine.voiceLevels += mapOf("hot_t2.wav" to -8f, "quiet_t2.wav" to -34f, "own_t2.wav" to -8f)
        ShadowEngine.peak = 0.1f
        for ((i, f) in listOf("hot_t2.wav", "quiet_t2.wav", "own_t2.wav", "noise_t2.wav").withIndex()) c.addTakeToTrack(2, "audio/$f", i * 480_000L)
        c.setClipGain(2, c.song.track(2)!!.clips[2].id, 0.7f)
        val before = c.song.track(2)!!
        c.applyVocalRack(2, VocalRack.CleanLead)
        until("matched") { rack().trimDb != null }
        val (hot, quiet, own, noise) = c.song.track(2)!!.clips.map { it.gain }
        assertEquals(-12.0, 20 * kotlin.math.log10(hot.toDouble()), 0.01)
        assertEquals(14.0, 20 * kotlin.math.log10(quiet.toDouble()), 0.01)
        assertEquals(0.7f, own)
        assertEquals(1f, noise)
        // It came with the rack and goes with it.
        c.undo()
        assertEquals(before, c.song.track(2))
    }

    @Test
    fun matchingNeverPushesAPeakOverFull() {
        take("peaky_t2.wav", 480_000)
        ShadowEngine.voiceLevels["peaky_t2.wav"] = -40f
        ShadowEngine.peak = 0.49f
        c.addTakeToTrack(2, "audio/peaky_t2.wav", 0)
        c.applyVocalRack(2, VocalRack.Doubles)
        until("matched") { rack().trimDb != null }
        assertEquals(2f, c.song.track(2)!!.clips.single().gain, 1e-4f)
    }

    @Test
    fun theTrimMakesUpForTheChainAndCompareTakesItAllOut() {
        take("a_t2.wav", 960_000)
        c.addTakeToTrack(2, "audio/a_t2.wav", 0)
        ShadowEngine.measureQueue += listOf(-20.0, -23.46)
        c.applyVocalRack(2, VocalRack.WarmLead)
        until("measured") { rack().trimDb != null }
        assertEquals(3.5f, rack().trimDb!!, 1e-4f)
        assertInStep()
        assertTrue(ShadowEngine.mixdownTracks.toList().let { it.size == 2 && it[0].contains("fx=0") && it[1].contains("fx=${rack().base.size}") })
        val saved = c.song
        c.compare(2)
        assertEquals(2, c.comparing)
        assertTrue(ShadowEngine.chains[2]!!.all { it.bypass })
        assertEquals(saved, c.song)
        c.stopComparing()
        assertInStep()
        // An edit or an undo ends it too, with the chain back in step.
        c.compare(2)
        c.setRack(2, 0.7f, 0.5f)
        assertNull(c.comparing)
        assertInStep()
        c.compare(2)
        c.undo()
        assertNull(c.comparing)
        assertInStep()
    }

    @Test
    fun aTakeThatLandsOnARackIsMatched() {
        c.applyVocalRack(1, VocalRack.CleanLead)
        ShadowEngine.takeFrames["take_new_t1.wav"] = 480_000
        ShadowEngine.voiceLevels["take_new_t1.wav"] = -26f
        ShadowEngine.peak = 0.1f
        ShadowEngine.recordResult = longArrayOf(0, 0, 1, 1, 1, 480_000) to arrayOf("/any/audio/take_new_t1.wav")
        until("matched") { c.song.track(1)!!.clips.singleOrNull()?.let { it.gain > 1.9f } == true }
        until("measured") { rack(1).trimDb != null }
        c.undo()
        assertTrue(c.song.track(1)!!.clips.isEmpty())
    }

    @Test
    fun myOwnRacksAreThereInEverySong() {
        val store = ProjectStore(context)
        val file = java.io.File(store.root, "vocal-racks.json")
        file.delete()
        try {
            c.applyVocalRack(2, VocalRack.SouthWicked)
            c.setRack(2, 0.8f, 0.3f)
            c.saveRack(2, "  My lead ")
            until("saved") { c.savedRacks.isNotEmpty() }
            assertEquals("My lead", rack().name)
            assertEquals(listOf("My lead"), store.loadRacks()!!.map { it.name })
            assertTrue(c.applyRack(1, c.savedRacks.single()))
            assertEquals(c.song.track(2)!!.shownEffects, c.song.track(1)!!.shownEffects)
            // The same name again replaces it.
            c.setRack(1, 0.2f, 0.3f)
            c.saveRack(1, "my LEAD")
            until("replaced") { c.savedRacks.single().depth == 0.2f }
            // A file that can't be read is never written over.
            file.writeText("{ not racks")
            assertNull(store.loadRacks())
            store.saveRacks(emptyList())
            assertEquals("{ not racks", store.root.listFiles { f -> f.name.startsWith("vocal-racks unreadable") }!!.single().readText())
            c.deleteRack("my LEAD")
            until("deleted") { c.savedRacks.isEmpty() }
        } finally {
            store.root.listFiles { f -> f.name.startsWith("vocal-racks") }?.forEach { it.delete() }
        }
    }

    /** An EQ saved before it had a Level, an echo before it had cuts. */
    @Test
    fun aSettingAnOlderSongDoesntHaveCanBeTurned() {
        until("effects scanned") { c.catalog.isNotEmpty() }
        val bands = listOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f)
        c.updateTrack(2) { it.copy(effects = listOf(Effect("builtin:paw_eq8", bands), Effect("builtin:paw_delay", listOf(250f, 30f, 20f)))) }
        c.setEffectValue(2, 0, 8, 1.7f)
        c.setEffectValue(2, 1, 4, 1500f)
        val (eq, echo) = c.song.track(2)!!.effects
        assertEquals(bands + 1.7f, eq.values)
        assertEquals(listOf(250f, 30f, 20f, 20f, 1500f, 0f, 0f), echo.values)
    }

    /** An echo set as a note stays that note at every tempo, undone too. */
    @Test
    fun echoesFollowTheTempo() {
        until("effects scanned") { c.catalog.isNotEmpty() }
        c.setTempo(90f)
        c.applyVocalRack(2, VocalRack.CleanRap)
        fun echo() = c.song.track(2)!!.effects.single { it.pluginId == DELAY_ID }
        assertEquals(166.67f, echo().values[0], 0.01f)
        assertInStep()
        c.setTempo(120f)
        assertEquals(125f, echo().values[0], 0.01f)
        assertEquals(125f, rack().base.single { it.pluginId == DELAY_ID }.values[0], 0.01f)
        assertInStep()
        assertEquals(c.song, songFromJson(c.song.toJson()))
        c.undo()
        assertEquals(166.67f, echo().values[0], 0.01f)
        assertInStep()
        // Another note, then ms: those stand still.
        val at = c.song.track(2)!!.shownEffects.indexOfFirst { it.pluginId == DELAY_ID }
        c.setEffectValue(2, at, 0, NoteLength.Eighth.ms(90f), NoteLength.Eighth)
        assertEquals(333.33f, echo().values[0], 0.01f)
        c.setEffectValue(2, at, 0, 300f)
        c.setTempo(60f)
        assertEquals(300f, echo().values[0])
        assertNull(echo().note)
        assertInStep()
    }

    /** From the list an effect comes set to be heard, and in the song's time. */
    @Test
    fun anAddedEffectStartsWhereItCanBeHeard() {
        until("effects scanned") { c.catalog.isNotEmpty() }
        c.setTempo(90f)
        for (e in LibraryEffect.entries) c.addEffect(3, c.plugin(e.id)!!)
        assertInStep()
        val chain = c.song.track(3)!!.shownEffects
        assertEquals(LibraryEffect.entries.map { it.id }, chain.takeLast(LibraryEffect.entries.size).map { it.pluginId })
        fun one(e: LibraryEffect) = c.song.track(3)!!.shownEffects.last { it.pluginId == e.id }
        assertEquals(listOf(10f, -3f), one(LibraryEffect.Fast).values.take(2))
        assertEquals(166.67f, one(LibraryEffect.Gater).values[0], 0.01f)
        c.setTempo(120f)
        assertEquals(125f, one(LibraryEffect.Gater).values[0], 0.01f)
        assertEquals(500f, one(LibraryEffect.Pumper).values[0], 0.01f)
        assertEquals(500f, one(LibraryEffect.Reverser).values[0], 0.01f)
        assertInStep()
        assertEquals(c.song, songFromJson(c.song.toJson()))
    }

    /** Harmonies sing in the key the song is tuned to, whoever sets it. */
    @Test
    fun harmoniesFollowTheSongsKey() {
        until("effects scanned") { c.catalog.isNotEmpty() }
        c.switchTune(2, true)
        c.setTune(2, c.song.track(2)!!.tune!!.copy(key = 5, scale = TuneScale.Minor))
        c.addEffect(3, c.plugin(HARMONY_ID)!!)
        fun key() = c.song.track(3)!!.shownEffects.single { it.pluginId == HARMONY_ID }.values.take(2)
        assertEquals(listOf(5f, TuneScale.Minor.ordinal.toFloat()), key())
        c.setTune(2, c.song.track(2)!!.tune!!.copy(key = 9))
        assertEquals(listOf(9f, TuneScale.Minor.ordinal.toFloat()), key())
        assertInStep()
        c.setTune(2, c.song.track(2)!!.tune!!.copy(scale = TuneScale.All))
        assertEquals("every note is no key", listOf(9f, TuneScale.Minor.ordinal.toFloat()), key())
        c.undo()
        c.undo()
        assertEquals(listOf(5f, TuneScale.Minor.ordinal.toFloat()), key())
        assertInStep()
    }

    @Test
    fun depthWorksOnAChainFromAnOlderSong() {
        until("effects scanned") { c.catalog.isNotEmpty() }
        c.addEffect(2, c.plugin("builtin:paw_comp")!!)
        assertNull(c.song.track(2)!!.rack)
        val comp = c.song.track(2)!!.effects.single()
        c.setRack(2, 0.4f, 1f)
        assertInStep()
        assertEquals("Your chain", rack().name)
        assertFalse(rack().matchTakes)
        assertEquals(1f + (comp.values[1] - 1f) * 0.4f, c.song.track(2)!!.effects.first().values[1], 1e-4f)
        c.setRack(2, 1f, 1f)
        assertEquals(comp, c.song.track(2)!!.effects.first())
    }

    @Test
    fun dryStemsLeaveTheMixOut() = runBlocking {
        take("a.wav", 96_000)
        c.addTakeToTrack(2, "audio/a.wav", 0)
        c.updateTrack(2) { it.copy(gain = 0.3f, pan = -0.5f) }
        c.applyVocalRack(2, VocalRack.CleanLead)
        until("tuned") { rack().trimDb != null }
        ShadowEngine.mixdownError = ""
        ShadowEngine.mixdownTracks.clear()
        val zip = c.exportMixdown(org.paw.app.ExportKind.DryStems)
        assertNotNull(c.message, zip)
        assertTrue(zip!!.name.contains("dry stems"))
        assertTrue(ShadowEngine.mixdownTracks.toList().filter { it.startsWith("Vox") }.let { v -> v.isNotEmpty() && v.all { it == "Vox fx=0 gain=1.0 pan=0.0" } })
    }

    // ---- pitch correction ----

    private fun tune(track: Int = 2) = c.song.track(track)!!.tune!!

    private fun beat(vararg key: Float) {
        take("import_beat.wav", 960_000)
        ShadowEngine.keys["import_beat.wav"] = key
        c.updateTrack(1) { it.copy(backing = true) }
        c.addTakeToTrack(1, "audio/import_beat.wav", 0)
    }

    @Test
    fun switchingTuningOnTakesTheKeyOfTheBeat() {
        beat(9f, 1f, 438f, 0.9f)
        c.switchTune(2, true)
        assertInStep()
        until("key found") { tune().key == 9 }
        assertEquals(TuneScale.Minor, tune().scale)
        assertEquals(438f, tune().a4)
        assertInStep()
        assertTrue(c.message!!, c.message!!.contains("A minor"))
        // Off keeps the settings; one step takes the whole thing away again.
        c.switchTune(2, false)
        assertTrue(ShadowEngine.chains[2]!!.first().bypass)
        assertEquals(9, tune().key)
        c.undo()
        assertTrue(tune().on)
        c.undo()
        assertNull(c.song.track(2)!!.tune)
        assertInStep()
    }

    @Test
    fun noClearKeyLeavesEveryNoteAndSaysSo() {
        beat()
        c.switchTune(2, true)
        until("listened") { c.message?.startsWith("No clear key") == true }
        assertEquals(TuneScale.All, tune().scale)
        assertFalse(c.findingKey)
    }

    @Test
    fun theKeyIsTheSongsAndTheSpeedIsTheTracks() {
        c.updateTrack(1) { it.copy(backing = false) }
        c.switchTune(1, true)
        c.setTune(1, tune(1).copy(key = 4, scale = TuneScale.MinorFive, speedMs = 4f))
        c.switchTune(2, true)
        assertEquals(4, tune(2).key)
        assertEquals(40f, tune(2).speedMs)
        val before = c.song
        c.setTune(2, tune(2).copy(key = 7))
        assertEquals(7, tune(1).key)
        assertEquals(4f, tune(1).speedMs)
        assertInStep(1); assertInStep(2)
        c.undo()
        assertEquals(before, c.song)
        assertInStep(1); assertInStep(2)
    }

    @Test
    fun tuningAndRackKeepOutOfEachOthersWay() {
        until("effects scanned") { c.catalog.isNotEmpty() }
        c.applyVocalRack(2, VocalRack.CleanLead)
        val rackOnly = c.song.track(2)!!
        c.switchTune(2, true)
        assertEquals(rackOnly.rack, rack())
        assertEquals(rackOnly.shownEffects, c.song.track(2)!!.shownEffects)
        assertInStep()
        val t = tune()
        // Every way of touching the rack finds the right slot of the chain.
        c.previewRack(2, 0.9f, 0.1f); c.setRack(2, 0.8f, 0.4f); assertInStep()
        c.previewEffectValue(2, 0, 1, 300f); c.beginGesture(); c.setEffectValue(2, 0, 1, 95f); assertInStep()
        c.setEffectState(2, 1, bypass = true, mix = 1f); assertInStep()
        c.moveEffect(2, 0, 1); c.removeEffect(2, 2); assertInStep()
        c.compare(2)
        assertFalse("tuning has its own switch", ShadowEngine.chains[2]!!.first().bypass)
        assertTrue(ShadowEngine.chains[2]!!.drop(1).all { it.bypass })
        c.stopComparing(); assertInStep()
        c.applyVocalRack(2, VocalRack.Doubles)
        assertInStep()
        assertEquals(t, tune())
        // A slider let go where it started brings the voice back with it.
        c.previewTune(2, t.copy(speedMs = 4f))
        c.setTune(2, t.copy(speedMs = 200f)); assertInStep()
        assertEquals("Doubles", rack().name)
        assertEquals(c.song, songFromJson(c.song.toJson()))
        // What "mine" keeps is the rack.
        assertTrue(c.song.track(2)!!.asRack().base.none { it.pluginId == TUNE_ID })
    }

    @Test
    fun tuningGoesIntoTheMixAndNotIntoDryStems() = runBlocking {
        take("a.wav", 96_000)
        c.addTakeToTrack(2, "audio/a.wav", 0)
        c.switchTune(2, true)
        ShadowEngine.mixdownError = ""
        ShadowEngine.mixdownTracks.clear()
        assertNotNull(c.message, c.exportMixdown(org.paw.app.ExportKind.Stems))
        assertTrue(ShadowEngine.mixdownTracks.any { it.startsWith("Vox fx=1") })
        ShadowEngine.mixdownTracks.clear()
        assertNotNull(c.message, c.exportMixdown(org.paw.app.ExportKind.DryStems))
        assertTrue(ShadowEngine.mixdownTracks.none { it.startsWith("Vox fx=1") })
    }

    @Test
    fun aBeatsTempoIsOfferedAndNeverTaken() {
        take("new_beat.wav", 960_000)
        ShadowEngine.tempos["new_beat.wav"] = floatArrayOf(92.5f, 0.8f)
        ShadowEngine.keys["new_beat.wav"] = floatArrayOf(9f, 1f, 440f, 0.9f)
        val was = c.song.tempoBpm
        c.placeBeat("audio/new_beat.wav")
        until("listened") { c.beatFound != null }
        assertEquals(92.5f, c.beatFound!!.bpm)
        assertEquals("A minor", c.beatFound!!.key!!.keyName)
        assertEquals(was, c.song.tempoBpm)
        val before = c.song
        c.useBeatTempo(92.5f)
        assertEquals(92.5f, c.song.tempoBpm)
        assertNull(c.beatFound)
        c.undo()
        assertEquals(before, c.song)
        // One that keeps no tempo and no key says nothing.
        take("hum.wav", 960_000)
        c.placeBeat("audio/hum.wav")
        for (i in 0..5) { Thread.sleep(20); org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        assertNull(c.beatFound)
    }

    // ---- sung without headphones ----

    @Test
    fun aTakeOverTheSpeakerKeepsWhatWasPlayed() {
        fun record(route: String): String {
            c.openStreams(9, 8, InputDevice.Mic, route)
            ShadowEngine.recordToggle = 1
            c.updateTrack(2) { it.copy(inputDevice = InputDevice.Mic, inputMode = INPUT_CH1, inputPicked = true) }
            c.setArmed(2, true)
            c.selectedTrack = 2
            c.toggleRecord()
            until("started") { ShadowEngine.recordRequests.isNotEmpty() }
            ShadowEngine.recordRequests.clear()
            return ShadowEngine.playedDir
        }
        assertEquals("", record("usb:M-Track Duo"))
        assertTrue(record("phone").endsWith("/played"))
        c.setMonitor(2, true)
        assertEquals("the voice itself would be in it", "", record("phone"))
        assertTrue(c.message!!, c.message!!.contains("howl"))
    }

    @Test
    fun theBeatComesOutOfATakeAndTheRecordingStays() {
        val played = java.io.File(c.projectDir, "played").apply { mkdirs() }
        java.io.File(played, "take_new.wav").writeBytes(ByteArray(500))
        ShadowEngine.takeFrames["take_new_t1.wav"] = 480_000
        ShadowEngine.takeFrames["take_new.wav"] = 480_000
        ShadowEngine.peak = 0.4f
        java.io.File(c.projectDir, "audio/take_new_t1.wav").apply { parentFile!!.mkdirs() }.writeBytes(ByteArray(500))
        ShadowEngine.recordResult = longArrayOf(0, 0, 1, 1, 1, 480_000) to arrayOf("/any/audio/take_new_t1.wav")
        until("offered") { c.sungOpen != null }
        val (track, clip) = c.sungOpen!!
        val before = c.song
        assertTrue(c.canRemoveBeat(c.song.track(track)!!.clips.single()))
        c.removeBeat(track, clip)
        assertNull(c.sungOpen)
        until("rendered") { c.song.track(track)!!.clips.single().take.contains("edit-") }
        assertTrue(ShadowEngine.renders.last(), ShadowEngine.renders.last().endsWith("without take_new.wav"))
        val now = c.song.track(track)!!.clips.single()
        assertTrue(c.renderOf(now).beatRemoved)
        assertEquals(c.song, songFromJson(c.song.toJson()))
        // More can be done to it, from the recording again.
        c.renderClip(track, now.id) { it.copy(cleaned = true) }
        until("again") { c.renderOf(c.song.track(track)!!.clips.single()).cleaned }
        assertTrue(ShadowEngine.renders.last().startsWith("take_new_t1.wav") && ShadowEngine.renders.last().endsWith("cleaned without take_new.wav"))
        c.undo(); c.undo()
        assertEquals(before.track(track)!!.clips, c.song.track(track)!!.clips)
    }

    @Test
    fun nothingPlayedNothingOffered() {
        val file = java.io.File(c.projectDir, "played/take_hush.wav").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(500)) }
        ShadowEngine.takeFrames["take_hush_t1.wav"] = 480_000
        ShadowEngine.takeFrames["take_hush.wav"] = 480_000
        ShadowEngine.peak = 0f
        ShadowEngine.recordResult = longArrayOf(0, 0, 1, 1, 1, 480_000) to arrayOf("/any/audio/take_hush_t1.wav")
        until("cleared") { !file.exists() }
        assertNull(c.sungOpen)
    }

    // ---- clip editing ----

    private fun take(name: String, frames: Long): String {
        java.io.File(c.projectDir, "audio/$name").writeBytes(ByteArray(500))
        ShadowEngine.takeFrames[name] = frames
        return "audio/$name"
    }

    /** Runs the main thread until work on others has come back to it. */
    private fun until(what: String, test: () -> Boolean) {
        val end = realMillis() + 5_000
        while (!test()) {
            assertTrue("timed out: $what", realMillis() < end)
            Thread.sleep(5)
            idle()
        }
    }

    @Test
    fun placingAClipMovesItAndWhatLandsOnTopIsHeard() {
        val a = take("a.wav", 96_000)
        c.addTakeToTrack(1, a, 0)
        c.addTakeToTrack(1, a, 200_000)
        val (first, second) = c.song.track(1)!!.clips
        // Clear of everything: the order stays.
        c.placeClip(1, first.id, 1, 400_000)
        assertEquals(listOf(first.id, second.id), c.song.track(1)!!.clips.map { it.id })
        // Onto the other one: it goes on top.
        c.placeClip(1, first.id, 1, 210_000)
        assertEquals(listOf(second.id, first.id), c.song.track(1)!!.clips.map { it.id })
        c.placeClip(1, first.id, 2, 5)
        assertEquals(listOf(second.id), c.song.track(1)!!.clips.map { it.id })
        assertEquals(5L, c.song.track(2)!!.clips.single().start)
        assertEquals(2 to first.id, c.selectedClip)
        repeat(3) { c.undo() }
        assertEquals(listOf(first, second), c.song.track(1)!!.clips)
        // Audio on a beat track and a pattern on another's: neither.
        val before = c.song
        c.placeClip(1, first.id, 4, 0)
        c.placeClip(4, 1, 5, 0)
        assertEquals(before.tracks, c.song.tracks)
    }

    @Test
    fun aCopyOutlivesItsOriginal() {
        val a = take("a.wav", 96_000)
        c.addTakeToTrack(1, a, 0)
        val clip = c.song.track(1)!!.clips.single()
        c.setClipFades(1, clip.id, 100, 200)
        c.copyClip(1, clip.id)
        c.deleteClip(1, clip.id)
        assertTrue(c.deleteRecording(c.allTakes().single { it.name == "a.wav" }))
        assertTrue(c.canPasteOn(c.song.track(2)!!))
        assertFalse(c.canPasteOn(c.song.track(4)!!))
        c.pasteClip(2, 7_000)
        val pasted = c.song.track(2)!!.clips.single()
        assertEquals(7_000L, pasted.start)
        assertEquals(200L, pasted.fadeOut)
        assertTrue(java.io.File(c.projectDir, a).exists())
        // Patterns play one track's sounds, and are pasted back there only.
        c.copyClip(4, 1)
        assertTrue(c.canPasteOn(c.song.track(4)!!))
        assertFalse(c.canPasteOn(c.song.track(5)!!))
        assertFalse(c.canPasteOn(c.song.track(1)!!))
    }

    @Test
    fun editsStartFromTheRecordingAndGoBackToIt() {
        val a = take("a.wav", 1_000_000)
        c.addTakeToTrack(1, a, 10_000)
        val id = c.song.track(1)!!.clips.single().id
        c.trimClipLeft(1, id, 210_000)
        c.trimClipRight(1, id, 310_000)
        c.setClipGain(1, id, 3f)
        val plain = c.song.track(1)!!.clips.single()
        fun clip() = c.song.track(1)!!.clips.single()

        c.renderClip(1, id) { it.copy(semitones = 2f) }
        until("transposed") { c.renderingClip == null && clip().take != a }
        // Two seconds are kept either side, so the edges can still be pulled out.
        assertEquals("a.wav 104000+292000 semis=2.0 x1.0", ShadowEngine.renders.single())
        assertEquals(96_000L, clip().srcStart)
        assertEquals(plain.length, clip().length)
        assertEquals(plain.start, clip().start)
        assertEquals(3f, clip().gain)
        assertTrue(isRenderedTake(clip().take))
        assertFalse(c.deleteRecording(c.allTakes().single { it.name == "a.wav" }))

        // On top of that a stretch: made from the recording, not from the copy.
        c.renderClip(1, id) { it.copy(stretch = 1.5f) }
        until("stretched") { c.renderingClip == null && clip().length != plain.length }
        assertEquals("a.wav 104000+292000 semis=2.0 x1.5", ShadowEngine.renders.last())
        assertEquals(150_000L, clip().length)
        assertEquals(144_000L, clip().srcStart)
        assertEquals(2, c.song.renders.size)

        // All taken back: the recording itself, at the same place in it.
        c.renderClip(1, id) { Render(source = it.source) }
        idle()
        assertEquals(plain.copy(uid = clip().uid), clip())
        assertEquals(2, ShadowEngine.renders.size)
        c.undo()
        assertEquals(150_000L, clip().length)
        assertEquals(1.5f, c.renderOf(clip()).stretch)
        assertEquals(c.song, songFromJson(c.song.toJson()))
    }

    @Test
    fun aFailedOrOvertakenEditLeavesTheClipAlone() {
        val a = take("a.wav", 480_000)
        c.addTakeToTrack(1, a, 0)
        val before = c.song.track(1)!!.clips.single()
        ShadowEngine.renderError = "storage is full or failing"
        c.renderClip(1, before.id) { it.copy(reversed = true) }
        until("failed") { c.renderingClip == null }
        assertEquals(before, c.song.track(1)!!.clips.single())
        assertTrue(c.message!!.contains("storage is full"))
        // Trimmed while the edit ran.
        ShadowEngine.renderError = ""
        val gate = java.util.concurrent.CountDownLatch(1)
        ShadowEngine.renderGate = gate
        c.renderClip(1, before.id) { it.copy(reversed = true) }
        c.trimClipRight(1, before.id, 200_000)
        gate.countDown()
        until("overtaken") { c.renderingClip == null }
        assertEquals(a, c.song.track(1)!!.clips.single().take)
        assertEquals(200_000L, c.song.track(1)!!.clips.single().length)
    }

    @Test
    fun anEditedBeatIsStillTheBeat() {
        val beat = take("import_loop.wav", 480_000)
        c.placeBeat(beat)
        val track = c.song.tracks.first()
        c.renderClip(track.id, track.clips.single().id) { it.copy(semitones = -1f) }
        until("transposed") { c.renderingClip == null && c.song.tracks.first().clips.single().take != beat }
        assertTrue(c.song.tracks.first().backing)
        assertTrue(isRenderedTake(c.song.tracks.first().clips.single().take))
    }

    @Test
    fun normalizingSetsThePeakJustUnderFull() {
        val a = take("a.wav", 480_000)
        c.addTakeToTrack(1, a, 0)
        val id = c.song.track(1)!!.clips.single().id
        ShadowEngine.peak = 0.25f
        c.normalizeClip(1, id)
        until("normalized") { c.song.track(1)!!.clips.single().gain != 1f }
        assertEquals(0.891f, 0.25f * c.song.track(1)!!.clips.single().gain, 0.001f)
        ShadowEngine.peak = 0f
        c.message = null
        c.normalizeClip(1, id)
        until("silence") { c.message != null }
        assertEquals(0.891f, 0.25f * c.song.track(1)!!.clips.single().gain, 0.001f)
    }
}
