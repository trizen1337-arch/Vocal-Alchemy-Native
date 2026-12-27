package org.paw.app

import android.Manifest
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import java.io.File
import java.net.URL
import kotlin.math.abs
import kotlin.math.log10
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.InputDevice
import org.paw.app.model.ProjectStore

/** Texts and calls in the middle of a take, sent to the emulator from outside (tools/phone_events.py). */
@RunWith(AndroidJUnit4::class)
class InterruptionsTest {
    @get:Rule val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var store: ProjectStore
    private lateinit var c: SongController
    private val am get() = context.getSystemService(AudioManager::class.java)

    private fun <T> ui(block: () -> T): T { var out: Result<T>? = null; InstrumentationRegistry.getInstrumentation().runOnMainSync { out = runCatching(block) }; return out!!.getOrThrow() }
    private fun waitFor(what: String, ms: Long = 10_000, test: () -> Boolean) { val until = System.currentTimeMillis() + ms; while (!ui(test)) { if (System.currentTimeMillis() > until) throw AssertionError("Timed out: $what. ${ui { "${c.status} ${c.message}" }}"); Thread.sleep(20) } }
    private fun outside(what: String): String = URL("http://localhost:8799/$what").readText()
    private fun say(s: String) { for (l in s.lines()) Log.i("Interruptions", l) }

