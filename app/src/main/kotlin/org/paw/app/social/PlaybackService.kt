package org.paw.app.social

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon as PhoneIcon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.PowerManager
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.launch
import org.paw.app.MainActivity
import org.paw.app.R

/**
 * Keeps a song playing while the app is out of sight, with its buttons in the
 * notification, on the lock screen and on a headset. It runs only while
 * something plays and holds nothing itself: the player is the session's.
 */
class PlaybackService : Service() {
    private var media: MediaSession? = null
    private var art: Pair<String, Bitmap>? = null
    private var foreground = false
    /** Started and not yet shown: Android wants a notification for every start, also for one that is over before it got here. */
    private var owed = false
    /** Also between two songs, when no player holds the phone awake. */
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Deivox:playing").apply { setReferenceCounted(false) } }
    private val session get() = SocialSession.current

    // Headphones pulled out: silence, not the speaker.
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { session?.player?.pause() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Playing", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        media = MediaSession(this, "Deivox").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { session?.player?.resume() }
                override fun onPause() { session?.player?.pause() }
                override fun onSkipToNext() { session?.player?.onNext?.invoke() }
                override fun onSkipToPrevious() { session?.player?.onPrevious?.invoke() }
                override fun onSeekTo(pos: Long) { session?.player?.seekTo(pos) }
                override fun onStop() { session?.stopPlaying() }
            })
            isActive = true
        }
        registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        owed = true
        when (intent?.action) {
            "play" -> session?.player?.resume()
            "pause" -> session?.player?.pause()
            "next" -> session?.player?.onNext?.invoke()
            "previous" -> session?.player?.onPrevious?.invoke()
            "stop" -> session?.stopPlaying()
        }
        show()
        return START_NOT_STICKY
    }

    fun show() {
        val s = session
        val now = s?.player?.about
        if (now == null) {
            if (owed) startForeground(ID, build("Deivox", "", null, false), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            owed = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            // Paused, the notification no longer hung on the service.
            getSystemService(NotificationManager::class.java).cancel(ID)
            foreground = false
            if (awake.isHeld) awake.release()
            if (running === this) running = null
            stopSelf()
            return
        }
        val player = s.player
        val busy = player.playing || player.loading
        val picture = art?.takeIf { it.first == now.cover }?.second
        if (now.cover != null && picture == null) s.scope.launch {
            s.pictures.load(now.cover, 480)?.let { art = now.cover to it.asAndroidBitmap(); show() }
        }
        media?.setMetadata(
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, now.title).putString(MediaMetadata.METADATA_KEY_ARTIST, now.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, player.durationMs).putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, picture).build(),
        )
        media?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(if (player.playing) PlaybackState.STATE_PLAYING else if (player.loading) PlaybackState.STATE_BUFFERING else PlaybackState.STATE_PAUSED, player.positionMs, if (player.playing) 1f else 0f).build(),
        )
        val note = build(now.title, now.artist, picture, busy)
        if (busy || owed) {
            // Turned down only when something other than a tap or a headset woke it in the background; the song itself is no worse off.
            foreground = runCatching { startForeground(ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }.isSuccess
            owed = false
        }
        if (busy) {
            awake.acquire((player.durationMs - player.positionMs).coerceAtLeast(0) + 120_000)
        } else {
            // Paused, it can be swiped away.
            if (foreground) stopForeground(STOP_FOREGROUND_DETACH)
            foreground = false
            if (awake.isHeld) awake.release()
            getSystemService(NotificationManager::class.java).notify(ID, note)
        }
    }

    private fun build(title: String, artist: String, picture: Bitmap?, playing: Boolean): Notification {
        fun button(icon: Int, label: String, action: String) = Notification.Action.Builder(
            PhoneIcon.createWithResource(this, icon), label,
            PendingIntent.getForegroundService(this, action.hashCode(), Intent(this, PlaybackService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_note).setContentTitle(title).setContentText(artist).setLargeIcon(picture)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .setDeleteIntent(PendingIntent.getService(this, 1, Intent(this, PlaybackService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true).setOngoing(playing)
            .addAction(button(android.R.drawable.ic_media_previous, "Previous", "previous"))
            .addAction(if (playing) button(android.R.drawable.ic_media_pause, "Pause", "pause") else button(android.R.drawable.ic_media_play, "Play", "play"))
            .addAction(button(android.R.drawable.ic_media_next, "Next", "next"))
            .setStyle(Notification.MediaStyle().setMediaSession(media?.sessionToken).setShowActionsInCompactView(0, 1, 2)).build()
    }

    override fun onDestroy() {
        if (running === this) running = null
        if (awake.isHeld) awake.release()
        unregisterReceiver(unplugged)
        media?.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "playing"
        private const val ID = 41
        private var running: PlaybackService? = null

        /** Called on every change of the player: starts the service with the first song, and keeps its notification right. */
        fun follow(context: Context, player: SocialPlayer) {
            val service = running
            if (service != null) return service.show()
            if (player.about != null && player.playing) {
                // Refused when the app is already in the background, and then there is nothing to keep going.
                runCatching { context.startForegroundService(Intent(context, PlaybackService::class.java)) }
            }
        }
    }
}
