package org.paw.app.social

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the phone shows about the song playing, on the lock screen and in the notification. */
data class NowPlaying(val title: String, val artist: String, val cover: String?, val durationMs: Long)

/**
 * One player for everything social: feed songs, beats, battle verses, judge
 * sessions. Songs are fetched with the account's token and kept in [songs], and
 * play while they come in. It gives way to calls and other music. The studio's
 * own engine is never touched.
 */
class SocialPlayer(private val context: Context, private val scope: CoroutineScope) {
    val songs = SongCache(context)

    /** What is loaded: a track id, "beat:<id>", or "judge:<assignment>". */
    var current: String? by mutableStateOf(null)
        private set
    var playing by mutableStateOf(false)
        private set
    /** Asked to play and still fetching. */
    var loading by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    /** How long it has really sounded since it was loaded: not while it is paused or coming in, and jumps don't add to it. */
    var lastHeardMs = 0L
        private set
    var heardMs = 0L
        private set
    /** Null for what stays out of the notification, as a song being judged does. */
    var about: NowPlaying? by mutableStateOf(null)
        private set

    /** Every change worth telling the notification. */
    var onChange: () -> Unit = {}
    /** Why nothing is heard, in words for the person who tapped play. */
    var onFail: (String) -> Unit = {}
    /** The next and previous buttons in the notification and on a headset. */
    var onNext: (() -> Unit)? = null
    var onPrevious: (() -> Unit)? = null

    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    private var player: MediaPlayer? = null
    /** Where it is this very moment, for what moves with it. */
    val nowMs: Long get() = runCatching { player?.takeIf { playing }?.currentPosition?.toLong() }.getOrNull() ?: positionMs
    /** The song [player] plays, when it comes from Deivox; and what it reads of it as long as it isn't whole. */
    private var song: Incoming? = null
    private var reading: MediaDataSource? = null
    private var local: File? = null
    private var ready = false        // prepared, and on the whole file: jumps work
    private var jumping: Job? = null
    private var ticker: Job? = null
    private var onEnded: (() -> Unit)? = null
    private var wanted = false       // play once it is ready
    private var pausedByFocus = false

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> pause()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (playing) { pause(); pausedByFocus = true }
                AudioManager.AUDIOFOCUS_GAIN -> if (pausedByFocus) resume()
            }
        }.build()

    /** Plays [url], or goes on with it if it is what is loaded. [lengthMs] is known before the song is here. */
    fun play(key: String, url: String, headers: Map<String, String>, about: NowPlaying? = null, lengthMs: Long = about?.durationMs ?: 0, ended: (() -> Unit)? = null) {
        if (key == current) return resume()
        clear()
        current = key
        this.about = about
        durationMs = lengthMs
        onEnded = ended
        loading = true
        wanted = true
        try {
            if (url.startsWith("file:")) local = File(Uri.parse(url).path!!) else song = songs.open(url, headers)
            open(0)
        } catch (e: Exception) {
            return fail()
        }
        onChange()
    }

    /** A player on the whole song where it is here, else on as much as came so far, which only starts at the beginning. */
    private fun open(at: Long) {
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(attributes)
        // The phone stays awake for the music with the screen off.
        if (about != null) runCatching { mp.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK) }
        val file = local ?: song?.whole
        mp.setOnPreparedListener {
            loading = false
            ready = file != null
            it.duration.takeIf { d -> d > 0 }?.let { d -> durationMs = d.toLong() }
            if (at > 0) it.seekTo(at, MediaPlayer.SEEK_CLOSEST_SYNC)
            if (wanted) begin(it) else onChange()
        }
        mp.setOnCompletionListener {
            // It ran out of song, not to the end of it.
            if (file == null && song?.broken == true) return@setOnCompletionListener fail()
            playing = false
            positionMs = durationMs
            lastHeardMs = heardMs
            heardMs = 0
            // What comes next is told, not the silence before it: a service that steps back in the background may not step up again.
            onEnded?.invoke() ?: onChange()
        }
        mp.setOnErrorListener { _, _, _ ->
            if (file != null) song?.forget()
            fail()
            true
        }
        if (file != null) FileInputStream(file).use { mp.setDataSource(it.fd) } else mp.setDataSource(song!!.stream().also { reading = it })
        mp.prepareAsync()
    }

    private fun fail() {
        release()
        onFail("Couldn't play that. Check the connection and try again")
    }

    private fun begin(p: MediaPlayer) {
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        pausedByFocus = false
        p.start()
        playing = true
        tick()
        onChange()
    }

    fun pause() {
        wanted = false
        pausedByFocus = false
        player?.takeIf { playing && it.isPlaying }?.pause()
        playing = false
        onChange()
    }

    fun resume() {
        wanted = true
        val p = player ?: return
        if (loading || playing) return
        // From the top again after the end.
        if (durationMs > 0 && positionMs >= durationMs - 200) { if (ready) seekTo(0) else return jump(0) }
        begin(p)
    }

    fun toggle() = if (playing || (loading && wanted)) pause() else resume()

    fun seekTo(ms: Long) {
        if (current == null) return
        val p = player
        if (p == null || !ready) return jump(ms)
        p.seekTo(ms, MediaPlayer.SEEK_CLOSEST_SYNC)
        positionMs = ms
        onChange()
    }

    /** Goes to [ms] as soon as the whole song is here, which is seconds after it began. */
    private fun jump(ms: Long) {
        val from = song ?: return
        val go = playing || wanted
        letGo()
        loading = true
        wanted = go
        positionMs = ms
        jumping = scope.launch {
            if (from.rest() == null) return@launch fail()
            try { open(ms) } catch (e: Exception) { fail() }
        }
        onChange()
    }

    /** Whether the place in the song is on a screen anybody sees; without one it is asked for less often. */
    var watched: () -> Boolean = { true }

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch {
            var last = SystemClock.elapsedRealtime()
            while (isActive && playing) {
                val now = SystemClock.elapsedRealtime()
                player?.currentPosition?.toLong()?.let { at -> if (at != positionMs) heardMs += now - last; positionMs = at }
                last = now
                delay(if (watched()) 200 else 1_000)
            }
        }
    }

    /** Lets go of the player, not of the song. */
    private fun letGo() {
        jumping?.cancel()
        ticker?.cancel()
        // First what it reads: it may be waiting there for more to come in, and would be waited for.
        runCatching { reading?.close() }
        runCatching { player?.release() }
        reading = null
        player = null
        playing = false
        loading = false
        ready = false
    }

    /** Lets go of what is loaded without a word: from one song to the next the notification stays, and with it the right to go on in the background. */
    private fun clear() {
        letGo()
        song?.drop()
        song = null
        local = null
        wanted = false
        pausedByFocus = false
        current = null
        about = null
        positionMs = 0
        durationMs = 0
        heardMs = 0
    }

    fun release() {
        clear()
        audio.abandonAudioFocusRequest(focus)
        onChange()
    }
}
