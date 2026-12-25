package android.media.audiofx

class LoudnessEnhancer(private val on: android.media.MediaPlayer) {
    /** In hundredths of a dB. */
    fun setTargetGain(mb: Int) { on.gain = kotlin.math.exp(mb / 2000.0 * kotlin.math.ln(10.0)).toFloat() }
    var enabled = false
    fun release() { on.gain = 1f }
}
