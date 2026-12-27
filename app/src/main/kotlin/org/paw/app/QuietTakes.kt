package org.paw.app

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.Executors

/**
 * Keeps the phone quiet while a take is recorded, with a Do Not Disturb rule
 * of Deivox's own. Android lists it as that, beside the phone's: turning it on
 * and off never touches what the owner of the phone has set. Alarms still
 * ring, and so does whoever [AppPrefs.quietCallers] lets through.
 *
 * It is on for exactly as long as the microphone records. A take that ends
 * with the app does not leave it on either: see [QuietGuard].
 */
class QuietTakes(context: Context) {
    private val context = context.applicationContext
    private val prefs = AppPrefs.of(context)
    private val notes = this.context.getSystemService(NotificationManager::class.java)

    /** Whether Android lets Deivox do it. Read again whenever the app comes back. */
    var allowed: Boolean by mutableStateOf(notes.isNotificationPolicyAccessGranted)
        private set

    fun look() { allowed = notes.isNotificationPolicyAccessGranted }

    /** Do Not Disturb is on by somebody else's doing: nothing to add, and nothing to take away afterwards. */
    val already: Boolean
        get() = !on && SystemClock.uptimeMillis() - endedAt > SETTLES_MS &&
            notes.currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }

    @Volatile private var on = false
    @Volatile private var endedAt = -SETTLES_MS

    /** Quiet from now on. Not on the thread that starts the take: asking Android takes a moment, and a punch-in waits for nobody. */
    fun begin() {
        if (!prefs.quietOn) return
        val leave = already
        work.execute {
            runCatching {
                if (leave || !notes.isNotificationPolicyAccessGranted) return@execute
                on = true
                val id = rule() ?: return@execute
                notes.setAutomaticZenRuleState(id, state(true))
            }.onFailure { android.util.Log.w(TAG, "not quiet", it) }
        }
        watch()
    }

    fun end() {
        work.execute {
            if (!on) return@execute
            clear(context)
            endedAt = SystemClock.uptimeMillis()
            on = false
        }
    }

    /** The rule as it should be, made or brought up to date. Null when its owner has switched it off in Android's settings. */
    private fun rule(): String? {
        val plain = AutomaticZenRule(
            "Deivox, while recording", null, ComponentName(context, MainActivity::class.java), CONDITION, policy(prefs.quietCallers),
            NotificationManager.INTERRUPTION_FILTER_PRIORITY, true,
        )
        val want = if (Build.VERSION.SDK_INT < 35) plain else AutomaticZenRule.Builder(plain)
            .setType(AutomaticZenRule.TYPE_OTHER).setTriggerDescription("While a take is being recorded")
            .setIconResId(R.drawable.ic_note).setManualInvocationAllowed(false).build()
        val (id, was) = ours(notes) ?: return notes.addAutomaticZenRule(want)
        if (!was.isEnabled) return null
        if (was.zenPolicy != want.zenPolicy) notes.updateAutomaticZenRule(id, want)
        return id
    }

    /** Android's own page for it, at Deivox's switch where the phone knows that page. */
    fun openSettings(from: Context) {
        val page = Intent("android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS", Uri.parse("package:${context.packageName}"))
        for (i in listOf(page, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), Intent(Settings.ACTION_SOUND_SETTINGS))) {
            try { from.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        }
    }

    private val guard = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {}
        override fun onServiceDisconnected(name: ComponentName?) {}
    }
    private var guarded = false

    /** Has [QuietGuard] stand by, from when a song opens, so that starting a take starts nothing else. */
    fun watch() {
        if (guarded || !prefs.quietOn || !allowed) return
        guarded = runCatching { context.bindService(Intent(context, QuietGuard::class.java), guard, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
    }

    /** The song is closed. */
    fun close() {
        end()
        if (guarded) { guarded = false; work.execute { runCatching { context.unbindService(guard) } } }
    }

    companion object {
        /** A phone can be kept quiet; a browser can only ask for it. */
        const val POSSIBLE = true
        private const val TAG = "QuietTakes"
        /** For this long after a take, a phone that is quiet is so because of it. */
        private const val SETTLES_MS = 3_000L
        private val CONDITION: Uri = Uri.parse("condition://com.deivox/recording")
        /** One thing after the other: a take that ends at once must not be overtaken by its own beginning. */
        private val work = Executors.newSingleThreadExecutor { Thread(it, "quiet").apply { isDaemon = true } }

        private fun state(on: Boolean) = Condition(CONDITION, if (on) "Recording a take" else "Not recording", if (on) Condition.STATE_TRUE else Condition.STATE_FALSE)
        private fun ours(n: NotificationManager) = n.automaticZenRules.entries.firstOrNull { it.value.conditionId == CONDITION }?.toPair()

        /** Everything that sounds is held back but alarms, the song itself, and who may still get through. */
        internal fun policy(who: QuietCallers): ZenPolicy = ZenPolicy.Builder()
            .allowAlarms(true).allowMedia(true).allowSystem(false).allowReminders(false).allowEvents(false)
            .allowMessages(ZenPolicy.PEOPLE_TYPE_NONE).allowConversations(ZenPolicy.CONVERSATION_SENDERS_NONE)
            .allowCalls(if (who == QuietCallers.Favorites) ZenPolicy.PEOPLE_TYPE_STARRED else ZenPolicy.PEOPLE_TYPE_NONE)
            .allowRepeatCallers(who == QuietCallers.Repeat)
            // They wait in the shade instead of dropping in over the song.
            .showPeeking(false).showFullScreenIntent(false)
            .build()

        /** Turns the rule off, whoever left it on. Nothing else of the phone's is touched. */
        fun clear(context: Context) {
            val n = context.getSystemService(NotificationManager::class.java) ?: return
            runCatching { if (n.isNotificationPolicyAccessGranted) ours(n)?.let { n.setAutomaticZenRuleState(it.first, state(false)) } }
                .onFailure { android.util.Log.w(TAG, "still quiet", it) }
        }

        /** The app has just opened: whatever a take that ended badly left behind goes. */
        fun clearLeftover(context: Context) { val app = context.applicationContext; work.execute { clear(app) } }
    }
}

/**
 * Stands by in a process of its own while a song is open. If the app goes down
 * under a take, by a crash in its engine or because the phone needs the memory,
 * Android lets go of this service, and that is when it turns the quiet off:
 * a phone must not stay silent because an app has gone.
 */
class QuietGuard : Service() {
    override fun onBind(intent: Intent?): IBinder = Binder()
    override fun onUnbind(intent: Intent?): Boolean {
        QuietTakes.clear(this)
        return false
    }
}
