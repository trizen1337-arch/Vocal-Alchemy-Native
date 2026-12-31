package org.paw.app

import android.Manifest
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.InputDevice
import org.paw.app.model.ProjectStore
import org.paw.app.ui.InputCalibrationPanel
import org.paw.app.ui.OptionsScreen

/**
 * The calibration panel as somebody taps through it, with the engine and
 * Android's own audio under it. An emulator has no USB microphone: this says
 * that the path works on Android, not what a Samson sounds like.
 */
@RunWith(AndroidJUnit4::class)
class SmartInputOnPhoneTest {
    @get:Rule val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private val tools = InstrumentationRegistry.getInstrumentation()
    private val context: Context = tools.targetContext
    private val phone = UiDevice.getInstance(tools)
    private lateinit var activity: ActivityScenario<MainActivity>
    private lateinit var c: SongController

    private fun <T> ui(block: () -> T): T {
        var out: Result<T>? = null
        tools.runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    private fun waitFor(what: String, ms: Long = 10_000, test: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!ui(test)) {
            if (System.currentTimeMillis() > until) throw AssertionError("Timed out: $what. ${ui { "${c.status} ${c.message}" }}")
            Thread.sleep(20)
        }
    }

    private fun say(what: String, text: String) =
        tools.sendStatus(0, Bundle().apply { putString("smart input, $what", text) })

    private fun openStreams() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val input = am.getDevices(AudioManager.GET_DEVICES_INPUTS).first { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        val output = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).first { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        ui { c.openStreams(input.id, output.id, InputDevice.Mic, "phone") }
        waitFor("streams") { c.status.inputOpen && c.status.outputOpen }
    }

    @Before
    fun open() {
        activity = ActivityScenario.launch(MainActivity::class.java)
        val store = ProjectStore(context)
        val song = store.createVocalSession(InputDevice.Mic)
        c = ui { SongController(context, store, store.dirFor(song.name), song).also { it.start() } }
        openStreams()
        activity.onActivity { it.setContent { Column { InputCalibrationPanel(c) } } }
    }

    @After
    fun close() {
        ui { c.stop() }
        Engine.closeStreams()
        activity.close()
        c.projectDir.deleteRecursively()
    }

    private fun shown(): String = phone.findObjects(By.pkg(context.packageName)).mapNotNull { runCatching { it.text }.getOrNull() }.distinct().joinToString(" | ")

    /**
     * Looks at the screen as it is. Android keeps a copy of it for tests, and in the long settings that copy went on
     * showing the button after the panel had opened: the picture had the panel, the copy didn't until it was dropped.
     */
    private fun appears(what: BySelector, ms: Long): Boolean {
        val until = System.currentTimeMillis() + ms
        while (true) {
            if (Build.VERSION.SDK_INT >= 34) tools.uiAutomation.clearCache()
            if (phone.hasObject(what)) return true
            if (System.currentTimeMillis() > until) return false
            Thread.sleep(100)
        }
    }

    private fun tap(label: String) {
        val button = phone.wait(Until.findObject(By.text(label)), 10_000) ?: throw AssertionError("No “$label”. On the screen: ${shown()}")
        button.click()
    }

