package org.paw.app

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.InputDevice
import org.paw.app.model.MasteringPreset
import org.paw.app.model.MasteringStrength
import org.paw.app.model.ProjectStore

/**
 * A vocal session on a running Android with the real engine, streams, files,
 * encoder and service: what the JVM tests stand in for. The debug build aborts
 * if the audio callback allocates, so finishing at all is part of the result.
 * An emulator's microphone is silent; what a take sounds like, and its timing
 * against the beat, stay for a phone.
 */
@RunWith(AndroidJUnit4::class)
class RealSessionTest {
    @get:Rule val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var store: ProjectStore
    private lateinit var c: SongController

    private fun <T> ui(block: () -> T): T {
        var out: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    private fun waitFor(what: String, ms: Long = 8_000, test: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!ui(test)) {
            if (System.currentTimeMillis() > until) throw AssertionError("Timed out: $what. ${ui { "playhead ${c.playheadFrame} meters ${c.meters.toMap()} ${c.status} ${c.message}" }}")
            Thread.sleep(20)
        }
    }

    /** A four second stereo beat as an importable take. */
    private fun writeBeat(dir: File): String {
        val frames = 4 * 48_000
        val pcm = java.nio.ByteBuffer.allocate(44 + frames * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        pcm.put("RIFF".toByteArray()).putInt(36 + frames * 4).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(48_000).putInt(192_000).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(frames * 4)
        for (i in 0 until frames) {
            val v = (9_000 * sin(2 * PI * 110 * i / 48_000) * (1 - (i % 24_000) / 24_000.0)).toInt().toShort()
            pcm.putShort(v).putShort(v)
        }
        File(dir, "import_beat_120bpm.wav").writeBytes(pcm.array())
        return "audio/import_beat_120bpm.wav"
    }

    @Before
    fun open() {
        activity = ActivityScenario.launch(MainActivity::class.java)
        store = ProjectStore(context)
        val song = store.createVocalSession(InputDevice.Mic)
        val dir = store.dirFor(song.name)
        c = ui { SongController(context, store, dir, song).also { it.start() } }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val input = am.getDevices(AudioManager.GET_DEVICES_INPUTS).first { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        val output = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).first { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        ui { c.openStreams(input.id, output.id, InputDevice.Mic, "phone") }
        waitFor("streams") { c.status.inputOpen && c.status.outputOpen }
        waitFor("effects") { c.catalog.isNotEmpty() }
    }

    @After
    fun close() {
        ui { c.stop() }
        Engine.closeStreams()
        activity.close()
        c.projectDir.deleteRecursively()
    }

    private fun lead() = c.song.track(2)!!

    @Suppress("DEPRECATION")
    private fun serviceRunning() = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager)
        .getRunningServices(50).any { it.service.className == RecordingService::class.java.name && it.foreground }

    private fun record(ms: Long) {
        ui { c.toggleRecord() }
        waitFor("capture") { c.status.recording && c.recFrames > 0 }
        waitFor("microphone service") { serviceRunning() }
        Thread.sleep(ms)
        ui { c.stopAll() }
    }

    @Test
    fun aWholeVocalSession() = runBlocking {
        val beat = writeBeat(store.audioDir(c.projectDir))
        ui { c.placeBeat(beat) }
        assertEquals(1, c.song.track(1)!!.clips.size)
        assertEquals(2, c.selectedTrack)

        // One take, on the vocal track, boosted on the clip and whole on disk.
        record(1_200)
        waitFor("take") { lead().clips.size == 1 }
        val take = lead().clips.single()
        assertTrue("length ${take.length}", take.length in 40_000L..96_000L)
        assertTrue(take.gain > 6f)
        assertEquals(take.srcStart + take.length, Engine.wavInfo(File(c.projectDir, take.take).path)[0])
        waitFor("service stopped") { !serviceRunning() }

        // Done over: the old take leaves the timeline and stays on disk.
        ui { c.retake() }
        waitFor("retake") { c.status.recording && c.recFrames > 20_000 }
        ui { c.stopAll() }
        waitFor("second take") { lead().clips.size == 1 && lead().clips.single().take != take.take }
        assertTrue(File(c.projectDir, take.take).exists())

        // Around the loop: one file, one clip per pass, the loop still on.
        ui { c.deleteClip(2, lead().clips.single().id); c.setLoopRegion(48_000, 96_000 + 9_600); c.seek(48_000) }
        ui { c.toggleRecord() }
        val seen = ArrayList<Long>()
        val until = System.currentTimeMillis() + 4_200
        while (System.currentTimeMillis() < until) { seen += ui { c.playheadFrame }; Thread.sleep(15) }
        ui { c.stopAll() }
        waitFor("passes") { lead().clips.size >= 3 }
        val passes = lead().clips
        assertEquals(1, passes.map { it.take }.toSet().size)
        assertEquals(57_600L, passes.last().length)
        assertEquals(48_000L, passes.last().start)
        assertTrue("the playhead went around", seen.zipWithNext().count { (a, b) -> b < a } >= 2)
        assertTrue(seen.max() < 105_600 + 9_600)
        assertTrue(c.song.loopEnabled)
        ui { c.setLoopEnabled(false) }

        // Every export, from the real renderer and the phone's own encoder.
        for (kind in ExportKind.entries) {
            val file = c.exportMixdown(kind)
            assertNotNull("$kind: ${c.message}", file)
            assertTrue(file!!.length() > 10_000)
            when (kind) {
                ExportKind.Wav16, ExportKind.Wav24 -> {
                    val info = Engine.wavInfo(file.path)
                    assertTrue(info[0] >= 5 * 48_000L)
                    assertEquals(2L, info[1])
                }
                ExportKind.M4a -> assertEquals("m4a", file.extension)
                ExportKind.Stems -> ZipFile(file).use { z ->
                    assertEquals(listOf("01 Beat.wav", "02 Lead.wav"), z.entries().toList().map { it.name })
                    // A four second beat and a shorter vocal, the same length.
                    assertEquals(1, z.entries().toList().map { it.size }.toSet().size)
                }
            }
        }
        assertTrue(store.mixdownDir(c.projectDir).listFiles()!!.none { it.name.endsWith(".part") })

        // Mastering, levelled by measuring the real chain.
        val l = c.levelMastering(MasteringPreset.Punch, MasteringStrength.Light).getOrThrow()
        assertTrue("${l.leveled.measured}", abs(l.leveled.measured.lufs!! - l.leveled.targetLufs) < 1.0 || !l.leveled.onTarget)
        assertTrue("${l.leveled.measured}", l.leveled.measured.truePeakDbtp!! <= -0.9)
        ui { assertTrue(c.applyLeveled(l.leveled)) }

        // Closed and opened again, nothing is missing.
        val before = c.song
        ui { c.stop() }
        assertEquals(before, store.load(c.projectDir))
        assertFalse(store.opensFromBackup(c.projectDir))
        ui { c.start() }
    }

    /** The beat stands in for a voice: an emulator's microphone hears nothing. */
    @Test
    fun everyClipEditOnTheRealEngine() = runBlocking {
        val beat = writeBeat(store.audioDir(c.projectDir))
        ui { c.placeBeat(beat) }
        fun clip() = c.song.track(1)!!.clips.last()
        ui { c.splitClip(1, clip().id, 96_000) }
        assertEquals(listOf(96_000L, 96_000L), c.song.track(1)!!.clips.map { it.length })
        val id = clip().id
        fun edit(what: String, change: (org.paw.app.model.Render) -> org.paw.app.model.Render) {
            val was = clip().take
            ui { c.renderClip(1, id, change) }
            waitFor(what, 20_000) { c.renderingClip == null && clip().take != was }
            val info = Engine.wavInfo(File(c.projectDir, clip().take).path)
            assertTrue("$what: ${clip()} in ${info[0]}", clip().srcStart + clip().length <= info[0])
            assertEquals(2L, info[1])
        }
        edit("transpose") { it.copy(semitones = 3f, natural = true) }
        assertEquals(96_000L, clip().length)
        edit("stretch") { it.copy(stretch = 1.25f) }
        assertEquals(120_000L, clip().length)
        edit("reverse") { it.copy(reversed = true) }
        edit("clean") { it.copy(cleaned = true) }
        ui { c.normalizeClip(1, id) }
        waitFor("normalize") { clip().gain != 1f }
        assertTrue(c.song.track(1)!!.backing)
        // It plays, and it exports, with the edited copy in place.
        ui { c.seek(100_000); c.playPause() }
        waitFor("playing") { c.playheadFrame > 130_000 }
        ui { c.stopAll() }
        val file = c.exportMixdown(ExportKind.Wav24)
        assertNotNull(c.message, file)
        edit("back") { org.paw.app.model.Render(source = it.source) }
        assertEquals(beat, clip().take)
        assertEquals(96_000L, clip().srcStart)
        assertEquals(96_000L, clip().length)
    }

    /** Closing the app's screen and opening it again in the same process used
     *  to leave an engine that could not play or record. Both tests here open
     *  their own screen, and this one opens a second. */
    @Test
    fun theEngineOutlivesTheScreen() {
        ui { c.stop() }
        Engine.closeStreams()
        activity.close()
        open()
        record(400)
        waitFor("a take after reopening") { lead().clips.size == 1 }
    }

    @Test
    fun theTimingTestFinishesOnARealStream() {
        ui { c.runLatencyTest() }
        waitFor("test started", 2_000) { c.latencyTesting }
        waitFor("test finished", 12_000) { !c.latencyTesting }
        println("TIMING TEST: ${c.message}")
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("timing", c.message) })
        assertNotNull(c.message)
        record(400)
        waitFor("a take still records after it") { lead().clips.size == 1 }
    }
}
