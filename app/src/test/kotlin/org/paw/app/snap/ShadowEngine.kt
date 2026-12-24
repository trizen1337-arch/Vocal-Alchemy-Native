package org.paw.app.snap

import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject
import org.paw.app.ENGINE_STATE_SLOTS
import org.paw.app.Engine
import org.paw.app.ST_IN_CHANNELS
import org.paw.app.ST_IN_DEVICE_ID
import org.paw.app.ST_INPUT_OPEN
import org.paw.app.ST_OUTPUT_OPEN
import org.paw.app.ST_PLAYHEAD
import org.paw.app.ST_PREVIEW_POS
import org.paw.app.ST_REC_FRAMES
import org.paw.app.ST_REC_RESULT_READY
import org.paw.app.ST_REC_START_FRAME
import org.paw.app.ST_RECORDING
import org.paw.app.ST_SAMPLE_RATE
import org.paw.app.ST_TRANSPORT
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

// The one seam between the UI and the C++ engine. Everything the controller
// or a screen can call is stubbed here with deterministic fakes, so the whole
// real UI (screens, SongController, model) composes on the JVM with no
// native library. Configure the static state below before building a
// controller; reset() between tests.
@Implements(Engine::class)
class ShadowEngine {

    companion object {
        var transport: Int = 0
        var playheadFrame: Long = 0L
        var recording: Boolean = false
        var recFrames: Long = 0L
        var recStartFrame: Long = -1L
        var inputOpen: Boolean = true
        var outputOpen: Boolean = true
        var inChannels: Int = 2
        val captureInputs = mutableMapOf<Int, Boolean>()
        val recordRequests = mutableListOf<Set<Int>>()
        val chains = mutableMapOf<Int, List<org.paw.app.model.Effect>>()
        var mixdownMasterIds: List<String> = emptyList()
        var measureResponse = """{"lufs":-18.2,"samplePeakDbfs":-3.1,"truePeakDbtp":-2.8,"frames":48000,"clippedSamples":0}"""

        /** trackId → meter peak (0..1); MASTER_TRACK_ID for the master bus. */
        var meters: Map<Int, Float> = emptyMap()

        /** take file name (not path) → frames; what wavInfo/computePeaks serve. */
        var takeFrames: MutableMap<String, Long> = mutableMapOf()

        /** A finished recording parked for the next poll: the longs and paths
         *  recordResultLongs/recordResultPaths hand out once. */
        var recordResult: Pair<LongArray, Array<String>>? = null

        /** The region the parked recording ran over in cycles. */
        var recordLoop: LongArray = longArrayOf(-1, -1)
        val clipGainsOf = mutableMapOf<Int, List<Float>>()
        var mixdownError = "snapshot harness: no mixdown"
        val mixdownBits = mutableListOf<Int>()

        /** The fixed lengths asked of mixdownRun, and how far off they come out. */
        val mixdownFrames = mutableListOf<Long>()
        var mixdownShortBy = 0L
        var latencyResult = 1200
        var stops = 0

        /** Every track described to the offline renderer. */
        val mixdownTracks = java.util.concurrent.ConcurrentLinkedQueue<String>()

        /** Loudness the next measurements report, in turn; then measureResponse. */
        val measureQueue = java.util.concurrent.ConcurrentLinkedQueue<Double>()

        /** How loud the voice in a take is, by file name. */
        val voiceLevels = java.util.concurrent.ConcurrentHashMap<String, Float>()

        /** What the key finder hears in a file, by name. */
        val keys = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

        /** The tempo found in a file, by name. */
        val tempos = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

        /** The note heard and the one it is taken to. */
        @Volatile var readouts: List<Float> = emptyList()

        /** Where the engine was told to keep what is played, or "". */
        @Volatile var playedDir = ""

        /** The file and patch the keyboard has, and what it was played. */
        @Volatile var keyboard = ""
        val played = java.util.concurrent.CopyOnWriteArrayList<Pair<Int, Int>>()

        /** Every freeze asked for: "bank:program events frames". */
        val freezes = java.util.concurrent.CopyOnWriteArrayList<String>()
        @Volatile var freezeError = ""
        var fontPatches = """[[0,0,"Piano"],[0,1,"Soft keys"],[0,2,"808"]]"""

        val mixdownClips = java.util.concurrent.ConcurrentHashMap<String, List<Triple<String, Long, Long>>>()

        /** The clips each track was last given: file, start and length. */
        val clipsOf = java.util.concurrent.ConcurrentHashMap<Int, List<Triple<String, Long, Long>>>()
        var countIn = 0L
        var countdown = 0L
        var outputLatency = 0

        /** What toggleRecordSession answers: a REC_TOGGLE_* code. */
        var recordToggle = 2

        /** Why the parked recording stopped: REC_END_ASKED or REC_END_ROUTE. */
        var recEndReason = 0

        /** Every renderClip call: the frames asked for and what to do. */
        val renders = mutableListOf<String>()
        var renderError = ""
        /** Held shut, an edit stays under way until the test lets it end. */
        var renderGate: java.util.concurrent.CountDownLatch? = null
        var peak = 0.5f

        /** The last setMetronome call's (bpm, beatsPerBar). */
        var metronome: Pair<Float, Int>? = null
        /** Samples in the last bank pushed, or -1 when none was. Written
         *  from the sampler's thread. */
        @Volatile var bankSize: Int = -1

        fun reset() {
            recordToggle = 2
            keyboard = ""
            played.clear()
            freezes.clear()
            freezeError = ""
            fontPatches = """[[0,0,"Piano"],[0,1,"Soft keys"],[0,2,"808"]]"""
            clipsOf.clear()
            mixdownClips.clear()
            countIn = 0L
            countdown = 0L
            outputLatency = 0
            recEndReason = 0
            playedDir = ""
            mixdownTracks.clear()
            measureQueue.clear()
            voiceLevels.clear()
            keys.clear()
            tempos.clear()
            readouts = emptyList()
            renders.clear()
            renderError = ""
            renderGate = null
            peak = 0.5f
            bankSize = -1
            captureInputs.clear()
            recordRequests.clear()
            chains.clear()
            mixdownMasterIds = emptyList()
            measureResponse = """{"lufs":-18.2,"samplePeakDbfs":-3.1,"truePeakDbtp":-2.8,"frames":48000,"clippedSamples":0}"""
            transport = 0
            playheadFrame = 0L
            recording = false
            recFrames = 0L
            recStartFrame = -1L
            inputOpen = true
            outputOpen = true
            inChannels = 2
            meters = emptyMap()
            takeFrames = mutableMapOf()
            recordResult = null
            recordLoop = longArrayOf(-1, -1)
            clipGainsOf.clear()
            mixdownError = "snapshot harness: no mixdown"
            mixdownBits.clear()
            mixdownFrames.clear()
            mixdownShortBy = 0L
            latencyResult = 1200
            stops = 0
            metronome = null
        }
    }

