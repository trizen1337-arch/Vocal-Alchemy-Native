package org.paw.app.snap

import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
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
        private var mixdownMaster: List<Pair<String, FloatArray>> = emptyList()

        /** With this set the mix has a loudness, and a master moves it: gain
         *  one to one, drive by less the harder it is pushed. */
        @Volatile var mixLufs: Double? = null

        /** How loud a track is that is rendered on its own, by its name, and the last one that was. */
        val trackLufs = java.util.concurrent.ConcurrentHashMap<String, Float>()
        /** What a track is made of, 15 bands against its loudness; it stands in the middle then. */
        val trackBands = java.util.concurrent.ConcurrentHashMap<String, List<Float>>()
        @Volatile private var lastTrack = ""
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

        /** The curves of a file, by name; hops of ten numbers (SoundMap.h). */
        val soundMaps = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()
        /** How long reading a stretch of them takes, ms, and how many stretches were read. */
        @Volatile var soundMapMs = 0L
        val soundMapReads = java.util.concurrent.atomic.AtomicInteger()

        /** The note heard and the one it is taken to. */
        @Volatile var readouts: List<Float> = emptyList()

        /** Whether an effect with a picture has something to show. */
        @Volatile var scopeOn = false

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

        /** How far behind the playhead the song comes out, for its effects. */
        var songLate = 0

        /** What toggleRecordSession answers: a REC_TOGGLE_* code. */
        var recordToggle = 2
        var recordLimit = 0L

        /** Why the parked recording stopped: REC_END_ASKED or REC_END_ROUTE. */
        var recEndReason = 0
        /** ST_REC_SILENT: how much of the take's end is nothing at all. */
        var recSilent = 0L
        var takeNote = ""
        /** What recoverTake finds behind a journal, by its name. */
        val recovered = HashMap<String, LongArray>()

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
        @Volatile var bankPaths: List<String> = emptyList()
        @Volatile var bankShapes: FloatArray = FloatArray(0)
        class Preview(
            val frames: List<Long>, val samples: List<Int>, val held: List<Int>, val loop: Long,
            val lead: Long, val clickFrames: Double, val clicksPerBar: Int, val clickAlong: Boolean,
        )
        @Volatile var preview: Preview? = null
        /** What ST_PREVIEW_POS says. */
        @Volatile var previewPos: Long = -1L
        /** What the deck was told: what, index, a, b. */
        val deck = java.util.Collections.synchronizedList(ArrayList<List<Float>>())
        @Volatile var deckPlace: Int = -1
        @Volatile var deckTurning: Boolean = false
        val triggers = java.util.Collections.synchronizedList(ArrayList<Pair<Int, Float>>())

        fun reset() {
            recordToggle = 2
            recordLimit = 0L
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
            songLate = 0
            recEndReason = 0
            recSilent = 0L
            takeNote = ""
            recovered.clear()
            playedDir = ""
            mixdownTracks.clear()
            measureQueue.clear()
            voiceLevels.clear()
            keys.clear()
            tempos.clear()
            soundMaps.clear()
            soundMapMs = 0L
            soundMapReads.set(0)
            readouts = emptyList()
            scopeOn = false
            renders.clear()
            renderError = ""
            renderGate = null
            peak = 0.5f
            bankSize = -1
            preview = null
            previewPos = -1L
            triggers.clear()
            deck.clear()
            deckPlace = -1
            deckTurning = false
            captureInputs.clear()
            recordRequests.clear()
            chains.clear()
            mixdownMasterIds = emptyList()
            mixLufs = null
            trackLufs.clear()
            trackBands.clear()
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
    fun songLateFrames(): Int = songLate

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
    fun setTrackVoice(gen: Long, trackId: Int, voice: Boolean) {}

    @Implementation
    fun setRouting(gen: Long, trackId: Int, routing: IntArray) {}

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
    fun setSamples(gen: Long, trackIds: IntArray, paths: Array<String>, srcStarts: LongArray, lengths: LongArray, shapes: FloatArray): Int {
        bankSize = paths.size
        bankPaths = paths.toList()
        bankShapes = shapes
        return paths.size
    }

    @Implementation
    fun deck(what: Int, index: Int, a: Float, b: Float) {
        deck += listOf(what.toFloat(), index.toFloat(), a, b)
    }

    @Implementation
    fun deckPlace(): Int = deckPlace

    @Implementation
    fun deckTurning(): Boolean = deckTurning

    @Implementation
    fun triggerSample(index: Int, velocity: Float) {
        triggers += index to velocity
    }

    @Implementation
    fun setHits(gen: Long, frames: LongArray, samples: IntArray, velocities: FloatArray, held: IntArray) {
    }

    @Implementation
    fun setPreview(
        gen: Long, frames: LongArray, samples: IntArray, velocities: FloatArray, held: IntArray, loopFrames: Long,
        lead: Long, clickFrames: Double, clicksPerBar: Int, clickAlong: Boolean,
    ) {
        preview = Preview(frames.toList(), samples.toList(), held.toList(), loopFrames, lead, clickFrames, clicksPerBar, clickAlong)
    }

    @Implementation
    fun mixdownSetSampler(
        trackIds: IntArray,
        paths: Array<String>,
        srcStarts: LongArray,
        lengths: LongArray,
        shapes: FloatArray,
        hitFrames: LongArray,
        hitSamples: IntArray,
        hitVelocities: FloatArray,
        hitHeld: IntArray,
    ) {
    }

    @Implementation
    fun setLoop(gen: Long, enabled: Boolean, startFrame: Long, endFrame: Long) {
    }

    // ---- record ----

    @Implementation
    fun toggleRecordSession(gen: Long, dir: String, baseName: String, countInFramesIfStopped: Long, frameLimit: Long): Int {
        recordLimit = frameLimit
        countIn = countInFramesIfStopped
        recordRequests += captureInputs.filterValues { it }.keys.toSet()
        return recordToggle
    }

    @Implementation
    fun setTakeNote(note: String) { takeNote = note }

    @Implementation
    fun recoverTake(journal: String, out: String): LongArray {
        val r = recovered[java.io.File(journal).name] ?: return LongArray(6)
        if (r[0] > 0 && r[5] == 0L) { java.io.File(out).writeText("whole"); takeFrames[java.io.File(out).name] = r[0] }
        return r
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
        dst[ST_PREVIEW_POS] = previewPos
        dst[ST_REC_RESULT_READY] = if (recordResult != null) 1L else 0L
        dst[org.paw.app.ST_REC_END_REASON] = recEndReason.toLong()
        dst[org.paw.app.ST_REC_SILENT] = recSilent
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
    fun soundMap(path: String, srcStart: Long, hopFrames: Int, firstHop: Long, hops: Int): FloatArray {
        val all = soundMaps[java.io.File(path).name] ?: return FloatArray(0)
        soundMapReads.incrementAndGet()
        if (soundMapMs > 0) Thread.sleep(soundMapMs)
        val from = ((srcStart / hopFrames + firstHop) * 10).coerceAtMost(all.size.toLong()).toInt()
        return all.copyOfRange(from, minOf(all.size.toLong(), from + hops * 10L).toInt())
    }

    /** Where it was asked for: finding the exact place is the engine's, and tools/soundmap_sanity.cpp holds it to it. */
    @Implementation
    fun cutSpots(path: String, frames: LongArray, kinds: IntArray): LongArray = frames.copyOf()

    /** A voice of sorts, for the Picture EQ's background. */
    @Implementation
    fun effectScope(trackId: Int, unitIdx: Int, out: FloatArray): Boolean {
        if (!scopeOn) return false
        for (i in out.indices) out[i] = (1..40).sumOf { h -> kotlin.math.sin(2 * Math.PI * 130.0 * h * i / 48000 + h * h) * 0.2 / h }.toFloat()
        return true
    }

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
        voice: Int,
        routing: IntArray,
    ) {
        if (isMaster) {
            mixdownMasterIds = effectIds.toList()
            mixdownMaster = effectIds.zip(controlValues.toList())
        }
        else {
            mixdownTracks += "$name fx=${effectIds.size} gain=$gain pan=$pan"
            lastTrack = name
            mixdownClips[name] = paths.indices.map { Triple(java.io.File(paths[it]).name, timelineStarts[it], lengths[it]) }
        }
    }

    @Implementation
    fun mixdownRun(sampleRate: Int, outPath: String, bits: Int, exactFrames: Long): String {
        mixdownBits += bits
        if (exactFrames > 0) {
            mixdownFrames += exactFrames
        }
        if (mixdownError.isNotEmpty()) return mixdownError
        val file = java.io.File(outPath)
        if (exactFrames > 0) takeFrames[file.name] = exactFrames - mixdownShortBy
        // A successful render must leave a file for the controller to finish atomically.
        file.writeBytes(ByteArray(64))
        return ""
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
        else mixLufs?.let { mix ->
            val gain = mixdownMaster.firstOrNull { it.first == "builtin:paw_gain" }?.second?.get(0) ?: 0f
            val drive = mixdownMaster.lastOrNull { it.first == "builtin:paw_maximizer" }?.second?.get(0) ?: 0f
            measureResponse.replace("-18.2", "${mix + gain + drive - maxOf(0f, drive - 4f) * 0.35f}")
        } ?: measureQueue.poll()?.let { measureResponse.replace("-18.2", "$it") } ?: measureResponse

    /** A minute of an even song, quieter at first. */
    @Implementation
    fun listenTo(path: String, cancel: java.util.concurrent.atomic.AtomicBoolean): FloatArray {
        if (java.io.File(path).name == "mix-part.wav") trackLufs[lastTrack]?.let { own ->
            val shape = trackBands[lastTrack]
            return (listOf(own, -3f, if (shape == null) -12f else -60f) + (shape?.map { own + it } ?: List(15) { own - 4f - it * 2.6f }) + (0 until 20).flatMap { listOf(own, -3f) }).toFloatArray()
        }
        val lufs = (mixLufs ?: return FloatArray(0)).toFloat()
        val stretches = (0 until 20).flatMap { listOf(lufs + (if (it < 4) -6f else 1f), -3f) }
        return (listOf(lufs, -3f, -12f) + List(15) { -28f - it * 0.8f } + stretches).toFloatArray()
    }
}

/** The engine's own list: tools/effect_catalog.cpp writes the file, and
 *  tools/host_checks.sh fails when the two differ. */
private fun builtinCatalogJson(): String =
    ShadowEngine::class.java.classLoader!!.getResource("effects.json")!!.readText()
