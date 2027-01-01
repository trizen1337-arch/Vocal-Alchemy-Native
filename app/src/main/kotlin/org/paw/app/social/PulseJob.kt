package org.paw.app.social

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.paw.app.MainActivity
import org.paw.app.R

/**
 * Looks for news about every quarter of an hour while the app is closed and
 * puts it in the phone's notifications. The phone picks the moment, together
 * with other apps' work, so it costs next to no battery; nothing goes through
 * anyone else's push service.
 */
class PulseJob : JobService() {
    private var scope: CoroutineScope? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val prefs = getSharedPreferences(SocialSession.FILE, Context.MODE_PRIVATE)
        val token = prefs.getString(SocialSession.KEY_TOKEN, null)
        if (token == null || !PlayAge.allowed(this) || !allowed(this)) return false
        // Not into a take. What there is to tell is still there the next time.
        if (org.paw.app.RecordingService.state != org.paw.app.RecordingService.State.Down) return false
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { scope = it }
        s.launch {
            runCatching {
                val api = SocialApi({ BuildDefaults.SERVER }, { token })
                show(this@PulseJob, api.get("/v1/pulse?detail=1&barvis=1&cypher=1&shared=1&feedback=1&titles=1"), prefs)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope?.cancel()
        return true
    }

    companion object {
        private const val JOB = 7
        private const val NEWS = "news"
        private const val TALK = "talk"

        fun allowed(context: Context): Boolean = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (jobs.getPendingJob(JOB) != null) return
            jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(context, PulseJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(15 * 60_000L).setPersisted(true).build(),
            )
        }

        fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java)?.cancel(JOB)
            context.getSystemService(NotificationManager::class.java).run { cancel(NEWS, 1); cancel(TALK, 1) }
        }

        /** One notification for what happened and one for messages, each only when there is something newer than last time. */
        internal fun show(context: Context, pulse: org.json.JSONObject, prefs: android.content.SharedPreferences) {
            if (org.paw.app.RecordingService.state != org.paw.app.RecordingService.State.Down) return  // begun while this asked the server
            val notes = context.getSystemService(NotificationManager::class.java)
            notes.createNotificationChannel(NotificationChannel(NEWS, "Battles, judges and likes", NotificationManager.IMPORTANCE_DEFAULT))
            notes.createNotificationChannel(NotificationChannel(TALK, "Messages", NotificationManager.IMPORTANCE_HIGH))
            val told = prefs.getLong("told_at", 0L)
            val items = pulse.list("items", Notice::from).filter { it.at > told }
            val talks = pulse.list("messages") { it }.filter { it.optLong("at") > told }
            if (items.isNotEmpty()) {
                val lines = items.map { it.line().replace("*", "") }
                notes.notify(NEWS, 1, build(context, NEWS, if (items.size == 1) "Deivox" else "${items.size} new things", lines, if (items.size == 1) items[0].target() else "activity"))
            }
            if (talks.isNotEmpty()) {
                val said = talks.map { t ->
                    val who = Person.from(t.optJSONObject("who"))?.label ?: "Someone"
                    val room = t.optJSONObject("room")
                    val body = t.optString("body").ifBlank { "Sent you something" }
                    Said(room?.optString("name") ?: who, if (room != null) "$who: $body" else body, if (room != null) "room:${room.optString("id")}" else "chat:${t.optJSONObject("who")?.optString("handle")}")
                }
                val one = said.singleOrNull()
                notes.notify(TALK, 1, build(context, TALK, one?.title ?: "${said.size} chats with something new", if (one != null) listOf(one.body) else said.map { "${it.title}: ${it.body}" }, one?.target ?: "chats"))
            }
            val newest = (items.map { it.at } + talks.map { it.optLong("at") }).maxOrNull()
            if (newest != null) prefs.edit().putLong("told_at", newest).apply()
        }

        private class Said(val title: String, val body: String, val target: String)

        internal fun build(context: Context, channel: String, title: String, lines: List<String>, target: String): Notification {
            val open = Intent(Intent.ACTION_VIEW, Uri.parse("deivox://" + target.replace(':', '/')), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_note).setColor(0xFFA694FA.toInt()).setContentTitle(title).setContentText(lines.first()).setNumber(lines.size)
                .setStyle(if (lines.size == 1) Notification.BigTextStyle().bigText(lines[0]) else Notification.InboxStyle().also { s -> lines.take(6).forEach { s.addLine(it) } })
                .setContentIntent(PendingIntent.getActivity(context, target.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).setAutoCancel(true).build()
        }
    }
}