    /** Swallows the real init block's System.loadLibrary. */
    @Implementation
    fun __constructor__() {
    }

    // ---- streams ----

    @Implementation
    fun openStreams(inputDeviceId: Int, outputDeviceId: Int, sampleRate: Int, builtinMic: Boolean): String = ""

    @Implementation
    fun closeStreams() {
    }

    @Implementation
    fun routeLatencyFrames(): Int = -1

    @Implementation
    fun setInputGain(gain: Float) {
    }

    // ---- song scope ----

    @Implementation
    fun openSong(gen: Long) {
        captureInputs.clear()
    }

    @Implementation
    fun syncClips(
        gen: Long,
        trackId: Int,
        paths: Array<String>,
        srcStarts: LongArray,
        lengths: LongArray,
        timelineStarts: LongArray,
        fadeIns: LongArray,
        fadeOuts: LongArray,
        clipGains: FloatArray,
    ) {
        clipGainsOf[trackId] = clipGains.toList()
        clipsOf[trackId] = paths.indices.map { Triple(java.io.File(paths[it]).name, timelineStarts[it], lengths[it]) }
    }

    @Implementation
    fun removeTrack(gen: Long, trackId: Int) {
        captureInputs.remove(trackId)
    }

    @Implementation
    fun setTrackParams(
        gen: Long,
        trackId: Int,
        gain: Float,
        pan: Float,
        mute: Boolean,
        solo: Boolean,
        armed: Boolean,
        inputMode: Int,
        monitor: Boolean,
    ) {
        captureInputs[trackId] = armed && inputMode != 0
    }

