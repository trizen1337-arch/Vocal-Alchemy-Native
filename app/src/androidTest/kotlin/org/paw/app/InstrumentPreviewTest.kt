// SPDX-License-Identifier: GPL-3.0-or-later
package org.paw.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.*
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class InstrumentPreviewTest {
    @Test fun preservesSourcesAndProtectsInstrumentLane() {
        assumeTrue(BuildConfig.VA_INSTRUMENT_PREVIEW)
        assertTrue(Engine.instrumentAvailable())
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        assertTrue(context.packageName.endsWith(".instrumentpreview"))
        assertEquals("VocalAlchemyInstrumentPreview", ProjectStore.folderName(context))
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "instrument-test-").toFile()
        try {
            val font = File(root, "chosen.sf2")
            inst.context.assets.open("diagnostic.sf2").use { input -> font.outputStream().use { input.copyTo(it) } }
            // One isolated diagnostic note, not a piece of music.
            val midi = File(root, "chosen.mid")
            midi.writeBytes(intArrayOf(77,84,104,100,0,0,0,6,0,0,0,1,1,224,
                77,84,114,107,0,0,0,12,
                0,144,60,80,131,96,60,0,0,255,47,0).map { it.toByte() }.toByteArray())
            val project = File(root, "project").apply { mkdir() }
            val recipe = prepareInstrument(context, project, Uri.fromFile(font), Uri.fromFile(midi), 0, 0, AtomicBoolean())
            assertEquals(120000L, recipe.frames)
            assertArrayEquals(font.readBytes(), File(project, recipe.font).readBytes())
            assertArrayEquals(midi.readBytes(), File(project, recipe.midi).readBytes())
            assertEquals(120000L, Engine.wavInfo(File(project, recipe.cache).absolutePath)[0])
            val clip = Clip(1, recipe.cache, 0, recipe.frames, 0)
            val track = Track(1, "Instrument", instrument = true, armed = true, monitor = true,
                inputDevice = InputDevice.Mic, inputMode = INPUT_CH1, clips = listOf(clip))
            val song = Song("Instrument test", tracks = listOf(track), instrumentRecipes = mapOf(recipe.cache to recipe))
            val reopened = songFromJson(song.toJson())
            assertEquals(recipe, reopened.instrumentRecipes[recipe.cache])
            val savedTrack = reopened.tracks.single()
            assertTrue(savedTrack.instrument)
            assertTrue(savedTrack.backing)
            assertFalse(savedTrack.armed)
            assertFalse(savedTrack.monitor)
            assertEquals(INPUT_NONE, savedTrack.inputMode)
            assertEquals(InputDevice.None, savedTrack.inputDevice)
            val undone = song.copy(tracks = emptyList(), instrumentRecipes = emptyMap()).keepingSettingsOf(reopened)
            assertEquals(recipe, undone.instrumentRecipes[recipe.cache])
            val cancellation = AtomicBoolean(true)
            assertTrue(runCatching { prepareInstrument(context, project, Uri.fromFile(font), Uri.fromFile(midi), 0, 0, cancellation) }.isFailure)
            assertEquals(1, File(project, "instruments").listFiles()!!.size)
            val cache = File(project, recipe.cache)
            val before = cache.length()
            assertFalse(Engine.freezeMidiInstrument(font.absolutePath, midi.absolutePath, 0, 0, cache.absolutePath, AtomicBoolean()).isEmpty())
            assertEquals(before, cache.length())
            // Exercise the same controller entry point the UI calls, one
            // undo step, a saved project, and native offline export.
            val store = ProjectStore(context, File(root, "projects"))
            val session = store.createVocalSession(InputDevice.Mic)
            val dir = store.dirFor(session.name)
            lateinit var controller: SongController
            inst.runOnMainSync {
                controller = SongController(context, store, dir, session)
                controller.start()
                controller.importInstrument(Uri.fromFile(font), Uri.fromFile(midi), 0, 0)
            }
            try {
                val until = System.currentTimeMillis() + 20_000
                var busy = true
                while (busy && System.currentTimeMillis() < until) {
                    Thread.sleep(30)
                    inst.runOnMainSync { busy = controller.importing }
                }
                assertFalse("Instrument import still running", busy)
                inst.runOnMainSync {
                    assertEquals(controller.message, session.tracks.size + 1, controller.song.tracks.size)
                    val lane = controller.song.tracks.last()
                    assertTrue(lane.instrument)
                    assertEquals(session.tempoBpm, controller.song.tempoBpm, 0f)
                    controller.setInput(lane.id, InputDevice.Mic, INPUT_CH1)
                    controller.setArmed(lane.id, true)
                    controller.setBacking(lane.id, false)
                    controller.setMonitor(lane.id, true)
                    assertEquals(lane, controller.song.track(lane.id))
                    controller.undo()
                    assertEquals(session.tracks.size, controller.song.tracks.size)
                    assertEquals(1, controller.song.instrumentRecipes.size)
                    controller.redo()
                    assertTrue(controller.song.tracks.last().instrument)
                }
                val exported = kotlinx.coroutines.runBlocking { controller.exportMixdown(ExportKind.Wav24) }
                assertNotNull(controller.message, exported)
                assertTrue(Engine.wavInfo(exported!!.absolutePath)[0] >= 120000L)
            } finally {
                inst.runOnMainSync { controller.stop() }
            }
            val reloaded = store.load(dir)!!
            assertEquals(1, reloaded.instrumentRecipes.size)
            assertTrue(reloaded.tracks.last().instrument)

        } finally {
            root.deleteRecursively()
        }
    }
}
