package org.paw.app.model

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Looper
import android.service.notification.ZenPolicy
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.AppPrefs
import org.paw.app.QuietCallers
import org.paw.app.QuietQuestion
import org.paw.app.QuietTakes
import org.paw.app.SongController
import org.paw.app.quietSaid
import org.paw.app.snap.ShadowEngine
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What is asked before a take, and what becomes of one that a call cuts off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowEngine::class])
class QuietTakesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val duo = InputDevice.Usb("M-Track Duo")
    private val audio get() = context.getSystemService(AudioManager::class.java)
    private val notes get() = context.getSystemService(NotificationManager::class.java)
    private val prefs get() = AppPrefs.of(context)
    private lateinit var c: SongController

    private fun song() = Song(name = "Quiet", tracks = listOf(Track(id = 1, name = "Lead", inputDevice = duo, inputMode = INPUT_CH1), Track(id = 2, name = "Ad-libs", inputDevice = duo, inputMode = INPUT_CH1)), nextTrackId = 3, tempoBpm = 120f)
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
    private fun open(fresh: Boolean = true) {
        val store = ProjectStore(context)
        val dir = store.dirFor("Quiet")
        if (fresh) { dir.deleteRecursively(); store.save(dir, song()) }
        c = SongController(context, store, dir, store.load(dir)!!)
        c.asksAboutQuiet = true
        c.start()
        c.openStreams(7, 8, duo, "usb:M-Track Duo")
    }

    @Before fun setUp() {
        ShadowEngine.reset()
        org.paw.app.RecordingService.state = org.paw.app.RecordingService.State.Down
        quietSaid = false
        prefs.quietAsked = false; prefs.updateQuietOn(true); prefs.updateQuietReminder(true); prefs.updateQuietCallers(QuietCallers.Repeat)
        shadowOf(notes).setNotificationPolicyAccessGranted(false)
        audio.mode = AudioManager.MODE_NORMAL
        ShadowEngine.recordToggle = org.paw.app.REC_TOGGLE_STARTED
        open()
    }
    @After fun tearDown() { c.stop(); audio.mode = AudioManager.MODE_NORMAL }

    private fun asked() = c.quietQuestion
    private val takes get() = ShadowEngine.recordRequests.size

    @Test fun itAsksOnceBeforeTheFirstTakeAndNotNowRecords() {
        c.toggleRecord()
        assertEquals(QuietQuestion.Ask, asked()); assertEquals(0, takes)
        c.recordAsItIs()
        assertNull(asked()); assertEquals(1, takes)
        // Again on another day: no question any more, only the reminder.
        ShadowEngine.recording = false; quietSaid = false
        c.toggleRecord()
        assertEquals(QuietQuestion.Remind, asked())
        c.recordAsItIs(never = true)
        assertEquals(2, takes)
        quietSaid = false
        c.toggleRecord()
        assertNull(asked()); assertEquals(3, takes)
    }

    @Test fun puttingTheQuestionAwayRecordsNothing() {
        c.toggleRecord(); c.leaveQuietQuestion()
        assertNull(asked()); assertEquals(0, takes)
    }

    @Test fun yesGoesToAndroidsOwnPageAndSaysWhenItIsReady() {
        c.toggleRecord()
        c.setUpQuiet(context)
        assertEquals("android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS", shadowOf(context as android.app.Application).nextStartedActivity.action)
        assertEquals(0, takes)
        c.hidden = true
        shadowOf(notes).setNotificationPolicyAccessGranted(true)
        c.hidden = false
        assertTrue(c.message.orEmpty(), c.message.orEmpty().contains("quiet from now on"))
        c.toggleRecord()
        assertNull(asked()); assertEquals(1, takes)
    }

    @Test fun nothingIsAskedWhenItIsSwitchedOffOrThePhoneIsQuietAlready() {
        prefs.updateQuietOn(false)
        c.toggleRecord(); assertNull(asked()); assertEquals(1, takes)
        prefs.updateQuietOn(true); quietSaid = false
        shadowOf(notes).setNotificationPolicyAccessGranted(true)
        notes.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        shadowOf(notes).setNotificationPolicyAccessGranted(false)
        c.toggleRecord(); assertNull(asked()); assertEquals(2, takes)
    }

    @Test fun whoGetsThroughIsWhatWasChosen() {
        fun p(w: QuietCallers) = QuietTakes.policy(w)
        for (w in QuietCallers.entries) {
            assertEquals(ZenPolicy.STATE_ALLOW, p(w).priorityCategoryAlarms)
            assertEquals(ZenPolicy.STATE_ALLOW, p(w).priorityCategoryMedia)
            assertEquals(ZenPolicy.PEOPLE_TYPE_NONE, p(w).priorityMessageSenders)
        }
        assertEquals(ZenPolicy.STATE_DISALLOW, p(QuietCallers.Nobody).priorityCategoryRepeatCallers)
        assertEquals(ZenPolicy.PEOPLE_TYPE_NONE, p(QuietCallers.Nobody).priorityCallSenders)
        assertEquals(ZenPolicy.STATE_ALLOW, p(QuietCallers.Repeat).priorityCategoryRepeatCallers)
        assertEquals(ZenPolicy.PEOPLE_TYPE_STARRED, p(QuietCallers.Favorites).priorityCallSenders)
        assertEquals(ZenPolicy.STATE_DISALLOW, p(QuietCallers.Favorites).priorityCategoryRepeatCallers)
        assertEquals(QuietCallers.Repeat, prefs.quietCallers)
    }

    /** Sings two seconds, has [cut] happen, and lets the take land. */
    private fun cutShort(silent: Long = 0, cut: () -> Unit) {
        quietSaid = true
        c.selectedTrack = 1
        c.toggleRecord()
        ShadowEngine.recording = true; idle()
        ShadowEngine.recSilent = silent
        cut(); idle()
        ShadowEngine.recording = false
        // The file takes a moment longer than the recording.
        idle()
        ShadowEngine.takeFrames["take_cut_t1.wav"] = 96000
        ShadowEngine.recordResult = longArrayOf(48000, 0, 1, 1, 1, 96000) to arrayOf("/any/audio/take_cut_t1.wav")
        idle()
    }
    private fun loseTheSound() = shadowOf(audio).lastAudioFocusRequest.audioFocusRequest.let { r ->
        val m = r.javaClass.getMethod("getOnAudioFocusChangeListener"); (m.invoke(r) as AudioManager.OnAudioFocusChangeListener).onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
    }

    @Test fun aCallThatRingsLeavesTheTakeMarkedAndReadyToGoOn() {
        cutShort { audio.mode = AudioManager.MODE_RINGTONE; loseTheSound() }
        val clip = c.song.track(1)!!.clips.single()
        val cut = c.cutOff
        assertNotNull(cut); cut!!
        assertEquals(SongController.CutWhy.Call, cut.why)
        assertEquals(clip.end, cut.at); assertEquals(clip.id, cut.clip)
        // It is still there when the app had to go in the meantime.
        audio.mode = AudioManager.MODE_NORMAL
        c.stop(); open(fresh = false)
        assertEquals(cut, c.cutOff)
        c.punchInAtCut()
        assertEquals(2, takes)
        assertEquals(1, c.selectedTrack)
        assertTrue("a bar to come in on", ShadowEngine.countIn >= 4 * 24_000)
        assertNull(c.cutOff)
    }

    @Test fun whatTheMicrophoneDidNotHearIsNotKept() {
        cutShort(silent = 24_000) { audio.mode = AudioManager.MODE_IN_CALL }
        assertEquals(72_000, c.song.track(1)!!.clips.single().length)
        assertEquals(SongController.CutWhy.Call, c.cutOff!!.why)
    }

    @Test fun anotherAppIsNamedAsOne() {
        cutShort { loseTheSound() }
        assertEquals(SongController.CutWhy.App, c.cutOff!!.why)
    }

    @Test fun aQuietRoomIsNoReasonToStop() {
        quietSaid = true
        c.toggleRecord()
        ShadowEngine.recording = true; ShadowEngine.recSilent = 480_000
        idle()
        assertNull(c.cutOff)
        assertFalse(c.message.orEmpty().contains("cut"))
    }

    @Test fun theMarkGoesWithItsTake() {
        cutShort { loseTheSound() }
        assertNotNull(c.cutOff)
        c.undo()
        assertNull(c.cutOff)
        c.redo()
        c.forgetCut()
        assertNull(c.cutOff)
    }

    @Test fun aCallDoesNotCarryOnAsANewTake() {
        cutShort { ShadowEngine.recEndReason = org.paw.app.REC_END_ROUTE; audio.mode = AudioManager.MODE_IN_CALL }
        assertEquals(1, takes)
        assertNotNull(c.cutOff)
    }

    @Test fun nothingOfOursSoundsDuringATake() {
        quietSaid = true
        c.toggleRecord()
        ShadowEngine.recording = true; idle()
        c.keyDown(1, 60, 100)
        assertTrue(ShadowEngine.played.isEmpty())
        assertTrue(c.soundsWait())
        ShadowEngine.recording = false; idle()
        assertFalse(c.soundsWait())
    }
}