    /** Something for the emulator's microphone to hear: its speaker is wired to it. */
    private fun <T> withTone(block: () -> T): T {
        val pcm = ShortArray(48_000) { (8_000 * sin(2 * PI * 440 * it / 48_000)).toInt().toShort() }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(48_000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        track.write(pcm, 0, pcm.size)
        track.setLoopPoints(0, pcm.size, -1)
        track.play()
        try { return block() } finally { track.stop(); track.release() }
    }

    @Test
    fun calibratesAndThenRecords() {
        ui { Engine.setAudioDiagnostics(true) }
        tap("Calibrate Input")
        assertTrue(phone.wait(Until.hasObject(By.textContains("Live input level")), 5_000) == true)
        tap("Measure quiet")
        assertTrue(phone.wait(Until.hasObject(By.textContains("Quiet measurement starts in")), 2_000) == true)
        tap("Measure performance")
        assertTrue(phone.wait(Until.hasObject(By.textContains("Performance starts in")), 2_000) == true)
        assertTrue(phone.wait(Until.hasObject(By.textContains("Sing or play now")), 5_000) == true)
        withTone {
            if (phone.wait(Until.hasObject(By.textContains("Noise floor")), 12_000) != true) throw AssertionError("No result. On the screen: ${shown()}")
        }
        val report = phone.findObject(By.textContains("Noise floor")).text
        say("result", report)
        assertTrue(report, report.startsWith("48000 Hz, ") && "Channel 1" in report && "Mains hum: " in report && "Peak: " in report)
        tap("Close calibration")

        // The report's numbers for both directions, and a take that is whole afterwards.
        ui { c.toggleRecord() }
        waitFor("capture") { c.status.recording && c.recFrames > 24_000 }
        val json = ui { Engine.audioDiagnostics() }
        ui { c.stopAll() }
        say("diagnostics", json)
        val d = JSONObject(json)
        assertEquals(48_000, d.getJSONObject("input").getInt("streamRateHz"))
        assertEquals(48_000, d.getJSONObject("output").getInt("streamRateHz"))
        assertTrue(json, d.has("inputXrunsOnStream") && d.has("outputXrunsOnStream") && d.getLong("callbacks") > 0)
        assertEquals(json, 0, d.getInt("recordDroppedFrames"))
        waitFor("take") { c.song.track(2)!!.clips.size == 1 }
        val take = c.song.track(2)!!.clips.single()
        assertEquals(take.srcStart + take.length, Engine.wavInfo(File(c.projectDir, take.take).path)[0])
        ui { Engine.setAudioDiagnostics(false) }
    }

    @Test
    fun reopeningInTheMiddleSaysSo() {
        tap("Calibrate Input")
        tap("Measure quiet")
        phone.wait(Until.hasObject(By.text("Measure performance")), 10_000)
        openStreams()
        assertTrue("On the screen: ${shown()}", phone.wait(Until.hasObject(By.textContains("Start a fresh calibration")), 5_000) == true)
        tap("Measure quiet")
        assertTrue("On the screen: ${shown()}", phone.wait(Until.hasObject(By.text("Measure performance")), 10_000) == true)
        tap("Cancel calibration")
        assertTrue(phone.wait(Until.hasObject(By.text("Calibrate Input")), 5_000) == true)
    }
    @Test
    fun appSettingsOffersCalibration() {
        activity.onActivity {
            it.setContent {
                OptionsScreen(
                    prefs = AppPrefs.of(context), songsPath = "Songs", effectsPath = "Effects",
                    onBack = {}, backLabel = "Song", controller = c,
                )
            }
        }
        fun up() { phone.swipe(phone.displayWidth / 2, phone.displayHeight * 3 / 4, phone.displayWidth / 2, phone.displayHeight / 3, 25); phone.waitForIdle() }
        val target = By.text("Calibrate Input")
        // The panel that open() puts there says the same. Only once it is gone is what is found a part of the settings.
        assertTrue("the settings", phone.wait(Until.hasObject(By.text("Report a problem")), 10_000) == true)
        phone.waitForIdle()
        for (attempt in 0 until 8) { if (phone.hasObject(target)) break; up() }
        // A swipe rolls on for a moment: it has to lie still before a finger can meet it, and whole on the screen, not with its edge.
        fun where() = runCatching { phone.findObject(target)?.visibleBounds }.getOrNull()
        fun still(): android.graphics.Rect? { var at = where(); for (look in 0 until 20) { Thread.sleep(250); val now = where(); if (now != null && now == at) break; at = now }; return at }
        var at = still()
        for (attempt in 0 until 3) { if (at != null && at.bottom < phone.displayHeight * 4 / 5) break; up(); at = still() }
        fun state() = ui { "${c.status} testing ${c.latencyTesting}" }
        say("button", "$at of ${phone.displayWidth}x${phone.displayHeight}, ${phone.findObjects(target).size} of them, ${state()}")
        tap("Calibrate Input")
        assertTrue("the panel opens. Button $at, now ${where()}. ${state()}. On the screen: ${shown()}", appears(By.textStartsWith("Live input level"), 5_000))
        // It opens downwards, and its button can lie under the edge of the screen.
        val start = By.text("Measure quiet")
        for (attempt in 0 until 4) { if (appears(start, 2_000)) break; up() }
        assertTrue("the button in it", appears(start, 2_000))
    }

}
