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
    private val prefs = app.getSharedPreferences("barvis-speech", Context.MODE_PRIVATE)
    override var language: String
        get() = prefs.getString("region", null) ?: java.util.Locale.getDefault()
            .takeIf { it.language == "en" && it.country.isNotEmpty() }?.toLanguageTag() ?: "en-US"
        set(value) { prefs.edit().putString("region", value).apply() }
    override var alternatives: List<String> = emptyList()
        private set
    private val onPhone = SpeechRecognizer.isOnDeviceRecognitionAvailable(app)
    override val here: Boolean = onPhone || SpeechRecognizer.isRecognitionAvailable(app)
    override val note: String? = if (onPhone) null else "Your phone's speech service writes this down. It may send the sound to its maker."
    private var ears: SpeechRecognizer? = null
    private var turn = 0
    private var studioHeld = false
    private val timer = android.os.Handler(android.os.Looper.getMainLooper())
    private var finish: (() -> Unit)? = null

    override fun listen(part: (String) -> Unit, done: (String) -> Unit, trouble: (String) -> Unit) {
        stop()
        alternatives = emptyList()
        val mine = ++turn
        allowed { yes ->
            if (mine != turn) return@allowed
            if (!yes) return@allowed trouble("He can't hear you without the microphone. You can type instead")
            quiet {
                if (mine != turn) { if (!studioHeld) back(); return@quiet }
                studioHeld = true
                runCatching { start(mine, part, done, trouble) }.onFailure {
                    if (mine == turn) {
                        turn++
                        close()
                        trouble("Speech couldn't start. Try again or type.")
                    }
                }
            }
        }
    }

    private fun start(mine: Int, part: (String) -> Unit, done: (String) -> Unit, trouble: (String) -> Unit) {
        val r = if (onPhone) SpeechRecognizer.createOnDeviceSpeechRecognizer(app) else SpeechRecognizer.createSpeechRecognizer(app)
        ears = r
        val ask = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
        if (Build.VERSION.SDK_INT >= 33) ask.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(OUR_WORDS + names.take(40)))
        fun text(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        fun end(say: () -> Unit) { if (mine == turn) { turn++; close(); say() } }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle?) { if (mine == turn) text(b).takeIf { it.isNotBlank() }?.let(part) }
            override fun onResults(b: Bundle?) = end {
                val lines = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    .map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(4)
                alternatives = lines.drop(1)
                if (lines.isEmpty()) trouble(NOTHING) else done(lines.first())
            }
            override fun onError(error: Int) = end {
                if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                    if (onPhone && Build.VERSION.SDK_INT >= 33) runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(app).run { triggerModelDownload(ask); destroy() } }
                    trouble("Speech for $language is unavailable. Try another English region or type.")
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
        // A service can ignore endpoint hints or never deliver a final callback.
        finish = {
            finish = null
            timer.removeCallbacksAndMessages(null)
            timer.postDelayed({ end { trouble(NOTHING) } }, 4000L)
            runCatching { r.stopListening() }.onFailure { end { trouble(NOTHING) } }
        }
        timer.postDelayed({ if (mine == turn) enough() }, 30000L)
        runCatching { r.startListening(ask) }.onFailure { end { trouble("That didn't work. Try again, or type") } }
    }

    override fun enough() { finish?.invoke() }

    override fun stop() { turn++; close() }

    private fun close() {
        timer.removeCallbacksAndMessages(null)
        finish = null
        val r = ears
        ears = null
        runCatching { r?.cancel() }
        runCatching { r?.destroy() }
        if (studioHeld) { studioHeld = false; back() }
    }

    private companion object {
        const val NOTHING = "I didn't hear anything. Try again, or type"
        /** What a phone would otherwise write some other way. */
        val OUR_WORDS = listOf("Barvis", "Deivox", "DAW", "autotune", "ad-libs", "808", "BPM", "mastering", "stems", "mixer", "Mix for me", "reverb", "hi-hats", "boom bap", "trap beat", "lo-fi", "verse", "hook")
    }
}