    // ---- instruments ----

    @Implementation
    fun soundPatches(path: String): String = fontPatches

    @Implementation
    fun freezeNotes(
        font: String, bank: Int, program: Int, gain: Float, frames: LongArray, pitches: IntArray, velocities: IntArray,
        length: Long, outPath: String, cancellable: Boolean,
    ): String {
        freezes += "$bank:$program ${frames.size} $length"
        if (freezeError.isNotEmpty()) return "!$freezeError"
        // One piece, from the first note to the last one's end.
        val at = frames.first()
        val n = frames.last() - at
        takeFrames[java.io.File(outPath).name] = n
        java.io.File(outPath).writeBytes(ByteArray(64))
        return "0,$at,$n;"
    }

    @Implementation
    fun freezeCancel() {
    }

    @Implementation
    fun keysSelect(trackId: Int, font: String, bank: Int, program: Int, gain: Float) {
        keyboard = if (font.isEmpty()) "" else "$trackId ${java.io.File(font).name} $bank:$program"
    }

    @Implementation
    fun keysReady(): Boolean = keyboard.isNotEmpty()

    @Implementation
    fun keysError(): String = ""

    @Implementation
    fun keysNote(pitch: Int, velocity: Int) {
        played += pitch to velocity
    }

    @Implementation
    fun keysOff() {
    }

    @Implementation
    fun transportPlayAfter(countInFrames: Long): Boolean {
        countIn = countInFrames
        transport = 1
        return true
    }

    @Implementation
    fun outputLatencyFrames(): Int = outputLatency

    // ---- transport ----

    @Implementation
    fun transportPlayPause(): Int {
        transport = if (transport == 0) 1 else 0
        return transport
    }

    @Implementation
    fun transportStopAll() {
        stops++
        transport = 0
        recording = false
    }

    @Implementation
    fun transportSeek(frame: Long) {
        playheadFrame = frame
    }

    @Implementation
    fun setMetronome(gen: Long, enabled: Boolean, bpm: Float, beatsPerBar: Int) {
        metronome = bpm to beatsPerBar
    }

    @Implementation
    fun setSamples(gen: Long, trackIds: IntArray, paths: Array<String>, srcStarts: LongArray, lengths: LongArray): Int {
        bankSize = paths.size
        return paths.size
    }

    @Implementation
    fun triggerSample(index: Int, velocity: Float) {
    }

    @Implementation
    fun setHits(gen: Long, frames: LongArray, samples: IntArray, velocities: FloatArray) {
    }

    @Implementation
    fun setPreview(gen: Long, frames: LongArray, samples: IntArray, velocities: FloatArray, loopFrames: Long) {
    }

    @Implementation
    fun mixdownSetSampler(
        trackIds: IntArray,
        paths: Array<String>,
        srcStarts: LongArray,
        lengths: LongArray,
        hitFrames: LongArray,
        hitSamples: IntArray,
        hitVelocities: FloatArray,
    ) {
    }

    @Implementation
    fun setLoop(gen: Long, enabled: Boolean, startFrame: Long, endFrame: Long) {
    }

    // ---- record ----

    @Implementation
    fun toggleRecordSession(gen: Long, dir: String, baseName: String, countInFramesIfStopped: Long): Int {
        recordRequests += captureInputs.filterValues { it }.keys.toSet()
        return recordToggle
    }

