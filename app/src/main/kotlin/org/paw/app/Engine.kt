package org.paw.app

import androidx.compose.runtime.Immutable

object Engine {
    init {
        System.loadLibrary("paw-engine")
    }

    // ---- Persistent recorder engine ----

    /**
     * outputDeviceId 0 = system default; inputDeviceId 0 = no input.
     * builtinMic picks the Camcorder preset (platform mic gain) instead of
     * Unprocessed. "" on success.
     */
    external fun openStreams(
        inputDeviceId: Int,
        outputDeviceId: Int,
        sampleRate: Int,
        builtinMic: Boolean,
    ): String

    external fun openDemandStreams(inputDeviceId: Int, outputDeviceId: Int, sampleRate: Int, builtinMic: Boolean): String

    external fun releaseIdleInput()
    external fun closeStreams()

    external fun setAudioDiagnostics(enabled: Boolean)
    external fun audioDiagnostics(): String

    /**
     * Round-trip latency the open route reports, in frames, or -1 when the
     * streams have no timestamp yet. Used to compensate routes the loopback
     * rig never measured, Bluetooth above all.
     */
    external fun routeLatencyFrames(): Int

    /** How far behind the playhead the song is heard, in frames: it waits for
     *  the effects that need a moment. On top of the route's own delay. */
    external fun songLateFrames(): Int

    /** Linear gain on what is heard and metered from the input. Never on what
     *  is recorded: takes are always exactly what the input delivered. */
    external fun setInputGain(gain: Float)

    // ---- song scope ----
    //
    // The engine is a process singleton that outlives song switches (rotation
    // depends on it), so every song-scoped call carries the generation of the
    // song it belongs to. openSong adopts a generation and constructs a fresh
    // song scope; calls tagged with any other generation are dropped and
    // counted in ST_DROPPED_CALLS. SongController holds the generation and is
    // the only caller.

    /** Wipes everything song-scoped (tracks, master, loop, metronome,
     *  transport, playhead) and adopts [gen]. Leaves the streams open. */
    external fun openSong(gen: Long)

    /** The parallel arrays describe the track's audio clips in the song's own
     *  list order, which the engine treats as a stack: where clips overlap,
     *  the one later in the list is heard and the earlier ones are not. New
     *  takes are appended, so they play on top. [mixdownAddTrack] follows the
     *  same rule. */
    external fun syncClips(
        gen: Long,
        trackId: Int,
        paths: Array<String>,
        srcStarts: LongArray,
        lengths: LongArray,
        timelineStarts: LongArray,
        fadeIns: LongArray,
        fadeOuts: LongArray,
        clipGains: FloatArray,
    )

    external fun removeTrack(gen: Long, trackId: Int)

    /** A voice is what a "Make room" on another track listens to. */
    external fun setTrackVoice(gen: Long, trackId: Int, voice: Boolean)

    /** One atomic route + automation snapshot for this strip. */
    external fun setRouting(gen: Long, trackId: Int, routing: IntArray)

    /** trackId -1 = master. */
    external fun setTrackParams(
        gen: Long,
        trackId: Int,
        gain: Float,
        pan: Float,
        mute: Boolean,
        solo: Boolean,
        armed: Boolean,
        inputMode: Int,
        monitor: Boolean,
    )

    // ---- sampler ----

    /** Reads each take slice into memory and installs them as the song's
     *  samples, replacing the previous set. Blocks on file I/O: call it off
     *  the main thread. A slice that fails stays silent so indices line up.
     *  [shapes] says how each is played, Sample.shape() one after the other.
     *  Sounds that are in both sets are not read again and play on.
     *  Returns how many loaded. */
    external fun setSamples(
        gen: Long,
        trackIds: IntArray,
        paths: Array<String>,
        srcStarts: LongArray,
        lengths: LongArray,
        shapes: FloatArray,
    ): Int

    /** Plays sample [index] on the next audio burst; a [velocity] below 0 lets
     *  go of one that is held. Main thread only: the engine's trigger queue has
     *  a single producer. */
    external fun triggerSample(index: Int, velocity: Float)

    /** The record a finger turns, see ScratchDeck.h: [what] is one of the DECK_
     *  numbers, [index] a sample as in [triggerSample]. Main thread only. */
    external fun deck(what: Int, index: Int, a: Float, b: Float)

    /** Where that record is, in frames from its start, or -1 without one. */
    external fun deckPlace(): Int

    /** It runs by itself, or would if no finger held it. */
    external fun deckTurning(): Boolean

