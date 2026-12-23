package org.paw.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder

/**
 * Up exactly while a take is being recorded. It does no work: the engine runs
 * in the same process. It is there because Android feeds silence to an app
 * that records out of sight without a microphone service, so switching apps or
 * turning the screen off would leave a take that looks fine and holds nothing.
 *
 * Android can refuse it. [state] says so, and SongController then warns, and
 * ends the take if the app leaves the screen, while there is still sound in it.
 */
class RecordingService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val note = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Recording")
            .setContentText("Tap to go back to the song")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        // The microphone type is refused when the permission went away in the
        // meantime, among other reasons.
        try {
            startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            state = State.Up
        } catch (e: RuntimeException) {
            android.util.Log.e("RecordingService", "refused", e)
            state = State.Refused
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Ended under a running take it protects nothing any more. After an
        // ordinary stop nobody looks.
        if (state == State.Up) state = State.Down
        super.onDestroy()
    }

    /** Starting is short: Android calls back within a few hundred ms. */
    enum class State { Down, Starting, Up, Refused }

    companion object {
        /** Written on the main thread. */
        @Volatile
        var state = State.Down
            internal set

        private const val CHANNEL = "recording"

        /** Call while the app is on screen: Android refuses it otherwise. */
        fun start(context: Context) {
            state = State.Starting
            try {
                context.startForegroundService(Intent(context, RecordingService::class.java))
            } catch (e: RuntimeException) {
                android.util.Log.e("RecordingService", "not started", e)
                state = State.Refused
            }
        }

        fun stop(context: Context) {
            state = State.Down
            runCatching { context.stopService(Intent(context, RecordingService::class.java)) }
        }
    }
}