    @Implementation
    fun setPlayedDir(dir: String) { playedDir = dir }

    @Implementation
    fun lastRecordError(): String = ""

    @Implementation
    fun finishRecordAsync(keepRolling: Boolean): Boolean = false

    @Implementation
    fun finishRecordSync(keepRolling: Boolean): Boolean = false

    @Implementation
    fun recordResultLongs(): LongArray = recordResult?.first ?: longArrayOf(0, 0, 1, 0)

    @Implementation
    fun recordResultPaths(): Array<String> {
        val paths = recordResult?.second ?: emptyArray()
        recordResult = null
        return paths
    }

    // ---- state / meters ----

    @Implementation
    fun engineState(dst: LongArray) {
        java.util.Arrays.fill(dst, 0, ENGINE_STATE_SLOTS, 0L)
        dst[ST_TRANSPORT] = transport.toLong()
        dst[ST_PLAYHEAD] = playheadFrame
        dst[org.paw.app.ST_COUNTDOWN] = countdown
        dst[ST_REC_START_FRAME] = recStartFrame
        dst[ST_REC_FRAMES] = recFrames
        dst[ST_RECORDING] = if (recording) 1L else 0L
        dst[ST_OUTPUT_OPEN] = if (outputOpen) 1L else 0L
        dst[ST_INPUT_OPEN] = if (inputOpen) 1L else 0L
        dst[ST_IN_CHANNELS] = inChannels.toLong()
        dst[ST_IN_DEVICE_ID] = 42L
        dst[ST_SAMPLE_RATE] = 48000L
        dst[ST_PREVIEW_POS] = -1L
        dst[ST_REC_RESULT_READY] = if (recordResult != null) 1L else 0L
        dst[org.paw.app.ST_REC_END_REASON] = recEndReason.toLong()
    }

    @Implementation
    fun engineMeters(ids: IntArray, peaks: FloatArray): Int {
        var n = 0
        for ((id, peak) in meters) {
            if (n >= ids.size) break
            ids[n] = id
            peaks[n] = peak
            n++
        }
        return n
    }

    @Implementation
    fun engineShutdown() {
    }

    // ---- peaks / file info ----

    @Implementation
    fun renderClip(
        inPath: String, srcStart: Long, length: Long, outPath: String,
        semitones: Float, stretch: Float, natural: Boolean, reversed: Boolean, cleaned: Boolean,
        played: String,
    ): String {
        renders += "${java.io.File(inPath).name} $srcStart+$length semis=$semitones x$stretch" +
            (if (natural) " natural" else "") + (if (reversed) " reversed" else "") + (if (cleaned) " cleaned" else "") +
            (if (played.isNotEmpty()) " without ${java.io.File(played).name}" else "")
        renderGate?.await(5, java.util.concurrent.TimeUnit.SECONDS)
        if (renderError.isEmpty()) {
            takeFrames[java.io.File(outPath).name] = Math.round(length * stretch.toDouble())
            java.io.File(outPath).writeBytes(ByteArray(1024))
        }
        return renderError
    }

    @Implementation
    fun voiceLevel(path: String, srcStart: Long, length: Long): Float = voiceLevels[java.io.File(path).name] ?: -120f

    @Implementation
    fun findKey(path: String, srcStart: Long, length: Long): FloatArray = keys[java.io.File(path).name] ?: FloatArray(0)

    @Implementation
    fun findTempo(path: String, srcStart: Long, length: Long): FloatArray = tempos[java.io.File(path).name] ?: FloatArray(0)

    @Implementation
    fun effectReadout(trackId: Int, unitIdx: Int, which: Int): Float = readouts.getOrElse(which) { 0f }

    @Implementation
    fun clipPeak(path: String, srcStart: Long, length: Long): Float = peak