    /** The song's programmed hits, in timeline frames, as indices into the
     *  samples last passed to [setSamples]. [held] is how many frames a sound
     *  that is held is held for. Replaces the previous set. */
    external fun setHits(gen: Long, frames: LongArray, samples: IntArray, velocities: FloatArray, held: IntArray)

    /** Loops hits at frame offsets in [0, loopFrames) while the transport is
     *  stopped; loopFrames 0 stops it. Replacing a running preview keeps its
     *  place. ST_PREVIEW_POS reports where it is: -1 when there is none, and
     *  below that, while [lead] frames go by before the first pass, how many
     *  are left and one. The lead clicks every [clickFrames] frames (0 = never)
     *  with an accent every [clicksPerBar]; [clickAlong] goes on with it. */
    external fun setPreview(
        gen: Long,
        frames: LongArray,
        samples: IntArray,
        velocities: FloatArray,
        held: IntArray,
        loopFrames: Long,
        lead: Long,
        clickFrames: Double,
        clicksPerBar: Int,
        clickAlong: Boolean,
    )

    // ---- transport ----
    //
    // Intent in, outcome out: the engine decides under its own lock, so no
    // caller has to branch on a snapshot that may be a poll interval old.

    /** Plays from stopped, else stops (punching out a live take on the way).
     *  Returns the resulting TRANSPORT_* state. */
    external fun transportPlayPause(): Int

    /** Stops the transport and ends a live take through the normal finalize
     *  path; the poll places it. Total and idempotent. */
    external fun transportStopAll()

    /** Ignored by the engine while a take is being captured or finalized. */
    external fun transportSeek(frame: Long)

    /** Click on the beat grid; timeline frame 0 is beat 1. */
    external fun setMetronome(gen: Long, enabled: Boolean, bpm: Float, beatsPerBar: Int)

    /** Gapless playback loop. A take started with it on records in cycles, see
     *  [recordResultLoop]. Ignored while a take is live. */
    external fun setLoop(gen: Long, enabled: Boolean, startFrame: Long, endFrame: Long)

    /** Record button as one atomic engine-side decision: punches out a live
     *  take, or opens one take per armed track under dir/<baseName>_t<id>.wav
     *  and starts capture. No file is created on the punch-out branch.
     *  countInFramesIfStopped applies only if the transport was stopped.
     *  Returns one of the REC_TOGGLE_* codes; REC_TOGGLE_ERROR leaves the
     *  reason in lastRecordError(). */
    external fun toggleRecordSession(
        gen: Long,
        dir: String,
        baseName: String,
        countInFramesIfStopped: Long,
        frameLimit: Long,
    ): Int

    /** One line that goes into the journal beside every take started from now on
     *  (<take>.rec, there until the song the take is in has been saved). */
    external fun setTakeNote(note: String)

    /** Makes a whole WAV at [out] of a take the app went down under, from its
     *  [journal]. The take itself is only read. Frames (0 for nothing there, -1
     *  for no room), the playhead at the first of them or -1, loop start and end,
     *  the track, and 1 when the take is whole as it is and nothing was made. */
    external fun recoverTake(journal: String, out: String): LongArray

    /** Where takes started from now on also keep what the speaker played, frame
     *  for frame with the take, as "<baseName>.wav"; "" for nowhere. */
    external fun setPlayedDir(dir: String)

    /** Why the last toggleRecordSession returned REC_TOGGLE_ERROR. */
    external fun lastRecordError(): String

    /** Punch-out: stops capture and returns at once. The take lands a few
     *  polls later: the engine raises ST_REC_RESULT_READY when the record
     *  thread has finalized it. True if a session was live. */
    external fun finishRecordAsync(keepRolling: Boolean): Boolean

    /** Teardown only (SongController.stop()): as finishRecordAsync, then waits
     *  up to ~2 s for the result. True if a result is ready to collect. */
    external fun finishRecordSync(keepRolling: Boolean): Boolean

    /** [startFrame, dropped, ioOk, takeCount, then trackId/frames per take].
     *  Consumes ST_REC_RESULT_READY: a call with no fresh result parked comes
     *  back with takeCount 0, so takes can't be placed twice. */
    external fun recordResultLongs(): LongArray

    /** Take paths in the same order as recordResultLongs()'s pairs. */
    external fun recordResultPaths(): Array<String>

    /** The [start, end) region the last take was recorded over in cycles, or
     *  [-1, -1] for a linear take. */
    external fun recordResultLoop(): LongArray

    // ---- latency test ----

    /** Plays chirps and records them for about five seconds. False when the
     *  transport is rolling or no input is open. */
    external fun latencyTestStart(): Boolean

