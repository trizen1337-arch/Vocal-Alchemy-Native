package org.paw.app

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.*

/**
 * Songs out of the app people had into this one, with both on the phone, for
 * real: tools/move_check.sh, which puts the released alpha 26 beside it. Not
 * part of the ordinary run.
 */
@RunWith(AndroidJUnit4::class)
class MoveTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ProjectStore(context)

    private fun wav(seconds: Double, seed: Int): ByteArray {
        val data = ByteArray((seconds * 48_000).toInt() * 2) { ((it * 31 * seed) xor (it ushr 3)).toByte() }
        fun n(v: Int, k: Int) = ByteArray(k) { (v ushr (8 * it)).toByte() }
        return "RIFF".toByteArray() + n(36 + data.size, 4) + "WAVEfmt ".toByteArray() + n(16, 4) + n(1, 2) + n(1, 2) + n(48_000, 4) + n(96_000, 4) + n(2, 2) + n(16, 2) + "data".toByteArray() + n(data.size, 4) + data
    }

    /** Takes that were picked from and one that wasn't, levels and panning that move, a bus, effects and words with their times. */
    private val everything = Song(
        name = "Everything in it", nextTrackId = 3, nextClipId = 12, tempoBpm = 88f, lyrics = "one\ntwo\nthree", lyricCues = listOf(LyricCue(0, 192_000), LyricCue(1, 216_000, 246_000), LyricCue(2, 250_000)),
        tracks = listOf(
            Track(
                1, "Lead", inputDevice = InputDevice.Mic, effects = listOf(Effect("builtin:paw_comp", listOf(-24.5f, 3f, 10f, 120f, 5.1f), mix = 0.7f)),
                clips = listOf(Clip(10, "audio/take_a_t1.wav", 0, 96_000, 192_000, gain = 1.5f), Clip(11, "audio/take_b_t1.wav", 24_000, 30_000, 216_000, fadeIn = 240, fadeOut = 240)),
                sends = listOf(Send(2, .3f, automation = listOf(MixPoint(0, 0f), MixPoint(96_000, .8f)))),
                gainAutomation = listOf(MixPoint(192_000, 1f), MixPoint(210_000, .4f), MixPoint(240_000, 1.2f)), panAutomation = listOf(MixPoint(200_000, -.5f)),
            ),
            Track(2, "Space", TRACK_BUS, inputDevice = InputDevice.None, inputMode = INPUT_NONE, effects = listOf(Effect("builtin:paw_comp", listOf(-20f, 2f, 5f, 80f, 0f)))),
        ),
        takeOrigins = listOf("a", "b", "c").associate { "audio/take_${it}_t1.wav" to 192_000L }, takeGains = mapOf("audio/take_a_t1.wav" to 1.5f, "audio/take_c_t1.wav" to 3f),
    )

    /** Written with today's code to where the script can fetch it. */
    @Test fun makesOneWithEverything() {
        val at = ProjectStore(context, File(context.getExternalFilesDir(null), "moving").apply { deleteRecursively(); mkdirs() })
        at.create(everything.name, InputDevice.Mic)
        val dir = at.dirFor(everything.name)
        for ((n, seed) in listOf("a" to 11, "b" to 12, "c" to 13)) File(dir, "audio/take_${n}_t1.wav").writeBytes(wav(2.0, seed))
        at.save(dir, everything)
        assertTrue(at.load(dir)!!.validMixRouting())
    }

    @Test fun bringsThemOver() {
        assertEquals("com.deivox", context.packageName)
        assertEquals("Nothing here yet", emptyList<String>(), store.list().map { it.name })
        assertEquals(listOf("Everything in it", "South Wicked"), store.inOldApp())
        val phone = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        fun start() = context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        start()
        fun picture(n: String) { phone.waitForIdle(1_500); phone.takeScreenshot(File(context.getExternalFilesDir(null), "move-$n.png")) }
        fun tap(what: String) {
            var on: UiObject2? = null
            val end = System.currentTimeMillis() + 60_000
            while (on == null && System.currentTimeMillis() < end) {
                on = phone.wait(Until.findObject(By.text(Pattern.compile(what, Pattern.CASE_INSENSITIVE))), 2_000)
                if (on == null) phone.findObject(By.text("Wait"))?.click()
            }
            on ?: run { picture("lost"); throw AssertionError("No “$what” on ${phone.currentPackageName}: ${phone.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }}") }
            on.click()
        }
        phone.wait(Until.hasObject(By.text("Bring your songs over")), 60_000)
        picture("1-offer")
        tap("Bring your songs over")
        phone.wait(Until.hasObject(By.text(Pattern.compile("Use this folder", Pattern.CASE_INSENSITIVE))), 30_000)
        picture("2-folder")
        tap("Use this folder")
        tap("Allow")
        if (phone.wait(Until.hasObject(By.text("2 songs are here")), 60_000) != true) {
            picture("lost")
            Log.e("MoveTest", "On the screen: ${phone.currentPackageName} ${phone.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }}")
            repeat(2) {
                for ((thread, at) in Thread.getAllStackTraces()) if (at.any { it.className.startsWith("org.paw.app") }) Log.e("MoveTest", "${thread.name} ${thread.state}\n" + at.take(24).joinToString("\n") { "   $it" })
                Thread.sleep(3_000)
            }
            throw AssertionError("It never said they're here")
        }
        picture("3-here")

        assertEquals(setOf("Everything in it", "South Wicked"), store.list().map { it.name }.toSet())
        assertEquals("Nothing is offered twice", emptyList<String>(), store.inOldApp())
        val now = store.load(store.dirFor(everything.name))!!
        // Told by its parts first: what differs is what somebody would lose.
        val lead = everything.tracks[0]; val there = now.tracks[0]
        assertEquals("the takes and where each was sung", everything.takeOrigins, now.takeOrigins)
        assertEquals("their levels", everything.takeGains, now.takeGains)
        assertEquals("what was picked from them", lead.clips.map { it.copy(uid = "") }, there.clips.map { it.copy(uid = "") })
        assertEquals("volume and panning that move", listOf(lead.gainAutomation, lead.panAutomation), listOf(there.gainAutomation, there.panAutomation))
        assertEquals("sends", lead.sends, there.sends)
        assertEquals("effects", everything.tracks.map { it.effects }, now.tracks.map { it.effects })
        assertEquals("words with their times", everything.lyrics to everything.lyricCues, now.lyrics to now.lyricCues)
        val old = store.load(store.dirFor("South Wicked"))!!
        assertEquals(listOf("Lead", "Beat", "Keys"), old.tracks.map { it.name })
        assertEquals(3, old.takeOrigins.size)
        assertEquals(listOf("My lead"), store.loadRacks()!!.map { it.name })
        assertTrue("Its SoundFont came along", File(store.root, "sounds").listFiles()!!.any { it.name.endsWith(".sf2") })

        // And both open in the studio.
        tap("OK")
        for ((name, track) in listOf("South Wicked" to "Keys", "Everything in it" to "Space")) {
            // A tap while the app is still coming up goes nowhere, for a test as for a person: then it's tapped again.
            var opens = false
            for (go in 1..4) if (!opens) { tap(name); opens = phone.wait(Until.hasObject(By.textStartsWith(track)), 20_000) == true }
            if (!opens) picture("lost")
            assertTrue("$name opens", opens)
            picture("4-${name.lowercase().replace(' ', '-')}")
            start()
        }
        Log.i("MoveTest", "Both came over and open")
    }
}
