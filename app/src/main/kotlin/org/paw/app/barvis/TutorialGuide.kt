package org.paw.app.barvis

// The first-recording guide is a small, testable state machine. It only reads
// facts the studio reports; the screen performs an action after the person taps
// a guide button. Nothing here starts recording, plays audio or saves.

enum class FirstRecordingStep {
    Project,
    VoiceTrack,
    Microphone,
    Monitor,
    Record,
    Stop,
    Playback,
    Save,
}

data class FirstRecordingFacts(
    val hasSong: Boolean = false,
    val hasVoiceTrack: Boolean = false,
    val microphonePermission: Boolean = false,
    val inputReady: Boolean = false,
    val monitorOn: Boolean = false,
    val recording: Boolean = false,
    val hasTake: Boolean = false,
    val playing: Boolean = false,
)

data class FirstRecordingGuideState(
    val step: FirstRecordingStep = FirstRecordingStep.Project,
    val minimized: Boolean = false,
    val monitorSeen: Boolean = false,
    val recordingStarted: Boolean = false,
    val recordingStopped: Boolean = false,
    val playbackSeen: Boolean = false,
    val skippedMonitor: Boolean = false,
    val cancelled: Boolean = false,
    val finished: Boolean = false,
) {
    val active: Boolean get() = !cancelled && !finished

    /** Folds what the studio already shows into the next step, without taking any action itself. */
    fun observe(facts: FirstRecordingFacts): FirstRecordingGuideState {
        if (!active) return this
        var now = this
        if (facts.monitorOn) now = now.copy(monitorSeen = true)
        if (now.recordingStarted && now.step == FirstRecordingStep.Stop) {
            if (facts.recording) now = now.copy(recordingStarted = true)
            else if (facts.hasTake) now = now.copy(recordingStopped = true)
        }
        var guard = 0
        while (guard++ < 12) {
            val next = when (now.step) {
                FirstRecordingStep.Project -> if (facts.hasSong) FirstRecordingStep.VoiceTrack else now.step
                FirstRecordingStep.VoiceTrack -> if (facts.hasVoiceTrack) FirstRecordingStep.Microphone else now.step
                FirstRecordingStep.Microphone -> if (facts.microphonePermission && facts.inputReady) FirstRecordingStep.Monitor else now.step
                FirstRecordingStep.Monitor -> if (now.monitorSeen || now.skippedMonitor) FirstRecordingStep.Record else now.step
                FirstRecordingStep.Record -> if (facts.recording) {
                    now = now.copy(recordingStarted = true)
                    FirstRecordingStep.Stop
                } else now.step
                FirstRecordingStep.Stop -> if (!facts.recording && (now.recordingStarted || now.recordingStopped) && facts.hasTake) {
                    now = now.copy(recordingStopped = true)
                    FirstRecordingStep.Playback
                } else now.step
                FirstRecordingStep.Playback -> if (facts.playing) {
                    now = now.copy(playbackSeen = true)
                    FirstRecordingStep.Save
                } else now.step
                FirstRecordingStep.Save -> now.step
            }
            if (next == now.step) break
            now = now.copy(step = next)
        }
        return now
    }

    fun minimize(): FirstRecordingGuideState = if (active) copy(minimized = true) else this
    fun resume(): FirstRecordingGuideState = if (active) copy(minimized = false) else this
    fun cancel(): FirstRecordingGuideState = copy(minimized = false, cancelled = true)
    fun finish(): FirstRecordingGuideState = copy(minimized = false, finished = true)
    fun skipMonitor(): FirstRecordingGuideState = if (step == FirstRecordingStep.Monitor) copy(skippedMonitor = true) else this

    val number: Int get() = step.ordinal + 1
    val total: Int get() = FirstRecordingStep.entries.size
}

fun FirstRecordingGuideState.title(): String = when (step) {
    FirstRecordingStep.Project -> "Open a song"
    FirstRecordingStep.VoiceTrack -> "Choose a voice track"
    FirstRecordingStep.Microphone -> "Allow the microphone"
    FirstRecordingStep.Monitor -> "Check monitoring"
    FirstRecordingStep.Record -> "Start recording"
    FirstRecordingStep.Stop -> "Stop recording"
    FirstRecordingStep.Playback -> "Play it back"
    FirstRecordingStep.Save -> "Save and finish"
}

fun FirstRecordingGuideState.help(): String = when (step) {
    FirstRecordingStep.Project -> "This guide works inside a song. Open a new vocal song, or use the song that is already open. Nothing is recorded until you tap Start recording."
    FirstRecordingStep.VoiceTrack -> "A voice track is where your take lands. Add one, or choose the voice track already in this song. Your beat and other tracks are never changed by the guide."
    FirstRecordingStep.Microphone -> "Allow the microphone when your phone or browser asks. Use the phone mic or a connected input. If permission is denied, the guide stays here and you can allow it in system settings."
    FirstRecordingStep.Monitor -> "Hear yourself is optional. With wired headphones, turn it on to hear your voice while you sing. If you hear yourself twice, turn it off. You can skip this step."
    FirstRecordingStep.Record -> "Headphones on. When you are ready, tap Start recording. Deivox may count you in first. Nothing starts until you tap it."
    FirstRecordingStep.Stop -> "Tap Stop recording when you are done. Your take is placed on the timeline. The guide never stops or deletes it for you."
    FirstRecordingStep.Playback -> "Tap Play my take to hear what you recorded. Stop whenever you like. The take stays on the timeline."
    FirstRecordingStep.Save -> "Deivox saves your song as you work. Finish the guide to return to the Studio. You can replay the guide or open more lessons any time."
}