    /** 0 idle, 1 running, 2 finished. */
    external fun latencyTestState(): Int

    /** The measured round trip in frames, -1 when it was not heard clearly.
     *  Heavy: not on the main thread. */
    external fun latencyTestResult(): Int

    external fun latencyTestCancel()

    /** Fills dst (ENGINE_STATE_SLOTS longs) from a lock-free engine snapshot. */
    external fun engineState(dst: LongArray)

    /** Fills the arrays with (trackId, peak) pairs and returns the count; the
     *  master bus comes back as id MASTER_TRACK_ID. */
    external fun engineMeters(ids: IntArray, peaks: FloatArray): Int

    external fun engineShutdown()

    // ---- Peaks / file info ----

    /** Pairs of (min, max) int16 per bucket across all channels, companded
     *  to the sqrt domain (see Peaks.cpp and PeakData). */
    external fun computePeaks(path: String, bucketFrames: Int): ShortArray

    /** [frames, channels, sampleRate], zeros on failure. */
    external fun wavInfo(path: String): LongArray

    // ---- Clip edits ----

    /** Writes an edited copy of part of a recording to [outPath]; see ClipFx.h.
     *  "" on success, else why not. Takes seconds: not on the main thread. */
    external fun renderClip(
        inPath: String,
        srcStart: Long,
        length: Long,
        outPath: String,
        semitones: Float,
        stretch: Float,
        natural: Boolean,
        reversed: Boolean,
        cleaned: Boolean,
        played: String,
    ): String

    /** The voice's RMS in dBFS while it sounds; -120 where there is none. */
    external fun voiceLevel(path: String, srcStart: Long, length: Long): Float

    /** The loudest sample in that part of a recording, linear. Reads the file. */
    external fun clipPeak(path: String, srcStart: Long, length: Long): Float

    /** The key a piece of music is in: root (0 = C), 1 for minor, the A it is
     *  tuned to in Hz, and how clear that was, 0..1. Empty when none is heard.
     *  Reads the file and takes a second or so. */
    /** How a song sounds as a whole: {LUFS, sample peak dB, sides against the
     *  middle dB, 15 bands dB, then loudness and peak of every three seconds}.
     *  Empty when it can't be read or has nothing in it. Blocking. */
    external fun listenTo(path: String, cancel: java.util.concurrent.atomic.AtomicBoolean): FloatArray

    external fun findKey(path: String, srcStart: Long, length: Long): FloatArray

    /** The tempo a piece of music keeps, in BPM, and how clear it was, 0..1.
     *  Half or double may be as right. Empty when it keeps none. */
    external fun findTempo(path: String, srcStart: Long, length: Long): FloatArray

    /** What a recording does over time (SoundMap.h): ten numbers in dB for each
     *  hop, RMS, peak and eight octaves, for [hops] hops from [firstHop] on.
     *  Fewer at the end of the file, none when it can't be read. Blocking; ask
     *  for a minute or less at once, so that it can be stopped in between. */
    external fun soundMap(path: String, srcStart: Long, hopFrames: Int, firstHop: Long, hops: Int): FloatArray

    /** Where exactly to cut near each of [frames] of a recording: 0 in the
     *  quietest moment, 1 right before what starts there, 2 where the wave is
     *  at rest. Blocking. */
    external fun cutSpots(path: String, frames: LongArray, kinds: IntArray): LongArray

    // ---- Effects ----

    /** Scans built-ins plus a folder of LADSPA .so files; returns the catalog JSON. */
    external fun scanEffects(dir: String): String

    external fun setChain(
        gen: Long,
        trackId: Int,
        sampleRate: Int,
        effectIds: Array<String>,
        controlValues: Array<FloatArray>,
        bypasses: BooleanArray,
        mixes: FloatArray,
    )

    external fun setEffectParam(
        gen: Long,
        trackId: Int,
        unitIdx: Int,
        controlIdx: Int,
        value: Float,
    )

    /** What an effect says back while it runs: for pitch correction, 0 is the
     *  note heard and 1 the note it is taken to, as MIDI numbers; 0f for none. */
    external fun effectReadout(trackId: Int, unitIdx: Int, which: Int): Float

    /** Fills [out] with the last frames that came out of an effect with a
     *  picture (the Picture EQ); false for any other. */
    external fun effectScope(trackId: Int, unitIdx: Int, out: FloatArray): Boolean