    @Implementation
    fun wavInfo(path: String): LongArray {
        val frames = takeFrames[java.io.File(path).name] ?: return longArrayOf(0, 0, 0)
        return longArrayOf(frames, 2, 48000)
    }

    /** A plausible musical waveform: phrase-shaped envelope with transients,
     *  companded to the sqrt domain like Peaks.cpp. Deterministic per bucket
     *  and per file name, so snapshots are stable. */
    @Implementation
    fun computePeaks(path: String, bucketFrames: Int): ShortArray {
        val frames = takeFrames[java.io.File(path).name] ?: return ShortArray(0)
        val buckets = ((frames + bucketFrames - 1) / bucketFrames).toInt()
        // Small: added to a hash in the billions a float has no room left for the
        // time, and every waveform came out as a few flat blocks.
        val seed = java.io.File(path).name.hashCode().mod(1000) / 10f
        val out = ShortArray(buckets * 2)
        // A phone's microphone from across the room peaks near -50 dBFS.
        val full = 32767f * if ("quiet" in path) 0.05f else if ("hot" in path) 1f else 0.97f
        for (i in 0 until buckets) {
            val t = i.toFloat()
            val phrase = 0.55f + 0.45f * sin(t * 0.011f + seed)
            val beat = if (sin(t * 0.35f + seed * 2f) > 0.75f) 1.0f else 0.55f
            val wobble = 0.15f * sin(t * 0.13f + seed * 3f)
            val amp = (abs(phrase) * beat + wobble).coerceIn(0.04f, 1.0f)
            val v = (sqrt(amp) * full).toInt().coerceIn(1, 32767)
            out[i * 2] = (-v).toShort()
            out[i * 2 + 1] = v.toShort()
        }
        return out
    }

    // ---- effects ----

    @Implementation
    fun scanEffects(dir: String): String = builtinCatalogJson()

    @Implementation
    fun setChain(
        gen: Long,
        trackId: Int,
        sampleRate: Int,
        effectIds: Array<String>,
        controlValues: Array<FloatArray>,
        bypasses: BooleanArray,
        mixes: FloatArray,
    ) {
        chains[trackId] = effectIds.mapIndexed { i, id ->
            org.paw.app.model.Effect(id, controlValues[i].toList(), bypasses[i], mixes[i])
        }
    }

    @Implementation
    fun setEffectParam(gen: Long, trackId: Int, unitIdx: Int, controlIdx: Int, value: Float) {
        // The running chain, kept as the engine would have it.
        val chain = chains[trackId] ?: return
        chains[trackId] = chain.mapIndexed { i, e ->
            if (i == unitIdx) e.copy(values = e.values.mapIndexed { p, v -> if (p == controlIdx) value else v }) else e
        }
    }

    @Implementation
    fun setEffectUnitState(gen: Long, trackId: Int, unitIdx: Int, bypass: Boolean, mix: Float) {
        val chain = chains[trackId] ?: return
        chains[trackId] = chain.mapIndexed { i, e -> if (i == unitIdx) e.copy(bypass = bypass, mix = mix) else e }
    }

    // ---- mixdown ----

    @Implementation
    fun mixdownBegin() {
    }

    @Implementation
    fun mixdownAddTrack(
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
    ) {
        if (isMaster) mixdownMasterIds = effectIds.toList()
        else {
            mixdownTracks += "$name fx=${effectIds.size} gain=$gain pan=$pan"
            mixdownClips[name] = paths.indices.map { Triple(java.io.File(paths[it]).name, timelineStarts[it], lengths[it]) }
        }
    }

    @Implementation
    fun mixdownRun(sampleRate: Int, outPath: String, bits: Int, exactFrames: Long): String {
        mixdownBits += bits
        if (exactFrames > 0) {
            mixdownFrames += exactFrames
            takeFrames[java.io.File(outPath).name] = exactFrames - mixdownShortBy
            java.io.File(outPath).writeBytes(ByteArray(64))
        }
        return mixdownError
    }

    @Implementation
    fun mixdownCancel() {
    }

