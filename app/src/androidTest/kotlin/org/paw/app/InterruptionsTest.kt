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
    @After fun close() { runCatching { outside("hangup") }; ui { c.stop() }; Engine.closeStreams(); activity.close(); c.projectDir.deleteRecursively() }

    /** What is in a take: its level every tenth of a second, and where it holds nothing at all. */
    private fun heard(): String {
        val f = File(store.audioDir(c.projectDir).path).listFiles().orEmpty().filter { it.name.startsWith("take_") }.maxByOrNull { it.lastModified() } ?: return "no take"
        val b = f.readBytes(); val ch = b[22].toInt(); val bits = b[34].toInt(); val step = ch * bits / 8; val n = (b.size - 44) / step
        fun at(i: Int): Double { val o = 44 + i * step; return when (bits) { 16 -> ((b[o].toInt() and 255) or (b[o + 1].toInt() shl 8)) / 32768.0; 24 -> ((b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or (b[o + 2].toInt() shl 16)) / 8388608.0; else -> java.nio.ByteBuffer.wrap(b, o, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).float.toDouble() } }
        val levels = (0 until n / 4800).map { k -> val p = (0 until 4800).maxOf { abs(at(k * 4800 + it)) }; if (p == 0.0) "0" else "%.0f".format(20 * log10(p)) }
        return "${f.name} %.1f s, $bits bit, dB each tenth: ${levels.joinToString(" ")}".format(n / 48000.0)
    }
    /** Records, lets [events] happen a while apart, and tells what became of the take. */
    private fun during(name: String, vararg events: String) {
        say("==== $name")
        ui { c.message = null; c.toggleRecord() }
        waitFor("capture") { c.status.recording && c.recFrames > 0 }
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

    @Test fun whatHappensToday() {
        outside("tone?to=on"); Thread.sleep(1_000)
        during("nothing at all")
        during("a note with a sound", "note")
        during("a text", "sms")
        during("a call that rings and is let go", "ring", "hangup")
        during("a call that is answered", "ring", "answer", "audio", "hangup")
        say(outside("audio")); say(outside("zen"))
        outside("tone?to=off")
    }
}
