package android.media

/** Whether other apps may take the sound away is the browser's business: page/engine-host.js says when it did. */
class AudioManager {
    fun requestAudioFocus(r: AudioFocusRequest): Int { web.onSoundTaken = { r.change(AUDIOFOCUS_LOSS) }; return AUDIOFOCUS_REQUEST_GRANTED }
    fun abandonAudioFocusRequest(@Suppress("UNUSED_PARAMETER") r: AudioFocusRequest) { web.onSoundTaken = null }
    companion object { const val AUDIOFOCUS_GAIN = 1; const val AUDIOFOCUS_LOSS = -1; const val AUDIOFOCUS_LOSS_TRANSIENT = -2; const val AUDIOFOCUS_REQUEST_GRANTED = 1 }
}
class AudioFocusRequest(val change: (Int) -> Unit) {
    class Builder(@Suppress("UNUSED_PARAMETER") gain: Int) {
        private var change: (Int) -> Unit = {}
        fun setAudioAttributes(@Suppress("UNUSED_PARAMETER") a: AudioAttributes) = this
        fun setOnAudioFocusChangeListener(f: (Int) -> Unit): Builder { change = f; return this }
        fun build() = AudioFocusRequest(change)
    }
}
class AudioAttributes {
    class Builder { fun setUsage(@Suppress("UNUSED_PARAMETER") x: Int) = this; fun setContentType(@Suppress("UNUSED_PARAMETER") x: Int) = this; fun build() = AudioAttributes() }
    companion object { const val USAGE_MEDIA = 1; const val CONTENT_TYPE_MUSIC = 2 }
}

/** Plays one file by itself, for listening to a take. */
class MediaPlayer {
    private var path = ""
    private var done: () -> Unit = {}
    internal var gain = 1f
    val audioSessionId: MediaPlayer get() = this
    fun setDataSource(p: String) { path = p }
    fun prepare() { if (!java.io.File(path).isFile) throw java.io.IOException("Can't read it") }
    fun setOnCompletionListener(f: (MediaPlayer) -> Unit) { done = { f(this) } }
    fun start() { web.host.playFile(path, { gain }, { done() }) }
    fun reset() { web.host.playFile(null); gain = 1f }
    fun release() = reset()
}