    /** Live bypass / wet-dry for one chain slot, no rebuild. */
    external fun setEffectUnitState(
        gen: Long,
        trackId: Int,
        unitIdx: Int,
        bypass: Boolean,
        mix: Float,
    )

    // ---- Instruments ----

    /** The patches of a SoundFont as [[bank, program, name], ...], or "!" and
     *  why it can't be opened. */
    external fun soundPatches(path: String): String

    /** Plays notes on a patch into a new WAV at [outPath], leaving silence
     *  out. Events are sorted by frame; velocity 0 ends a note. Returns which
     *  pieces belong where as "inFile,at,frames;...", or "!" and why not. */
    external fun freezeNotes(
        font: String, bank: Int, program: Int, gain: Float,
        frames: LongArray, pitches: IntArray, velocities: IntArray,
        length: Long, outPath: String, cancellable: Boolean,
    ): String

    /** Ends every cancellable freeze that is running. */
    external fun freezeCancel()

    /** The keyboard plays this patch through [trackId] from now on; an empty
     *  [font] for none. Returns at once, see [keysReady]. */
    external fun keysSelect(trackId: Int, font: String, bank: Int, program: Int, gain: Float)
    external fun keysReady(): Boolean

    /** Why the last [keysSelect] didn't work, or "". */
    external fun keysError(): String

    /** Velocity 0 lets the key go. */
    external fun keysNote(pitch: Int, velocity: Int)
    external fun keysOff()

    /** Plays after [countInFrames] of clicks. False when it wasn't stopped. */
    external fun transportPlayAfter(countInFrames: Long): Boolean

    /** From the engine to the ear, or -1 while that isn't known. */
    external fun outputLatencyFrames(): Int

    // ---- Mixdown ----

    external fun mixdownBegin()

    /** The samples and hits the render plays, set once per mixdown. */
    external fun mixdownSetSampler(
        trackIds: IntArray,
        paths: Array<String>,
        srcStarts: LongArray,
        lengths: LongArray,
        shapes: FloatArray,
        hitFrames: LongArray,
        hitSamples: IntArray,
        hitVelocities: FloatArray,
        hitHeld: IntArray,
    )

    /** Clips in song list order, stacked as in [syncClips]. [voice]: 1 for one
     *  that a "Make room" elsewhere listens to, 2 when it is there for that
     *  alone and not in the mix, 0 for the rest. */
    external fun mixdownAddTrack(
        trackId: Int,
        isMaster: Boolean,
        gain: Float,
        pan: Float,
        mute: Boolean,
        solo: Boolean,
        paths: Array<String>,
        srcStarts: LongArray,
        lengths: LongArray,
        timelineStarts: LongArray,
        fadeIns: LongArray,
        fadeOuts: LongArray,
        clipGains: FloatArray,
        effectIds: Array<String>,
        controlValues: Array<FloatArray>,
        effectBypasses: BooleanArray,
        effectMixes: FloatArray,
        name: String,
        voice: Int,
        routing: IntArray,
    )

    /** Renders what the calls above described to [outPath]. Blocking. [bits] is
     *  16, 24 or 32 (float, unclipped). [exactFrames] fixes the length; 0 lets
     *  the mix ring out. "" on success, [MIXDOWN_CANCELLED], or
     *  a sentence for the user; on failure no file is left behind. */
    external fun mixdownRun(sampleRate: Int, outPath: String, bits: Int, exactFrames: Long): String

    /** From any thread: ends a running [mixdownRun]. */
    external fun mixdownCancel()

    /** How far the running [mixdownRun] is, 0..1000. */
    external fun mixdownPermille(): Int

    /** Full-bus integrated loudness and pre-PCM peak analysis; JSON or error. */
    external fun mixdownMeasure(sampleRate: Int, cancel: java.util.concurrent.atomic.AtomicBoolean): String
}

// ---- Recorder engine state ----

// ScratchDeck::What
const val DECK_OFF = 0
const val DECK_ON = 1
const val DECK_GRAB = 2
const val DECK_TURN = 3
const val DECK_LET_GO = 4
const val DECK_MOTOR = 5
const val DECK_CUT = 6

const val TRANSPORT_STOPPED = 0
const val TRANSPORT_PLAYING = 1
const val TRANSPORT_RECORDING = 2

// Layout of the engineState() snapshot; mirrors AudioEngine.h's kSt* indices.
const val ST_TRANSPORT = 0
const val ST_PLAYHEAD = 1
const val ST_COUNTDOWN = 2
const val ST_REC_START_FRAME = 3
const val ST_REC_FRAMES = 4
const val ST_RECORDING = 5
const val ST_REC_PENDING = 6
const val ST_OUTPUT_OPEN = 7
const val ST_INPUT_OPEN = 8
const val ST_DEVICE_LOST = 9
const val ST_IN_CHANNELS = 10
const val ST_IN_DEVICE_ID = 11
const val ST_SAMPLE_RATE = 12
const val ST_REC_RESULT_READY = 13

