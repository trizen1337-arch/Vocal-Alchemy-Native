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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.InputDevice
import org.paw.app.model.ProjectStore
import org.paw.app.model.Rack
import org.paw.app.model.SongRescue

/**
 * What happens to songs when the app is removed and installed again, for
 * real: tools/emulator_test.sh runs the first half, reinstalls the app, and
 * runs the second. Not part of the ordinary run.
 */
@RunWith(AndroidJUnit4::class)
class SongsBackTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ProjectStore(context)
    private val take = ByteArray(300_000) { (it * 31).toByte() }

    @Test
    fun leavesSongsBehind() {
        for (name in listOf("South Wicked", "Night Shift")) {
            store.create(name, InputDevice.Mic)
            File(store.dirFor(name), "audio/take 1.wav").writeBytes(take)
        }
        store.saveRacks(listOf(Rack("My lead", emptyList())))
        File(store.root, "sounds").mkdirs()
        File(store.root, "sounds/Rhodes__a1b2c3.sf2").writeBytes(take)
        assertTrue(store.list().map { it.name }.containsAll(listOf("South Wicked", "Night Shift")))
        assertEquals(emptyList<String>(), store.leftBehind())
    }

    @Test
    fun bringsThemBack() {
        val old = File(store.root, "South Wicked")
        Log.i("SongsBack", "folder ${old.exists()} manifest exists ${File(old, "project.json").exists()} can read ${File(old, "project.json").canRead()} " +
            "opens ${store.opens(old)} in folder ${old.list()?.toList()} root ${store.root.list()?.toList()}")
        assertTrue("Locked songs aren't offered as if they'd open", store.list().none { it.name == "South Wicked" })
        assertTrue("They're noticed: ${store.leftBehind()}", store.leftBehind().containsAll(listOf("Night Shift", "South Wicked")))

        val phone = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        context.startActivity(
            context.packageManager.getLaunchIntentForPackage(context.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        fun tap(what: String) {
            var on: UiObject2? = null
            val end = System.currentTimeMillis() + 60_000
            while (on == null && System.currentTimeMillis() < end) {
                on = phone.wait(Until.findObject(By.text(Pattern.compile(what, Pattern.CASE_INSENSITIVE))), 2_000)
                // A slow emulator puts "… isn't responding" over everything.
                if (on == null) phone.findObject(By.text("Wait"))?.click()
            }
            if (on == null) {
                val seen = phone.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }
                throw AssertionError("No “$what” on ${phone.currentPackageName}: $seen")
            }
            on.click()
        }
        tap("Bring them back")
        tap("Use this folder")
        tap("Allow")
        val done = phone.wait(Until.hasObject(By.text(Pattern.compile("\\d+ songs? (is|are) back"))), 60_000)
        Log.i("SongsBack", "after: ${phone.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }}")
        assertTrue("It says they're back", done == true)

        val back = store.list().map { it.name }
        assertTrue("Both are listed under their own names: $back", back.containsAll(listOf("South Wicked", "Night Shift")))
        assertEquals(emptyList<String>(), store.leftBehind())
        for (name in listOf("South Wicked", "Night Shift")) {
            assertEquals(name, store.load(store.dirFor(name))!!.name)
            assertArrayEquals(take, File(store.dirFor(name), "audio/take 1.wav").readBytes())
            assertTrue("The files from before are still there", File(store.root, "${SongRescue.ASIDE}/$name").exists())
        }
        assertEquals(listOf("My lead"), store.loadRacks()!!.map { it.name })
        assertArrayEquals(take, File(store.root, "sounds/Rhodes__a1b2c3.sf2").readBytes())
        // And they are this install's own again.
        val dir = store.dirFor("South Wicked")
        store.save(dir, store.load(dir)!!.copy(tempoBpm = 93f))
        assertEquals(93f, store.load(dir)!!.tempoBpm)
    }
}