    @Before fun open() {
        activity = ActivityScenario.launch(MainActivity::class.java)
        store = ProjectStore(context)
        val song = store.createVocalSession(InputDevice.Mic)
        val dir = store.dirFor(song.name)
        c = ui { SongController(context, store, dir, song).also { it.start() } }
        val input = am.getDevices(AudioManager.GET_DEVICES_INPUTS).first { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        val output = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).first { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        ui { c.openStreams(input.id, output.id, InputDevice.Mic, "phone") }
        waitFor("streams") { c.status.inputOpen && c.status.outputOpen }
    }
    @After fun close() { runCatching { outside("hangup"); outside("hangup?from=5557777"); outside("dnd?to=off") }; ui { c.stop() }; Engine.closeStreams(); activity.close(); c.projectDir.deleteRecursively() }

    private fun le(b: ByteArray, o: Int) = java.nio.ByteBuffer.wrap(b, o, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int
    /** What is in a take: its level every tenth of a second, and where it holds nothing at all. */
    private fun heard(): String {
        val f = File(store.audioDir(c.projectDir).path).listFiles().orEmpty().filter { it.name.startsWith("take_") }.maxByOrNull { it.lastModified() } ?: return "no take"
        val b = f.readBytes(); var fmt = 12; while (String(b, fmt, 4) != "fmt ") fmt += 8 + le(b, fmt + 4); var data = 12; while (String(b, data, 4) != "data") data += 8 + le(b, data + 4) + (le(b, data + 4) and 1)
        val ch = b[fmt + 10].toInt(); val bits = b[fmt + 22].toInt(); val step = ch * bits / 8; val from = data + 8; val n = (b.size - from) / step
        fun at(i: Int): Double { val o = from + i * step; return when (bits) { 16 -> ((b[o].toInt() and 255) or (b[o + 1].toInt() shl 8)) / 32768.0; 24 -> ((b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or (b[o + 2].toInt() shl 16)) / 8388608.0; else -> java.nio.ByteBuffer.wrap(b, o, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).float.toDouble() } }
        val levels = (0 until n / 4800).map { k -> val p = (0 until 4800).maxOf { abs(at(k * 4800 + it)) }; if (p == 0.0) "0" else "%.0f".format(20 * log10(p)) }
        return "${f.name} %.1f s, $bits bit, dB each tenth: ${levels.joinToString(" ")}".format(n / 48000.0)
    }
    /** Records, lets [events] happen a while apart, and tells what became of the take. */
    private fun during(name: String, vararg events: String) {
        say("==== $name")
        ui { c.message = null; c.toggleRecord() }
        capturing()
        Thread.sleep(2_000)
        val from = System.currentTimeMillis()
        var was = ""
        fun look() { val now = ui { "recording ${c.status.recording}, transport ${c.status.transport}, mode ${am.mode}, silenced ${am.activeRecordingConfigurations.map { it.isClientSilenced }}, message ${c.message}" }; if (now != was) { was = now; say("  %.1f s: $now".format((System.currentTimeMillis() - from) / 1000.0)) } }
        look()
        for (e in events) {
            say("  %.1f s: --- $e".format((System.currentTimeMillis() - from) / 1000.0)); outside(e)
            val until = System.currentTimeMillis() + 6_000; while (System.currentTimeMillis() < until) { look(); Thread.sleep(50) }
        }
        ui { c.stopAll() }; Thread.sleep(1_500); look()
        say("  clips ${ui { c.song.tracks.flatMap { t -> t.clips }.map { "%.1f s".format(it.length / 48000.0) } }}"); say("  " + heard())
    }

    private val notes get() = context.getSystemService(android.app.NotificationManager::class.java)
    private val quietNow get() = notes.currentInterruptionFilter == android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
    private val loudNow get() = notes.currentInterruptionFilter == android.app.NotificationManager.INTERRUPTION_FILTER_ALL
    private val prefs get() = AppPrefs.of(context)
    private fun allow(yes: Boolean) { outside("allow?to=${if (yes) "yes" else "no"}"); waitFor("the permission") { c.quiet.look(); c.quiet.allowed == yes }; ui { c.quiet.watch() } }
    private fun capturing() = try { waitFor("capture") { c.status.recording && c.recFrames > 0 } } catch (e: AssertionError) {
        say("no capture: mode ${am.mode}, silenced ${am.activeRecordingConfigurations.map { "${it.clientAudioSource} ${it.isClientSilenced}" }}, service ${RecordingService.state}, cut ${ui { c.cutOff }}")
        say(outside("audio")); say(outside("zen")); throw e
    }
    private fun startTake() { ui { c.message = null; c.selectedTrack = c.song.tracks.first { it.kind == org.paw.app.model.TRACK_AUDIO }.id; c.toggleRecord() }; capturing() }
    private fun endTake() { ui { c.stopAll() }; waitFor("the end of the take") { !c.status.recording && !c.status.recPending } }
    private val clips get() = ui { c.song.tracks.flatMap { t -> t.clips } }
    private fun still(what: String, ms: Long, test: () -> Boolean) { val until = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < until) { if (!ui(test)) throw AssertionError("No longer: $what. ${ui { "${c.status} ${c.message}" }}"); Thread.sleep(50) } }
    /** Whether Android let a notification ask for the sound since [from]. */
    private fun dings(): Int = outside("audio").lines().count { "requestAudioFocus" in it && "USAGE_NOTIFICATION/" in it }

    @Test fun aQuietTakeKeepsATextAndACallOut() {
        allow(true)
        for (who in QuietCallers.entries) {
            ui { prefs.updateQuietCallers(who) }
            startTake(); waitFor("quiet with $who") { quietNow }
            val p = notes.consolidatedNotificationPolicy
            say("$who: $p")
            fun lets(what: Int) = p.priorityCategories and what != 0
            assertTrue("alarms", lets(android.app.NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS))
            assertEquals("repeat callers", who == QuietCallers.Repeat, lets(android.app.NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS))
            assertEquals("favorites", who == QuietCallers.Favorites, lets(android.app.NotificationManager.Policy.PRIORITY_CATEGORY_CALLS))
            endTake(); waitFor("loud again") { loudNow }
        }
        ui { prefs.updateQuietCallers(QuietCallers.Nobody) }
        during("quiet: a text, then a call that rings and is let go", "sms", "ring", "hangup")
        assertNull(ui { c.cutOff })
        assertTrue("the whole take", clips.last().length > 15 * 48_000)
        waitFor("loud again") { loudNow }
    }

    @Test fun aSecondCallFromTheSameNumberRings() {
        allow(true); ui { prefs.updateQuietCallers(QuietCallers.Repeat) }
        startTake(); waitFor("quiet") { quietNow }
        outside("ring?from=5557777"); still("recording through the first call", 5_000) { c.status.recording }; outside("hangup?from=5557777"); Thread.sleep(2_000)
        outside("ring?from=5557777"); waitFor("the second call to ring", 15_000) { !c.status.recording }
        waitFor("the mark") { c.cutOff != null }
        assertEquals(SongController.CutWhy.Call, ui { c.cutOff!!.why })
        outside("hangup?from=5557777")
    }

    @Test fun anAnsweredCallIsNoticedAndCanBeSungOnFrom() {
        allow(true); ui { prefs.updateQuietCallers(QuietCallers.Nobody) }
        startTake(); Thread.sleep(3_000)
        outside("ring"); still("recording while it rings silently", 3_000) { c.status.recording }
        outside("answer"); waitFor("the take to stop", 15_000) { !c.status.recording }
        waitFor("the mark") { c.cutOff != null }
        val cut = ui { c.cutOff!! }; val clip = clips.single()
        say("answered: cut $cut, clip ${clip.start}..${clip.end}, ${heard()}")
        assertEquals(SongController.CutWhy.Call, cut.why); assertEquals(clip.end, cut.at)
        assertTrue(clip.length > 5 * 48_000)
        waitFor("loud again") { loudNow }
        outside("hangup"); waitFor("the call to be over", 15_000) { am.mode == AudioManager.MODE_NORMAL }; Thread.sleep(1_500)
        waitFor("the sound") { c.status.inputOpen && c.status.outputOpen }
        ui { c.punchInAtCut() }; waitFor("capture", 20_000) { c.status.recording && c.recFrames > 48_000 }
        endTake(); waitFor("the second part") { c.song.tracks.flatMap { it.clips }.size == 2 }
        say("then ${clips.map { it.start to it.end }}")
        assertTrue("it goes on where it was cut", abs(clips.last().start - cut.at) < 24_000)
    }

    @Test fun withoutPermissionItRecordsAndMarksACall() {
        allow(false)
        val before = dings()
        startTake(); still("loud", 500) { loudNow }
        outside("sms"); outside("note"); still("recording", 6_000) { c.status.recording }
        say("dings without permission: ${dings() - before}")
        outside("ring"); waitFor("the take to stop", 15_000) { !c.status.recording }
        waitFor("the mark") { c.cutOff != null }
        assertEquals(SongController.CutWhy.Call, ui { c.cutOff!!.why })
        outside("hangup")
    }

    @Test fun aPhoneThatIsQuietAlreadyStaysSo() {
        allow(true)
        outside("dnd?to=priority"); waitFor("Do Not Disturb") { quietNow }
        Thread.sleep(3_500)
        startTake(); Thread.sleep(1_500); endTake()
        still("Do Not Disturb", 5_000) { quietNow }
        outside("dnd?to=off"); waitFor("loud again") { loudNow }
    }

    /** Before and after, with a tone in the room: what the microphone gets of all this. */
    @Test fun whatIsInTheTakes() {
        outside("tone?to=on"); Thread.sleep(1_000)
        allow(false); during("no permission: a text", "sms"); during("no permission: a note", "note")
        allow(true); during("quiet: a text", "sms"); during("quiet: a call answered", "ring", "answer", "hangup")
        outside("tone?to=off")
    }
}