/** Song-scoped calls the engine dropped on a generation mismatch, cumulative.
 *  Zero in a healthy run; anything else names a controller that outlived its
 *  song and is still talking to the engine. */
const val ST_DROPPED_CALLS = 14

/** Clips whose take file the renderer could not open, cumulative for the song.
 *  They play as silence, so this is the only signal they exist. */
const val ST_MISSING_TAKES = 15
/** Frames into the looping pattern preview; -1 when none plays. */
const val ST_PREVIEW_POS = 16
/** Dropouts the device reported since the streams opened, output and input. */
const val ST_XRUNS = 17
/** The speaker buffer in frames; grows a burst after each dropout. */
const val ST_OUTPUT_BUFFER = 18
/** Hearing yourself: times the cushion ran dry, times extra delay was
 *  skipped, the cushion in frames, and the frames waiting in it now. */
const val ST_MONITOR_UNDERRUNS = 19
const val ST_MONITOR_SKIPS = 20
const val ST_MONITOR_CUSHION = 21
const val ST_MONITOR_FILL = 22
/** Why the last take stopped: REC_END_ASKED or REC_END_ROUTE. */
const val ST_REC_END_REASON = 23
/** Frames at the end of the running take, or the last one, that hold nothing at all. */
const val ST_REC_SILENT = 24
/** How much of the speaker buffer is more than the two bursts that every
 *  remembered delay goes by; see [Latency]. */
const val ST_OUTPUT_EXTRA = 25
/** Whether the open microphone provides a measured dropout count. */
const val ST_INPUT_XRUNS_AVAILABLE = 26
const val ENGINE_STATE_SLOTS = 27

/** The take stopped because it was asked to: punch-out, stop, a call. */
const val REC_END_ASKED = 0
/** The audio device changed under the take: plugged, unplugged, rerouted. */
const val REC_END_ROUTE = 1

/** What a cancelled mixdown or measurement comes back with. */
const val MIXDOWN_CANCELLED = "analysis cancelled"

// What toggleRecordSession() did; mirrors AudioEngine.h's kRecToggle* codes.
const val REC_TOGGLE_ERROR = 0
const val REC_TOGGLE_STARTED = 1
const val REC_TOGGLE_STOPPED = 2
const val REC_TOGGLE_DROPPED = 3

/** Meter slots the engine can return: its 64 tracks plus the master. */
const val METER_SLOTS = 65

/** Layout of recordResultLongs(): header, then a (trackId, frames) pair each. */
const val RR_START_FRAME = 0
const val RR_DROPPED = 1
const val RR_IO_OK = 2
const val RR_COUNT = 3
const val RR_TAKES = 4

/**
 * Everything in the engine snapshot that changes rarely: published as one
 * immutable value so a poll tick with nothing new costs no recomposition.
 * The fast-moving pieces (playhead, capture length, meters) live beside it in
 * SongController as their own states.
 */
/** How the open streams are holding up; see ST_XRUNS and the ST_MONITOR_
 *  slots. Only values that change rarely, so it can sit in Compose state. */
data class AudioHealth(
    val dropouts: Long = 0,
    val bufferFrames: Long = 0,
    val monitorDips: Long = 0,
    val monitorCushion: Long = 0,
    val inputDropoutsCounted: Boolean = false,
) {
    val dropoutSummary: String
        get() = when {
            inputDropoutsCounted -> "$dropouts since connected"
            dropouts > 0 -> "Input dropouts not counted · $dropouts other dropouts since connected"
            else -> "Input dropouts not counted"
        }
}

data class EngineStatus(
    val transport: Int = TRANSPORT_STOPPED,
    val countdown: Long = 0,  // count-in frames remaining
    val outputOpen: Boolean = false,
    val inputOpen: Boolean = false,
    val inChannels: Int = 0,
    val inDeviceId: Int = 0,
    val deviceLost: Boolean = false,
    val recording: Boolean = false,
    val recPending: Boolean = false,
    val recStartFrame: Long = -1,
    /** Diagnostics: engine-side drops from a stale song generation. */
    val droppedCalls: Long = 0,
    /** Take files the renderer couldn't open; they play as silence. */
    val missingTakes: Long = 0,
)

