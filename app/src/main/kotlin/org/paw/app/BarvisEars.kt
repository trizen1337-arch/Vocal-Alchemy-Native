package org.paw.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import org.paw.app.barvis.Ears

/**
 * The phone's own way of writing down speech, on the phone itself where it has
 * that. [allowed] asks for the microphone; [quiet] stops what plays and takes
 * the microphone from the studio, and says when it is free; [back] returns it.
 */
class BarvisEars(
    context: Context,
    private val allowed: ((Boolean) -> Unit) -> Unit,
    private val quiet: (() -> Unit) -> Unit = { it() },
    private val back: () -> Unit = {},
    private val names: Collection<String> = emptyList(),
) : Ears {
    private val app = context.applicationContext
    private val onPhone = SpeechRecognizer.isOnDeviceRecognitionAvailable(app)
    override val here: Boolean = onPhone || SpeechRecognizer.isRecognitionAvailable(app)
    override val note: String? = if (onPhone) null else "Your phone's speech service writes this down. It may send the sound to its maker."
    private var ears: SpeechRecognizer? = null
    private var turn = 0

    override fun listen(part: (String) -> Unit, done: (String) -> Unit, trouble: (String) -> Unit) {
        stop()
        val mine = ++turn
        allowed { yes ->
            if (mine != turn) return@allowed
            if (!yes) return@allowed trouble("He can't hear you without the microphone. You can type instead")
            quiet { if (mine == turn) start(mine, part, done, trouble) }
        }
    }

    private fun start(mine: Int, part: (String) -> Unit, done: (String) -> Unit, trouble: (String) -> Unit) {
        val r = if (onPhone) SpeechRecognizer.createOnDeviceSpeechRecognizer(app) else SpeechRecognizer.createSpeechRecognizer(app)
        ears = r
        val ask = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        if (Build.VERSION.SDK_INT >= 33) ask.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(OUR_WORDS + names.take(40)))
        fun text(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        fun end(say: () -> Unit) { if (mine == turn) { close(); say() } }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle?) { if (mine == turn) text(b).takeIf { it.isNotBlank() }?.let(part) }
            override fun onResults(b: Bundle?) = end { text(b).let { if (it.isBlank()) trouble(NOTHING) else done(it) } }
            override fun onError(error: Int) = end {
                if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                    if (onPhone && Build.VERSION.SDK_INT >= 33) runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(app).run { triggerModelDownload(ask); destroy() } }
                    trouble("Your phone has no English for this yet and may fetch it now. Try again in a while, or type")
                } else trouble(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> NOTHING
                        SpeechRecognizer.ERROR_AUDIO -> "The microphone is busy. Try again in a moment"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "He can't hear you without the microphone. You can type instead"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Your phone's speech service can't be reached. You can type instead"
                        else -> "That didn't work. Try again, or type"
                    },
                )
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        runCatching { r.startListening(ask) }.onFailure { end { trouble("That didn't work. Try again, or type") } }
    }

    override fun enough() { ears?.stopListening() }

    override fun stop() { turn++; close() }

    private fun close() {
        val r = ears ?: return
        ears = null
        runCatching { r.cancel(); r.destroy() }
        back()
    }

    private companion object {
        const val NOTHING = "I didn't hear anything. Try again, or type"
        /** What a phone would otherwise write some other way. */
        val OUR_WORDS = listOf("Barvis", "Deivox", "DAW", "autotune", "ad-libs", "808", "BPM", "mastering", "stems", "mixer", "Mix for me", "reverb", "hi-hats", "boom bap", "trap beat", "lo-fi", "verse", "hook")
    }
}
