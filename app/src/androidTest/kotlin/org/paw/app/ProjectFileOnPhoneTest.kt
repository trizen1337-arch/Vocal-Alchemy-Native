package org.paw.app

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.Clip
import org.paw.app.model.INPUT_NONE
import org.paw.app.model.InputDevice
import org.paw.app.model.Note
import org.paw.app.model.Pattern as NotePattern
import org.paw.app.model.ProjectPacker
import org.paw.app.model.ProjectStore
import org.paw.app.model.Sample
import org.paw.app.model.Sound
import org.paw.app.model.SoundStore
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.Track
import org.paw.app.model.portable

/**
 * A project file on a real Android: handed over by another app the way Files or
 * Quick Share does it, asked about, unpacked, opened in the studio, and made
 * into a file again from there. With a real SoundFont, which the engine reads.
 */
@RunWith(AndroidJUnit4::class)
class ProjectFileOnPhoneTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val phone = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val store = ProjectStore(context)
    private val sounds = SoundStore(context, store.root)
    private val name = "Carried over"

    private fun wav(seconds: Double): ByteArray {
        val n = (seconds * 48_000).toInt()
        val b = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(48_000).putInt(96_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) b.putShort((Math.sin(i * 0.05) * 9000).toInt().toShort())
        return b.array()
    }

    private fun find(what: BySelector, words: String, seconds: Int = 60) = run {
        val end = System.currentTimeMillis() + seconds * 1000
        var on = phone.wait(Until.findObject(what), 2_000)
        while (on == null && System.currentTimeMillis() < end) {
            phone.findObject(By.text("Wait"))?.click()
            on = phone.wait(Until.findObject(what), 2_000)
        }
        on ?: throw AssertionError("No “$words”. On the screen: ${phone.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { runCatching { it.text }.getOrNull() }}")
    }
    private fun text(words: String, seconds: Int = 60) = find(By.text(Pattern.compile(words, Pattern.CASE_INSENSITIVE)), words, seconds)

    @Test
    fun aSongComesInFromAnotherAppAndGoesOutAgain() {
        for (p in listOf("POST_NOTIFICATIONS", "RECORD_AUDIO")) phone.executeShellCommand("pm grant ${context.packageName} android.permission.$p")
        store.dirFor(name).deleteRecursively()
        store.create(name, InputDevice.Mic)
        val dir = store.dirFor(name)
        val take = wav(4.0)
        File(dir, "audio/take_1_t1.wav").writeBytes(take)
        val font = context.assets.open("starter.sf2").use { sounds.import(it, "My own.sf2") }
        val saved = store.load(dir)!!
        store.save(dir, saved.copy(
            tracks = listOf(
                saved.tracks[0].copy(clips = listOf(Clip(1, "audio/take_1_t1.wav", 0, 4 * 48_000L, 0))),
                Track(2, "Drums", TRACK_BEAT, samples = listOf(Sample(1, "Kick", "kit/trap-1/00.wav", 0, 12_000)), inputDevice = InputDevice.None, inputMode = INPUT_NONE),
                Track(3, "Keys", TRACK_INSTRUMENT, inputDevice = InputDevice.None, inputMode = INPUT_NONE, sound = Sound(font.id, 0, sounds.patches(font.id).first().program, "x"), clips = listOf(Clip(2, "", 0, 96_000, 0, pattern = 1))),
            ),
            patterns = listOf(NotePattern(1, "Chords", 3, notes = listOf(Note(0, 960, 60), Note(960, 960, 64)))), nextTrackId = 4, nextClipId = 3, nextPatternId = 2, nextSampleId = 2, tempoBpm = 93f, lyrics = "it holds",
        ))
        val packer = ProjectPacker(store, sounds)
        val what = packer.look(dir)!!
        val was = store.load(dir)!!
        val file = File(File(context.cacheDir, "projects").apply { mkdirs() }, "from someone.deivox")
        val began = System.currentTimeMillis()
        file.outputStream().use { packer.pack(dir, what, true, true, "test", it) }
        Log.i("ProjectFile", "packed ${file.length()} bytes in ${System.currentTimeMillis() - began} ms")
        assertTrue(dir.deleteRecursively())
        assertTrue(sounds.delete(font.id))

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        assertTrue("Android offers Deivox for it", context.packageManager.queryIntentActivities(view, 0).any { it.activityInfo.packageName == context.packageName })
        context.startActivity(view.setClass(context, MainActivity::class.java))
        text("Add this song\\?")
        text("3 tracks · .*")
        text("Add it").click()
        text("$name is in your songs")

        val now = store.load(dir)!!
        assertEquals(was.portable(), now.portable())
        assertArrayEquals(take, File(dir, "audio/take_1_t1.wav").readBytes())
        assertTrue("The engine reads the SoundFont that came along", SoundStore(context, store.root).patches(font.id).isNotEmpty())
        text("Open it").click()

        // In the studio, and into a file again.
        find(By.desc("Export"), "Export").click()
        text("Project file, to go on with elsewhere").click()
        text("Make the file").click()
        text("Your project is ready")
        val made = File(context.cacheDir, "projects").listFiles()!!.single()
        assertEquals("$name.deivox", made.name)
        text("Send it").click()
        val end = System.currentTimeMillis() + 20_000
        while (phone.currentPackageName == context.packageName && System.currentTimeMillis() < end) Thread.sleep(250)
        Log.i("ProjectFile", "the share sheet is ${phone.currentPackageName}")
        assertTrue("The system's share sheet is up", phone.currentPackageName != context.packageName)
        phone.pressBack()
        text("Done").click()
        dir.deleteRecursively()
        sounds.delete(font.id)
    }
}
