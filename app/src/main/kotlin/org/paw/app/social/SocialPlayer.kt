package org.paw.app.social

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * One player for everything social: feed songs, judge sessions, previews.
 * It streams from the server with the account's token, so nothing is saved
 * on the phone. The studio's own engine is never touched.
 */
class SocialPlayer(private val context: Context, private val scope: CoroutineScope) {
    /** What is loaded: a track id, or "judge:<assignment>". */
    var current: String? by mutableStateOf(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var error: String? by mutableStateOf(null)

    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var onEnded: (() -> Unit)? = null

    fun play(key: String, url: String, headers: Map<String, String>, ended: (() -> Unit)? = null) {
        if (key == current && player != null) {
            resume()
            return
        }
        release()
        current = key
        positionMs = 0
        durationMs = 0
        error = null
        onEnded = ended
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        mp.setOnPreparedListener {
            durationMs = it.duration.toLong().coerceAtLeast(0)
            it.start()
            playing = true
            tick()
        }
        mp.setOnCompletionListener {
            playing = false
            positionMs = durationMs
            onEnded?.invoke()
        }
        mp.setOnErrorListener { _, _, _ ->
            error = "Couldn't play that"
            playing = false
            true
        }
        try {
            mp.setDataSource(context, Uri.parse(url), headers)
            mp.prepareAsync()
        } catch (e: Exception) {
            error = "Couldn't play that"
            release()
        }
    }

    fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        playing = false
    }

    fun resume() {
        val p = player ?: return
        if (!p.isPlaying) {
            p.start()
            playing = true
            tick()
        }
    }

    fun toggle() = if (playing) pause() else resume()

    fun seekTo(ms: Long) {
        player?.seekTo(ms.toInt())
        positionMs = ms
    }

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive && playing) {
                player?.let { positionMs = it.currentPosition.toLong() }
                delay(250)
            }
        }
    }

    fun release() {
        ticker?.cancel()
        runCatching { player?.release() }
        player = null
        playing = false
        current = null
    }
}