    @Implementation
    fun mixdownPermille(): Int = 420

    @Implementation
    fun recordResultLoop(): LongArray = recordLoop

    @Implementation
    fun latencyTestStart(): Boolean = true

    @Implementation
    fun latencyTestState(): Int = 2

    @Implementation
    fun latencyTestResult(): Int = latencyResult

    @Implementation
    fun latencyTestCancel() {
    }

    @Implementation
    fun mixdownMeasure(sampleRate: Int, cancel: java.util.concurrent.atomic.AtomicBoolean): String =
        if (cancel.get()) "analysis cancelled"
        else measureQueue.poll()?.let { measureResponse.replace("-18.2", "$it") } ?: measureResponse
}

/** Mirrors EffectHost::catalogJson() for the eight built-ins, ids and names
 *  matching BuiltinEffects.cpp so saved chains resolve. */
private fun builtinCatalogJson(): String {
    fun port(name: String, def: Float, min: Float, max: Float, log: Boolean = false, int: Boolean = false) =
        JSONObject()
            .put("name", name)
            .put("def", def.toDouble())
            .put("min", min.toDouble())
            .put("max", max.toDouble())
            .put("log", log)
            .put("int", int)
            .put("toggle", false)

    fun plugin(id: String, name: String, ports: List<JSONObject>, stereo: Boolean = true) =
        JSONObject()
            .put("id", "builtin:$id")
            .put("name", name)
            .put("stereo", stereo)
            .put("ports", JSONArray(ports))

    return JSONArray(
        listOf(
            plugin("tap_deesser", "TAP DeEsser", listOf(
                port("Threshold Level [dB]", 0f, -50f, 10f),
                port("Frequency [Hz]", 5500f, 2000f, 16000f),
                port("Sidechain Filter", 0f, 0f, 1.01f, int = true),
                port("Monitor", 0f, 0f, 1.01f, int = true),
            ), stereo = false),
            plugin("tap_tubewarmth", "TAP TubeWarmth", listOf(
                port("Drive", 2.575f, 0.1f, 10f),
                port("Tape--Tube Blend", 10f, -10f, 10f),
            ), stereo = false),
            plugin(
                "paw_eq3", "PAW 3-Band EQ",
                listOf(
                    port("Low (dB)", 0f, -24f, 24f),
                    port("Mid (dB)", 0f, -24f, 24f),
                    port("Mid Freq (Hz)", 1000f, 125f, 8000f, log = true),
                    port("High (dB)", 0f, -24f, 24f),
                ),
            ),
            plugin(
                "paw_comp", "PAW Compressor",
                listOf(
                    port("Threshold (dB)", -15f, -60f, 0f),
                    port("Ratio (:1)", 4f, 1f, 16f, log = true),
                    port("Attack (ms)", 10f, 1f, 100f, log = true),
                    port("Release (ms)", 100f, 10f, 1000f, log = true),
                    port("Makeup (dB)", 0f, 0f, 24f),
                ),
            ),
            plugin(
                "paw_delay", "PAW Delay",
                listOf(
                    port("Time (ms)", 200f, 20f, 2000f, log = true),
                    port("Feedback (%)", 23.75f, 0f, 95f),
                    port("Mix (%)", 25f, 0f, 100f),
                    port("Low cut (Hz)", 20f, 20f, 2000f, log = true),
                    port("High cut (Hz)", 20_000f, 500f, 20_000f, log = true),
                    port("Spread (%)", 0f, 0f, 100f),
                    port("Bounce (0=Off 1=On)", 0f, 0f, 1f, int = true),
                ),
            ),
            plugin(
                "paw_reverb", "PAW Reverb",
                listOf(
                    port("Size (%)", 50f, 0f, 100f),
                    port("Damping (%)", 50f, 0f, 100f),
                    port("Pre-delay (ms)", 0f, 0f, 200f),
                    port("Mix (%)", 25f, 0f, 100f),
                ),
            ),
            plugin(
                "paw_chorus", "PAW Chorus",
                listOf(
                    port("Rate (Hz)", 0.7f, 0.05f, 10f, log = true),
                    port("Depth (%)", 50f, 0f, 100f),
                    port("Mix (%)", 25f, 0f, 100f),
                ),
            ),
            plugin(
                "paw_gate", "PAW Noise Gate",
                listOf(
                    port("Threshold (dB)", -60f, -80f, 0f),
                    port("Attack (ms)", 0.6f, 0.1f, 100f, log = true),
                    port("Hold (ms)", 125f, 0f, 500f),
                    port("Release (ms)", 100f, 10f, 1000f, log = true),
                ),
            ),
            plugin(
                "paw_limiter", "PAW Limiter",
                listOf(
                    port("Threshold (dB)", 0f, -24f, 0f),
                    port("Ceiling (dB)", 0f, -24f, 0f),
                    port("Release (ms)", 31.6f, 1f, 1000f, log = true),
                ),
            ),
            plugin(
                "paw_tplimiter", "PAW True Peak Limiter",
                listOf(
                    port("Threshold (dB)", 0f, -24f, 0f),
                    port("Ceiling (dB)", 0f, -24f, 0f),
                    port("Release (ms)", 31.6f, 1f, 1000f, log = true),
                ),
            ),
            plugin("paw_tune", "PAW Pitch Correction", listOf(
                port("Key", 0f, 0f, 11f), port("Scale", 0f, 0f, 6f), port("Speed (ms)", 40f, 4f, 400f, log = true),
                port("Amount (%)", 100f, 0f, 100f), port("Tuning (Hz)", 440f, 415f, 466f),
            )),
            plugin("paw_mud", "PAW Mud Guard", listOf(
                port("Frequency (Hz)", 346f, 150f, 800f, log = true),
                port("Most cut (dB)", 3f, 0f, 12f),
            )),
            plugin("paw_eq8", "PAW Graphic EQ", listOf("100 Hz", "200 Hz", "400 Hz", "800 Hz", "1.6 kHz", "3.2 kHz", "6.4 kHz", "12.8 kHz", "Level")
                .map { port("$it (dB)", 0f, -15f, 15f) }),
            plugin("paw_tremolo", "PAW Tremolo and Pan", listOf(
                port("Speed (Hz)", 0.87f, 0.05f, 15f, log = true), port("Spread (deg)", 180f, 0f, 180f), port("Depth (%)", 50f, 0f, 100f),
            )),
            plugin("paw_drive", "PAW Drive", listOf(
                port("Drive", 2.5f, 0f, 10f), port("Tone (Hz)", 3162f, 500f, 20_000f, log = true), port("Level (dB)", 0f, -24f, 24f),
            )),
            plugin("paw_doubler", "PAW Doubler", listOf(port("Depth (%)", 25f, 0f, 100f), port("Spread (%)", 100f, 0f, 100f))),
            plugin("paw_phaser", "PAW Phaser", listOf(
                port("Speed (Hz)", 0.18f, 0.05f, 8f, log = true), port("Resonance (0=Low 1=High)", 0f, 0f, 1f, int = true),
            )),
            plugin("paw_opto", "PAW Opto Compressor", listOf(
                port("Gain", 50f, 0f, 100f), port("Squeeze", 25f, 0f, 100f), port("Mode (0=Compress 1=Limit)", 0f, 0f, 1f, int = true),
            )),
            plugin("paw_gain", "PAW Gain", listOf(port("Gain (dB)", 0f, -24f, 24f))),
            plugin(
                "paw_filter", "PAW Filter",
                listOf(
                    port("Mode (0=LP 1=HP)", 0f, 0f, 1f, int = true),
                    port("Cutoff (Hz)", 20000f, 20f, 20000f, log = true),
                    port("Resonance (Q)", 0.707f, 0.707f, 16f, log = true),
                ),
            ),
        ),
    ).toString()
}
