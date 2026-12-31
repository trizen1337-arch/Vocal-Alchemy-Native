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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.paw.app.model.shownEffects
import org.paw.app.model.barStartFrame
import org.paw.app.model.tune
import org.junit.runner.RunWith
import org.paw.app.model.InputDevice
import org.paw.app.model.Note
import org.paw.app.model.ProjectStore
import org.paw.app.model.STARTER_FONT
import org.paw.app.model.Sound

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

    private fun waitFor(what: String, ms: Long = 8_000, more: () -> String = { "" }, test: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!ui(test)) {
            if (System.currentTimeMillis() > until) throw AssertionError("Timed out: $what ${ui(more)}. ${ui { "playhead ${c.playheadFrame} meters ${c.meters.toMap()} ${c.status} ${c.message}" }}")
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

        // Recording starts an asynchronous rack measurement. Capture the baseline once
        // that edit has landed, so the export check compares the same settled project.
        // The emulator's microphone is sometimes so quiet that there is nothing to measure:
        // then it ends without a number, and that is settled as well.
        waitFor("vocal rack measured", 30_000) { !c.settingRacks }
        // Export must leave both the arrangement and original source bytes alone.
        val editable = ui { c.song }
        val sourceTakes = editable.tracks.flatMap { it.clips }.map { it.take }.distinct()
            .associateWith { File(c.projectDir, it).readBytes().contentHashCode() }
        for (kind in ExportKind.entries - ExportKind.Verse) {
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
                ExportKind.Verse -> error("only for a cypher")
                ExportKind.Stems, ExportKind.DryStems -> ZipFile(file).use { z ->
                    assertEquals("$kind", listOf("01 Beat.wav", "02 Lead.wav"), z.entries().toList().map { it.name })
                    // A four second beat and a shorter vocal, the same length.
                    assertEquals(1, z.entries().toList().map { it.size }.toSet().size)
                }
            }
        }
        assertEquals(editable, ui { c.song })
        assertEquals(sourceTakes, sourceTakes.keys.associateWith { File(c.projectDir, it).readBytes().contentHashCode() })
        assertNull("no cypher, no verse for one", c.exportMixdown(ExportKind.Verse))
        assertTrue(store.mixdownDir(c.projectDir).listFiles()!!.none { it.name.endsWith(".part") })

        // Mastering, levelled by measuring the real chain.
        val desk = ui { c.openMasterDesk()!! }
        waitFor("mastered", 60_000) { desk.found != null || desk.error != null }
        ui { assertTrue("${desk.error}", desk.apply()); desk.close() }
        val mastered = c.song.master.mastering!!
        val out = c.measureSong().getOrThrow()
        assertEquals("what was found is what comes out", mastered.lufs!!.toDouble(), out.lufs!!, 0.1)
        assertTrue("$out", out.truePeakDbtp!! <= -0.9)

        // Closed and opened again, nothing is missing.
        val before = c.song
        ui { c.stop() }
        val dir = c.projectDir
        val reopened = store.load(dir)!!
        assertEquals(before, reopened)
        assertFalse(store.opensFromBackup(dir))
        ui {
            c = SongController(context, store, dir, reopened).also { it.start() }
            c.setLyrics("Edited after reopening")
        }
        val repeated = c.exportMixdown(ExportKind.Wav16)
        assertNotNull(c.message, repeated)
        assertEquals("Edited after reopening", ui { c.song.lyrics })
        assertEquals(sourceTakes, sourceTakes.keys.associateWith { File(dir, it).readBytes().contentHashCode() })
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

    /** AutoChop with the engine the phone has: it listens, finds the three rests, plays a piece, cuts, exports and goes back. */
    @Test
    fun choppingOnTheRealEngine() = runBlocking {
        val take = writeVoice("take_words_t2.wav", -20.0)
        ui { c.addTakeToTrack(2, take, 0) }
        waitFor("tuned", 20_000) { lead().rack?.trimDb != null }
        val file = File(c.projectDir, take); val sound = file.readBytes()
        val was = lead().clips.single()
        val desk = ui { c.openChop(2, was.id, level = false, org.paw.app.model.ChopSettings()) }!!
        waitFor("listened", 20_000, { "${desk.error}" }) { desk.progress == null }
        val v = desk.view!!
        for (at in listOf(1.7, 3.7, 5.7)) assertTrue("a cut in the rest at $at: ${v.cuts.map { it / 48_000.0 }}", v.cuts.any { it / 48_000.0 in at - 0.05..at + 0.35 })
        assertEquals("nothing is changed by looking", listOf(was), lead().clips)
        ui { desk.hear(1) }
        waitFor("a piece plays") { desk.hearing == 1 && c.status.transport != TRANSPORT_STOPPED }
        ui { desk.quiet() }
        // The same pieces on pads of a new beat track, one heard first, one struck, and taken off again.
        val whole = c.song
        val pieces = ui { desk.padPieces() }
        assertTrue(ui { c.auditionPad(2, pieces[1]) })
        waitFor("the piece plays as its pad would") { c.status.transport != TRANSPORT_STOPPED }
        ui { c.endAudition() }
        val on = ui { c.putOnPads(null, pieces.map { it.sound }) }!!
        assertEquals(pieces.map { it.sound.srcStart to it.sound.length }, c.song.track(on.track)!!.samples.map { it.srcStart to it.length })
        ui { c.triggerSample(on.track, on.pads[0]) }
        Thread.sleep(400)
        assertTrue("every pad has its sound: ${c.message}", c.message?.contains("could not be read") != true)
        assertEquals("the clip is still whole", listOf(was), lead().clips)
        ui { c.undo() }
        assertEquals(whole.tracks, c.song.tracks)
        val before = c.song
        assertTrue(ui { desk.apply() })
        ui { desk.close() }
        assertEquals(v.segments.size, lead().clips.size)
        assertNotNull(c.message, c.exportMixdown(ExportKind.Wav24))
        ui { c.undo() }
        assertEquals(before.tracks, c.song.tracks)
        assertTrue("the recording is the one it was", sound.contentEquals(file.readBytes()))
    }

    /** Eight seconds of a buzz in syllables, [rms] dBFS while it sounds. */
    private fun writeVoice(name: String, rms: Double): String {
        val n = 8 * 48_000
        val x = DoubleArray(n) { i ->
            val t = i / 48_000.0
            val syllable = (t % 0.25) / 0.25
            val on = if (t % 2.0 < 1.7) minOf(1.0, syllable / 0.06) * Math.exp(-2.0 * syllable) else 0.0
            var v = 0.0
            for (h in 1..40) {
                val f = 130.0 * h
                v += (Math.exp(-Math.pow((f - 600) / 350, 2.0)) + 0.4 * Math.exp(-Math.pow((f - 1800) / 600, 2.0)) + 0.02) * sin(2 * PI * f * t + h * h)
            }
            on * v
        }
        val file = File(store.audioDir(c.projectDir), name)
        fun write(k: Double) {
            val b = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
                .putInt(48_000).putInt(96_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
            for (v in x) b.putShort((v * k * 32_767).toInt().coerceIn(-32_768, 32_767).toShort())
            file.writeBytes(b.array())
        }
        write(0.02)
        write(0.02 * Math.pow(10.0, (rms - Engine.voiceLevel(file.path, 0, n.toLong())) / 20))
        assertEquals(rms, Engine.voiceLevel(file.path, 0, n.toLong()).toDouble(), 0.3)
        return "audio/$name"
    }

    /** The racks' own promises, through the real chain: a hot and a quiet take
     *  end up alike, and with or without the rack the voice is as loud. */
    @Test
    fun racksOnTheRealEngine() = runBlocking {
        val hot = writeVoice("take_hot_t2.wav", -14.0)
        val quiet = writeVoice("take_quiet_t2.wav", -34.0)
        ui { c.addTakeToTrack(2, hot, 0); c.addTakeToTrack(2, quiet, 8 * 48_000L) }
        waitFor("tuned", 20_000) { lead().rack?.trimDb != null }
        fun level(clip: org.paw.app.model.Clip) = Engine.voiceLevel(File(c.projectDir, clip.take).path, 0, clip.length) +
            20 * kotlin.math.log10(clip.gain)
        for (clip in lead().clips) assertEquals(org.paw.app.model.RACK_VOICE_DB, level(clip), 0.6f)

        suspend fun loudness() = c.measureSong().getOrThrow().lufs!!
        ui { c.updateTrack(org.paw.app.model.MASTER_TRACK_ID) { it.copy(effects = emptyList()) } }
        val rackOf = { lead().rack!! }
        val chain = lead()
        ui { c.updateTrack(2) { it.copy(rack = null, effects = emptyList()) } }
        val dry = loudness()
        ui { c.updateTrack(2) { it.copy(rack = chain.rack, effects = chain.effects) } }
        for (r in org.paw.app.model.VocalRack.entries) {
            ui { assertTrue(c.applyVocalRack(2, r)) }
            for (depth in listOf(0.5f, 1f)) {
                if (rackOf().depth != depth) ui { c.setRack(2, depth, 0.5f) }
                Thread.sleep(300)
                waitFor("$r at $depth", 20_000) { rackOf().trimDb != null }
                var was = rackOf().trimDb
                for (i in 0 until 40) { Thread.sleep(100); val now = rackOf().trimDb; if (now != was) { was = now; break } }
                val wet = loudness()
                println("RACK $r $depth trim ${rackOf().trimDb} dry $dry wet $wet")
                InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("timing", "RACK $r $depth trim ${rackOf().trimDb} dry $dry wet $wet") })
                assertEquals("$r at $depth", dry, wet, 1.0)
            }
        }
        // They play, with Depth moving, without upsetting the callback.
        ui { c.seek(0); c.playPause() }
        for (i in 0..40) { ui { c.previewRack(2, i / 40f, 1f - i / 40f) }; Thread.sleep(20) }
        ui { c.setRack(2, 0.6f, 0.4f); c.compare(2) }
        Thread.sleep(200)
        ui { c.stopComparing() }
        waitFor("playing") { c.playheadFrame > 48_000 }
        ui { c.stopAll() }
        assertNotNull(c.message, c.exportMixdown(ExportKind.DryStems))
    }

    /** "Say the sound" on the real engine: what is typed is what the knobs say, the
     *  voice stays as loud as it was, and it plays. */
    @Test
    fun soundsSaidOnTheRealEngine() = runBlocking {
        val take = writeVoice("take_said_t2.wav", -20.0)
        ui {
            c.addTakeToTrack(2, take, 0)
            c.updateTrack(org.paw.app.model.MASTER_TRACK_ID) { it.copy(effects = emptyList()) }
            c.updateTrack(2) { it.copy(rack = null, effects = emptyList()) }
        }
        suspend fun loudness() = c.measureSong().getOrThrow().lufs!!
        val dry = loudness()
        val said = StringBuilder("SAID dry %.1f".format(dry))
        for (words in listOf("cut 300 Hz by 3 dB, compressor 4:1, a little reverb", "dark and wide", "dreamy", "old radio", "aggressive, 1/8 ping pong delay 20%", "demon", "warm and close", "epic with lots of reverb")) {
            val sound = ui { c.readSound(words) }
            assertTrue(words, sound.effects.isNotEmpty() && sound.lost.isEmpty())
            ui { assertTrue(words, c.applySaid(2, sound, words)) }
            waitFor("$words tuned", 20_000) { lead().rack?.trimDb != null }
            Thread.sleep(1_500)
            assertEquals(words, sound.effects.map { it.pluginId to it.values }, lead().shownEffects.map { it.pluginId to it.values })
            val wet = loudness()
            said.append("; $words ").append("%.1f".format(wet))
            assertEquals(words, dry, wet, 1.5)
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("timing", said.toString()) })
        // Kept with its words, for every song.
        ui { c.saveRack(2, "Typed one") }
        waitFor("kept", 10_000) { c.savedRacks.any { it.name == "Typed one" && it.said == "epic with lots of reverb" } }
        ui { c.deleteRack("Typed one") }
        waitFor("gone again", 10_000) { c.savedRacks.none { it.name == "Typed one" } }
        ui { c.seek(0); c.playPause() }
        waitFor("playing") { c.playheadFrame > 24_000 }
        ui { c.stopAll() }
        for (i in 1..8) ui { c.undo() }
        assertEquals(emptyList<org.paw.app.model.Effect>(), lead().effects)
    }

    /** Every effect in the list, as it comes out of it: rendered, and played
     *  while each of its controls goes from end to end. */
    @Test
    fun everyEffectOnTheRealEngine() = runBlocking {
        val library = org.paw.app.model.LibraryEffect.entries
        waitFor("effects scanned") { c.catalog.isNotEmpty() }
        assertEquals(library.map { it.id }.toSet(), c.catalog.map { it.id }.toSet() - org.paw.app.model.TUNE_ID)
        val take = writeVoice("take_effects_t2.wav", -20.0)
        ui {
            c.addTakeToTrack(2, take, 0)
            c.updateTrack(2) { it.copy(rack = null, effects = emptyList()) }
            c.updateTrack(org.paw.app.model.MASTER_TRACK_ID) { it.copy(effects = emptyList()) }
        }
        suspend fun loudness() = c.measureSong().getOrThrow().lufs!!
        val dry = loudness()
        val said = StringBuilder()
        for (e in library) {
            val plugin = c.plugin(e.id)!!
            ui { c.addEffect(2, plugin) }
            val began = System.nanoTime()
            val wet = loudness()
            val ms = (System.nanoTime() - began) / 1_000_000
            said.append("%s %+.1f dB %d ms; ".format(e.plugin, wet - dry, ms))
            assertEquals("${e.title} is about as loud as nothing", dry, wet, 5.0)
            ui { c.seek(0); c.playPause() }
            for ((i, port) in plugin.ports.withIndex()) for (v in listOf(port.min, port.max, e.start[i])) {
                ui { c.previewEffectValue(2, 0, i, v) }
                Thread.sleep(12)
            }
            if (e == org.paw.app.model.LibraryEffect.PictureEq) {
                val seen = FloatArray(2048)
                waitFor("a picture") { c.scope(2, 0, seen) && seen.any { it != 0f } }
            }
            waitFor("${e.title} plays") { c.playheadFrame > 4_800 }
            ui { c.stopAll(); c.removeEffect(2, 0) }
            waitFor("stopped") { c.status.transport == TRANSPORT_STOPPED }
            assertTrue(lead().effects.isEmpty())
        }
        said.chunked(900).forEach { part ->
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("timing", "EFFECTS $part") })
        }
    }

    /** Every style on the real engine, light, normal and heavy: as loud as it
     *  says, under its ceiling, and found in a time somebody will wait. */
    @Test
    fun everyMasterOnTheRealEngine() = runBlocking {
        val beat = writeBeat(store.audioDir(c.projectDir))
        val voice = writeVoice("take_master_t2.wav", -20.0)
        ui {
            for (i in 0 until 12) { c.addTakeToTrack(1, beat, i * 4 * 48_000L); if (i % 2 == 0 && i > 0) c.addTakeToTrack(2, voice, i * 4 * 48_000L) }
            c.updateTrack(org.paw.app.model.MASTER_TRACK_ID) { it.copy(effects = emptyList()) }
        }
        val desk = ui { c.openMasterDesk()!! }
        waitFor("the mix is heard", 60_000) { desk.found != null || desk.error != null }
        val said = StringBuilder("mix %.1f LUFS; ".format(desk.mixLufs))
        ui { c.playPause() }
        fun look(what: String) {
            val began = System.nanoTime()
            waitFor(what, 60_000) { desk.found != null || desk.error != null }
            val f = desk.found ?: throw AssertionError("$what: ${desk.error}")
            said.append("%s %.1f/%.1f tp %.2f %d ms; ".format(what, f.mastering.lufs, f.mastering.targetLufs, f.mastering.peakDb, (System.nanoTime() - began) / 1_000_000))
            assertTrue("$what $f", f.peakSafe && (!f.onTarget || abs(f.mastering.lufs!! - f.mastering.targetLufs) <= 0.5f))
        }
        for (style in org.paw.app.model.MasterStyle.entries) for (step in listOf(5, 0, 10)) {
            ui { desk.choose(desk.choice.copy(style = style, step = step)) }
            look("$style $step")
        }
        // Like another song: the beat alone, which the mix isn't.
        val tone = MasterDesk.toneOf(File(c.projectDir, beat), java.util.concurrent.atomic.AtomicBoolean(false)).first
        ui { desk.choose(desk.choice.copy(step = 5, reference = org.paw.app.model.MasterReference("Beat", tone))) }
        look("reference")
        desk.found!!.mastering.let { assertTrue("$it", abs(it.lufs!! - it.targetLufs) <= 0.5f) }
        said.chunked(900).forEach { part -> InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("timing", "MASTER $part") }) }
        ui { c.stopAll(); desk.close() }
        assertEquals(null, c.song.master.mastering)
    }

    /** "Mix for me" on a song nobody has mixed: a voice far under the beat comes
     *  to stand over it by what was asked, nothing goes over, and it is one step. */
    @Test
    fun mixedForMeOnTheRealEngine() = runBlocking {
        val beat = writeBeat(store.audioDir(c.projectDir))
        val voice = writeVoice("take_mix_t2.wav", -38.0)
        val shout = writeVoice("take_mix_t4.wav", -16.0)
        ui {
            for (i in 0 until 8) c.addTakeToTrack(1, beat, i * 4 * 48_000L)
            for (at in listOf(4, 12, 20)) c.addTakeToTrack(2, voice, at * 48_000L)
            c.addTakeToTrack(4, shout, 12 * 48_000L)
            c.updateTrack(org.paw.app.model.MASTER_TRACK_ID) { it.copy(effects = emptyList()) }
            c.updateTrack(2) { it.copy(rack = null, effects = emptyList()) }
        }
        // Right away, while the ad-libs' rack is still being set up.
        val began = System.nanoTime()
        val desk = ui { c.openMixDesk()!! }
        waitFor("the mix", 90_000) { !desk.working }
        assertTrue(c.song.track(4)!!.rack?.trimDb != null)
        val was = c.song
        assertTrue(was.track(2)!!.effects.isEmpty())
        val first = (System.nanoTime() - began) / 1_000_000
        assertEquals(null, desk.error)
        // Heard before it is kept, with choices changing under it.
        ui { c.seek(0); c.playPause() }
        waitFor("playing") { c.playheadFrame > 24_000 }
        ui { desk.hearBefore(true) }; Thread.sleep(200)
        ui { desk.hearBefore(false); desk.place(org.paw.app.model.VoicePlace.Front) }
        waitFor("up front", 60_000) { !desk.working }
        assertEquals("only heard so far", was, c.song)
        ui { c.stopAll(); assertTrue("${desk.plan}", desk.apply()); desk.close() }
        ui { c.undo() }
        assertEquals("one step to undo", was.tracks, c.song.tracks)
        ui { c.redo() }
        val mixed = c.song
        assertTrue(lead().rack != null)

        suspend fun alone(vararg ids: Int): Double {
            ui { for (t in mixed.tracks) c.updateTrack(t.id) { it.copy(mute = it.id !in ids) } }
            return c.measureSong().getOrThrow().lufs!!
        }
        val over = alone(2) - alone(1)
        val adlibs = alone(4) - alone(2)
        ui { for (t in mixed.tracks) c.updateTrack(t.id) { it.copy(mute = false) } }
        val whole = c.measureSong().getOrThrow()
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("timing", "MIX %.1f dB over the beat, ad-libs %.1f, peak %.1f, %d ms; %s".format(over, adlibs, whole.truePeakDbtp, first, desk.plan!!.moves)) })
        // Up front in rap is 5.2 dB(A) over it. This beat is nothing but bass, which counts for 6 dB less at most.
        assertEquals("over the beat", -0.8, over, 1.2)
        assertEquals("behind the lead", -5.0, adlibs, 1.2)
        assertTrue("$whole", whole.truePeakDbtp!! <= -0.5)
        // Asked again there is next to nothing to do.
        ui { c.updateTrack(1) { it } }
        val again = ui { c.openMixDesk()!! }
        ui { again.place(org.paw.app.model.VoicePlace.Front) }
        waitFor("again", 90_000) { !again.working }
        ui { again.close() }
        assertTrue("${again.plan!!.moves}", again.plan!!.moves.size <= 1)
    }

    /** A take over the phone's speaker keeps what was played, as long as it is
     *  and with the beat in it; and that goes back out of a voice it reached. */
    @Test
    fun sungWithoutHeadphones() {
        val beat = writeBeat(store.audioDir(c.projectDir))
        ui { c.placeBeat(beat) }
        record(2_500)
        waitFor("take") { lead().clips.size == 1 }
        val take = lead().clips.single()
        waitFor("offer") { c.sungOpen == 2 to take.id }
        val file = File(c.projectDir, "played").listFiles()!!.single()
        val played = Engine.wavInfo(file.path)
        val sung = Engine.wavInfo(File(c.projectDir, take.take).path)
        assertEquals(2L, played[1])
        assertEquals(sung[0].toDouble(), played[0].toDouble(), 9_600.0)
        assertTrue(Engine.clipPeak(file.path, 0, played[0]) > 0.05f)

        // The emulator's microphone may hear nothing of its speaker, so the
        // mixing is done here: a voice, and the drums 30 ms late.
        val voice = writeVoice("voice.wav", -20.0)
        val n = 8 * 48_000
        fun pcm(f: File, channels: Int) = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).let { b -> ShortArray(n * channels) { i -> b.getShort(44 + 2 * i) } }
        fun save(f: File, channels: Int, x: (Int) -> Double) {
            val b = java.nio.ByteBuffer.allocate(44 + n * channels * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + n * channels * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort())
                .putInt(48_000).putInt(96_000 * channels).putShort((2 * channels).toShort()).putShort(16).put("data".toByteArray()).putInt(n * channels * 2)
            for (i in 0 until n * channels) b.putShort((x(i) * 32_767).toInt().coerceIn(-32_768, 32_767).toShort())
            f.writeBytes(b.array())
        }
        val rnd = java.util.Random(4)
        val drums = DoubleArray(n) { i -> 0.25 * rnd.nextGaussian() * Math.exp(-(i % 17_760) / 2_400.0) }
        val clean = pcm(File(c.projectDir, voice), 1)
        val ref = File(c.projectDir, "played/mixed.wav")
        val mic = File(c.projectDir, "audio/mixed.wav")
        save(ref, 2) { drums[it / 2] }
        save(mic, 1) { i -> clean[i] / 32_767.0 + if (i >= 1_440) 0.4 * drums[i - 1_440] else 0.0 }
        val out = File(c.projectDir, "audio/unmixed.wav")
        val t0 = System.currentTimeMillis()
        assertEquals("", Engine.renderClip(mic.path, 0, n.toLong(), out.path, 0f, 1f, false, false, false, ref.path))
        val took = System.currentTimeMillis() - t0
        // Out is 32-bit float, whatever its header is long.
        val bytes = java.nio.ByteBuffer.wrap(out.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val at = out.length().toInt() - n * 4
        val before = pcm(mic, 1)
        var was = 0.0
        var left = 0.0
        for (i in 0 until n) {
            val v = clean[i] / 32_767.0
            was += (before[i] / 32_767.0 - v).let { it * it }
            left += (bytes.getFloat(at + 4 * i) - v).let { it * it }
        }
        val down = 10 * kotlin.math.log10(was / left)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("timing", "BEAT OUT %.1f dB, 8 s in $took ms".format(down)) })
        assertTrue("$down dB", down > 18)
        assertTrue(Engine.renderClip(File(c.projectDir, voice).path, 0, n.toLong(), out.path, 0f, 1f, false, false, false, ref.path).isNotEmpty())
    }

    /** Pitch correction in the running engine: it hears the note, says where it
     *  takes it, and lands in the file that is exported. */
    @Test
    fun tuningOnTheRealEngine() = runBlocking {
        val take = writeVoice("take_low_t2.wav", -18.0)  // 130 Hz, a hair under C3
        ui { c.addTakeToTrack(2, take, 0); c.switchTune(2, true) }
        fun tune() = c.song.track(2)!!.tune!!
        // Only D and its fifths may be sung: C3 has to go somewhere else.
        ui { c.setTune(2, tune().copy(key = 2, scale = org.paw.app.model.TuneScale.MajorFive, speedMs = 4f)) }
        ui { c.seek(0); c.playPause() }
        var heard = 0f
        var target = 0f
        waitFor("a note", 8_000) {
            val (h, t) = c.tuneReadout(2)
            if (h > 0f) { heard = h; target = t }
            h > 0f && t > 0f
        }
        assertEquals(48f, heard, 0.3f)
        assertEquals(47f, target, 0.05f)
        for (i in 0..30) { ui { c.previewTune(2, tune().copy(amount = i / 30f)) }; Thread.sleep(15) }
        // Every style while it plays, with its knobs turned.
        for (s in org.paw.app.model.TuneStyle.entries) {
            ui { c.pickStyle(2, s) }
            for (i in 0..6) { ui { c.previewTune(2, tune(), org.paw.app.model.StylePick(s, i / 6f, i / 6f)) }; Thread.sleep(15) }
            assertEquals(s, c.song.track(2)!!.tuneStyle?.style)
        }
        assertTrue("still tuned", tune().scale == org.paw.app.model.TuneScale.MajorFive)
        ui { c.setTune(2, tune(), null) }
        ui { c.switchTune(2, false) }
        waitFor("off") { c.tuneReadout(2) == 0f to 0f }
        ui { c.stopAll(); c.undo() }
        assertTrue(tune().on)
        val file = c.exportMixdown(ExportKind.Wav24)
        assertNotNull(c.message, file)
        // The finders answer; this buzz has neither a tempo nor chords to be sure of.
        assertTrue(Engine.findTempo(file!!.path, 0, 8 * 48_000L).size in listOf(0, 2))
        assertTrue(Engine.findKey(file.path, 0, 8 * 48_000L).size in listOf(0, 4))
    }

    /** Closing the app's screen and opening it again in the same process used
     *  to leave an engine that could not play or record. Both tests here open
     *  their own screen, and this one opens a second. */
    /** SoundFont, synth, keyboard, frozen notes and export, as shipped. */
    @Test
    fun instrumentsOnTheRealEngine() = runBlocking {
        val id = ui { c.addInstrumentTrack() }
        val patches = c.sounds.patches(STARTER_FONT)
        assertEquals(94, patches.size)
        fun level() = c.meters[id] ?: 0f

        // Played by hand, through its own track, and quiet again after.
        ui { c.openKeys(id) }
        waitFor("sound loaded") { !c.keysLoading && Engine.keysReady() }
        ui { c.keyDown(id, 60, 110) }
        waitFor("a key is heard") { level() > 0.02f }
        ui { c.keyUp(60) }
        waitFor("and ends") { level() < 0.001f }

        // Written down and played from the timeline.
        val part = ui { c.newPart(id, 2) }
        val tune = List(16) { i -> Note(i * 480, 420, 48 + listOf(0, 7, 12, 16)[i % 4], 70 + 3 * i) }
        val t0 = System.nanoTime()
        ui { c.editNotes(part) { tune } }
        waitFor("frozen", 30_000) { id !in c.renderingNotes }
        android.util.Log.i("paw", "TEST FREEZE two bars in ${(System.nanoTime() - t0) / 1_000_000} ms")
        assertEquals(null, ui { c.soundProblems[id] })
        fun files() = File(c.projectDir, "notes").listFiles().orEmpty().filter { it.name.endsWith(".wav") }
        assertEquals(1, files().size)
        ui { c.seek(0); c.playPause() }
        waitFor("heard from the timeline") { c.playheadFrame > 4_000 && level() > 0.02f }
        ui { c.playPause() }
        waitFor("stopped") { c.status.transport == TRANSPORT_STOPPED }

        // The file that is exported is as loud as the one that is measured.
        val lufs = c.measureSong().getOrThrow().lufs!!
        assertTrue("$lufs LUFS", lufs > -40)
        val stems = c.exportMixdown(ExportKind.Stems)
        assertNotNull(ui { c.message }, stems)
        ZipFile(stems!!).use { z ->
            val name = ui { c.song.track(id)!!.name }
            val e = z.entries().toList().single { it.name.endsWith("$name.wav") }
            val bytes = z.getInputStream(e).readBytes()
            assertTrue("a silent stem", (44 until bytes.size).any { bytes[it].toInt() != 0 })
        }

        // Every sound that comes with the app makes one.
        for (p in patches) {
            ui { c.setSound(id, Sound(STARTER_FONT, p.bank, p.program, p.name)) }
            waitFor("${p.name} frozen", 30_000) { id !in c.renderingNotes }
            val wav = files().maxBy { it.lastModified() }
            val peak = Engine.clipPeak(wav.absolutePath, 0, Engine.wavInfo(wav.absolutePath)[0])
            assertTrue("${p.name} peaks at $peak", peak > 0.02f && peak < 1f)
        }

        // Record on the instrument: notes, and no microphone.
        ui { c.selectedTrack = id; c.seek(0); c.toggleRecord() }
        waitFor("rolling", 15_000) { c.playheadFrame > 24_000 }
        assertFalse(ui { c.status.recording })
        ui { c.keyDown(id, 64, 100) }
        Thread.sleep(300)
        ui { c.keyUp(64) }
        ui { c.toggleRecord() }
        waitFor("written down") { c.recordingNotes == null }
        assertEquals(tune.size + 1, ui { c.song.pattern(part)!!.notes.size })

        // A font of one's own: copied, opened, gone again.
        val own = c.sounds.import(context.assets.open("starter.sf2"), "My keys.sf2")
        assertEquals(94, c.sounds.patches(own.id).size)
        ui { c.setSound(id, Sound(own.id, 0, 3, "808 hard")) }
        waitFor("own font frozen", 30_000) { id !in c.renderingNotes }
        assertEquals(null, ui { c.soundProblems[id] })
        assertTrue(c.sounds.delete(own.id))
        val bad = runCatching { c.sounds.import("RIFF is not enough".byteInputStream(), "bad.sf2") }
        assertTrue("${bad.exceptionOrNull()}", bad.isFailure)
    }

    /** "Make a beat" on the real engine: every style is mixed, heard from its hook and
     *  clean, one roll leaves the rest, and what is kept opens as a song to record on. */
    @Test
    fun beatsMadeOnTheRealEngine() = runBlocking {
        ui { c.stop() }
        Engine.closeStreams()
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val output = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).first { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        val input = am.getDevices(AudioManager.GET_DEVICES_INPUTS).first { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        val room = ui { BeatRoom(context, store, org.paw.app.model.BeatRecipe(org.paw.app.model.BeatStyle.Trap, 48213)) }
        val said = StringBuilder("BEATS")
        var kept: java.io.File? = null
        try {
            val b = room.controller
            ui { b.openStreams(0, output.id, InputDevice.None, "phone") }
            // The first maker in two styles, the new one in all.
            for ((i, style) in org.paw.app.model.BeatStyle.entries.let { it.take(2) + it }.withIndex()) {
                val began = System.nanoTime()
                if (i == 2) ui { room.engine(2) }
                if (style != room.recipe.style) ui { room.style(style) }
                waitFor("a $style beat", 90_000) { !room.making }
                val ms = (System.nanoTime() - began) / 1_000_000
                assertEquals(null, room.error)
                assertEquals(null, room.unmixed)
                assertTrue("no microphone", !b.status.inputOpen)
                val from = b.song.barStartFrame(room.made!!.hook.bar)
                waitFor("$style from its hook", 15_000) { b.playheadFrame > from + 24_000 && b.playheadFrame < from + 48_000 * 20 && b.masterPeak > 0.05f }
                waitFor("measured to its end", 60_000) { room.checked }
                // Once more from the hook: whoever has something to play in it is heard, each at their own moment.
                val hookAt = room.made!!.hook; val end = b.song.barStartFrame(hookAt.bar + hookAt.bars)
                val due = b.song.tracks.filter { t -> t.id != 4 && t.id != 5 && t.clips.any { it.start < end && it.end > from } }.map { it.id }.toMutableSet()
                ui { b.seek(from); if (b.status.transport == TRANSPORT_STOPPED) b.playPause() }
                waitFor("$style: everybody in the hook", 60_000, { "still waiting for $due at ${b.playheadFrame} of $from to $end, ${b.meters.toMap()} ${b.status}" }) { due.removeAll { (b.meters[it] ?: 0f) > 0.003f }; due.isEmpty() }
                ui { b.stopAll() }
                val m = b.measureSong().getOrThrow()
                said.append("; $style ${room.recipe.seed} %d ms, %.1f LUFS, %.1f dB".format(ms, m.lufs, m.truePeakDbtp))
                assertTrue("$style ${m.lufs} LUFS", m.lufs!! > -30)
                assertTrue("$style goes over: ${m.truePeakDbtp}", m.truePeakDbtp!! <= 0.0)
            }
            val was = room.made!!.song.patterns.filter { it.track == 1 }.map { it.hits }
            ui { room.newMelody() }
            waitFor("another melody", 90_000) { !room.making }
            assertEquals(was, room.made!!.song.patterns.filter { it.track == 1 }.map { it.hits })
            kept = ui { room.keep()!! }
        } finally {
            ui { room.close() }
            Engine.closeStreams()
        }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("timing", said.toString()) })

        // As any song now, with a track of its own for the voice.
        val song = store.load(kept!!)!!
        val opened = ui { SongController(context, store, kept, song).also { it.start() } }
        try {
            ui { opened.openStreams(input.id, output.id, InputDevice.Mic, "phone") }
            waitFor("streams") { opened.status.inputOpen && opened.status.outputOpen }
            assertTrue("what its instruments were played into came along", java.io.File(kept, "notes").listFiles().orEmpty().count { it.name.endsWith(".wav") } >= 4)
            waitFor("its instruments", 10_000) { opened.renderingNotes.isEmpty() }
            val pad = ui { opened.song.patterns.first { it.track == 1 } }
            ui { opened.setStep(pad.id, opened.song.track(1)!!.samples[2].id, 1, true) }
            assertTrue(opened.canUndo)
            ui { opened.selectedTrack = null; opened.toggleRecord() }
            waitFor("recording over it", 20_000) { opened.status.recording }
            Thread.sleep(900)
            assertTrue("the beat plays under the voice", opened.status.transport != TRANSPORT_STOPPED)
            ui { opened.toggleRecord() }
            waitFor("the take", 20_000) { opened.song.tracks.any { t -> t.id > 5 && t.clips.isNotEmpty() || t.kind == org.paw.app.model.TRACK_AUDIO && t.clips.isNotEmpty() } }
        } finally {
            ui { opened.stop() }
            Engine.closeStreams()
            kept.deleteRecursively()
        }
    }

    /** Every kit on the real engine: loaded, played by hand and by the grid,
     *  turned with its knobs, played in and exported. */
    @Test
    fun drumsOnTheRealEngine() = runBlocking {
        val id = ui { c.addBeatTrack() }
        fun level() = c.meters[id] ?: 0f
        fun pad(i: Int) = c.song.track(id)!!.samples[i]
        for (kit in c.kits.kits) {
            ui { c.message = null; c.setKit(id, kit.id) }
            waitFor("${kit.name} heard") { level() > 0.1f }
            waitFor("${kit.name} over", 10_000) { level() < 0.001f }
            Thread.sleep(700)  // its little tune
            for (i in 0 until 16) {
                val file = c.kits.file(pad(i).take)
                assertEquals(kit.frames[i], Engine.wavInfo(file.absolutePath)[0])
                val peak = Engine.clipPeak(file.absolutePath, 0, kit.frames[i])
                assertTrue("${kit.name} ${pad(i).name} peaks at $peak", peak > 0.1f && peak < 0.99f)
            }
            assertEquals(null, ui { c.message })
        }
        // A held pad sounds until it is let go of.
        ui { c.setKit(id, "trap-1"); c.changePad(id, pad(8).copy(hold = true, pitch = 7f, fadeOut = 50f)) }
        waitFor("quiet", 10_000) { level() < 0.001f }
        Thread.sleep(1_200)
        waitFor("quiet again", 10_000) { level() < 0.001f }
        ui { c.padDown(id, pad(8).id) }
        waitFor("held") { level() > 0.1f }
        Thread.sleep(300)
        assertTrue("still there", level() > 0.05f)
        ui { c.padUp(id, pad(8).id) }
        waitFor("let go", 1_500) { level() < 0.001f }

        // The same pad as a record: it runs, a finger holds it, a finger turns it, the cut silences it, and it goes.
        assertTrue(ui { c.deckOn(id, pad(8).id) })
        waitFor("on the deck") { Engine.deckPlace() == 0 }
        ui { c.deckMotor(true) }
        waitFor("it runs") { Engine.deckPlace() > 2_000 && level() > 0.05f }
        ui { c.deckGrab() }
        waitFor("held, it is silent", 3_000) { level() < 0.001f }
        assertTrue("still turned on", Engine.deckTurning())
        val held = Engine.deckPlace()
        repeat(12) { ui { c.deckTurn(-300f, 8f) }; Thread.sleep(8) }
        waitFor("pulled back") { Engine.deckPlace() < held - 1_000 }
        ui { c.deckCut(true); c.deckLetGo() }
        val from = Engine.deckPlace()
        waitFor("it runs on under the cut") { Engine.deckPlace() > from + 500 }
        ui { c.deckOff() }
        waitFor("off", 3_000) { Engine.deckPlace() == -1 && level() < 0.001f }

        // Played in: four on the floor, by hand, against the clock of the loop.
        ui { c.toggleBeat(id, null) }
        val pattern = ui { c.partToShow!! }
        val beat = ui { c.song.framesOf(c.song.pattern(pattern)!!.ticksPerBeat) }
        waitFor("going round", 15_000) { c.previewFrame >= 0 }
        for (n in 1..4) {
            waitFor("beat $n", 15_000) { c.previewFrame in n * beat until n * beat + beat / 2 }
            ui { c.padDown(id, pad(0).id) }
        }
        val hits = ui { c.song.pattern(pattern)!!.hits }
        // Within a sixteenth of where they were meant: the emulator is no drummer.
        assertEquals(4, hits.size)
        hits.sortedBy { it.tick }.forEachIndexed { i, h -> assertTrue("$hits", kotlin.math.abs(h.tick - (i + 1) * 960) <= 480) }
        waitFor("the loop plays them") { level() > 0.1f }
        ui { c.stopPreview(); c.placePatternAt(id, pattern, 0) }

        // In the song, and in the file that comes out of it.
        ui { c.seek(0); c.playPause() }
        waitFor("heard from the timeline", 15_000) { c.playheadFrame > beat && level() > 0.1f }
        ui { c.playPause() }
        waitFor("stopped") { c.status.transport == TRANSPORT_STOPPED }
        val stems = c.exportMixdown(ExportKind.Stems)
        assertNotNull(ui { c.message }, stems)
        ZipFile(stems!!).use { z ->
            val name = ui { c.song.track(id)!!.name }
            val bytes = z.getInputStream(z.entries().toList().single { it.name.endsWith("$name.wav") }).readBytes()
            assertTrue("a silent stem", (44 until bytes.size).any { bytes[it].toInt() != 0 })
        }
    }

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
