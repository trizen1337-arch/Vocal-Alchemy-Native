package org.paw.app

import android.media.AudioManager
import android.media.AudioRecordingConfiguration

/**
 * Hears about it when Android stops letting Deivox hear. A call that is
 * answered doesn't end the recording: it goes on, with nothing in it.
 */
class MicWatch(private val audio: AudioManager, private val onTaken: () -> Unit) {
    private val told = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) { if (configs.any(::silenced)) onTaken() }
    }
    private var on = false

    fun begin() { if (!on) { on = true; audio.registerAudioRecordingCallback(told, null) } }
    fun end() { if (on) { on = false; audio.unregisterAudioRecordingCallback(told) } }

    /** Asked for when the take itself has gone dead. */
    val taken: Boolean get() = audio.activeRecordingConfigurations.any(::silenced)

    // Other apps' recordings are on that list too, without their names; what
    // listens for "Hey Google" is silenced by us and is no reason to stop.
    private fun silenced(c: AudioRecordingConfiguration) = c.isClientSilenced && c.clientAudioSource in OURS

    companion object {
        /** What AudioEngine.cpp opens the phone's microphone and an interface as: camcorder, unprocessed. */
        private val OURS = setOf(5, 9)
    }
}
