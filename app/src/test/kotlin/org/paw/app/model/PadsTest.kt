package org.paw.app.model

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

// Kits, pads and playing them in.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowEngine::class])
class PadsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var c: SongController

    @Before
    fun setUp() {
        ShadowEngine.reset()
        val store = ProjectStore(context)
        val dir = store.dirFor("Pads")
        dir.deleteRecursively()
        // 120 bpm: a sixteenth is 6000 frames, a bar 96000.
        val song = Song(
            name = "Pads", tempoBpm = 120f, nextTrackId = 3, nextClipId = 1, nextPatternId = 1, nextSampleId = 1,
            tracks = listOf(Track(id = 1, name = "Vox", inputDevice = InputDevice.Mic, inputMode = INPUT_CH1)),
        )
        store.save(dir, song)
        c = SongController(context, store, dir, song)
        c.start()
        org.paw.app.AppPrefs.of(context).lastKit = FIRST_KIT
    }

    @After fun tearDown() = c.stop()

    private fun idle(ms: Long = 100) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun until(what: String, done: () -> Boolean) {
        val end = realMillis() + 15_000
        while (!done()) {
            assertTrue("waited for $what", realMillis() < end)
            idle(20)
            Thread.sleep(5)
        }
    }
    private fun pads(id: Int) = c.song.track(id)!!.samples

    /** What is promised about every sound is what is in the app. */
    @Test fun everyKitIsWhole() {
        assertEquals(17, c.kits.kits.size)
        for (kit in c.kits.kits) {
            assertEquals(Place.entries.size, kit.sounds.size)
            assertTrue(kit.name, kit.line.isNotEmpty())
            for (place in Place.entries.indices) {
                val head = c.kits.file(kit.take(place)).readBytes()
                fun int(at: Int, n: Int) = (0 until n).sumOf { (head[at + it].toInt() and 0xff) shl (8 * it) }
                assertEquals("RIFF", head.decodeToString(0, 4))
                assertEquals(48000, int(24, 4))
                assertEquals("${kit.id} $place", kit.frames[place], int(40, 4).toLong() / (2 * int(22, 2)))
            }
        }
        assertFalse(c.kits.file("kit/../../databases/x").exists())
    }

    /** Every instrument that comes with the app stands in the list, once. */
    @Test fun everyInstrumentHasItsKind() {
        val font = context.assets.open("starter.sf2").use { it.readBytes() }
        val tag = "phdr".toByteArray()
        val at = (0 until font.size - 8).first { i -> tag.indices.all { font[i + it] == tag[it] } }
        val size = (0 until 4).sumOf { (font[at + 4 + it].toInt() and 0xff) shl (8 * it) }
        val names = (0 until size / 38 - 1).map { font.decodeToString(at + 8 + 38 * it, at + 28 + 38 * it).substringBefore('\u0000') }
        assertEquals(94, names.size)
        // The beatbox is a font of its own beside the starter sounds.
        assertEquals((names + "Beatbox Keys").sorted(), org.paw.app.ui.InstrumentKind.entries.flatMap { it.sounds.toList() }.sorted())
        // Songs name a sound by its number.
        assertEquals(listOf("Piano", "Soft keys", "808", "808 hard", "Sub bass", "Pluck", "Nylon guitar", "Bells", "Music box", "Strings", "Choir pad", "Brass", "Organ", "Lead", "Flute"), names.take(15))
    }

    @Test fun aNewBeatTrackIsReadyToPlay() {
        val before = c.song
        val id = c.addBeatTrack()
        assertEquals(Place.entries.map { it.group }, pads(id).map { it.group })
        assertEquals("Trap", c.kitOf(c.song.track(id)!!)!!.name)
        assertTrue(pads(id)[8].cutsItself)
        until("the kit") { ShadowEngine.bankSize == 16 }
        assertTrue(ShadowEngine.bankPaths[0].endsWith("kits/trap-1/00.wav"))
        c.undo()
        assertEquals(before.tracks, c.song.tracks)
        // The next one begins with the kit chosen last.
        val other = c.addBeatTrack()
        c.setKit(other, "lofi-1")
        val third = c.addBeatTrack()
        assertEquals("Lo-fi", c.kitOf(c.song.track(third)!!)!!.name)
    }

    @Test fun stepsLevelsAndOwnSoundsOutliveAKit() {
        val id = c.addBeatTrack()
        val snare = pads(id)[1]
        c.changePad(id, snare.copy(gain = 0.5f, pitch = 3f))
        val own = c.placePads(id, listOf(Sample(0, "Mine", "audio/mine.wav", 0, 9000)), null).single()
        c.removeSample(id, pads(id)[2].id)
        val p = c.newPattern(id)
        c.setStep(p, snare.id, 4, true)
        val before = c.song
        c.setKit(id, "drill-1")
        val now = pads(id)
        assertEquals(17, now.size)
        assertEquals((0..15).toList() + -1, now.map { it.place })
        assertEquals(now.size, now.map { it.id }.toSet().size)
        assertEquals(snare.id, now[1].id)
        assertEquals("kit/drill-1/01.wav", now[1].take)
        assertEquals(0.5f, now[1].gain)
        assertEquals(0f, now[1].pitch)
        assertEquals(own, now.last().id)
        assertEquals(before.pattern(p), c.song.pattern(p))
        c.undo()
        assertEquals(before.tracks, c.song.tracks)
        // A sound swapped by hand goes with the next kit, one added stays.
        c.swapSound(id, snare.id, c.kits.kit("live-1")!!, 5)
        assertEquals("kit/live-1/05.wav" to 1, pads(id).first { it.id == snare.id }.let { it.take to it.place })
        val added = c.addSound(id, c.kits.kit("hands-1")!!, 14)!!
        c.setKit(id, "club-1")
        assertEquals("Triangle", pads(id).first { it.id == added }.name)
        assertEquals("kit/club-1/01.wav", pads(id).first { it.id == snare.id }.take)
        while (pads(id).size < 32) c.addSound(id, c.kits.kit("hands-1")!!, 0)
        assertNull(c.addSound(id, c.kits.kit("hands-1")!!, 0))
    }

    /** Pieces of a recording: over pads somebody picked, then on free ones, in one step, and saved as pads always were. */
    @Test fun piecesGoOnPadsInOneStep() {
        val id = c.addBeatTrack()
        until("the kit") { ShadowEngine.bankSize == 16 }
        val p = c.newPattern(id)
        c.setStep(p, pads(id)[1].id, 4, true)
        val before = c.song
        fun piece(n: Int, frames: Long = 9_000) = Sample(0, "Vox $n", "audio/vox.wav", n * 9_000L, frames, gain = 1.4f, fadeIn = 1f, fadeOut = 10f)
        val over = setOf(pads(id)[3].id, pads(id)[1].id)
        val plan = c.padFill(id, List(4) { piece(it) }, over)
        assertEquals("a plan changes nothing", before, c.song)
        val done = c.putOnPads(id, List(4) { piece(it) }, over)!!
        assertEquals(plan.got, done.pads); assertEquals(2 to 0, done.replaced to done.left)
        assertEquals(18, pads(id).size)
        assertEquals(listOf("Vox 0", "Vox 1", "Vox 2", "Vox 3"), listOf(1, 3, 16, 17).map { pads(id)[it].name })
        assertEquals("the step plays the new sound", before.pattern(p), c.song.pattern(p))
        until("the new sounds") { ShadowEngine.bankSize == 18 }
        assertEquals(1.4f, ShadowEngine.bankShapes[1 * SHAPE_STRIDE], 0f); assertEquals(48f, ShadowEngine.bankShapes[1 * SHAPE_STRIDE + 5], 0f)
        assertTrue(ShadowEngine.bankPaths[1].endsWith("audio/vox.wav"))
        assertEquals("nothing is lost in the file", c.song.tracks, songFromJson(c.song.toJson()).tracks)
        val after = c.song
        // Another kit leaves them alone: they are the musician's own.
        c.setKit(id, "drill-1"); assertEquals("Vox 0", pads(id).first { it.id == done.pads[0] }.name); c.undo()
        c.undo(); assertEquals(before.tracks, c.song.tracks)
        c.redo(); assertEquals(after.tracks, c.song.tracks)
        // More than fits, onto a track of their own: one step again, that track included.
        val all = c.putOnPads(null, List(40) { piece(it) })!!
        assertEquals(32, pads(all.track).size); assertEquals(8, all.left)
        assertEquals(before.tracks.size + 1, c.song.tracks.size)
        val full = c.song
        assertNull(c.putOnPads(all.track, listOf(piece(1)))); assertEquals("A track has room for 32 pads", c.message); assertEquals(full, c.song)
        assertNull("not onto a voice", c.putOnPads(1, listOf(piece(1))))
        c.undo(); assertEquals(after.tracks, c.song.tracks)
    }

    @Test fun aPadsSettingsAreKeptAndHeard() {
        val id = c.addBeatTrack()
        until("the kit") { ShadowEngine.bankSize == 16 }
        val pad = pads(id)[4]
        val turned = pad.copy(pitch = 12f, from = 0.25f, to = 0.75f, fadeIn = 10f, fadeOut = 100f, pan = -0.5f, gain = 0.5f, reverse = true, hold = true, group = 2)
        val before = c.song
        c.previewPad(id, turned)
        assertEquals(before, c.song)
        val length = pad.length.toFloat()
        val shape = floatArrayOf(0.5f, -0.5f, 2f, 0.25f * length, 0.75f * length, 480f, 4800f, 1f, 0f, 1f, 2f)
        fun now() = ShadowEngine.bankShapes.copyOfRange(4 * SHAPE_STRIDE, 5 * SHAPE_STRIDE)
        until("the knob to be heard") { now().contentEquals(shape) }
        c.changePad(id, turned)
        assertEquals(turned, pads(id)[4])
        assertEquals(c.song.tracks, songFromJson(c.song.toJson()).tracks)
        c.undo()
        until("the old sound") { now()[0] == 1f }
        assertArrayEquals(pad.shape(), now(), 0f)
        assertEquals((length / 4).toLong(), turned.sounds)
        // A pad nothing was done to is written as it always was.
        val plain = Sample(1, "Kick", "audio/k.wav", 0, 4800)
        val keys = Song(name = "x", tracks = listOf(Track(1, "B", kind = TRACK_BEAT, samples = listOf(plain)))).toJson()
            .getJSONArray("tracks").getJSONObject(0).getJSONArray("samples").getJSONObject(0).keys().asSequence().toSet()
        assertEquals(setOf("id", "name", "take", "srcStart", "length", "gain"), keys)
    }

    @Test fun aHitBelongsToTheNearestStep() {
        val p = Pattern(1, "P")
        assertEquals(listOf(0, 0, 1, 1, 0), listOf(0, 119, 120, 359, 3839).map { p.stepOf(it) })
        val perTick = 25.0  // 120 bpm
        assertEquals(240, p.tapTick(5000, perTick, true))
        assertEquals(200, p.tapTick(5000, perTick, false))
        assertEquals(0, p.tapTick(95000, perTick, true))
        assertEquals(3800, p.tapTick(95000, perTick, false))
    }

    /** Taps [index] while the engine is at [engine] frames of the loop. */
    private fun tap(track: Int, index: Int, engine: Long) {
        ShadowEngine.previewPos = engine
        c.padDown(track, pads(track)[index].id, SystemClock.uptimeMillis())
    }

    @Test fun whatIsTappedJoinsThePattern() {
        val id = c.addBeatTrack()
        val before = c.song
        ShadowEngine.outputLatency = 1000
        c.setCountIn(1)  // is for singing: a beat begins at once
        c.selectedTrack = id
        c.toggleBeat(id, null)
        assertEquals(id, c.recordingPads)
        val pattern = c.partToShow!!
        assertEquals(2, c.song.pattern(pattern)!!.bars)
        until("the loop") { ShadowEngine.preview?.loop == 192000L }
        ShadowEngine.preview!!.let {
            assertEquals(0L, it.lead)
            assertEquals(24000.0, it.clickFrames, 0.0)
            assertTrue(it.clickAlong)  // nothing to play along to yet
        }
        fun hits() = c.song.pattern(pattern)!!.hits.map { h -> pads(id).indexOfFirst { it.id == h.sample } to h.tick }
        tap(id, 0, 1500)
        assertEquals(listOf(0 to 0), hits())
        // Heard a little late, struck a little early: the second beat.
        tap(id, 1, 24000 - 500)
        assertEquals(listOf(0 to 0, 1 to 960), hits())
        // The loop has yet to come to it: it would be heard twice. The kick is behind it.
        until("the kick to join") { ShadowEngine.preview!!.frames == listOf(0L) }
        ShadowEngine.previewPos = 30000
        until("the snare to join") { ShadowEngine.preview!!.frames.sorted() == listOf(0L, 24000L) }
        // At the very end it means the next round's start; the same again is no second hit.
        tap(id, 0, 191500)
        assertEquals(2, hits().size)
        c.tidyNotes = false
        tap(id, 3, 48000 + 1000 + 500)
        assertEquals(3 to 1940, hits().last())
        c.tidyNotes = true
        c.toggleBeat(id, pattern)
        assertNull(c.recordingPads)
        assertNull(c.previewing)
        assertEquals("4 hits in Pattern 1", c.message)
        val first = c.song
        c.undo()
        assertTrue("a round is one step", hits().isEmpty())
        c.redo()
        assertEquals(first.patterns, c.song.patterns)
        // Again, and now there is something to play to: no click. Another round is another step.
        c.toggleBeat(id, pattern)
        until("the loop without the click") { ShadowEngine.preview?.clickFrames == 0.0 }
        assertFalse(ShadowEngine.preview!!.clickAlong)
        ShadowEngine.previewPos = 73000
        val now = SystemClock.uptimeMillis()
        c.padDown(id, pads(id)[2].id, now)
        val one = c.song
        idle(4_100)
        ShadowEngine.previewPos = 97000
        c.padDown(id, pads(id)[2].id, SystemClock.uptimeMillis())
        assertEquals(5, hits().size)
        c.undo()
        assertEquals(one.patterns, c.song.patterns)
        c.undo()
        assertEquals(first.patterns, c.song.patterns)
        // With Write off they are only heard.
        c.writePads(false)
        assertNull(c.recordingPads)
        tap(id, 5, 60000)
        assertEquals(3, hits().size)
        c.writePads(true)
        assertEquals(id, c.recordingPads)
        c.stopPreview()
        while (c.canUndo) c.undo()
        assertTrue(before.patterns.isEmpty() && c.song.patterns.isEmpty())
    }

    @Test fun aHeldPadIsWrittenDownAsLongAsItWasHeld() {
        val id = c.addBeatTrack()
        ShadowEngine.outputLatency = 1000
        c.changePad(id, pads(id)[8].copy(hold = true))
        c.toggleBeat(id, null)
        val pattern = c.partToShow!!
        until("the loop") { ShadowEngine.preview != null }
        ShadowEngine.triggers.clear()
        tap(id, 8, 1000)
        ShadowEngine.previewPos = 1000 + 11000
        c.padUp(id, pads(id)[8].id, SystemClock.uptimeMillis())
        assertEquals(listOf(8 to 1f, 8 to -1f), ShadowEngine.triggers.toList())
        assertEquals(480, c.song.pattern(pattern)!!.hits.single().length)
        assertEquals(c.song.patterns, songFromJson(c.song.toJson()).patterns)
        until("the length") { ShadowEngine.preview!!.held == listOf(12000) }
        // One that isn't held has nothing to let go of.
        c.padUp(id, pads(id)[0].id)
        assertEquals(2, ShadowEngine.triggers.size)
    }

    /** Played before anything was pressed, and kept: at the speed of the hands. */
    @Test fun whatWasPlayedCanBeKeptAfterwards() {
        val id = c.addBeatTrack()
        val from = SystemClock.uptimeMillis() + 1000
        // Kick, snare and hats at 96, by hands that are a little off.
        val steps = listOf(0 to 0, 3 to 0, 3 to 2, 1 to 4, 3 to 4, 3 to 6, 0 to 8, 3 to 8, 0 to 10, 3 to 10, 1 to 12, 3 to 12, 3 to 14)
        val off = listOf(3, -6, 8, 0, -9, 5, 2, -4, 7, -7, 4, -2, 6)
        for ((i, s) in steps.withIndex()) c.padDown(id, pads(id)[s.first].id, from + Math.round(s.second * 156.25) + off[i])
        assertEquals(id to 13, c.jamTrack to c.jamCount)
        assertTrue("nothing is written yet", c.song.patterns.isEmpty())
        c.keepJam()
        val p = c.song.patterns.single()
        assertEquals(96f, c.song.tempoBpm, 1f)
        assertEquals(1, p.bars)
        assertEquals(steps.map { (pad, step) -> pads(id)[pad].id to step * 240 }.toSet(), p.hits.map { it.sample to it.tick }.toSet())
        assertEquals("it goes round", p.id, c.previewing)
        assertEquals(0, c.jamCount)
        c.stopPreview()
        // The song has a speed now, and keeps it. A pause begins something new.
        val again = from + 60_000
        c.padDown(id, pads(id)[5].id, again)
        for (i in 0 until 5) c.padDown(id, pads(id)[0].id, again + 9_000 + i * 750L)
        assertEquals(5, c.jamCount)
        val speed = c.song.tempoBpm
        c.keepJam(p.id)
        assertEquals(speed, c.song.tempoBpm, 0f)
        assertEquals("the full one is left alone", 2, c.song.patterns.size)
        assertEquals(setOf(0, 960, 1920, 2880), c.song.patterns.last().hits.map { it.tick }.toSet())
        c.forgetJam()
        c.keepJam()
        assertEquals(2, c.song.patterns.size)
    }

    @Test fun keysPlayedFreelyBecomeAPart() {
        val id = c.addInstrumentTrack()
        val from = SystemClock.uptimeMillis() + 1000
        for ((i, pitch) in listOf(60, 63, 67, 63, 60, 63, 67, 70).withIndex()) {
            c.keyDown(id, pitch, 90, from + i * 300L)
            c.keyUp(pitch, from + i * 300L + 200)
        }
        assertEquals(id to 8, c.jamTrack to c.jamCount)
        c.keepJam()
        assertEquals(100f, c.song.tempoBpm, 0.5f)
        val part = c.song.patterns.single()
        assertEquals(listOf(60, 63, 67, 63, 60, 63, 67, 70), part.notes.map { it.pitch })
        assertEquals(List(8) { it * 480 }, part.notes.map { it.tick })
        assertEquals(part.id, c.song.track(id)!!.clips.single().pattern)
    }

    /** Record is for the voice whatever is chosen, and never lands on the beat. */
    @Test fun withABeatChosenRecordTakesTheVoice() {
        c.openStreams(5, 1, InputDevice.Mic, "speaker")
        val voice = c.song.tracks.first { it.kind == TRACK_AUDIO }.id
        val id = c.addBeatTrack()
        c.selectedTrack = id
        ShadowEngine.recordRequests.clear()
        c.toggleRecord()
        idle()
        assertEquals(listOf(setOf(voice)), ShadowEngine.recordRequests.toList())
        assertNull(c.recordingPads)
        assertEquals(voice, c.selectedTrack)
        assertTrue(c.song.track(id)!!.clips.isEmpty())
    }

    @Test fun theMicrophoneIsAwayWhereBeatsAreMade() {
        c.openStreams(5, 1, InputDevice.Mic, "speaker")
        c.putMicAway(true)
        assertTrue(c.micAway && c.quietNow)
        c.openStreams(0, 1, InputDevice.None, "speaker")
        assertEquals(INPUT_NONE, c.effectiveMode(c.song.track(1)!!))
        c.putMicAway(false)
        // Record right after, before it is open again: it waits for it, and then runs.
        c.selectedTrack = 1
        c.toggleRecord()
        assertTrue(c.recordWhenOpen && c.quietNow)
        assertEquals("Opening the microphone…", c.message)
        c.openStreams(5, 1, InputDevice.Mic, "speaker")
        assertFalse(c.recordWhenOpen)
        assertTrue("it goes on by itself", "Recording to Vox" in c.message.orEmpty() || ShadowEngine.recordRequests.isNotEmpty())
    }

    @Test fun aBeatNeedsSounds() {
        val id = c.addBeatTrack(kit = null)
        c.toggleBeat(id, null)
        assertNull(c.recordingPads)
        assertTrue(c.song.patterns.isEmpty())
        assertEquals("Choose a kit first", c.message)
    }
}
