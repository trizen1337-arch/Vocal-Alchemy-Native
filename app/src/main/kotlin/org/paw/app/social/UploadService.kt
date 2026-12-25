package org.paw.app.social

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import org.paw.app.MainActivity
import org.paw.app.R

/**
 * Keeps an upload going while the app is out of sight, with how far it is in
 * the notifications. It runs only while something is on its way; the work
 * itself is done by [Uploads].
 */
class UploadService : Service() {
    private var latest = 0
    private val clock = Handler(Looper.getMainLooper())
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Deivox:sending").apply { setReferenceCounted(false) } }
    private val tick = Runnable { show() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latest = startId
        show()
        return START_NOT_STICKY
    }

    private fun show() {
        clock.removeCallbacks(tick)
        val p = SocialSession.current?.uploads?.current
        // Every start is owed a notification, also one that is over before it got here.
        runCatching { startForeground(ID, build(p), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }
        if (p == null) return end()
        awake.acquire(60_000)
        clock.postDelayed(tick, 700)
    }

    private fun end() {
        clock.removeCallbacks(tick)
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (awake.isHeld) awake.release()
        // Not when another start is on its way here.
        stopSelf(latest)
    }

    private fun build(p: Posting?): Notification {
        channel(this)
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle(p?.title ?: "Deivox").setContentText(p?.step ?: "Done")
            .setProgress(100, ((p?.progress ?: 1f) * 100).toInt(), false).setOngoing(true).setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE)).build()
    }

    /** Android's limit for one day. The upload goes on when the app is opened. */
    override fun onTimeout(startId: Int, fgsType: Int) = end()

    override fun onDestroy() {
        if (running === this) running = null
        clock.removeCallbacks(tick)
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "sending"
        private const val ID = 43
        private var running: UploadService? = null

        private fun channel(context: Context) = context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Uploads", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })

        /** Called when sending starts and when it ends. */
        fun follow(context: Context) {
            val service = running
            if (service != null) service.show()
            // Turned down when the app is in the background already; what it is sending then goes on for as long as Android lets it.
            else if (SocialSession.current?.uploads?.current != null) runCatching { context.startForegroundService(Intent(context, UploadService::class.java)) }
        }

        /** How it ended, for someone who is looking at something else. */
        fun tell(context: Context, title: String, words: String, target: String?) {
            channel(context)
            context.getSystemService(NotificationManager::class.java).notify("sent", title.hashCode(), PulseJob.build(context, CHANNEL, title, listOf(words), target ?: "app"))
        }
    }
}
