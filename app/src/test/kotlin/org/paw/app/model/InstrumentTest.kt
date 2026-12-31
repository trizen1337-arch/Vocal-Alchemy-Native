package org.paw.app.model

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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

// Instrument tracks: the notes in the song, what the engine is given for
// them, playing them in, and the sounds they use. The synth itself is checked
// by the native programs and on a running Android.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowEngine::class])
class InstrumentTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var c: SongController
    private lateinit var store: ProjectStore

    // 120 BPM: a beat is 24,000 frames, a tick 25, a bar 96,000.
    @Before
    fun setUp() {
        ShadowEngine.reset()
        org.paw.app.RecordingService.state = org.paw.app.RecordingService.State.Down
        store = ProjectStore(context)
        File(store.root, "sounds").deleteRecursively()
        val dir = store.dirFor("Keys")
        dir.deleteRecursively()
        val song = Song(
            name = "Keys", tempoBpm = 120f, countInBars = 1,
            tracks = listOf(Track(id = 1, name = "Vox", inputDevice = InputDevice.Mic, inputMode = INPUT_CH1, armed = true)),
            nextTrackId = 2, nextClipId = 1, nextPatternId = 1,
        )
        store.save(dir, song)
        c = SongController(context, store, dir, song)
        c.start()
        c.openStreams(7, 8, InputDevice.Mic, "mic")
        c.tidyNotes = true
    }

    @After
    fun tearDown() = c.letGo()

    private fun until(what: String, test: () -> Boolean) {
        // The first one unpacks the sounds.
        val end = realMillis() + 20_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            if (test()) return
            assertTrue("timed out: $what. ${c.message}", realMillis() < end)
            Thread.sleep(10)
        }
    }

    private fun track(id: Int) = c.song.track(id)!!
    private fun heard(id: Int) = ShadowEngine.clipsOf[id].orEmpty()
    private val melody = listOf(Note(0, 480, 60), Note(960, 480, 64, 80), Note(1920, 960, 67, 120))

    /** An instrument with [melody] in one bar at the start, and heard. */
    private fun keys(): Pair<Int, Int> {
        val id = c.addInstrumentTrack()
        val part = c.newPart(id, 1)
        c.editNotes(part) { melody }
        until("frozen") { id !in c.renderingNotes && heard(id).isNotEmpty() }
        return id to part
    }

    // ---- the song ----

    @Test
    fun notesAndSoundsSurviveTheManifestAndOldSongsOpen() {
        val (id, part) = keys()
        val back = songFromJson(JSONObject(c.song.toJson().toString()))
        assertEquals(track(id), back.track(id))
        assertEquals(TRACK_INSTRUMENT, back.track(id)!!.kind)
        assertEquals(Sound(STARTER_FONT, 0, 1, "Soft keys"), back.track(id)!!.sound)
        assertEquals(melody, back.pattern(part)!!.notes)
        // A song from before instruments has neither.
        val old = c.song.toJson()
        old.getJSONArray("tracks").let { a -> for (i in 0 until a.length()) a.getJSONObject(i).apply { remove("sound"); remove("kind") } }
        old.optJSONArray("patterns")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).remove("notes") }
        val read = songFromJson(old)
        assertNull(read.track(1)!!.sound)
        assertTrue(read.patterns.all { it.notes.isEmpty() })
        // Reopening from disk plays the same file without making it again.
        c.stop()
        val made = ShadowEngine.freezes.size
        ShadowEngine.clipsOf.clear()
        c = SongController(context, store, c.projectDir, store.load(c.projectDir)!!)
        c.start()
        until("heard again") { heard(id).isNotEmpty() }
        assertEquals(made, ShadowEngine.freezes.size)
    }

    @Test
    fun eventsFollowTheClipsThatPlayThePart() {
        val p = Pattern(id = 1, name = "Part", track = 1, notes = listOf(Note(0, 960, 60, 90), Note(2880, 1920, 62, 70)))
        val s = Song(
            name = "x", tempoBpm = 120f, patterns = listOf(p),
            tracks = listOf(
                Track(
                    id = 1, name = "k", kind = TRACK_INSTRUMENT, sound = Sound("f", 0, 0, "s"),
                    // Twice round from the second beat on, cut half a beat before its end.
                    clips = listOf(Clip(id = 1, take = "", srcStart = 24_000, length = 156_000, start = 96_000, pattern = 1)),
                ),
            ),
        )
        val e = s.noteEvents(s.tracks[0])
        val rows = e.frames.indices.map { Triple(e.frames[it], e.pitches[it], e.velocities[it]) }
        assertEquals(
            listOf(
                // The last beat of the part, whose note runs into the repeat.
                Triple(144_000L, 62, 70),
                Triple(168_000L, 60, 90), Triple(192_000L, 60, 0), Triple(192_000L, 62, 0),
                // The clip ends inside this one.
                Triple(240_000L, 62, 70), Triple(252_000L, 62, 0),
            ),
            rows,
        )
        assertEquals(252_000L, e.end)
    }

    @Test
    fun aKeyIsDownOnceAndEndsBeforeItStartsAgain() {
        val notes = listOf(Note(0, 960, 60, 50), Note(0, 480, 60, 110), Note(480, 480, 60, 90), Note(480, 480, 72, 90))
        val s = Song(
            name = "x", tempoBpm = 120f, patterns = listOf(Pattern(id = 1, name = "p", track = 1, notes = notes)),
            tracks = listOf(Track(id = 1, name = "k", kind = TRACK_INSTRUMENT, clips = listOf(Clip(id = 1, take = "", srcStart = 0, length = 96_000, start = 0, pattern = 1)))),
        )
        val e = s.noteEvents(s.tracks[0])
        val down = HashSet<Int>()
        for (i in e.frames.indices) {
            if (e.velocities[i] > 0) assertTrue("down twice at ${e.frames[i]}", down.add(e.pitches[i])) else assertTrue(down.remove(e.pitches[i]))
            if (i > 0) assertTrue(e.frames[i] >= e.frames[i - 1])
        }
        assertTrue(down.isEmpty())
        assertEquals("the louder of two on one key", 110, e.velocities[0])
        assertEquals(6, e.frames.size)
    }

    @Test
    fun tidyingMovesStartsAndKeepsLengths() {
        val played = listOf(Note(13, 400, 60, 90), Note(470, 333, 62), Note(1070, 100, 64), Note(3830, 200, 65), Note(230, 50, 67, 40), Note(245, 80, 67, 99))
        val tidy = played.tidied(NoteGrid.Sixteenth, 3840)
        assertEquals(listOf(0, 240, 480, 960, 3600), tidy.map { it.tick })
        assertEquals(400, tidy.first().length)
        // Two on the same key and line are one, as loud as the louder and as long as the longer.
        assertEquals(Note(240, 80, 67, 99), tidy[1])
        assertEquals(tidy, tidy.tidied(NoteGrid.Sixteenth, 3840))
        assertEquals(played.sortedWith(compareBy({ it.tick }, { it.pitch })), played.tidied(NoteGrid.Free, 3840))
    }

    @Test
    fun theFrozenFileIsNamedAfterEverythingThatIsHeard() {
        val sound = Sound("f", 0, 1, "a")
        fun e(vararg f: Long) = NoteEvents(longArrayOf(*f), IntArray(f.size) { 60 }, IntArray(f.size) { if (it % 2 == 0) 90 else 0 })
        val key = freezeKey(sound, 1f, e(0, 100))
        assertEquals("a new name for the sound changes nothing", key, freezeKey(sound.copy(name = "b"), 1f, e(0, 100)))
        for (other in listOf(
            freezeKey(sound.copy(program = 2), 1f, e(0, 100)), freezeKey(sound.copy(bank = 1), 1f, e(0, 100)), freezeKey(sound.copy(font = "g"), 1f, e(0, 100)),
            freezeKey(sound, 2f, e(0, 100)), freezeKey(sound, 1f, e(0, 101)), freezeKey(sound, 1f, e(0, 100, 200, 300)),
        )) assertNotEquals(key, other)
    }

    // ---- what the engine gets ----

    @Test
    fun theEnginePlaysTheNotesAndUndoTakesThemBack() {
        val (id, part) = keys()
        // From the first note to the end of the last, where the song has it.
        assertEquals(0L to 72_000L, heard(id).single().let { it.second to it.third })
        val first = heard(id)
        c.editNotes(part) { it + Note(2880, 960, 72) }
        until("the longer one") { heard(id).single().third == 96_000L }
        c.undo()
        until("the first again") { heard(id) == first }
        // From the folder: undo doesn't need the synth.
        assertEquals(2, ShadowEngine.freezes.size)
        c.redo()
        until("redone") { heard(id).single().third == 96_000L }
        assertEquals(2, ShadowEngine.freezes.size)
        // The tempo moves the notes; the volume, the pan and the effects don't.
        c.updateTrack(id) { it.copy(gain = 0.3f, pan = 0.5f) }
        c.setTempo(60f)
        until("slower") { heard(id).single().third == 192_000L }
        assertEquals(3, ShadowEngine.freezes.size)
        // Nothing to play is silence, not an old file.
        c.editNotes(part) { emptyList() }
        until("silent") { heard(id).isEmpty() }
    }

    @Test
    fun aSoundThatIsMissingIsSaidAndExportStops() = runBlocking {
        val (id, _) = keys()
        c.setSound(id, Sound("gone00000000", 0, 5, "Lost organ"))
        until("noticed") { id in c.soundProblems }
        assertTrue(c.soundProblems[id]!!.contains("isn't on this phone"))
        assertTrue(heard(id).isEmpty())
        ShadowEngine.mixdownError = ""
        // An export without it would be wrong and look right.
        assertNull(c.exportMixdown(org.paw.app.ExportKind.Wav16))
        assertTrue(c.message, c.message!!.contains("isn't on this phone"))
        c.setSound(id, Sound(STARTER_FONT, 0, 0, "Piano"))
        until("back") { c.soundProblems.isEmpty() && heard(id).isNotEmpty() }
        assertNotNull(c.message, c.exportMixdown(org.paw.app.ExportKind.Wav16))
    }

    @Test
    fun exportHearsTheSameFileAsPlayback() = runBlocking {
        val (id, _) = keys()
        ShadowEngine.mixdownError = ""
        assertNotNull(c.message, c.exportMixdown(org.paw.app.ExportKind.Wav16))
        assertEquals(heard(id), ShadowEngine.mixdownClips[track(id).name])
        // An edit on its way to the engine is in the export already.
        c.editNotes(c.patternsFor(id).single().id) { it + Note(2880, 960, 72) }
        ShadowEngine.mixdownClips.clear()
        assertNotNull(c.message, c.exportMixdown(org.paw.app.ExportKind.Wav16))
        assertEquals(96_000L, ShadowEngine.mixdownClips[track(id).name]!!.single().third)
    }

    @Test
    fun theFolderKeepsWhatPlaysAndAFewForUndo() {
        val (id, part) = keys()
        repeat(9) { i ->
            // One at a time: on a slow machine the one before may still be under way.
            until("quiet $i") { id !in c.renderingNotes }
            val before = ShadowEngine.freezes.size
            c.editNotes(part) { n -> n.map { if (it.tick == 0) it.copy(velocity = 20 + i) else it } }
            until("frozen $i") { id !in c.renderingNotes && ShadowEngine.freezes.size > before }
        }
        val dir = File(c.projectDir, "notes")
        until("pruned") { dir.listFiles()!!.count { it.name.endsWith(".wav") } <= 5 }
        assertTrue(dir.resolve(heard(id).single().first).exists())
        // What is left can be thrown away: it is made again from the notes.
        c.stop()
        dir.deleteRecursively()
        ShadowEngine.clipsOf.clear()
        c = SongController(context, store, c.projectDir, store.load(c.projectDir)!!)
        c.start()
        until("made again") { heard(id).isNotEmpty() }
    }

    // ---- parts ----

    @Test
    fun aPartGrowsWithItsClipsAndStopsAtTheNextOne() {
        val (id, part) = keys()
        c.setPartBars(part, 2)
        assertEquals(192_000L, track(id).clips.single().length)
        c.undo()
        assertEquals(96_000L, track(id).clips.single().length)
        // Another clip two bars on leaves room for two bars and no more.
        c.placePatternAt(id, part, 2)
        c.setPartBars(part, 4)
        assertEquals(listOf(192_000L, 384_000L), track(id).clips.sortedBy { it.start }.map { it.length })
        assertEquals(4, c.song.pattern(part)!!.bars)
    }

    @Test
    fun aTrackNamedAfterItsSoundFollowsIt() {
        val a = c.addInstrumentTrack()
        val b = c.addInstrumentTrack()
        assertEquals(listOf("Soft keys", "Soft keys 2"), listOf(track(a).name, track(b).name))
        c.setSound(b, Sound(STARTER_FONT, 0, 2, "808"))
        assertEquals("808", track(b).name)
        c.renameTrack(b, "Low end")
        c.setSound(b, Sound(STARTER_FONT, 0, 0, "Piano"))
        assertEquals("Low end", track(b).name)
    }

    // ---- playing in ----

    /** A key from [on] to [off], as the song has it. */
    private fun play(id: Int, pitch: Int, on: Long, off: Long, velocity: Int = 90) {
        ShadowEngine.playheadFrame = on + LATE
        c.keyDown(id, pitch, velocity, SystemClock.uptimeMillis())
        ShadowEngine.playheadFrame = off + LATE
        c.keyUp(pitch, SystemClock.uptimeMillis())
    }

    private fun stop(at: Long) {
        ShadowEngine.playheadFrame = at
        until("polled") { c.playheadFrame == at }
        c.playPause()
        until("written down") { c.recordingNotes == null }
    }

    @Test
    fun recordOnAnInstrumentWritesNotesAndNeverTheMicrophone() {
        ShadowEngine.outputLatency = LATE.toInt()
        val id = c.addInstrumentTrack()
        c.selectedTrack = id
        c.toggleRecord()
        assertEquals(id, c.recordingNotes)
        assertEquals("one bar of count-in", 96_000L, ShadowEngine.countIn)
        assertTrue("no microphone take", ShadowEngine.recordRequests.isEmpty())
        assertFalse(track(id).armed)
        // Off the grid by a few hundred frames, and into the second bar.
        play(id, 60, 400, 20_000)
        play(id, 64, 24_700, 40_000, velocity = 120)
        play(id, 67, 95_800, 118_000)
        assertEquals(3, c.noteCount)
        stop(150_000)
        val clip = track(id).clips.single()
        val part = c.song.pattern(clip.pattern)!!
        assertEquals(0L, clip.start)
        assertEquals(2 to 192_000L, part.bars to clip.length)
        assertEquals(listOf(0 to 60, 960 to 64, 3840 to 67), part.notes.map { it.tick to it.pitch })
        assertEquals(120, part.notes[1].velocity)
        assertEquals("lengths stay as played", (20_000 - 400) / 25, part.notes[0].length)
        // One step back is what was played, one more is before the take.
        c.undo()
        assertEquals(listOf(16, 988, 3832), c.song.pattern(clip.pattern)!!.notes.map { it.tick })
        c.undo()
        assertTrue(track(id).clips.isEmpty() && c.patternsFor(id).isEmpty())
        c.redo(); c.redo()
        until("heard") { heard(id).isNotEmpty() }
    }

    @Test
    fun aSecondPassJoinsThePartItIsPlayedOver() {
        ShadowEngine.outputLatency = LATE.toInt()
        val (id, part) = keys()
        c.selectedTrack = id
        c.tidyNotes = false
        c.toggleRecord()
        play(id, 48, 48_000, 60_000)
        stop(90_000)
        assertEquals(part, track(id).clips.single().pattern)
        assertEquals(melody.size + 1, c.song.pattern(part)!!.notes.size)
        assertTrue(Note(1920, 480, 48, 90) in c.song.pattern(part)!!.notes)
        // A part that plays in two places is left as it is: the take gets its own.
        c.placePatternAt(id, part, 4)
        ShadowEngine.playheadFrame = 0
        c.toggleRecord()
        play(id, 50, 48_000, 60_000)
        stop(90_000)
        assertEquals(melody.size + 1, c.song.pattern(part)!!.notes.size)
        assertEquals(2, c.patternsFor(id).size)
    }

    @Test
    fun loopingAddsUpAndTheCountInIsNotPartOfIt() {
        ShadowEngine.outputLatency = LATE.toInt()
        val id = c.addInstrumentTrack()
        c.selectedTrack = id
        c.setLoopRegion(0, 96_000)
        c.setLoopEnabled(true)
        c.tidyNotes = false
        c.toggleRecord()
        // During the count-in, far too early.
        ShadowEngine.countdown = 60_000
        ShadowEngine.playheadFrame = 0
        c.keyDown(id, 40, 90, SystemClock.uptimeMillis())
        c.keyUp(40, SystemClock.uptimeMillis())
        assertEquals(0, c.noteCount)
        // A shade ahead of the one: that is the one.
        ShadowEngine.countdown = 3_000
        c.keyDown(id, 60, 90, SystemClock.uptimeMillis())
        ShadowEngine.countdown = 0
        ShadowEngine.playheadFrame = 24_000 + LATE
        c.keyUp(60, SystemClock.uptimeMillis())
        // Held over the end of the loop, let go in the next pass.
        play(id, 62, 90_000, 5_000)
        // The second pass.
        play(id, 64, 48_000, 60_000)
        stop(70_000)
        val notes = c.song.pattern(track(id).clips.single().pattern)!!.notes
        assertEquals(listOf(Note(0, 960, 60, 90), Note(1920, 480, 64, 90), Note(3600, 240, 62, 90)), notes)
        assertEquals(1, c.song.pattern(track(id).clips.single().pattern)!!.bars)
    }

    @Test
    fun aLongTakeIsKeptWhole() {
        val id = c.addInstrumentTrack()
        c.selectedTrack = id
        c.tidyNotes = false
        c.toggleRecord()
        // The bass of a whole song, a note a bar, each a shade ahead of it.
        for (bar in 0 until 90) play(id, 36 + bar % 5, maxOf(0L, bar * 96_000L - 900), bar * 96_000L + 70_000)
        stop(90 * 96_000L)
        val part = c.song.pattern(track(id).clips.single().pattern)!!
        assertEquals(90, part.notes.size)
        assertEquals(90, part.bars)
        assertEquals(180, c.song.noteEvents(track(id)).frames.size)
        assertEquals(part, songFromJson(JSONObject(c.song.toJson().toString())).pattern(part.id))
        // And one that starts just before a bar belongs to that bar.
        ShadowEngine.playheadFrame = 200 * 96_000L - 40_000
        c.toggleRecord()
        play(id, 40, 200 * 96_000L - 500, 200 * 96_000L + 9_000)
        stop(201 * 96_000L)
        assertEquals(200 * 96_000L, track(id).clips.last().start)
    }

    /** Headphones going in reopen the sound, which stops the song. */
    @Test
    fun aDeviceChangeEndsATakeWithItsNotesKept() {
        val id = c.addInstrumentTrack()
        c.selectedTrack = id
        c.toggleRecord()
        play(id, 60, 24_000, 40_000)
        until("polled") { c.playheadFrame > 40_000 }
        // Nobody pressed anything: the engine just reports that it stands still.
        ShadowEngine.transport = 0
        until("written down") { c.recordingNotes == null }
        assertEquals(1, c.patternsFor(id).single().notes.size)
        assertTrue("and no microphone take is started for it", ShadowEngine.recordRequests.isEmpty())
    }

    @Test
    fun anEmptyTakeLeavesTheSongAlone() {
        val id = c.addInstrumentTrack()
        c.selectedTrack = id
        val was = c.song
        c.toggleRecord()
        stop(50_000)
        assertEquals(was, c.song)
        assertEquals("Nothing was played", c.message)
        // With a voice track chosen, Record is the microphone's again.
        c.selectedTrack = 1
        ShadowEngine.recordToggle = 1
        c.toggleRecord()
        until("asked for a take") { ShadowEngine.recordRequests.isNotEmpty() }
        assertNull(c.recordingNotes)
    }

    // ---- the keyboard and the sounds ----

    @Test
    fun theKeyboardHasTheSoundOfItsTrack() {
        val id = c.addInstrumentTrack()
        c.openKeys(id)
        until("loaded") { ShadowEngine.keyboard.isNotEmpty() && !c.keysLoading }
        assertEquals("$id starter-1.sf2 0:1", ShadowEngine.keyboard)
        c.keyDown(id, 60, 77)
        c.keyUp(60)
        assertEquals(listOf(60 to 77, 60 to 0), ShadowEngine.played.toList())
        // Trying a sound plays a chord with it; low sounds play low.
        c.setSound(id, Sound(STARTER_FONT, 0, 2, "808"))
        c.auditionSound(id, track(id).sound!!)
        until("heard") { ShadowEngine.played.count { it.second == 0 } == 2 }
        assertEquals("$id starter-1.sf2 0:2", ShadowEngine.keyboard)
        assertTrue(36 to 96 in ShadowEngine.played)
    }

    @Test
    fun fontsAreCopiedOnceNamedAfterTheirContentAndCheckedFirst() {
        val sounds = SoundStore(context, store.root)
        assertEquals(listOf(STARTER_FONT, BEATBOX_FONT), sounds.fonts().map { it.id })
        val bytes = ByteArray(5000) { (it * 7).toByte() }
        val font = sounds.import(bytes.inputStream(), "My: piano (v2).sf2")
        assertEquals("My  piano  v2", font.name)
        assertTrue(bytes.contentEquals(font.file.readBytes()))
        assertEquals(3, sounds.patches(font.id).size)
        // The same file under another name is the same font.
        assertEquals(font, sounds.import(bytes.inputStream(), "Copy.sf2"))
        // Found again from the folder alone, as after a reinstall.
        val later = SoundStore(context, store.root)
        assertEquals(listOf(STARTER_FONT, BEATBOX_FONT, font.id), later.fonts().map { it.id })
        assertEquals(font.file, later.file(font.id))
        // What isn't a font leaves nothing behind.
        ShadowEngine.fontPatches = "!Not a SoundFont"
        val dir = File(store.root, "sounds")
        val was = dir.list()!!.toSet()
        for ((name, why) in listOf("song.mp3" to "Not a SoundFont", "piano.sf3" to "SF3")) {
            val e = runCatching { later.import(byteArrayOf(1, 2, 3).inputStream(), name) }.exceptionOrNull()
            assertTrue("$name: ${e?.message}", e!!.message!!.contains(why))
        }
        assertEquals(was, dir.list()!!.toSet())
        assertTrue(later.delete(font.id))
        assertFalse(later.delete(STARTER_FONT))
        assertFalse(later.delete(BEATBOX_FONT))
        val beatbox = requireNotNull(later.file(BEATBOX_FONT))
        assertEquals("sfbk", String(beatbox.inputStream().use { it.readNBytes(12) }, 8, 4))
        assertNull(later.file(font.id))
    }

    @Test
    fun theStarterSoundsAreUnpackedWhole() {
        val f = SoundStore(context, store.root).file(STARTER_FONT)!!
        val head = f.inputStream().use { it.readNBytes(12) }
        assertEquals("RIFF", String(head, 0, 4))
        assertEquals("sfbk", String(head, 8, 4))
        assertTrue(f.length() > 5_000_000)
    }

    private companion object { const val LATE = 1200L }
}
