package org.paw.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import java.io.File
import java.text.SimpleDateFormat
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.reflect.KProperty
import kotlin.time.Duration
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.paw.app.model.ChopSettings
import org.paw.app.model.Chopped
import org.paw.app.model.Clip
import org.paw.app.model.deleteWindow
import org.paw.app.model.duplicateLane
import org.paw.app.model.CypherLoop
import org.paw.app.model.CypherPlan
import org.paw.app.model.CypherVerse
import org.paw.app.model.asCypher
import org.paw.app.model.findCypherLoop
import org.paw.app.model.under
import org.paw.app.model.LyricCue
import org.paw.app.model.VocalProfile
import org.paw.app.model.VocalRead
import org.paw.app.model.STACK_STEP
import org.paw.app.model.buildVocalStack
import org.paw.app.model.VocalPhrase
import org.paw.app.model.compPhrase
import org.paw.app.model.cuesFor
import org.paw.app.model.matchCues
import org.paw.app.model.inPhrase
import org.paw.app.model.validLyricCues
import org.paw.app.model.HARMONY_ID
import org.paw.app.model.LibraryEffect
import org.paw.app.model.TIMED
import org.paw.app.model.harmoniesIn
import org.paw.app.model.NoteLength
import org.paw.app.model.inTime
import org.paw.app.model.Hit
import org.paw.app.model.PadFill
import org.paw.app.model.PadPiece
import org.paw.app.model.Pattern
import org.paw.app.model.filledWith
import org.paw.app.model.padFrames
import org.paw.app.model.Sample
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.TRACK_BUS
import org.paw.app.model.MAX_BUSES
import org.paw.app.model.hasMixRouting
import org.paw.app.model.routingWords
import org.paw.app.model.sameRouting
import org.paw.app.model.validRouting
import org.paw.app.model.withoutMixTrack
import org.paw.app.model.stemPlan
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.TICKS_PER_QUARTER
import org.paw.app.model.STARTER_FONT
import org.paw.app.model.Sound
import org.paw.app.model.SoundFont
import org.paw.app.model.SoundStore
import org.paw.app.model.Note
import org.paw.app.model.NoteGrid
import org.paw.app.model.MIN_NOTE_TICKS
import org.paw.app.model.MAX_PART_BARS
import org.paw.app.model.tidied
import org.paw.app.model.barStartFrame
import org.paw.app.model.framesPerBar
import org.paw.app.model.framesPerSongBeat
import org.paw.app.model.defaultGrouping
import org.paw.app.model.Jammed
import org.paw.app.model.Struck
import org.paw.app.model.layDown
import org.paw.app.model.tempoPlayed
import org.paw.app.model.Effect
import org.paw.app.model.INPUT_CH1
import org.paw.app.model.INPUT_NONE
import org.paw.app.model.InputDevice
import org.paw.app.model.InputOption
import org.paw.app.model.inputFrom
import org.paw.app.model.MAKE_ROOM_ID
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.isVoice
import org.paw.app.model.MIN_CLIP_FRAMES
import org.paw.app.model.PluginInfo
import org.paw.app.model.ProjectStore
import org.paw.app.model.RENDER_MARGIN_FRAMES
import org.paw.app.model.RACK_VOICE_DB
import org.paw.app.model.Rack
import org.paw.app.model.SaidSound
import org.paw.app.model.readSound
import org.paw.app.model.Render
import org.paw.app.model.asRack
import org.paw.app.model.scaled
import org.paw.app.model.shownEffects
import org.paw.app.model.withRack
import org.paw.app.model.withTune
import org.paw.app.model.tune
import org.paw.app.model.tuneSlot
import org.paw.app.model.StylePick
import org.paw.app.model.Tune
import org.paw.app.model.TuneStyle
import org.paw.app.model.TuneScale
import org.paw.app.model.TUNE_ID
import org.paw.app.model.withShownEffects
import org.paw.app.model.isRenderedTake
import org.paw.app.model.FIRST_KIT
import org.paw.app.model.KIT_PREFIX
import org.paw.app.model.Kit
import org.paw.app.model.KitStore
import org.paw.app.model.SAMPLE_RATE
import org.paw.app.model.SHAPE_STRIDE
import org.paw.app.model.tapTick
import org.paw.app.model.Song
import org.paw.app.model.Track
import org.paw.app.model.VocalRack
import org.paw.app.model.MasterReference
import org.paw.app.model.beforeMastering
import org.paw.app.model.castOf
import org.paw.app.model.toJson
import org.paw.app.model.MixMeasurement
import org.paw.app.model.MAX_CLIP_GAIN
import org.paw.app.model.MAX_PADS_FRAMES
import org.paw.app.model.MAX_PAD_GAIN
import org.paw.app.model.clampFades
import org.paw.app.model.cutTake
import org.paw.app.model.encodeM4a
import org.paw.app.model.songTitle
import org.paw.app.model.withMastering
import org.paw.app.model.withUids
import org.paw.app.model.movedTo
import org.paw.app.model.parseEffectCatalog
import org.paw.app.model.trimmedLeft
import org.paw.app.model.trimmedRight
import org.paw.app.model.importTake
import org.paw.app.model.withFades

/** Transport poll interval; also the reconciliation loop's cadence. */
private const val POLL_MS = 33L
private const val HIDDEN_POLL_MS = 400L

/**
 * A snapshot state that writes through to [AppPrefs] on every set: the UI can
 * read it in composition, and the setting is on disk before the frame is.
 */
private class PrefState<T>(initial: T, private val persist: (T) -> Unit) {
    private val state = mutableStateOf(initial)

    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        state.value = value
        persist(value)
    }
}

/** A take's waveform: the lowest and the highest of every [bucketFrames]
 *  frames, as square roots, [FULL] being full scale. */
class PeakData(val data: ShortArray, val bucketFrames: Int, val frames: Long) {
    /** This same waveform in buckets four times as wide. */
    private val coarser: PeakData? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val n = data.size / 2
        if (n < 256) null else {
            val out = ShortArray((n + 3) / 4 * 2)
            for (i in 0 until out.size / 2) {
                var lo = 0
                var hi = 0
                for (b in 4 * i until minOf(4 * i + 4, n)) {
                    if (data[2 * b] < lo) lo = data[2 * b].toInt()
                    if (data[2 * b + 1] > hi) hi = data[2 * b + 1].toInt()
                }
                out[2 * i] = lo.toShort()
                out[2 * i + 1] = hi.toShort()
            }
            PeakData(out, bucketFrames * 4, frames)
        }
    }

    /** The widest buckets that still put two in a pixel: fine peaks close up,
     *  and no peak skipped from far away. */
    fun levelFor(framesPerPx: Float): PeakData {
        var level = this
        while (level.bucketFrames * 8 <= framesPerPx) level = level.coarser ?: return level
        return level
    }

    companion object { const val FULL = 32767f }
}

/** One take WAV in the project's audio dir (take pool browser). */
data class TakeEntry(
    val rel: String,      // "audio/<name>", as clips reference it
    val name: String,
    val frames: Long,
    val usedBy: Int,      // live clip references (0 = not on the timeline)
    val file: File,
)

/** The output route's key when nothing is plugged in or paired. */
const val PHONE_SPEAKER = "phone"

/** How long a take ended by a device change waits for the new route before
 *  the singer is told it stopped. Reopening takes a few hundred ms; Bluetooth
 *  can take seconds to settle. */
private const val RESUME_WAIT_MS = 5_000L

/** Three tenths of a second of nothing at all: longer than any hiccup, shorter than a word. */
private const val DEAD_FRAMES = 14_400L

/** Behind the name of a take that isn't safely in a saved song yet: see TakeJournal in WavFile.h. */
private const val JOURNAL = ".rec"

/** What the loudest moment of a take is brought to when its boost was too much: 1 dB under full scale. */
private const val FULL_TAKE = 0.89f

/** Before a take: the question about "Quiet while recording", or a word about Do Not Disturb. */
enum class QuietQuestion { Ask, Remind }

/** Said once for as long as the app runs, or the page is open. */
internal var quietSaid = false

/** What the share button can make. */
/** How a verse for a cypher is told from a mix, by its name. */
internal const val VERSE_FILE = " verse.wav"

enum class ExportKind(val title: String) {
    Wav16("WAV, 16-bit"),
    Wav24("WAV, 24-bit"),
    M4a("M4A, small to send"),
    Stems("Stems, one WAV per track or group"),
    DryStems("Dry stems, no effects"),
    /** Only in a song made for a cypher: the voice with its effects, as long as everybody's. */
    Verse("Your verse, for the cypher"),
}

// Owns the open song: every edit rewrites the immutable model, saves the
// manifest, and pushes the affected slice to the native engine. Recorded takes
// on disk are never modified or deleted by any path in this class.
//
// The engine is a process singleton, so this instance's generation id tags
// every song-scoped call it makes; once another song opens, the engine drops
// anything still arriving from here. Its coroutines live on a scope created in
// start() and cancelled in stop(), so nothing can outlive the controller.
class SongController(
    private val context: Context,
    private val store: ProjectStore,
    val projectDir: File,
    initial: Song,
) {
    private companion object {
        /** Process-wide monotonic song generation; 0 is "no song open". */
        val songGenerations = AtomicLong(0)

        /** Until the output says better: 20 ms. */
        const val DEFAULT_OUTPUT_LATENCY = 960

        /** Songs to match to that are kept. */
        const val MAX_REFERENCES = 12

        /** Longest slice a pad holds in memory: 30 s, about 11.5 MB. */
        const val MAX_SAMPLE_FRAMES = org.paw.app.model.MAX_PAD_FRAMES

        /** Pads a finger can still tell apart on a phone. */
        const val MAX_PADS = org.paw.app.model.MAX_PADS

        /** Bank and hit pushes run one at a time, so a slow bank load can
         *  never land after the hits that were computed for the next one. */
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val samplerIo = Dispatchers.IO.limitedParallelism(1)

        /** Finest waveform bucket: enough to see a breath when cutting. */
        const val PEAK_FRAMES = 64

        /** A pause this long, and what is played next is something new. */
        const val JAM_PAUSE_MS = 4_000L
        const val MOST_JAMMED = 1_024

        /** Longest clip an edit is rendered for: it is held in memory. */
        const val MAX_RENDER_SECONDS = 8 * 60
        /** Taking the beat out holds the stretch in memory a few times over. */
        const val MAX_BEAT_REMOVAL_SECONDS = 5 * 60

        /** How long the recording service may take to come up. */
        const val SERVICE_WAIT_MS = 2_000L

        /** Names given by [toggleNativeRecord], so older ones never match. */
        val LIVE_TAKE = Regex("take_\\d{8}-\\d{6}-\\w+_t\\d+\\.wav")

        // JNI offline builder is process-wide; serialize across projects,
        // even when a closed project still has analysis finishing on IO.
        val offlineRenderMutex = Mutex()
    }

    /** Turned up by more than this, a take brings the room's hiss along. */
    private val HISSY_GAIN = 63f

    private val gen: Long = songGenerations.incrementAndGet()
    private var scope: CoroutineScope? = null
    private val prefs = AppPrefs.of(context)

    var song: Song by mutableStateOf(initial.withoutStackedPatterns().withUids())
        private set

    // Engine state is split by how fast it moves, so a meter twitch can't
    // recompose the timeline: playhead and capture length are scalars, meters a
    // map keyed by track (one entry, one meter bar), the rest one value on
    // change.
    var playheadFrame: Long by mutableLongStateOf(0L)
        private set
    var recFrames: Long by mutableLongStateOf(0L)
        private set
    var masterPeak: Float by mutableFloatStateOf(0f)
        private set
    val meters: SnapshotStateMap<Int, Float> = mutableStateMapOf()
    var status: EngineStatus by mutableStateOf(EngineStatus())
        private set

    /** Dropouts, speaker buffer and how hearing yourself is doing. */
    var audioHealth: AudioHealth by mutableStateOf(AudioHealth())
        private set
    var message: String? by mutableStateOf(null)
    var selectedClip: Pair<Int, Int>? by mutableStateOf(null)  // trackId to clipId

    /** The track the panels act on: a track id or MASTER_TRACK_ID. Selecting
     *  a clip selects its track too. */
    var selectedTrack: Int? by mutableStateOf(null)

    // A one-tap Record may first need to open the selected track's input.
    // Never start later after cancellation, timeout, or song closure.
    private var pendingRecordTrack: Int? by mutableStateOf(null)
    private data class LyricRun(val words: VocalPhrase, val passes: Int)
    private var pendingPhrase: LyricRun? = null
    var passGoal by mutableIntStateOf(0)
        private set
    var passFrames by mutableLongStateOf(0L)
        private set
    private var passDelay = 0L
    val currentPass: Int get() = if (passFrames <= 0L) 0 else
        (1 + (recFrames - passDelay).coerceAtLeast(0L) / passFrames).toInt().coerceAtMost(passGoal)
    private var pendingRecordGeneration = 0L
    val startingRecord: Boolean get() = pendingRecordTrack != null
    var exporting: Boolean by mutableStateOf(false)
    data class CompletedExport(val file: File, val forPost: Boolean, val trackOnly: Boolean = false)
    var lastExport: CompletedExport? by mutableStateOf(null)

    /** Why the song on disk is behind the one on screen, or null when it is
     *  not. Stays up until a save goes through. */
    var saveError: String? by mutableStateOf(null)
        private set

    /** The take [retake] would do over: the last one, until something else is
     *  recorded or it leaves the timeline. */
    private data class LastTake(val trackId: Int, val clipIds: Set<Int>, val from: Long)

    private var lastTake: LastTake? by mutableStateOf(null)

    /** Set while [retake] waits for the running take to land. */
    private var retakeWhenPlaced = false

    /** What the phone mic's boost was when the running take started. */
    private var takeGain = 1f

    // ---- undo / redo ----
    // Snapshots of the immutable Song; cheap because every edit is a copy()
    // anyway. Continuous gestures push once at gesture start (beginGesture),
    // discrete edits push themselves.

    private val undoStack = ArrayDeque<Song>()
    private val redoStack = ArrayDeque<Song>()
    var canUndo: Boolean by mutableStateOf(false)
        private set
    var canRedo: Boolean by mutableStateOf(false)
        private set

    // ---- a song made together ----

    /** Turns, sending and what others wrote; null for a song of one's own. */
    var shared: SharedDesk? by mutableStateOf(null)

    /** Set while somebody else is in the studio with this song: it can be
     *  heard and looked at, and nothing about it changes. Says who. */
    var lookOnly: String? by mutableStateOf(null)

    /** The song without what somebody who only listens may switch. */
    private fun Song.toLookAt() = copy(
        loopStart = 0, loopEnd = 0, loopEnabled = false, clickEnabled = false, countInBars = 0, micBoostDb = 0f,
        tracks = tracks.map { it.copy(mute = false, solo = false, armed = false, monitor = false) },
    )

    /** False, with the reason said, for a change that isn't theirs to make now. */
    private fun mayBecome(next: Song): Boolean {
        val who = lookOnly ?: return true
        if (next === song || next.toLookAt() == song.toLookAt()) return true
        refuse(who, next)
        return false
    }

    private fun refuse(who: String, next: Song? = null) {
        message = "$who is in the studio. You can change things when it's your turn"
        // What was already sent to the engine on the way here goes back to how the song is.
        scope?.launch {
            for (t in next?.tracks.orEmpty()) if (song.track(t.id) == null) Engine.removeTrack(gen, t.id)
            syncAllToEngine()
        }
    }

    /** True when somebody else has the studio, which is said. */
    private fun notMyTurn(): Boolean { val who = lookOnly ?: return false; refuse(who); return true }

    /** The song as it came from somebody else, in the place of this one, while it is open. */
    internal fun follow(next: Song) {
        stopComparing()
        stopPreview()
        if (status.transport != TRANSPORT_STOPPED) stopAll()
        undoStack.clear()
        redoStack.clear()
        swap(next.withUids(), theirs = true)
    }

    /** Words others wrote, put into the lyrics; what is timed stays timed. */
    internal fun addWords(words: List<org.paw.app.model.SharedWords>) {
        if (words.isEmpty() || lookOnly != null) return
        setLyrics(org.paw.app.model.mergedWords(song.lyrics, words))
        wordsDone()
    }

    /** The song as it sounds, into [out], for the others to hear without the studio. */
    internal suspend fun mixInto(out: File): Boolean {
        if (exporting || measuring || song.endFrame == 0L) return false
        val snapshot = song
        exporting = true
        exportCancelled.set(false)
        return try {
            withContext(Dispatchers.IO) { offlineRenderMutex.withLock { prepareMixdown(snapshot, snapshot.master); run(out, 16) } }
            true
        } catch (e: java.io.IOException) {
            false
        } finally {
            exporting = false
        }
    }

    private fun pushUndo(prev: Song = song) {
        if (lookOnly != null) return
        undoStack.addLast(prev)
        while (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        canUndo = true
        canRedo = false
    }

    /** Call once when a slider/drag gesture starts; the gesture then edits freely. */
    fun beginGesture() = pushUndo()

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(song)
        step(prev)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(song)
        step(next)
    }

    private fun step(to: Song) {
        val words = wordSteps.any { it === to }
        // The way back has to know the words as well.
        if (words) wordSteps += song
        while (wordSteps.size > 40) wordSteps.removeAt(0)
        wordsFrom = null
        timingAsked = null
        applySnapshot(to, words)
    }

    private fun applySnapshot(snapshot: Song, words: Boolean = false) {
        endAudition()
        stopComparing()
        val s = snapshot.keepingSettingsOf(song).let { if (words) it.copy(lyrics = snapshot.lyrics, lyricCues = snapshot.lyricCues) else it }
        // A recording deleted since then has to be back before its clips are.
        restoreMissingTakes(s)
        swap(s)
    }

    /** Another song altogether in the place of this one, with nothing to undo:
     *  for "Make a beat", whose song is nobody's yet. */
    internal fun become(next: Song) {
        stopComparing()
        stopPreview()
        if (status.transport != TRANSPORT_STOPPED) stopAll()
        undoStack.clear()
        redoStack.clear()
        swap(next.withUids())
    }

    /** Every fader down by [db], with nothing to undo: for "Make a beat" too. */
    internal fun turnDown(db: Float) {
        val was = song
        saveSettings(was.copy(tracks = was.tracks.map { it.copy(gain = it.gain * 10f.pow(-db / 20f)) }))
        for (t in song.tracks) syncDiff(was.track(t.id), t)
    }

    private fun swap(s: Song, theirs: Boolean = false) {
        if (!theirs && !mayBecome(s)) return
        val prev = song
        // Tracks present in the engine but absent in the snapshot must go.
        for (t in prev.tracks) if (s.track(t.id) == null) Engine.removeTrack(gen, t.id)
        song = s
        if (theirs) saveFlow.value = PendingSave(s, ProjectStore.nextSave()) else queueSave(s)
        for (t in s.tracks) syncDiff(prev.track(t.id), t)
        syncDiff(prev.master, s.master)
        syncMetronome()
        syncLoop()
        syncSampler()
        syncInstruments()
        selectedClip = selectedClip?.takeIf { (tid, cid) ->
            s.track(tid)?.clips?.any { it.id == cid } == true
        }
        selectedTrack = selectedTrack?.takeIf { s.track(it) != null }
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    // ---- device routing ----
    // The engine opens whichever device the armed tracks reference. A track on
    // any other device reads as "no input" until that device is the open one.

    /** Connected input/output endpoints, refreshed by the activity. */
    var inputOptions: List<InputOption> by mutableStateOf(emptyList())
    var outputOptions: List<DeviceOption> by mutableStateOf(emptyList())

    /** The input stream that is actually open. */
    var currentInput: InputDevice by mutableStateOf(InputDevice.None)
        private set
    val inputIsUsb: Boolean get() = currentInput.isUsb

    /** Output route preference: "" = auto, else an OutputDevice key. */
    var outputDevice: String by PrefState(prefs.outputDevice) { prefs.outputDevice = it }
        private set

    /**
     * The route the open output stream actually landed on. AUTO resolves to a
     * concrete one, and latency compensation is per route.
     */
    var activeOutputRoute: String by mutableStateOf("")
        private set

    /** Picking what Automatic lands on anyway leaves it on Automatic, so that
     *  headphones plugged in later are found. */
    fun setOutputRoute(key: String) {
        outputDevice = if (key == outputOptions.firstOrNull()?.key) "" else key
    }

    // ---- per-song settings ----
    // Click, count-in and the phone mic boost live in the song, so every song
    // keeps its own.

    /** Mic boost in dB; the phone mic is far too quiet without it. */
    val micBoostDb: Float get() = song.micBoostDb

    val clickEnabled: Boolean get() = song.clickEnabled

    val countInBars: Int get() = song.countInBars

    private fun saveSettings(s: Song) {
        if (!mayBecome(s)) return
        val named = s.withUids()
        song = named
        queueSave(named)
    }

    /** Hands the song to the writer. The place in line is taken here, at the
     *  edit, so a save that waited can never overwrite a later one. */
    private fun queueSave(s: Song) {
        // What somebody only looking at a shared song switches is for this visit.
        if (lookOnly != null) return
        saveFlow.value = PendingSave(s, ProjectStore.nextSave())
    }

    /** Tries again after a failed save, from the button that reports it. */
    fun retrySave() = queueSave(song)

    private fun restoreMissingTakes(s: Song) {
        val used = s.tracks.flatMapTo(HashSet()) { t -> t.clips.map { it.take } + t.samples.map { it.take } }
        for (take in used) if (take.isNotEmpty() && !take.startsWith(KIT_PREFIX) && !File(projectDir, take).exists()) store.restoreTake(projectDir, take)
    }

    /** Text is project metadata, not a timeline edit; audio keeps running. */
    fun setLyrics(text: String) {
        if (song.lyrics == text) return
        // Always from the words as they were before this round of writing: what is taken out and
        // written in again a moment later is the same line, with its timing.
        val from = wordsFrom ?: song.also { wordsFrom = it }
        timingAsked = null
        saveSettings(song.copy(lyrics = text, lyricCues = from.cuesFor(text)))
    }
    private var wordsFrom: Song? = null

    /** Whether the timing of these lines still holds, or the words of timed lines are gone: for who wrote them to say.
     *  Until then nothing is taken off. */
    data class TimingAsked(val unclear: List<Int>, val lost: Int)
    var timingAsked: TimingAsked? by mutableStateOf(null)
        private set

    /** The writing is done, for now. What it did to the timing can be undone, words and all. */
    fun wordsDone() {
        val from = wordsFrom ?: return
        wordsFrom = null
        val now = from.matchCues(song.lyrics)
        if (now.unclear.isEmpty() && now.lost == 0) return
        val before = song.copy(lyrics = from.lyrics, lyricCues = from.lyricCues)
        pushUndo(before)
        wordSteps += before
        if (now.unclear.isNotEmpty() || now.lostUnclear > 0) timingAsked = TimingAsked(now.unclear, now.lostUnclear)
    }
    /** Steps back that bring the words back too. Every other one leaves them alone. */
    private val wordSteps = ArrayList<Song>()

    fun keepTiming() { timingAsked = null }
    fun dropTiming() {
        val lines = timingAsked?.unclear ?: return
        timingAsked = null
        pushUndo()
        saveSettings(song.copy(lyricCues = song.lyricCues.filterNot { it.line in lines }))
    }

    /** Use the position the singer heard, including Bluetooth and effect delay. */
    fun lyricFrame(): Long = if (status.transport == TRANSPORT_STOPPED) livePlayhead()
        else takeFrame(android.os.SystemClock.uptimeMillis()).coerceAtLeast(0)

    /** An undoable timing edit. A null start releases just this line. */
    fun setLyricCue(line: Int, start: Long?, end: Long = 0L): Boolean {
        val rest = song.lyricCues.filterNot { it.line == line }
        val next = song.copy(lyricCues = if (start == null) rest else (rest + LyricCue(line, start, end)).sortedBy { it.line })
        if (!next.validLyricCues()) {
            message = "Keep each line between the end of the previous line and the next cue"
            return false
        }
        if (song.lyricCues != next.lyricCues) {
            wordsFrom = null
            pushUndo()
            saveSettings(next)
        }
        return true
    }

    private fun canWorkOnPhrase(): Boolean = !exporting && !measuring && !latencyTesting &&
        !startingRecord && recordingNotes == null && recordingPads == null && resumeTake == null &&
        !captureActiveNow() && stateBuf[ST_REC_RESULT_READY] == 0L

    fun recordLyric(trackId: Int, phrase: VocalPhrase, passes: Int = 0) {
        if (passes !in 0..8) return
        if (!canWorkOnPhrase()) return
        val track = song.track(trackId) ?: return
        if (track.backing || track.kind != TRACK_AUDIO || track.id == MASTER_TRACK_ID) return
        if (phrase.start < 0 || phrase.length < MIN_CLIP_FRAMES) return
        selectedTrack = trackId
        selectedClip = null
        startOrStopRecording(false, LyricRun(phrase, passes))
    }

    // The take picker has its own temporary loop. Auditions change only what
    // the engine hears, never the song, the undo stack or a saved project.
    private data class Audition(val trackId: Int, val returnTo: Long, /** Without the track's effects, level and side. */ val bare: Boolean = false)
    private var audition: Audition? by mutableStateOf(null)
    /** A take, a piece or a preview is played in the place of its track. */
    internal val tryingOut: Boolean get() = audition != null

    fun auditionPhrase(trackId: Int, clipId: Int?, phrase: VocalPhrase): Boolean {
        if (phrase.start < 0 || phrase.length < MIN_CLIP_FRAMES) return false
        val track = song.track(trackId) ?: return false
        if (track.kind != TRACK_AUDIO || track.backing || trackId == MASTER_TRACK_ID) return false
        val heard = if (clipId == null) track else song.compPhrase(trackId, clipId, phrase) ?: return false
        return auditionTrack(heard, phrase)
    }

    /** Has the engine loop [part] with [heard] in the place of its track, or that track [alone]. */
    internal fun auditionTrack(heard: Track, part: VocalPhrase, alone: Boolean = false, bare: Boolean = false): Boolean {
        if (!canWorkOnPhrase()) return false
        if (audition?.trackId != heard.id || audition?.bare != bare) endAudition()
        if (!requestFocus()) return false
        if (audition == null) {
            audition = Audition(heard.id, livePlayhead(), bare)
            if (bare) syncChain(heard)
        }
        stopPreview()
        Engine.transportStopAll()
        syncClips(heard)
        syncParams(if (alone) heard.copy(solo = true, mute = false) else heard)
        val from = (part.start - SAMPLE_RATE / 4).coerceAtLeast(0)
        val to = maxOf(part.end + SAMPLE_RATE / 4, from + SAMPLE_RATE)
        Engine.setLoop(gen, true, from, to)
        seek(from)
        if (Engine.transportPlayAfter(0)) return true
        endAudition()
        return false
    }

    fun endAudition() {
        val before = audition ?: return
        audition = null
        Engine.transportStopAll()
        song.track(before.trackId)?.let { syncClips(it); syncParams(it); if (before.bare) syncChain(it) }
        syncLoop()
        seek(before.returnTo)
        abandonFocus()
    }

    /** Plays [piece] the way a pad would: the recording itself with the piece's level and fades, without the effects of
     *  the track it lies on. It goes round until [endAudition]. */
    internal fun auditionPad(trackId: Int, piece: PadPiece): Boolean {
        val track = song.track(trackId) ?: return false
        val s = piece.sound
        fun frames(ms: Float) = (ms * SAMPLE_RATE / 1000f).toLong()
        val clip = Clip(id = -1, take = s.take, start = piece.start, srcStart = s.srcStart, length = s.length, fadeIn = frames(s.fadeIn), fadeOut = frames(s.fadeOut), gain = s.gain)
        return auditionTrack(track.copy(clips = listOf(clip), effects = emptyList(), gain = 1f, pan = 0f), VocalPhrase(clip.start, clip.end), alone = true, bare = true)
    }

    // ---- AutoChop: see ChopDesk ----

    /** The page's helper; null, with the reason said, while nothing may be cut. */
    internal fun openChop(trackId: Int, clipId: Int, level: Boolean, settings: ChopSettings): ChopDesk? {
        val scope = scope ?: return null
        if (!canWorkOnPhrase()) {
            message = "Finish the recording or export first"
            return null
        }
        return ChopDesk(this, scope, trackId, clipId, level, settings)
    }

    /** A take has the phone to itself: nothing else may read files or work. */
    internal val takeRunning: Boolean get() = captureActiveNow() || startingRecord

    // Suspending because the browser fetches the file first.
    internal suspend fun chopMap(take: String, from: Long, hop: Int, first: Long, hops: Int): FloatArray = Engine.soundMap(absPath(take), from, hop, first, hops)
    internal suspend fun chopSpots(take: String, frames: LongArray, kinds: IntArray): LongArray = Engine.cutSpots(absPath(take), frames, kinds)
    internal suspend fun chopTempo(take: String, from: Long, length: Long): Float? = Engine.findTempo(absPath(take), from, length).getOrNull(0)

    /** Puts a chopped clip into the song as one step to undo, if the song is still [seen], the one it was made from. */
    internal fun putChop(seen: Song, next: Chopped, trackId: Int): Boolean {
        endAudition()
        if (!canWorkOnPhrase()) {
            message = "Finish the recording or export first"
            return false
        }
        if (notMyTurn()) return false
        if (song.track(trackId)?.clips != seen.track(trackId)?.clips) return false
        val track = next.song.track(trackId) ?: return false
        stopComparing()
        pushUndo()
        commit(song.withTrack(song.track(trackId)!!.copy(clips = track.clips)).copy(nextClipId = maxOf(song.nextClipId, next.song.nextClipId)), track)
        next.pieces.firstOrNull { it != null }?.let { selectClip(trackId, it) } ?: run { selectedClip = null }
        return true
    }

    fun keepPhrase(trackId: Int, clipId: Int, phrase: VocalPhrase): Boolean {
        endAudition()
        if (!canWorkOnPhrase()) return false
        val take = song.compPhrase(trackId, clipId, phrase) ?: return false
        if (take == song.track(trackId)) return true
        pushUndo()
        commit(song.withTrack(take).copy(nextClipId = song.nextClipId + 1), take)
        selectClip(trackId, take.clips.last().id)
        return true
    }

    var vocalProfile by PrefState(prefs.vocalProfile) { prefs.vocalProfile = it }

    /** The same measurements used for racks, confined to the selected pass.
     *  The waveform cache is square-root encoded. Restore amplitude before
     *  measuring timing or quiet stretches. */
    internal suspend fun readVocal(clip: Clip, part: VocalPhrase): VocalRead? = withContext(Dispatchers.IO) {
        val from = clip.srcStart + part.start - clip.start
        if (from < 0 || part.length !in MIN_CLIP_FRAMES..(120L * SAMPLE_RATE) ||
            part.start < clip.start || part.end > clip.end) return@withContext null
        val peaks = peaksFor(clip.take) ?: return@withContext null
        if (from + part.length > peaks.frames) return@withContext null
        val shape = FloatArray((part.length / STACK_STEP).toInt()) { n ->
            val at = from + n * STACK_STEP
            val begin = (at / peaks.bucketFrames).toInt() * 2
            val end = ((at + STACK_STEP) / peaks.bucketFrames).toInt() * 2
            var peak = 0
            for (i in begin until minOf(end, peaks.data.size)) peak = maxOf(peak, abs(peaks.data[i].toInt()))
            val root = peak / PeakData.FULL
            root * root
        }
        val path = absPath(clip.take)
        VocalRead(clip, Engine.voiceLevel(path, from, part.length), Engine.clipPeak(path, from, part.length), shape)
    }

    internal fun putVocalStack(trackId: Int, part: VocalPhrase, reads: List<VocalRead>, profile: VocalProfile): Boolean {
        endAudition()
        if (!canWorkOnPhrase()) return false
        val before = song
        val stack = before.buildVocalStack(trackId, part, reads, profile) ?: return false
        stopComparing()
        pushUndo()
        val changed = stack.tracks.filter { it != before.track(it.id) }
        commit(stack, *changed.toTypedArray())
        for (track in changed) if (before.track(track.id)?.effects != track.effects) syncChain(track)
        selectClip(trackId, before.nextClipId)
        return true
    }

    fun setClick(enabled: Boolean) {
        saveSettings(song.copy(clickEnabled = enabled))
        syncMetronome()
        if (padTake != null) syncSampler()
    }

    /** 0 (off), 1 or 2 bars of click before a take from stop. */
    fun setCountIn(bars: Int) {
        saveSettings(song.copy(countInBars = bars.coerceIn(0, 2)))
    }

    // ---- app-wide display settings ----
    // Read through here so the views have one source.

    /** Meter peak-hold: null = off, Duration.INFINITE = until the transport
     *  starts. */
    val meterHold: Duration? get() = prefs.meterHold

    /** Playhead follow style: false = jump at the view edge, true = scroll
     *  continuously under a mid-view playhead. */

    /** Tempo in quarter notes per minute. Undoable, one step per call. */
    fun setTempo(bpm: Float, beatsPerBar: Int = song.beatsPerBar) {
        val tempo = bpm.coerceIn(30f, 300f)
        val bpb = beatsPerBar.coerceIn(1, 12)
        if (tempo == song.tempoBpm && bpb == song.beatsPerBar) return
        pushUndo()
        // Pattern clips live in musical time: their frames scale with the
        // tempo so they keep their bars. Audio clips stay where they are.
        val ratio = song.tempoBpm / tempo
        fun Long.scaled() = Math.round(this * ratio.toDouble())
        val tracks = if (ratio == 1f) song.tracks else song.tracks.map { t ->
            if (t.clips.none { it.isPattern }) t
            else t.copy(clips = t.clips.map {
                if (!it.isPattern) it
                else it.copy(start = it.start.scaled(), srcStart = it.srcStart.scaled(), length = it.length.scaled())
            })
        }
        val before = song
        saveSettings(song.copy(tempoBpm = tempo, beatsPerBar = bpb, tracks = tracks).inTime())
        pushEchoTimes(before)
        syncMetronome()
        syncSampler()
        syncInstruments()
    }

    /** After a new tempo: the echoes that go by it, to the running chains. */
    private fun pushEchoTimes(before: Song) {
        for (t in song.tracks + song.master) {
            val was = (before.tracks + before.master).find { it.id == t.id }?.effects ?: continue
            t.effects.forEachIndexed { i, e ->
                if (e.note != null && e.values != was.getOrNull(i)?.values) Engine.setEffectParam(gen, t.id, i, 0, e.values[0])
            }
        }
    }

    /** The song's time signature: [beatsPerBar] (1 to 12) beats of [beatUnit]
     *  (4 or 8). The tempo still counts quarters, so nothing on the timeline
     *  moves. Undoable. */
    fun setMeter(beatsPerBar: Int, beatUnit: Int) {
        val bpb = beatsPerBar.coerceIn(1, 12)
        val unit = if (beatUnit == 8) 8 else 4
        if (bpb == song.beatsPerBar && unit == song.beatUnit) return
        pushUndo()
        saveSettings(song.copy(beatsPerBar = bpb, beatUnit = unit))
        syncMetronome()
    }

    /** The engine's click counts plain beats per minute, so it gets the song
     *  beat's rate: in /8 that is twice the quarter-note tempo. */
    private fun clickBpm(tempo: Float): Float = tempo * song.beatUnit / 4f

    private fun syncMetronome() {
        Engine.setMetronome(gen, clickEnabled, clickBpm(song.tempoBpm), song.beatsPerBar)
    }

    /** One song beat in frames, rounded the way the engine's click rounds
     *  it: the grid the click, the count-in and the transport clock run on. */
    val framesPerBeat: Long
        get() = Math.round(song.framesPerSongBeat).coerceAtLeast(1)

    // ---- loop region ----

    // The region is an edit and undoable; whether the loop plays is a switch
    // and is not. Minimum loop length: 1 s, comfortably larger than any
    // callback burst.

    private fun loopValid(start: Long, end: Long) = end - start >= song.sampleRate

    /** Turns looping on or off over the current region. Not an undo step. */
    fun setLoopEnabled(on: Boolean) {
        if (on && !loopValid(song.loopStart, song.loopEnd)) {
            message = "Loop needs at least one second"
            return
        }
        if (on == song.loopEnabled) return
        saveSettings(song.copy(loopEnabled = on))
        syncLoop()
    }

    /** Sets the loop region and turns the loop on. A region shorter than a
     *  second is refused. Undoable. */
    fun setLoopRegion(start: Long, end: Long) {
        val s0 = start.coerceAtLeast(0)
        val e0 = end.coerceAtLeast(0)
        if (!loopValid(s0, e0)) {
            message = "Loop needs at least one second"
            return
        }
        if (s0 == song.loopStart && e0 == song.loopEnd && song.loopEnabled) return
        pushUndo()
        saveSettings(song.copy(loopStart = s0, loopEnd = e0, loopEnabled = true))
        syncLoop()
    }

    /** Clears the region and turns the loop off. Undoable. */
    fun clearLoop() {
        if (song.loopStart == 0L && song.loopEnd == 0L && !song.loopEnabled) return
        pushUndo()
        saveSettings(song.copy(loopStart = 0, loopEnd = 0, loopEnabled = false))
        syncLoop()
    }

    /** The older all-in-one call: a new region goes through [setLoopRegion]
     *  (or [clearLoop] when it is too short), then [enabled] through
     *  [setLoopEnabled]. */
    fun setLoop(start: Long, end: Long, enabled: Boolean) {
        val s0 = start.coerceAtLeast(0)
        val e0 = end.coerceAtLeast(0)
        if (s0 != song.loopStart || e0 != song.loopEnd) {
            if (!loopValid(s0, e0)) {
                clearLoop()
                return
            }
            setLoopRegion(s0, e0)
        }
        setLoopEnabled(enabled)
    }

    private fun syncLoop() {
        Engine.setLoop(gen, song.loopEnabled, song.loopStart, song.loopEnd)
    }

    fun setMicBoost(db: Float) {
        saveSettings(song.copy(micBoostDb = db))
        if (currentInput == InputDevice.Mic) Engine.setInputGain(10f.pow(db / 20f))
    }

    /** What a track records from with what is connected now. */
    fun inputOf(track: Track): InputDevice = track.inputFrom(inputOptions)

    fun deviceMatches(track: Track): Boolean = track.inputMode != INPUT_NONE &&
        when (val device = inputOf(track)) {
            InputDevice.None -> false
            InputDevice.Mic -> currentInput == InputDevice.Mic
            InputDevice.AnyUsb -> currentInput is InputDevice.Usb
            is InputDevice.Usb -> currentInput == device
        }

    /** The channel mode the engine should use for this track right now. */
    fun effectiveMode(track: Track): Int = when {
        !deviceMatches(track) -> INPUT_NONE
        inputOf(track) == InputDevice.Mic -> INPUT_CH1  // mic is one mono stream
        else -> track.inputMode
    }

    private val audioDir = store.audioDir(projectDir)
    private val peakCache = HashMap<String, PeakData>()
    private val peakMutex = Mutex()
    // Reused across polls: the engine fills these in place, so a tick
    // allocates nothing on either side of the JNI boundary.
    private val stateBuf = LongArray(ENGINE_STATE_SLOTS)
    private val meterIds = IntArray(METER_SLOTS)
    private val meterPeaks = FloatArray(METER_SLOTS)
    // Conflated: rapid edits (fader drags) collapse to the latest snapshot,
    // written off the UI thread.
    private class PendingSave(val song: Song, val seq: Long)

    private val saveFlow = MutableStateFlow<PendingSave?>(null)

    var catalog: List<PluginInfo> by mutableStateOf(emptyList())
        private set

    // ---- lifecycle ----

    fun start() {
        // The engine outlives song switches (rotation depends on that), so
        // openSong wipes everything song-scoped and adopts this generation;
        // after that the engine ignores the previous song's controller. Without
        // the wipe its tracks keep playing through still-open readers, even
        // from deleted takes.
        rememberCut()
        quiet.watch()
        Engine.openSong(gen)
        syncAllToEngine()
        syncMetronome()
        syncLoop()
        // The controller's own scope, so everything launched here dies with
        // stop(). Supervisor job, so one failed child (a save that throws)
        // can't take the poll down with it.
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        this.scope = scope
        // Looked for before a new take can begin one.
        val journals = audioDir.listFiles { f -> f.name.endsWith(".wav$JOURNAL") }.orEmpty().toList()
        if (journals.isNotEmpty()) journalsDue.incrementAndGet()
        // openSong emptied the engine's sample bank, so whatever was pushed
        // before (by an earlier start of this same song) is gone. The sampler
        // loads on this scope, so it has to exist first.
        syncedBank = null
        syncedHitsKey = null
        syncSampler()
        syncedNotes.clear()
        frozen = emptyMap()
        syncInstruments()
        loadRacks()
        loadReferences()
        scope.launch {
            while (isActive) {
                pollEngine()
                // Out of sight with nothing running there is nobody to show anything to.
                if (hidden && resting()) withTimeoutOrNull(HIDDEN_POLL_MS) { backAgain.receive() } else delay(POLL_MS)
            }
        }
        scope.launch(Dispatchers.IO) {
            saveFlow.filterNotNull().collect {
                try {
                    store.save(projectDir, it.song, it.seq)
                    saveError = null
                    closeJournals(it.song)
                } catch (e: Exception) {
                    saveError = e.message ?: "storage error"
                }
            }
        }
        scope.launch(Dispatchers.IO) {
            // An aborted count-in can leave a header-only take file; the
            // engine deletes those at finalize, this sweeps survivors. Guarded
            // three ways (unreferenced, zero frames, header-sized) so a corrupt
            // take that merely fails to parse is never touched.
            val used = buildSet {
                for (t in song.tracks) {
                    for (c in t.clips) add(c.take)
                    for (s in t.samples) add(s.take)
                }
            }
            // Nothing recent either: a take or an import that starts the moment
            // the song opens is an empty file for an instant too.
            val opened = System.currentTimeMillis()
            audioDir.listFiles { f -> f.isFile && f.name.endsWith(".wav") }?.forEach { f ->
                if ("audio/" + f.name !in used && f.length() <= 128 && f.lastModified() < opened - 60_000 &&
                    Engine.wavInfo(f.absolutePath)[0] == 0L
                ) f.delete()
            }
            store.purgeTrash(projectDir)
            // What was played during takes that are gone for good.
            val takes = (audioDir.listFiles().orEmpty().asList() + store.trashed(projectDir)).mapTo(HashSet()) { it.name.substringBeforeLast("_t") }
            playedDir.listFiles()?.forEach { if (it.nameWithoutExtension !in takes && it.lastModified() < opened - 60_000) it.delete() }

            // Edited copies that undo or another edit left behind. Nothing can
            // bring them back once the song is closed, and each can be made
            // again from its recording.
            audioDir.listFiles { f -> isRenderedTake(f.name) }?.forEach { f ->
                if ("audio/" + f.name !in used && f.lastModified() < opened - 60_000) store.trashTake(projectDir, f)
            }
            recoverTakes(journals, used)
            // Every take that lands gets an origin, so a recording without one
            // was running when the app died, before takes had journals. Only
            // its place on the timeline is lost.
            val lost = audioDir.listFiles { f -> LIVE_TAKE.matches(f.name) }.orEmpty().filter {
                "audio/" + it.name !in used && "audio/" + it.name !in song.takeOrigins && !File(it.path + JOURNAL).exists() &&
                    Engine.wavInfo(it.absolutePath)[0] > 0
            }
            if (lost.isNotEmpty()) {
                message = if (lost.size == 1) "A recording from an interrupted session is in Takes"
                else "${lost.size} recordings from an interrupted session are in Takes"
            }
        }
        scope.launch(Dispatchers.IO) {
            val dir = File(context.getExternalFilesDir(null), "effects").apply { mkdirs() }
            val json = Engine.scanEffects(dir.absolutePath)
            withContext(Dispatchers.Main) {
                // The scan must not outlive its song, or its chains land in
                // the next song's engine: this runs only while the scope is
                // alive (stop() cancels it), and every setChain carries the
                // generation.
                catalog = parseEffectCatalog(json)
                // Chains synced before the scan landed resolved against an
                // empty catalog; rebuild them now that plugins exist.
                for (t in song.tracks) syncChain(t)
                syncChain(song.master)
            }
        }
    }

    // ---- takes out of sight ----

    /** A take is running that Android will cut off from the microphone as soon
     *  as the app leaves the screen. The song screen says so. */
    var takeNeedsScreen: Boolean by mutableStateOf(false)
        private set

    /** The app is not on screen; set by the activity. */
    var hidden = false
        set(away) {
            val back = field && !away
            field = away
            if (back) { backAgain.trySend(Unit); cameBack() }
        }
    private val backAgain = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    // ---- quiet while recording ----

    /** Keeps texts and calls out of a take, where the phone lets it. */
    val quiet = QuietTakes(context)

    /** What stands between the red button and the take: a question that comes once, or a word about Do Not Disturb. */
    var quietQuestion: QuietQuestion? by mutableStateOf(null)
        private set
    private var afterQuiet: (() -> Unit)? = null
    private var settingUpQuiet = false

    /** Only a screen can ask. Set by whoever shows [quietQuestion]. */
    var asksAboutQuiet = false

    /** True when there is something to say first; [then] is the take it holds up. */
    private fun beforeTake(then: () -> Unit): Boolean {
        if (!asksAboutQuiet || quietSaid) return false
        quiet.look()
        val q = when {
            // Switched off in the settings, or quiet as it is.
            QuietTakes.POSSIBLE && (!prefs.quietOn || quiet.allowed) || quiet.already -> return false
            QuietTakes.POSSIBLE && !prefs.quietAsked -> QuietQuestion.Ask
            prefs.quietReminder -> QuietQuestion.Remind
            else -> return false
        }
        afterQuiet = then
        quietQuestion = q
        return true
    }

    /** Yes: on to Android's own page. The take waits for another tap on Record, since nobody sings on the way back. */
    fun setUpQuiet(from: Context) {
        prefs.quietAsked = true
        prefs.updateQuietOn(true)
        quietQuestion = null
        afterQuiet = null
        settingUpQuiet = true
        quiet.openSettings(from)
    }

    /** On with the take as it is. [never]: this isn't to be said again. */
    fun recordAsItIs(never: Boolean = false) {
        prefs.quietAsked = true
        if (never) prefs.updateQuietReminder(false)
        quietSaid = true
        quietQuestion = null
        afterQuiet.also { afterQuiet = null }?.invoke()
    }

    /** Neither: back to the song. */
    fun leaveQuietQuestion() { quietQuestion = null; afterQuiet = null }

    private fun cameBack() {
        quiet.look()
        quiet.watch()
        if (!settingUpQuiet) return
        settingUpQuiet = false
        message = if (quiet.allowed) "Your takes are quiet from now on. Tap Record when you're ready" else "Not switched on yet. Recording works all the same"
    }

    // ---- takes that are cut off ----

    /** Where a take ended that nobody had stopped: a call, another app, the microphone gone. */
    data class CutOff(val track: Int, val clip: Int, val at: Long, val why: CutWhy)
    enum class CutWhy(val said: String) {
        Call("A call cut your take off"), App("Another app cut your take off"), Mic("The microphone cut out")
    }
    private var heldCut: CutOff? by mutableStateOf(null)
    /** Stands until it is sung on from there, put away, or its clip is gone. */
    val cutOff: CutOff? get() = heldCut?.takeIf { c -> song.track(c.track)?.clips?.any { it.id == c.clip } == true }

    /** Why the take that is ending wasn't ended by hand. */
    private var cutWhy: CutWhy? = null

    /** Looks for itself what took the sound: a call has the phone in a mode of its own. */
    private fun whyCut(or: CutWhy): CutWhy = if (audioManager.mode != AudioManager.MODE_NORMAL) CutWhy.Call else or

    /** Ends the running take, keeping what was sung, and remembers that it was cut off. */
    private fun cutTakeOff(why: CutWhy) {
        if (!captureActiveNow()) return
        if (cutWhy == null) cutWhy = whyCut(why)
        android.util.Log.w("Takes", "cut off: $why, phone mode ${audioManager.mode}, silenced ${micWatch.taken}, nothing heard for ${stateBuf[ST_REC_SILENT]} frames")
        stopAll()
    }

    private val micWatch by lazy { MicWatch(audioManager) { cutTakeOff(CutWhy.Mic) } }

    /** Everything that is only for as long as the microphone records. */
    private fun takeOver() {
        micWatch.end()
        quiet.end()
        // From here on other apps may be heard again.
        if (focusForTake) { if (status.transport == TRANSPORT_STOPPED) abandonFocus() else requestFocus() }
    }

    private val cutNote = File(projectDir, "cut.json")
    private fun holdCut(c: CutOff?) {
        heldCut = c
        runCatching {
            if (c == null) cutNote.delete()
            else cutNote.writeText(org.json.JSONObject().put("track", c.track).put("clip", c.clip).put("at", c.at).put("why", c.why.name).toString())
        }
    }
    /** A call can last long enough for Android to put the app away. */
    private fun rememberCut() {
        if (!cutNote.isFile) return
        heldCut = runCatching {
            val o = org.json.JSONObject(cutNote.readText())
            CutOff(o.getInt("track"), o.getInt("clip"), o.getLong("at"), CutWhy.valueOf(o.getString("why")))
        }.getOrNull()
    }
    fun forgetCut() = holdCut(null)

    /** Sings on from where it was cut off, on the same track, with a bar to come in on. */
    fun punchInAtCut() {
        val c = cutOff ?: return
        if (captureActiveNow() || notMyTurn()) return
        if (status.transport != TRANSPORT_STOPPED) stopAll()
        selectedClip = null
        selectedTrack = c.track
        seek(c.at)
        playheadFrame = c.at
        comeInOn = 1
        startOrStopRecording(false, null)
    }
    /** At least this many bars are counted before the next take. */
    private var comeInOn = 0

    // ---- takes the app went down under ----

    /** A take that was still running when the app went down. It is in Takes, with its place known. Nothing on
     *  the timeline changes until whoever sang it says so. */
    data class FoundTake(val track: Int, val rel: String, val frames: Long, val start: Long, val delay: Long, val loopStart: Long, val loopEnd: Long, val gain: Float)
    var foundTakes: List<FoundTake> by mutableStateOf(emptyList())
        private set
    /** How often there was something new to look for: journals found on opening, or a take that landed. Only ever counted
     *  up. A yes or no here was set by the screen's thread and taken back by the one that saves, and a save that ended as a
     *  take began took back the wrong one: that take's journal then stayed until the song was opened again. */
    private val journalsDue = AtomicInteger()
    /** What it stood at when a look last left nothing behind. */
    @Volatile private var journalsDone = 0

    /** A journal goes once the song that was saved knows its take. Until then the take isn't safe yet. */
    private fun closeJournals(saved: Song) {
        // Read before looking. What comes in while this looks is counted after it, so the next save looks again.
        val due = journalsDue.get()
        if (due == journalsDone || saved.takeOrigins.isEmpty()) return
        val all = audioDir.listFiles { f -> f.name.endsWith(".wav$JOURNAL") }.orEmpty()
        val known = all.filter { "audio/" + it.name.removeSuffix(JOURNAL) in saved.takeOrigins }
        if (known.count { it.delete() || !it.exists() } == all.size) journalsDone = due
    }

    private suspend fun recoverTakes(journals: List<File>, used: Set<String>) {
        val found = ArrayList<FoundTake>()
        val placed = HashMap<String, Long>()
        var noRoom = false
        for (j in journals) {
            val take = File(j.path.removeSuffix(JOURNAL))
            val rel = "audio/" + take.name
            if (rel in used || rel in song.takeOrigins) { j.delete(); continue }
            val fixed = File(audioDir, take.name.substringBeforeLast("_t") + "r_t" + take.name.substringAfterLast("_t"))
            val r = Engine.recoverTake(j.absolutePath, fixed.absolutePath)
            if (r[0] < 0) { noRoom = true; continue }  // the journal stays, for when there is room
            if (r[0] == 0L) { j.delete(); continue }
            val whole = r[5] != 0L
            val note = runCatching { org.json.JSONObject(j.readText().split('\n').first { it.startsWith("note ") }.substring(5)) }.getOrNull()
            val delay = note?.optLong("delay") ?: 0L
            val at = "audio/" + if (whole) take.name else fixed.name
            // The one that was cut off is kept as it is, for a week and where deleted takes are.
            if (!whole && Engine.wavInfo(fixed.absolutePath)[0] == r[0]) store.trashTake(projectDir, take)
            placed[rel] = (r[1] - delay).coerceAtLeast(0)
            placed[at] = placed.getValue(rel)
            found += FoundTake(r[4].toInt(), at, r[0], r[1].coerceAtLeast(0), delay, r[2], r[3], (note?.optDouble("gain", 1.0) ?: 1.0).toFloat())
        }
        if (found.isEmpty() && !noRoom) return
        withContext(Dispatchers.Main) {
            // Only what is known about them. The song sounds as it did.
            if (found.isNotEmpty()) commit(song.copy(
                takeOrigins = song.takeOrigins + placed,
                takeGains = song.takeGains + found.filter { it.gain != 1f }.associate { it.rel to it.gain },
            ))
            foundTakes = found
            if (noRoom) message = "There is part of a take here that isn't lost. Free some storage and open the song again to get it back"
        }
    }

    fun forgetFound() { foundTakes = emptyList() }

    /** Onto the timeline where they were sung: on their track where nothing is in the way, else on one of their own below it. */
    fun placeFoundTakes() {
        if (notMyTurn()) return
        val found = foundTakes
        foundTakes = emptyList()
        if (found.isEmpty()) return
        pushUndo()
        var s = song
        val touched = LinkedHashMap<Int, Track>()
        var last: Pair<Int, Int>? = null
        for (f in found) {
            val passes = cutTake(f.start, f.frames, f.delay, f.loopStart, f.loopEnd)
            if (passes.isEmpty()) continue
            val clips = passes.mapIndexed { n, p -> Clip(id = s.nextClipId + n, take = f.rel, srcStart = p.srcStart, length = p.length, start = p.start, gain = f.gain) }
            val own = s.track(f.track)?.takeIf { it.kind == TRACK_AUDIO }
            val free = own != null && own.clips.none { c -> passes.any { p -> c.start < p.start + p.length && p.start < c.end } }
            val track = if (free) own!!.copy(clips = own.clips + clips)
            else (own?.copy(uid = "", armed = false, solo = false, backing = false) ?: Track(id = 0, name = "Take", inputDevice = inputOptions.firstOrNull()?.device ?: InputDevice.Mic, inputMode = INPUT_CH1))
                .let { it.copy(id = s.nextTrackId, name = it.name.take(18).trim() + " found", clips = clips) }
            s = (if (free) s.withTrack(track) else {
                val at = s.tracks.indexOfFirst { it.id == f.track }.let { if (it < 0) s.tracks.size else it + 1 }
                s.copy(tracks = s.tracks.take(at) + track + s.tracks.drop(at), nextTrackId = s.nextTrackId + 1)
            }).copy(nextClipId = s.nextClipId + clips.size)
            touched[track.id] = track
            last = track.id to clips.last().id
        }
        commit(s, *touched.values.toTypedArray())
        last?.let { (track, clip) -> selectedTrack = track; selectClip(track, clip) }
    }

    // ---- takes across a device change ----

    /** The route and input a running take started on, and the delay it is
     *  placed with. Plugging in headphones mid-take reopens the streams on
     *  them, so by the time the take is collected the open route is another
     *  one, and its delay (Bluetooth: hundreds of ms) would land the take late. */
    private data class TakeRoute(val route: String, val input: InputDevice, val latency: Long, val songLate: Int, val phrase: LyricRun?)
    private var takeRoute: TakeRoute? = null

    /** A take a device change ended, waiting for the streams to come back on
     *  the new route so the singer can carry on as a new take from the same
     *  spot. Given up at [deadline] (uptime ms). */
    private data class ResumeTake(val fromRoute: String, val input: InputDevice, val deadline: Long, val phrase: LyricRun?)
    private var resumeTake: ResumeTake? = null

    private fun routeName(route: String): String =
        outputOptions.firstOrNull { it.key == route }?.label ?: if (route == PHONE_SPEAKER) "the phone speaker" else "the new output"

    /** Drops a pending carry-on; true when there was one. */
    private fun cancelResume(): Boolean {
        if (resumeTake == null) return false
        resumeTake = null
        return true
    }

    /**
     * Called each poll. Once the streams are open again on the new route and
     * the old take has landed, recording carries on from where the playhead
     * waited, as a new take with no count-in. Not on to the phone speaker
     * while hearing yourself is on (it would howl), not with the input gone,
     * and not off screen (Android may refuse the microphone there).
     */
    private fun resumeTakeIfReady(next: EngineStatus) {
        val r = resumeTake ?: return
        if (android.os.SystemClock.uptimeMillis() > r.deadline) {
            resumeTake = null
            message = "Recording stopped when the audio device changed. What you sang is saved"
            return
        }
        if (!next.outputOpen || !next.inputOpen || next.deviceLost || next.recording || next.recPending) return
        resumeTake = null
        val armed = song.tracks.filter { it.kind == TRACK_AUDIO && it.armed && effectiveMode(it) != INPUT_NONE }
        message = when {
            hidden -> "Recording stopped when the audio device changed. What you sang is saved"
            // The tracks have gone over to another microphone. A take doesn't, in the middle of a line.
            armed.isEmpty() || currentInput != r.input -> "Recording stopped: the input was disconnected. What you sang is saved"
            activeOutputRoute == PHONE_SPEAKER && r.fromRoute != PHONE_SPEAKER && armed.any { it.monitor } ->
                "Recording stopped: the headphones went, and hearing yourself on the speaker would howl. What you sang is saved"
            else -> {
                if (toggleNativeRecord(countIn = false, phrase = r.phrase)) {
                    "Sound moved to ${routeName(activeOutputRoute)}. Recording carries on as a new take".let { m -> levelNews?.let { "$m. $it" } ?: m }.also { carriesOn = it }
                } else {
                    "Recording stopped when the audio device changed. What you sang is saved"
                }
            }
        }
    }

    /** Since when a running take has had no service to protect it. */
    private var unprotectedSince = 0L

    /**
     * Android gives an app out of sight silence instead of the microphone,
     * unless [RecordingService] is up. When it isn't, the singer is told at
     * once, and a take that would go on into silence is ended and kept.
     */
    private fun guardCapture(capturing: Boolean) {
        if (!capturing || RecordingService.state == RecordingService.State.Up) {
            unprotectedSince = 0L
            if (takeNeedsScreen) takeNeedsScreen = false
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (unprotectedSince == 0L) unprotectedSince = now
        val refused = RecordingService.state != RecordingService.State.Starting || now - unprotectedSince > SERVICE_WAIT_MS
        if (!refused) return
        if (!takeNeedsScreen) takeNeedsScreen = true
        if (hidden) {
            message = "Recording stopped: Android doesn't let this take go on off screen. What you sang is saved"
            unprotectedSince = 0L
            stopAll()
        }
    }

    private val liveBuf = LongArray(ENGINE_STATE_SLOTS)

    /** Where the engine is this instant, for the line that glides between
     *  polls. */
    fun livePlayhead(): Long {
        Engine.engineState(liveBuf)
        return liveBuf[ST_PLAYHEAD]
    }

    /** Nothing plays, records or is about to. */
    private fun resting() = status.transport == TRANSPORT_STOPPED && !status.recording && !status.recPending && !startingRecord && !recordWhenOpen && resumeTake == null

    /** One tick of the transport poll: a binary snapshot, then the narrowest
     *  state writes that describe it. Anything unchanged is left alone.
     *
     *  Also the only path that collects finished recordings, however a take
     *  ended (punch-out, stop, or the interface unplugged mid-song): the record
     *  thread finalizes it and parks the result, and this tick places it on the
     *  timeline. Teardown drains the same result through stop(). */
    private fun pollEngine() {
        Engine.engineState(stateBuf)
        if (stateBuf[ST_REC_RESULT_READY] != 0L) placeRecordedTakes()
        playheadFrame = stateBuf[ST_PLAYHEAD]
        recFrames = stateBuf[ST_REC_FRAMES]
        previewFrame = stateBuf[ST_PREVIEW_POS]
        val next = EngineStatus(
            transport = stateBuf[ST_TRANSPORT].toInt(),
            countdown = stateBuf[ST_COUNTDOWN],
            outputOpen = stateBuf[ST_OUTPUT_OPEN] != 0L,
            inputOpen = stateBuf[ST_INPUT_OPEN] != 0L,
            inChannels = stateBuf[ST_IN_CHANNELS].toInt(),
            inDeviceId = stateBuf[ST_IN_DEVICE_ID].toInt(),
            deviceLost = stateBuf[ST_DEVICE_LOST] != 0L,
            recording = stateBuf[ST_RECORDING] != 0L,
            recPending = stateBuf[ST_REC_PENDING] != 0L,
            recStartFrame = stateBuf[ST_REC_START_FRAME],
            droppedCalls = stateBuf[ST_DROPPED_CALLS],
            missingTakes = stateBuf[ST_MISSING_TAKES],
        )
        // A take missing off disk plays as silence; announce it once, when
        // the engine first fails to open one.
        if (status.missingTakes == 0L && next.missingTakes > 0L) {
            message = "${next.missingTakes} recording(s) missing on disk"
        }
        val wasRolling = status.transport != TRANSPORT_STOPPED
        val wasRecording = status.recording || status.recPending
        val onlyCounting = !status.recording
        if (next != status) status = next
        val health = AudioHealth(
            dropouts = stateBuf[ST_XRUNS],
            inputDropoutsCounted = stateBuf[ST_INPUT_XRUNS_AVAILABLE] != 0L,
            bufferFrames = stateBuf[ST_OUTPUT_BUFFER],
            monitorDips = stateBuf[ST_MONITOR_UNDERRUNS] + stateBuf[ST_MONITOR_SKIPS],
            monitorCushion = stateBuf[ST_MONITOR_CUSHION],
        )
        if (health != audioHealth) audioHealth = health
        resumeTakeIfReady(next)
        guardCapture(next.recording || next.recPending)
        // The take has gone dead. Android says why, or a call does; a room that is just quiet is never exactly nothing.
        if (next.recording && stateBuf[ST_REC_SILENT] > DEAD_FRAMES && (micWatch.taken || audioManager.mode != AudioManager.MODE_NORMAL)) cutTakeOff(CutWhy.Mic)
        if (wasRecording && !next.recording && !next.recPending) {
            RecordingService.stop(context)
            takeOver()
            // Cut off while it was still being counted in: there is no take to come. Otherwise it is on its way.
            if (onlyCounting) cutWhy?.let { message = "${it.said} before it began"; cutWhy = null }
        }
        if (next.transport != TRANSPORT_STOPPED) noteTake?.seen = playheadFrame
        followPads()
        if (wasRolling && next.transport == TRANSPORT_STOPPED) abandonFocus()
        // Not only then: a tap on Pause is known here before the poll sees it.
        if (next.transport == TRANSPORT_STOPPED) finishNotes()

        val n = Engine.engineMeters(meterIds, meterPeaks)
        for (i in 0 until n) {
            val id = meterIds[i]
            val peak = meterPeaks[i]
            if (id == MASTER_TRACK_ID) {
                if (masterPeak != peak) masterPeak = peak
            } else if (meters[id] != peak) {
                meters[id] = peak
            }
        }
    }

    var collectingAudioDiagnostics by mutableStateOf(false)
        private set

    var finishedAudioDiagnostics: String? by mutableStateOf(null)
        private set

    fun toggleAudioDiagnostics() {
        finishedAudioDiagnostics = if (collectingAudioDiagnostics) audioDiagnosticsReport() else null
        collectingAudioDiagnostics = !collectingAudioDiagnostics
        Engine.setAudioDiagnostics(collectingAudioDiagnostics)
    }

    fun copyAudioDiagnostics() {
        val report = finishedAudioDiagnostics ?: audioDiagnosticsReport()
        exportAudioDiagnostics(context, report)
    }

    private fun audioDiagnosticsReport(): String {
        val input = when (currentInput) {
            InputDevice.Mic -> "built-in or default microphone"
            InputDevice.None -> "none"
            InputDevice.AnyUsb, is InputDevice.Usb -> "selected external input"
        }
        val output = when (activeOutputRoute.substringBefore(':')) {
            "phone" -> "built-in or default output"
            "usb" -> "USB"
            "wired" -> "wired"
            "bt" -> "Bluetooth"
            "hdmi" -> "HDMI"
            "" -> "unknown"
            else -> "selected system output"
        }
        val tracks = song.tracks.filter { it.armed }
        val report = org.json.JSONObject(Engine.audioDiagnostics())
            .put("appVersion", context.packageManager.getPackageInfo(context.packageName, 0).versionName)
            .put("selectedInput", input)
            .put("selectedOutput", output)
            .put("outputSelection", if (outputDevice.isEmpty()) "automatic" else "explicit")
            .put("armedTracks", tracks.size)
            .put("monitoringTracks", tracks.count { it.monitor })
            .put("enabledMonitorEffects", tracks.filter { it.monitor }.sumOf { t -> t.effects.count { !it.bypass } })
            .put("recording", status.recording)
        return report.toString()
    }

    fun stop() {
        if (collectingAudioDiagnostics) {
            Engine.setAudioDiagnostics(false)
            collectingAudioDiagnostics = false
        }
        finishedAudioDiagnostics = null
        audition = null
        cancelPendingRecord()
        cancelResume()
        retakeWhenPlaced = false
        if (latencyTesting) Engine.latencyTestCancel()
        Engine.mixdownCancel()
        // Kills every job this controller started (poll, saves, take sweep,
        // effects scan) so none of them can touch the engine or this instance's
        // state after the next song opens.
        scope?.cancel()
        scope = null
        // The one place that waits: the poll is gone, so the take has to be on
        // the timeline before the final save below. Idempotent, and the engine
        // bounds the wait so a lost device can't hang teardown.
        if (Engine.finishRecordSync(false)) placeRecordedTakes()
        finishNotes()
        freezer.cancel()
        Engine.keysOff()
        if (keysOn != null) Engine.keysSelect(0, "", 0, 0, 1f)
        keysOn = null
        Engine.transportStopAll()
        // Flush any pending edit synchronously. The first try can lose to a
        // passing problem; a second failure is the user's to know about,
        // because the song leaves the screen now.
        val saved = lookOnly != null || (1..2).any { runCatching { store.save(projectDir, song) }.isSuccess }
        if (saved && lookOnly == null) closeJournals(song)
        if (!saved) {
            android.widget.Toast.makeText(
                context, "${song.name} could not be saved. Free some storage before you close the app",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
        abandonFocus()
        RecordingService.stop(context)
        micWatch.end()
        quiet.close()
    }

    fun openStreams(
        inputDeviceId: Int,
        outputDeviceId: Int,
        input: InputDevice,
        outputRoute: String,
    ) {
        val isMic = input == InputDevice.Mic
        micComing = false
        val err = Engine.openStreams(inputDeviceId, outputDeviceId, SAMPLE_RATE, isMic)
        if (err.isNotEmpty()) {
            cancelPendingRecord()
            message = err
            return
        }
        activeOutputRoute = outputRoute
        Engine.setInputGain(if (isMic) 10f.pow(micBoostDb / 20f) else 1f)
        val before = currentInput
        currentInput = input
        if (before != InputDevice.None && input != InputDevice.None && before != input && resumeTake == null) sayInput(input, outputRoute)
        // Effective input modes depend on the open device; resync them all.
        for (t in song.tracks) syncParams(t)
        startPendingRecordIfReady()
        if (recordWhenOpen && input != InputDevice.None) {
            recordWhenOpen = false
            message = null
            val phrase = phraseWhenOpen
            phraseWhenOpen = null
            startOrStopRecording(false, phrase, voice = true)
        }
    }

    /** Every track went over to another microphone by itself: which one, and
     *  what else that means for whoever sings into it. */
    private fun sayInput(input: InputDevice, route: String) {
        if (pendingRecordTrack != null || song.tracks.none { it.kind == TRACK_AUDIO && deviceMatches(it) }) return
        // A microphone with a headphone jack mostly plays the voice there by itself, sooner than any phone can.
        val twice = input is InputDevice.Usb && route == "usb:${input.name}" && song.tracks.any { it.monitor && deviceMatches(it) }
        message = when {
            input is InputDevice.Usb && twice -> "Recording from ${input.name} now. If you hear yourself twice, turn Hear yourself off"
            input is InputDevice.Usb -> "Recording from ${input.name} now"
            else -> "Back on the phone's own microphone"
        }
    }

    /**
     * The microphone and any other input are closed: there is nothing to sing
     * into where beats are made, and a phone that isn't listening can't pick
     * up the room. Set by the screen; whoever opens the streams goes by it.
     */
    var micAway: Boolean by mutableStateOf(false)
        private set

    /** It is wanted again and not open yet. */
    private var micComing = false

    /** Record was pressed before it was. */
    var recordWhenOpen: Boolean by mutableStateOf(false)
        private set

    /** And this line of the words was to be sung. */
    private var phraseWhenOpen: LyricRun? = null

    fun putMicAway(away: Boolean) {
        if (away == micAway) return
        micComing = !away && currentInput == InputDevice.None
        micAway = away
    }

    /** Opening or closing an input stops what plays, so it waits for this. */
    val quietNow: Boolean get() = recordWhenOpen || status.transport == TRANSPORT_STOPPED && !status.recording && !status.recPending && previewing == null

    // ---- engine sync ----

    private fun absPath(rel: String) = (if (rel.startsWith("/")) File(rel) else if (rel.startsWith(KIT_PREFIX)) kits.file(rel) else File(projectDir, rel)).absolutePath

    private fun syncClips(track: Track) {
        if (track.kind == TRACK_INSTRUMENT) return syncFrozen(track.id, frozen[track.id] ?: Frozen.Nothing)
        // Pattern clips play through the sampler, not the disk thread.
        val clips = track.clips.filterNot { it.isPattern }
        Engine.syncClips(
            gen,
            track.id,
            clips.map { absPath(it.take) }.toTypedArray(),
            clips.map { it.srcStart }.toLongArray(),
            clips.map { it.length }.toLongArray(),
            clips.map { it.start }.toLongArray(),
            clips.map { it.fadeIn }.toLongArray(),
            clips.map { it.fadeOut }.toLongArray(),
            clips.map { it.gain }.toFloatArray(),
        )
    }

    /** An instrument track plays what its notes were frozen to. */
    private fun syncFrozen(trackId: Int, f: Frozen) {
        val n = f.at.size
        Engine.syncClips(
            gen, trackId, Array(n) { f.path }, f.inFile, f.frames, f.at,
            LongArray(n), LongArray(n), FloatArray(n) { 1f },
        )
    }

    private fun syncParams(track: Track) {
        Engine.setTrackParams(
            gen, track.id, track.gain, track.pan, track.mute, track.solo, track.armed,
            effectiveMode(track), track.monitor,
        )
        if (track.id != MASTER_TRACK_ID) Engine.setTrackVoice(gen, track.id, track.isVoice)
    }

    private fun syncChain(track: Track) {
        Engine.setChain(
            gen,
            track.id,
            song.sampleRate,
            track.effects.map { it.pluginId }.toTypedArray(),
            track.effects.map { it.values.toFloatArray() }.toTypedArray(),
            track.effects.map { it.bypass }.toBooleanArray(),
            track.effects.map { it.mix }.toFloatArray(),
        )
    }

    private fun syncAllToEngine() {
        for (t in song.tracks) {
            syncParams(t)
            if (t.hasMixRouting) syncRouting(t)
            syncClips(t)
            syncChain(t)
        }
        syncParams(song.master)
        syncChain(song.master)
    }

    /** Pushes only the slices that differ. A clip sync re-primes the ring
     *  (playback gaps) and a chain rebuild resets reverb tails, so a blanket
     *  re-push is audible. */
    private fun syncDiff(prev: Track?, next: Track) {
        if (prev == null || !paramsMatch(prev, next)) syncParams(next)
        if (next.id != MASTER_TRACK_ID && (prev == null || !prev.sameRouting(next))) syncRouting(next)
        if (next.id != MASTER_TRACK_ID && prev?.clips != next.clips) syncClips(next)
        if (prev?.effects != next.effects) syncChain(next)
    }

    /** Exactly the fields setTrackParams pushes, including the routing that
     *  effectiveMode() derives, not the saved device it derives it from. */
    private fun paramsMatch(a: Track, b: Track): Boolean =
        a.gain == b.gain && a.pan == b.pan && a.mute == b.mute && a.solo == b.solo &&
            a.armed == b.armed && a.monitor == b.monitor && a.isVoice == b.isVoice &&
            effectiveMode(a) == effectiveMode(b)

    private fun commit(updated: Song, vararg resync: Track) {
        if (!mayBecome(updated)) return
        val prev = song
        song = updated.withUids().let { s -> if (s.tracks.all { it.clips.clampFades() === it.clips }) s else s.copy(tracks = s.tracks.map { t -> t.clips.clampFades().let { if (it === t.clips) t else t.copy(clips = it) } }) }
        queueSave(song)
        syncSampler()
        syncInstruments()
        for (t in resync) {
            // Every clip sync while playing is an audible ring re-prime, so
            // push clips only when they changed.
            if (t.id != MASTER_TRACK_ID && t.kind != TRACK_INSTRUMENT && prev.track(t.id)?.clips != t.clips) syncClips(t)
            if (t.id != MASTER_TRACK_ID && prev.track(t.id)?.sameRouting(t) != true) syncRouting(t)
            syncParams(t)
        }
    }

    // ---- live gesture previews ----
    // A slider drag pushes only the engine parameter; the model, the save and
    // the undo entry land once, on release. None of these touch song, saveFlow
    // or the undo stacks.

    fun previewTrackGain(trackId: Int, gain: Float) = previewParams(trackId, gain = gain)

    fun previewTrackPan(trackId: Int, pan: Float) = previewParams(trackId, pan = pan)

    private fun previewParams(trackId: Int, gain: Float? = null, pan: Float? = null) {
        val t = song.track(trackId) ?: return
        Engine.setTrackParams(
            gen, t.id, gain ?: t.gain, pan ?: t.pan, t.mute, t.solo, t.armed,
            effectiveMode(t), t.monitor,
        )
    }

    fun previewEffectValue(trackId: Int, effectIndex: Int, portIndex: Int, value: Float) {
        Engine.setEffectParam(gen, trackId, slot(trackId, effectIndex), portIndex, value)
    }

    /** Where a visible effect sits in the running chain: tuning comes first. */
    private fun slot(trackId: Int, index: Int) = index + (song.track(trackId)?.tuneSlot?.size ?: 0)

    fun previewEffectMix(trackId: Int, index: Int, bypass: Boolean, mix: Float) {
        Engine.setEffectUnitState(gen, trackId, slot(trackId, index), bypass, mix)
    }

    fun previewTempo(bpm: Float) {
        Engine.setMetronome(gen, clickEnabled, clickBpm(bpm.coerceIn(30f, 300f)), song.beatsPerBar)
    }

    fun previewMicBoost(db: Float) {
        if (currentInput == InputDevice.Mic) Engine.setInputGain(10f.pow(db / 20f))
    }

    // ---- transport ----
    //
    // These issue intent and let the engine decide under its own lock. None of
    // them branch on `status`: it is a copy of the engine's state up to a poll
    // interval old, and read-modify-writing it across that window races.

    fun playPause() {
        // The song and a pattern loop never play over each other: the engine
        // only pauses a preview under a running transport, and would bring it
        // back by itself when the song stops.
        stopPreview()
        // What is only tried out stops, and the song's own clips are back for the next tap.
        if (audition != null) { endAudition(); return }
        if (status.transport == TRANSPORT_STOPPED) requestFocus()
        // The answer is the state the engine settled on; adopting it saves
        // the button a poll interval of looking wrong.
        val transport = Engine.transportPlayPause()
        if (transport != status.transport) status = status.copy(transport = transport)
        if (transport == TRANSPORT_STOPPED) abandonFocus()
    }

    // ---- audio focus ----
    // A call or another player takes the phone's audio away. The transport
    // stops then, which ends a running take the normal way, instead of rolling
    // on against sound nobody hears and an input that may have gone silent.

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var hasFocus = false
    private var focusForTake = false
    private val onFocus = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            // Given up for good: it isn't wanted back when the call is over, and a request left waiting
            // is told again of every later take, this song's or another's, and would end that one too.
            abandonFocus()
            if (captureActiveNow()) cutTakeOff(CutWhy.App) else if (status.transport != TRANSPORT_STOPPED) stopAll()
        }
    }
    // Both with the same listener, so that Android takes the second for the first one changing its mind.
    private val focusRequest = focusAs(AudioManager.AUDIOFOCUS_GAIN)
    /** During a take nothing else may sound: Android then keeps notifications silent too, with or without
     *  Do Not Disturb, and doesn't turn the beat down for one. */
    private val takeFocusRequest = focusAs(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
    private fun focusAs(kind: Int) = AudioFocusRequest.Builder(kind)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setWillPauseWhenDucked(kind != AudioManager.AUDIOFOCUS_GAIN)
        .setOnAudioFocusChangeListener(onFocus)
        .build()

    private fun requestFocus(forTake: Boolean = false): Boolean {
        if (hasFocus && focusForTake == forTake) return true
        hasFocus = audioManager.requestAudioFocus(if (forTake) takeFocusRequest else focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        focusForTake = hasFocus && forTake
        return hasFocus
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        hasFocus = false
        audioManager.abandonAudioFocusRequest(if (focusForTake) takeFocusRequest else focusRequest)
        focusForTake = false
    }

    fun stopAll() {
        cancelResume()
        endAudition()
        // Non-blocking: the engine punches out a live take and the poll places
        // it a few tens of ms later, once the record thread has finalized it.
        Engine.transportStopAll()
    }

    fun seek(frame: Long) {
        // The engine refuses this while a take is being captured.
        Engine.transportSeek(frame.coerceAtLeast(0))
    }

    /**
     * Ordinary Record always targets the selected audio track, including an
     * occupied one (takes are placed non-destructively). Explicitly recording
     * several armed tracks is available from the advanced song menu.
     * Stopping never changes arming, even if the selection changed mid-take.
     * [voice]: with an instrument chosen it is the voice all the same, not its notes.
     */
    fun toggleRecord(armedOnly: Boolean = false, voice: Boolean = false) = startOrStopRecording(armedOnly, null, voice)

    private fun startOrStopRecording(armedOnly: Boolean, phrase: LyricRun?, voice: Boolean = false) {
        if (!captureActiveNow() && notMyTurn()) return
        endAudition()
        stopPreview()
        // Mid device change, Record means "that's enough".
        if (cancelResume()) {
            stopAll()
            message = "Recording stopped. What you sang is saved"
            return
        }
        if (pendingRecordTrack != null || recordWhenOpen) {
            cancelPendingRecord()
            recordWhenOpen = false
            phraseWhenOpen = null
            stopAll()
            message = "Recording start cancelled"
            return
        }
        if (captureActiveNow()) {
            // Stop the backing track while the engine drains and saves the take.
            stopAll()
            return
        }
        if (noteTake != null) {
            stopAll()
            finishNotes()
            return
        }
        if (!armedOnly && !voice) song.track(selectedTrack ?: 0)?.takeIf { it.kind == TRACK_INSTRUMENT }?.let {
            startNotes(it)
            return
        }
        if (beforeTake { startOrStopRecording(armedOnly, phrase, voice) }) return
        if (micAway || micComing) {
            recordWhenOpen = true
            phraseWhenOpen = phrase
            micAway = false
            message = "Opening the microphone…"
            scope?.launch { delay(4000); if (recordWhenOpen) { recordWhenOpen = false; phraseWhenOpen = null; message = "The microphone isn't ready. Try Record again" } }
            return
        }
        if (armedOnly) {
            val armed = song.tracks.filter { it.kind == TRACK_AUDIO && it.armed }
            if (armed.isEmpty() || armed.none { effectiveMode(it) != INPUT_NONE }) {
                message = "Choose an armed track with a connected input"
                return
            }
            toggleNativeRecord(armed.joinToString(", ") { it.name })
            return
        }

        if (currentInput == InputDevice.None) {
            message = "Audio input isn't ready. Allow microphone access or reconnect your input, then try Record."
            return
        }
        val target = chooseRecordTarget() ?: return
        selectedTrack = target.id
        lastVoice = target.id
        if (selectedClip?.first != target.id) selectedClip = null
        if (effectiveMode(target) == INPUT_NONE &&
            inputOptions.none { sameInput(it.device, inputOf(target)) }) {
            message = "${target.name}'s input isn't connected. Choose an available input in the track settings."
            return
        }
        armOnlyRecordTarget(target)
        val armed = song.track(target.id) ?: return
        if (effectiveMode(armed) != INPUT_NONE) {
            toggleNativeRecord(armed.name, phrase = phrase)
            return
        }
        // MainActivity follows the armed track's input and calls openStreams.
        // Wait for that *actual* successful open, with cancellation/timeout.
        pendingRecordTrack = armed.id
        pendingPhrase = phrase
        val generation = ++pendingRecordGeneration
        message = "Opening input for ${armed.name}… Tap Rec to cancel."
        scope?.launch {
            delay(4000)
            if (pendingRecordTrack == armed.id && pendingRecordGeneration == generation) {
                cancelPendingRecord()
                message = "Input not ready. Check the connection and tap Record again."
            }
        }
    }

    private var lastVoice: Int? = null

    private fun chooseRecordTarget(): Track? {
        // Never onto the beat: the newest clip is the one heard, so a take there
        // would play instead of it.
        val selected = song.tracks.firstOrNull { it.id == selectedTrack && it.kind == TRACK_AUDIO && !it.backing }
        // With a beat, an instrument or a bus chosen it is where the voice went last.
        val existing = selected ?: song.tracks.firstOrNull { it.id == lastVoice && it.kind == TRACK_AUDIO && !it.backing } ?: song.tracks.firstOrNull {
            it.kind == TRACK_AUDIO && it.armed && !it.backing && effectiveMode(it) != INPUT_NONE
        } ?: song.tracks.firstOrNull {
            it.kind == TRACK_AUDIO && it.clips.isEmpty() &&
                (effectiveMode(it) != INPUT_NONE || !recordsFrom(it))
        }
        if (existing != null) {
            // Empty/unconfigured tracks get the active input, but don't
            // silently substitute the phone mic for a disconnected named USB.
            return if (recordsFrom(existing)) existing
            else existing.copy(inputDevice = currentInput, inputMode = INPUT_CH1)
        }
        // With no audio selection and no ready empty lane, a new vocal track
        // is safer than unexpectedly recording over the instrumental.
        if (currentInput == InputDevice.None) return null
        val id = song.nextTrackId
        val track = Track(id = id, name = "Vocal $id", inputDevice = currentInput, inputMode = INPUT_CH1)
        pushUndo()
        commit(song.copy(tracks = song.tracks + track, nextTrackId = id + 1), track)
        return track
    }

    private fun armOnlyRecordTarget(target: Track) {
        val previous = song.tracks
        val updated = previous.map { t ->
            if (t.id == target.id) target.copy(armed = true)
            else if (t.armed) t.copy(armed = false) else t
        }
        if (updated == previous) return
        // Arm/input switches are live routing changes, not a clip edit.
        // Don't rebuild the running sampler or audio timeline just to arm.
        saveSettings(song.copy(tracks = updated))
        updated.zip(previous).filter { (after, before) -> after != before }.forEach { (after, _) -> syncParams(after) }
    }

    private fun cancelPendingRecord() {
        pendingRecordTrack = null
        pendingPhrase = null
        pendingRecordGeneration++
    }

    private fun startPendingRecordIfReady() {
        val id = pendingRecordTrack ?: return
        val target = song.track(id)
        if (target == null || !target.armed || song.tracks.any { it.armed && it.id != id }) {
            cancelPendingRecord()
            message = "Recording start cancelled: armed tracks changed"
            return
        }
        if (effectiveMode(target) == INPUT_NONE) return
        val phrase = pendingPhrase
        cancelPendingRecord()
        if (!captureActiveNow()) toggleNativeRecord(target.name, phrase = phrase)
    }

    /** Check the actual engine immediately, not the previous 33 ms UI poll. */
    private fun captureActiveNow(): Boolean {
        Engine.engineState(stateBuf)
        return stateBuf[ST_RECORDING] != 0L || stateBuf[ST_REC_PENDING] != 0L
    }

    /** The native engine owns the atomic punch-in/punch-out decision.
     *  Returns true when a take started. */
    private fun toggleNativeRecord(targetName: String? = null, countIn: Boolean = true, phrase: LyricRun? = null): Boolean {
        val starting = !captureActiveNow()
        val comeIn = comeInOn
        comeInOn = 0
        if (starting && !requestFocus(forTake = true)) {
            message = "Can't record while a call or another app holds the audio"
            return false
        }
        if (starting) {
            quiet.begin()
            cutWhy = null
        }
        if (starting && phrase != null && countIn) {
            // Do this after the input has opened, so a cancelled route
            // change cannot move the playhead or overwrite the old loop.
            Engine.transportStopAll()
            val loop = phrase.words.loopRange(song.sampleRate)
            setLoopRegion(loop.start, loop.end)
            seek(loop.start)
            playheadFrame = loop.start
        }
        // Down to the millisecond and with a random part: two takes started
        // within a second must not share a file, nor two phones a name.
        val base = "take_" + SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date()) +
            java.util.UUID.randomUUID().toString().take(4)
        if (starting) {
            takeGain = if (currentInput == InputDevice.Mic) 10f.pow(micBoostDb / 20f) else 1f
            retakeWhenPlaced = false
        }
        val open = starting && activeOutputRoute == PHONE_SPEAKER
        // What the microphone gives back over the speaker can't be told from
        // the beat, so then there is nothing to keep.
        val howls = open && song.tracks.any { it.armed && it.monitor && effectiveMode(it) != INPUT_NONE }
        Engine.setPlayedDir(if (open && !howls) playedDir.apply { mkdirs() }.absolutePath else "")
        sungOpen = null
        val bars = if (phrase != null) countInBars.coerceAtLeast(1) else countInBars.coerceAtLeast(comeIn)
        val countInFrames = if (countIn) bars * song.beatsPerBar * framesPerBeat else 0L
        // Freeze latency once for both the native stop point and the edit.
        val latency = if (starting) Latency.frames(context, activeOutputRoute, Engine.routeLatencyFrames(), currentInput) else 0L
        val late = if (starting) Engine.songLateFrames() else 0
        val length = phrase?.words?.loopRange(song.sampleRate)?.length ?: 0L
        val goal = phrase?.passes ?: 0
        val limit = if (goal > 0) length * goal + latency + late else 0L
        if (starting) Engine.setTakeNote(org.json.JSONObject().put("delay", latency + late).put("gain", takeGain.toDouble()).toString())
        val result = Engine.toggleRecordSession(gen, audioDir.absolutePath, base, countInFrames, limit)
        if (starting && result != REC_TOGGLE_STARTED) takeOver()
        if (result == REC_TOGGLE_ERROR) message = Engine.lastRecordError()
        else if (result == REC_TOGGLE_STARTED) {
            micWatch.begin()
            holdCut(null)
            // Read now, while the route the take is sung through is the open one.
            takeRoute = TakeRoute(activeOutputRoute, currentInput, latency, late, phrase)
            passDelay = latency + late
            passFrames = length
            passGoal = goal
            lastTake = null
            RecordingService.start(context)
            if (targetName != null) {
                val over = song.loopEnabled && playheadFrame < song.loopEnd
                message = if (howls) "Hear yourself is on without headphones. Turn it off or the speaker will howl"
                else if (over) "Recording takes to $targetName, a new one each time around" else "Recording to $targetName"
            }
        }
        return result == REC_TOGGLE_STARTED
    }

    /** Places a finished recording's takes on the timeline. The engine hands
     *  each result out once (the fetch consumes its ready flag), so a call
     *  with nothing fresh parked is a no-op and takes can't double up. */
    private fun placeRecordedTakes() {
        val result = Engine.recordResultLongs()
        if (result.size < RR_TAKES) return
        val paths = Engine.recordResultPaths()
        val (loopStart, loopEnd) = Engine.recordResultLoop()
        val startFrame = result[RR_START_FRAME]
        val dropped = result[RR_DROPPED]
        val count = result[RR_COUNT].toInt()
        if (dropped > 0) message = "Recording dropped $dropped frames"
        if (result[RR_IO_OK] == 0L) message = "Storage is full or failing. Kept what was written of the take"

        // The route's own report, not one global constant: a take monitored
        // over Bluetooth arrives hundreds of ms late, not the interface's ten.
        val reported = Engine.routeLatencyFrames()
        Latency.learn(context, activeOutputRoute, reported)
        // Why it stopped: a device change under it, or not.
        Engine.engineState(stateBuf)
        val endedByRoute = stateBuf[ST_REC_END_REASON] == REC_END_ROUTE.toLong()
        // A call moves the sound to the earpiece as well: that is no change of headphones to carry on over.
        if (endedByRoute && cutWhy == null && audioManager.mode != AudioManager.MODE_NORMAL) cutWhy = CutWhy.Call
        val cut = cutWhy?.let { whyCut(it) }
        cutWhy = null
        // What came after the microphone had gone is nothing, and isn't kept on the timeline.
        val dead = if (cut != null) stateBuf[ST_REC_SILENT] else 0L
        // A take is placed with the delay of the route it was sung through.
        // Once a device change has moved the streams on, the open route is
        // the wrong one to ask.
        val started = takeRoute
        takeRoute = null
        passGoal = 0
        passFrames = 0L
        levelNews = null
        carriesOn = null
        val sameRoute = started == null || (started.route == activeOutputRoute && started.input == currentInput)
        val latency = (if (sameRoute && !endedByRoute && (started?.phrase?.passes ?: 0) == 0) Latency.frames(context, activeOutputRoute, reported, currentInput)
        else started?.latency ?: Latency.frames(context, activeOutputRoute, reported, currentInput)) +
            // And as late as the song it was sung to left the engine.
            (started?.songLate ?: Engine.songLateFrames())
        if (endedByRoute && (started?.phrase?.passes ?: 0) > 0) {
            message = "Audio device changed. Check your saved passes before recording again."
        } else if (endedByRoute && cut == null && started != null && result[RR_COUNT] > 0 && scope != null) {
            // Carried on by resumeTakeIfReady once the streams are back.
            resumeTake = ResumeTake(started.route, started.input, android.os.SystemClock.uptimeMillis() + RESUME_WAIT_MS, started.phrase)
            message = "The audio device changed. Recording carries on in a moment"
        }
        val before = song
        var s = song
        val touched = mutableListOf<Track>()
        var landed: LastTake? = null
        var top: Clip? = null
        var passCount = 0
        for (i in 0 until minOf(count, paths.size)) {
            val trackId = result[RR_TAKES + 2 * i].toInt()
            val frames = result[RR_TAKES + 2 * i + 1].let { if (dead in 1 until it) it - dead else it }
            if (frames <= 0 || startFrame < 0) continue
            val track = s.track(trackId) ?: continue
            // Latency compensation and, for a take recorded over the loop, one
            // clip per time around: see cutTake.
            val take = "audio/" + File(paths[i]).name
            val allPasses = cutTake(startFrame, frames, latency, loopStart, loopEnd)
            val passes = started?.phrase?.words?.let { phrase -> allPasses.mapNotNull { it.inPhrase(phrase) } } ?: allPasses
            if (passes.isEmpty()) continue
            val clips = passes.mapIndexed { n, p ->
                Clip(
                    id = s.nextClipId + n, take = take, srcStart = p.srcStart,
                    length = p.length, start = p.start, gain = takeGain,
                )
            }
            val updated = track.copy(clips = track.clips + clips)
            s = s.withTrack(updated).copy(
                nextClipId = s.nextClipId + clips.size,
                takeOrigins = s.takeOrigins + (take to (startFrame - latency).coerceAtLeast(0)),
                takeGains = if (takeGain == 1f) s.takeGains else s.takeGains + (take to takeGain),
            )
            landed = LastTake(trackId, clips.mapTo(HashSet()) { it.id }, startFrame)
            top = clips.last()
            passCount = clips.size
            touched += updated
        }
        // A take is an undo step of its own, so the next undo takes its clips
        // off the timeline (the files stay on the recordings screen) instead
        // of reverting an earlier edit and dropping the take with it.
        if (touched.isNotEmpty()) {
            pushUndo(before)
            // Before the song that knows them can be saved.
            journalsDue.incrementAndGet()
        }
        commit(s, *touched.toTypedArray())
        // The loop was locked, or off, while the take ran.
        syncLoop()
        // Only an ordinary one-track take can be done over with one tap.
        lastTake = landed?.takeIf { touched.size == 1 }
        val again = retakeWhenPlaced
        retakeWhenPlaced = false
        for (t in touched) if (t.rack?.let { it.matchTakes || it.trimDb == null } == true) tuneRack(t.id)
        if (cut != null && top == null) message = "${cut.said} before anything was sung"
        val clip = top ?: return
        val trackId = touched.last().id
        if (again) {
            retake()
            return
        }
        if (cut != null) {
            holdCut(CutOff(trackId, clip.id, clip.end, cut))
            message = null
        } else if (passCount > 1) {
            selectClip(trackId, clip.id)
            message = "$passCount takes. Open Takes to compare them."
        }
        offerBeatRemoval(trackId, clip)
        reportLevel(clip, matched = song.track(trackId)?.rack?.matchTakes == true)
    }

    // ---- sung without headphones ----

    private val playedDir: File get() = File(projectDir, "played")

    /** The file with what the speaker played during a take, if it was kept. */
    private fun playedFor(take: String): File? =
        File(playedDir, File(take).name.substringBeforeLast("_t") + ".wav").takeIf { take.startsWith("audio/take_") && it.isFile }

    /** Whether the beat can be taken out of this clip. */
    fun canRemoveBeat(clip: Clip): Boolean = !clip.isPattern && playedFor(renderOf(clip).source) != null

    /** The take that was just sung with the beat on the phone's speaker, as
     *  (track, clip), while the offer to take it out stands. */
    var sungOpen: Pair<Int, Int>? by mutableStateOf(null)
        private set

    private fun offerBeatRemoval(trackId: Int, clip: Clip) {
        val played = playedFor(clip.take) ?: return
        scope?.launch {
            val peak = withContext(Dispatchers.IO) { Engine.clipPeak(played.absolutePath, 0, Engine.wavInfo(played.absolutePath)[0]) }
            // Nothing was playing: nothing to take out, now or later.
            if (peak < 0.003f) withContext(Dispatchers.IO) { played.delete() }
            else if (song.track(trackId)?.clips?.any { it.id == clip.id } == true && !captureActiveNow()) sungOpen = trackId to clip.id
        }
    }

    /** While the microphone records, the song is all that sounds. */
    fun soundsWait(): Boolean {
        if (!status.recording && !status.recPending) return false
        message = "The microphone is recording. Listen to this after the take"
        return true
    }

    fun forgetSungOpen() {
        sungOpen = null
    }

    fun removeBeat(trackId: Int, clipId: Int, on: Boolean = true) {
        sungOpen = null
        renderClip(trackId, clipId) { it.copy(beatRemoved = on) }
    }

    /** A take the boost puts over full scale gets as much of it as fits, on
     *  every pass of it that is still as it was placed. No undo step of its own:
     *  it belongs to the take. */
    private fun fitBoost(clip: Clip, gain: Float): Boolean {
        val touched = song.tracks.filter { t -> t.clips.any { it.take == clip.take && it.gain == clip.gain } }
        if (touched.isEmpty() || captureActiveNow()) return false
        val now = touched.map { t -> t.copy(clips = t.clips.map { if (it.take == clip.take && it.gain == clip.gain) it.copy(gain = gain) else it }) }
        commit(now.fold(song) { s, t -> s.withTrack(t) }.copy(takeGains = song.takeGains + (clip.take to gain)), *now.toTypedArray())
        return true
    }

    /** Says so when a take was too hot, and which of the two kinds of hot. */
    private fun reportLevel(clip: Clip, matched: Boolean) {
        scope?.launch {
            val data = peaksFor(clip.take)?.data ?: return@launch
            val peak = data.maxOfOrNull { abs(it.toInt()) }?.let { (it / PeakData.FULL) * (it / PeakData.FULL) } ?: return@launch
            if (peak == 0f) {
                say("That take is silent. Check that the microphone isn't blocked or in use by another app")
            } else if (peak >= 0.99f) {
                say("That take hit the limit of the input. Back off the mic a little")
            } else if (!matched && peak * clip.gain > 1f && fitBoost(clip, FULL_TAKE / peak)) {
                say("You were close to the mic, so that take got less boost. The recording is clean")
            }
        }
    }

    /** True while the last take can be done over with one tap. */
    val canRetake: Boolean
        get() {
            if (status.recording) return true
            val t = lastTake ?: return false
            val ids = song.track(t.trackId)?.clips?.mapTo(HashSet()) { it.id } ?: return false
            return ids.containsAll(t.clipIds)
        }

    /**
     * Takes it from where the last take started: off the timeline with the old
     * one, back to its first frame, recording again. During a take it first
     * ends that one. Nothing is deleted: every try stays in Takes, and undo
     * brings the old one back.
     */
    fun retake() {
        if (captureActiveNow()) {
            retakeWhenPlaced = true
            stopAll()
            return
        }
        val t = lastTake ?: return
        val track = song.track(t.trackId) ?: return
        if (status.transport != TRANSPORT_STOPPED) stopAll()
        lastTake = null
        pushUndo()
        val updated = track.copy(clips = track.clips.filterNot { it.id in t.clipIds })
        commit(song.withTrack(updated), updated)
        selectedClip = null
        selectedTrack = track.id
        seek(t.from)
        playheadFrame = t.from
        toggleRecord()
    }

    // ---- track ops ----

    private fun syncRouting(track: Track) = Engine.setRouting(gen, track.id, track.routingWords())

    fun addBus(name: String = "Bus"): Int {
        if (song.tracks.count { it.isBus } >= MAX_BUSES) {
            message = "This song already has $MAX_BUSES buses"
            return MASTER_TRACK_ID
        }
        val id = song.nextTrackId
        val bus = Track(id, freeTrackName(name.trim().take(21).ifEmpty { "Bus" }), kind = TRACK_BUS,
            inputDevice = InputDevice.None, inputMode = INPUT_NONE)
        pushUndo()
        commit(song.copy(tracks = song.tracks + bus, nextTrackId = id + 1), bus)
        return id
    }

    /** A gesture edits just the mix. Other controls may have changed while the finger was down. */
    private fun routed(track: Track): Track? {
        val live = song.track(track.id) ?: return null
        if (live.id == MASTER_TRACK_ID || live.uid != track.uid) return null
        val next = live.copy(output = track.output, sends = track.sends,
            gainAutomation = track.gainAutomation, panAutomation = track.panAutomation)
        return next.takeIf { it.validRouting(song.tracks.filter { t -> t.isBus }.map { t -> t.id }.toSet()) }
    }

    fun previewMixRouting(track: Track) {
        routed(track)?.let { syncRouting(it) }
    }

    fun setMixRouting(track: Track) {
        val current = song.track(track.id) ?: return
        val next = routed(track)
        if (next == null || current.sameRouting(next)) {
            if (current.id != MASTER_TRACK_ID) syncRouting(current)
            return
        }
        pushUndo()
        commit(song.withTrack(next), next)
    }

    fun addTrack(name: String = "Track ${song.nextTrackId}") {
        pushUndo()
        val id = song.nextTrackId
        // On the input that is there right now, like a new song's tracks.
        val input = inputOptions.firstOrNull()?.device ?: InputDevice.Mic
        val track = Track(id = id, name = name, inputDevice = input, inputMode = INPUT_CH1)
        commit(song.copy(tracks = song.tracks + track, nextTrackId = id + 1), track)
    }

    fun renameTrack(trackId: Int, name: String) {
        val track = song.track(trackId) ?: return
        val trimmed = name.trim().take(24)
        if (trimmed.isEmpty() || trimmed == track.name) return
        pushUndo()
        // A name that says what it is counts for more than what was heard.
        val renamed = track.copy(name = trimmed, part = track.part?.takeIf { org.paw.app.model.roleNamed(trimmed) == null })
        commit(song.withTrack(renamed))
        syncDiff(track, renamed)  // a "Bass" is no voice
    }

    fun removeTrack(trackId: Int) {
        if (trackId == MASTER_TRACK_ID || song.track(trackId) == null) return
        pushUndo()
        // Only the clip references die with the track; the recordings on disk
        // are untouched, and undo brings the track back whole.
        val next = song.withoutMixTrack(trackId)
        val rerouted = next.tracks.filter { song.track(it.id)?.sameRouting(it) == false }
        commit(next, *rerouted.toTypedArray())
        Engine.removeTrack(gen, trackId)
        if (selectedClip?.first == trackId) selectedClip = null
        if (selectedTrack == trackId) selectedTrack = null
    }

    /**
     * undoable=false for continuous gestures; the UI calls beginGesture()
     * once at the gesture start instead.
     */
    fun updateTrack(trackId: Int, undoable: Boolean = true, transform: (Track) -> Track) {
        val track = song.track(trackId) ?: return
        val updated = transform(track)
        if (undoable) pushUndo()
        commit(song.withTrack(updated), updated)
    }

    // ---- arm and monitor ----
    // Live switches, not edits: neither is an undo step, and undo leaves them
    // as they are.

    /**
     * Points an audio track at an input. An armed track keeps the one device
     * rule: other armed tracks on a different device are disarmed, as when
     * arming. Picked over what the track would follow by itself, the input
     * stays through plugging in and pulling out.
     */
    fun setInput(trackId: Int, device: InputDevice, mode: Int) {
        val track = song.track(trackId) ?: return
        if (track.kind != TRACK_AUDIO) return
        val next = track.copy(inputDevice = device, inputMode = mode, inputPicked = false).let { it.copy(inputPicked = it.inputFrom(inputOptions) != device) }
        if (inputOf(track) == inputOf(next) && track.inputMode == mode && track.inputPicked == next.inputPicked) return
        updateTrack(trackId) { next }
        if (track.armed) {
            setArmed(trackId, false)
            setArmed(trackId, true)
        }
    }

    /** Marks a track as the beat, which Record passes over, or as one to
     *  record on. */
    fun setBacking(trackId: Int, on: Boolean) {
        updateTrack(trackId) { if (it.kind != TRACK_AUDIO) it else it.copy(backing = on, armed = it.armed && !on) }
    }

    /**
     * Arms or disarms a track. The engine opens one input device at a time,
     * so arming a track on another device than the tracks already armed
     * disarms those and says so. Channels of the same device can be armed
     * together.
     */
    fun setArmed(trackId: Int, on: Boolean) {
        val track = song.track(trackId) ?: return
        if (track.kind != TRACK_AUDIO || track.armed == on) return
        val disarmed = if (!on || !recordsFrom(track)) emptyList() else song.tracks.filter {
            it.id != trackId && it.armed && recordsFrom(it) && !sameInput(inputOf(it), inputOf(track))
        }
        val updated = listOf(track.copy(armed = on)) + disarmed.map { it.copy(armed = false) }
        commit(updated.fold(song) { s, t -> s.withTrack(t) }, *updated.toTypedArray())
        if (disarmed.isNotEmpty()) {
            message = "${disarmed.joinToString(", ") { it.name }} disarmed: " +
                "${track.name} records from ${inputLabel(inputOf(track))}"
        }
    }

    /** Software monitoring for an armed track. Not an undo step. */
    fun setMonitor(trackId: Int, on: Boolean) {
        val track = song.track(trackId) ?: return
        if (track.kind != TRACK_AUDIO || track.monitor == on) return
        val updated = track.copy(monitor = on)
        commit(song.withTrack(updated), updated)
    }

    private fun recordsFrom(t: Track) = t.inputMode != INPUT_NONE && t.inputDevice != InputDevice.None

    /** "Any interface" is whichever interface is connected first, the same
     *  rule MainActivity uses to choose the device it opens. */
    private fun resolveInput(d: InputDevice): InputDevice =
        if (d == InputDevice.AnyUsb) inputOptions.firstOrNull { it.device.isUsb }?.device ?: d else d

    private fun sameInput(a: InputDevice, b: InputDevice): Boolean {
        val ra = resolveInput(a)
        val rb = resolveInput(b)
        // With no interface connected an unresolved "any interface" may still
        // turn out to be the named one; keep both armed.
        if (ra.isUsb && rb.isUsb && (ra == InputDevice.AnyUsb || rb == InputDevice.AnyUsb)) return true
        return ra == rb
    }

    private fun inputLabel(d: InputDevice): String = when (val r = resolveInput(d)) {
        InputDevice.Mic -> "the phone mic"
        is InputDevice.Usb -> r.name
        else -> "the interface"
    }

    // ---- clip ops (all reference arithmetic; takes are immutable) ----

    private fun selectClip(trackId: Int, clipId: Int) {
        selectedClip = trackId to clipId
        selectedTrack = trackId
    }

    private fun takeFrames(rel: String): Long = peakCache[rel]?.frames
        ?: Engine.wavInfo(absPath(rel))[0]

    /** Cache-only take length for drag previews: never touches disk, so it is
     *  safe in the draw path. Unknown (cache still filling) means no cap; the
     *  commit re-clamps against the real length anyway. */
    fun takeFramesCached(rel: String): Long = peakCache[rel]?.frames ?: Long.MAX_VALUE

    fun trimClipLeft(trackId: Int, clipId: Int, newStart: Long) {
        editClip(trackId, clipId) { it.trimmedLeft(newStart) }
    }

    fun trimClipRight(trackId: Int, clipId: Int, newEnd: Long) {
        editClip(trackId, clipId) {
            it.trimmedRight(newEnd, if (it.isPattern) Long.MAX_VALUE else takeFrames(it.take))
        }
    }

    fun setClipFades(trackId: Int, clipId: Int, fadeIn: Long, fadeOut: Long) {
        editClip(trackId, clipId) { it.withFades(fadeIn, fadeOut) }
    }

    /** Moves a clip by a few milliseconds, off any grid. */
    fun nudgeClip(trackId: Int, clipId: Int, ms: Int) {
        editClip(trackId, clipId) { it.movedTo(it.start + ms * song.sampleRate / 1000L) }
    }

    /** This clip's own level, linear. */
    fun setClipGain(trackId: Int, clipId: Int, gain: Float) {
        editClip(trackId, clipId) { if (it.isPattern) it else it.copy(gain = gain.coerceIn(0f, MAX_CLIP_GAIN)) }
    }

    /** The level a clip goes back to: what its take was recorded at. */
    fun defaultGainOf(clip: Clip): Float = song.takeGains[clip.take] ?: 1f

    fun splitClip(trackId: Int, clipId: Int, atFrame: Long) {
        val track = song.track(trackId) ?: return
        val clip = track.clips.find { it.id == clipId } ?: return
        val offset = atFrame - clip.start
        if (offset < MIN_CLIP_FRAMES || clip.length - offset < MIN_CLIP_FRAMES) return
        pushUndo()
        // A cut is no edge: the two carry on one another and sound as the one
        // did, fades and all (see List<Clip>.runs). A fade may reach past the
        // cut for as long as nobody touches either half.
        val left = clip.copy(length = offset, fadeOut = 0)
        val right = Clip(
            id = song.nextClipId,
            take = clip.take,
            srcStart = clip.srcStart + offset,
            length = clip.length - offset,
            start = clip.start + offset,
            fadeIn = 0,
            fadeOut = clip.fadeOut,
            pattern = clip.pattern,
            gain = clip.gain,
        )
        val updated = track.copy(
            clips = track.clips.flatMap { if (it.id == clipId) listOf(left, right) else listOf(it) },
        )
        commit(song.withTrack(updated).copy(nextClipId = song.nextClipId + 1), updated)
        // The part ahead of the line, where the next cut will be.
        if (selectedClip == trackId to clipId) selectClip(trackId, right.id)
    }

    fun duplicateClip(trackId: Int, clipId: Int) {
        val track = song.track(trackId) ?: return
        val clip = track.clips.find { it.id == clipId } ?: return
        pushUndo()
        val copy = clip.copy(id = song.nextClipId, start = clip.end)
        val updated = track.copy(clips = track.clips + copy)
        commit(song.withTrack(updated).copy(nextClipId = song.nextClipId + 1), updated)
        selectClip(trackId, copy.id)
    }

    /**
     * Puts a clip down at [newStart], on its own track or another of the same
     * kind. Where it lands on other clips it goes on top, since what was just
     * placed is what should be heard.
     */
    fun placeClip(trackId: Int, clipId: Int, toTrackId: Int, newStart: Long) {
        val src = song.track(trackId) ?: return
        val dest = song.track(toTrackId) ?: return
        val clip = src.clips.find { it.id == clipId } ?: return
        if (src.kind != dest.kind || clip.isPattern && src.id != dest.id) return
        val placed = clip.movedTo(newStart)
        if (placed == clip && src.id == dest.id) return
        pushUndo()
        val rest = dest.clips.filterNot { it.id == clipId }
        val covers = rest.any { it.start < placed.end && placed.start < it.end }
        val clips = if (src.id == dest.id && !covers) dest.clips.map { if (it.id == clipId) placed else it } else rest + placed
        val newDest = dest.copy(clips = clips)
        if (src.id == dest.id) {
            commit(song.withTrack(newDest), newDest)
        } else {
            val newSrc = src.copy(clips = src.clips.filterNot { it.id == clipId })
            commit(song.withTrack(newSrc).withTrack(newDest), newSrc, newDest)
        }
        selectClip(dest.id, clip.id)
    }

    // ---- copy and paste ----

    /** The copied clip and the kind of track it came from. */
    var clipboard: Pair<Clip, Track>? by mutableStateOf(null)
        private set

    fun copyClip(trackId: Int, clipId: Int) {
        val track = song.track(trackId) ?: return
        clipboard = (track.clips.find { it.id == clipId } ?: return) to track
        message = "Copied. Tap an empty spot on a track to paste it at the line"
    }

    fun clearClipboard() {
        clipboard = null
    }

    /** True if what was copied can go on this track. */
    fun canPasteOn(track: Track): Boolean {
        val (clip, from) = clipboard ?: return false
        return if (clip.isPattern) track.id == from.id && song.pattern(clip.pattern) != null else track.kind == TRACK_AUDIO
    }

    fun pasteClip(trackId: Int, atFrame: Long) {
        val track = song.track(trackId) ?: return
        val (clip, _) = clipboard ?: return
        if (!canPasteOn(track)) return
        // Its recording may have been deleted since.
        if (!clip.isPattern && !File(absPath(clip.take)).exists() && !store.restoreTake(projectDir, clip.take)) {
            message = "The copied recording is gone"
            clipboard = null
            return
        }
        pushUndo()
        val pasted = clip.copy(id = song.nextClipId, start = atFrame.coerceAtLeast(0), uid = "")
        val updated = track.copy(clips = track.clips + pasted)
        commit(song.withTrack(updated).copy(nextClipId = song.nextClipId + 1), updated)
        selectClip(trackId, pasted.id)
    }

    // ---- edits that change the sound ----
    // Each makes a new file next to the recordings and points the clip at it.
    // The recording is never touched, and the recipe is kept (Song.renders),
    // so the next change starts from the recording and not from the copy.

    /** The clip an edit is being made for, or null. */
    var renderingClip: Int? by mutableStateOf(null)
        private set

    /** What has been done to this clip's sound so far. */
    fun renderOf(clip: Clip): Render = song.renders[clip.take] ?: Render(source = clip.take)

    /** Raises or lowers a clip so its loudest moment sits just under full. */
    fun normalizeClip(trackId: Int, clipId: Int) {
        val scope = scope ?: return
        val clip = song.track(trackId)?.clips?.find { it.id == clipId } ?: return
        if (clip.isPattern) return
        scope.launch {
            val peak = withContext(Dispatchers.IO) { Engine.clipPeak(absPath(clip.take), clip.srcStart, clip.length) }
            if (peak <= 1e-4f) {
                message = "There is nothing to hear in that clip"
                return@launch
            }
            val gain = (10f.pow(-1f / 20f) / peak).coerceAtMost(MAX_CLIP_GAIN)
            setClipGain(trackId, clipId, gain)
            message = "Peaks at −1 dB now"
        }
    }

    /**
     * Changes a clip's sound by [change], which gets what was done so far.
     * Asked for the original, it goes back to the recording itself. The clip
     * keeps its place, its volume and its part of the recording.
     */
    fun renderClip(trackId: Int, clipId: Int, change: (Render) -> Render) {
        val scope = scope ?: return
        val clip = song.track(trackId)?.clips?.find { it.id == clipId } ?: return
        if (clip.isPattern) return
        if (renderingClip != null) {
            message = "Still working on the last edit"
            return
        }
        val now = renderOf(clip)
        val want = change(now)
        if (want == now) return
        val (from, length) = if (now.isOriginal) clip.srcStart to clip.length else now.toSource(clip.srcStart, clip.length)
        if (length > (if (want.beatRemoved) MAX_BEAT_REMOVAL_SECONDS else MAX_RENDER_SECONDS) * song.sampleRate) {
            message = "That clip is too long for this. Split it first"
            return
        }
        fun swap(take: String, start: Long, len: Long, recipe: Render?) {
            val track = song.track(trackId) ?: return
            val current = track.clips.find { it.id == clipId } ?: return
            // Trimmed, split or edited while this ran: the result is of a clip
            // that is no longer there.
            if (current.take != clip.take || current.srcStart != clip.srcStart || current.length != clip.length) {
                message = "The clip changed while that ran, so it was left alone"
                return
            }
            val k = len.toDouble() / clip.length
            val edited = current.copy(
                take = take, srcStart = start, length = len.coerceAtLeast(MIN_CLIP_FRAMES),
                fadeIn = (current.fadeIn * k).toLong(), fadeOut = (current.fadeOut * k).toLong(),
            ).clampFades()
            pushUndo()
            val updated = track.copy(clips = track.clips.map { if (it.id == clipId) edited else it })
            val gain = song.takeGains[want.source]
            commit(
                song.withTrack(updated).copy(
                    renders = if (recipe == null) song.renders else song.renders + (take to recipe),
                    takeGains = if (recipe == null || gain == null) song.takeGains else song.takeGains + (take to gain),
                    takeOrigins = if (recipe == null) song.takeOrigins
                    else song.takeOrigins + (take to (current.start - start).coerceAtLeast(0)),
                ),
                updated,
            )
        }
        if (want.isOriginal) {
            swap(want.source, from.coerceAtLeast(0), length, null)
            return
        }
        renderingClip = clipId
        scope.launch {
            try {
                val total = withContext(Dispatchers.IO) { Engine.wavInfo(absPath(want.source))[0] }
                val lo = (from - RENDER_MARGIN_FRAMES).coerceAtLeast(0)
                val hi = (from + length + RENDER_MARGIN_FRAMES).coerceAtMost(total)
                if (hi - lo < MIN_CLIP_FRAMES) {
                    message = "Can't read that recording"
                    return@launch
                }
                val recipe = want.copy(srcFrom = lo, srcLength = hi - lo)
                // Takes lists what was brought in apart from what was sung.
                val prefix = if (want.source.startsWith("audio/import_")) "import_edit-" else "edit-"
                val name = prefix + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + "-" +
                    java.util.UUID.randomUUID().toString().take(8) + ".wav"
                val out = File(audioDir, name)
                val error = withContext(Dispatchers.IO) {
                    Engine.renderClip(
                        absPath(want.source), lo, hi - lo, out.absolutePath,
                        recipe.semitones, recipe.stretch, recipe.natural, recipe.reversed, recipe.cleaned,
                        if (recipe.beatRemoved) playedFor(want.source)?.absolutePath ?: "gone" else "",
                    )
                }
                if (error.isNotEmpty()) {
                    out.delete()
                    message = "Couldn't do that: $error"
                    return@launch
                }
                val (start, len) = recipe.fromSource(from, length)
                swap("audio/$name", start, len, recipe)
            } finally {
                renderingClip = null
            }
        }
    }

    fun deleteClip(trackId: Int, clipId: Int) {
        val track = song.track(trackId) ?: return
        val clip = track.clips.find { it.id == clipId } ?: return
        if (notMyTurn()) return
        val next = song.deleteWindow(track, clip)
        val cleared = clipsUnder(trackId, clipId).isNotEmpty()
        pushUndo()
        commit(next, next.track(trackId)!!)
        if (selectedClip?.first == trackId) selectedClip = null
        if (cleared) message = "Cleared all takes under this clip. Undo restores them"
    }

    // ---- recordings ----

    /** Every recording WAV in the project's audio dir, with usage counts. */
    fun allTakes(): List<TakeEntry> {
        val used = HashMap<String, Int>()
        for (t in song.tracks) {
            for (c in t.clips) if (!c.isPattern) used.merge(c.take, 1, Int::plus)
            for (s in t.samples) used.merge(s.take, 1, Int::plus)
        }
        // A recording an edited clip was made from is still in use.
        for ((take, r) in song.renders) used[take]?.let { used.merge(r.source, it, Int::plus) }
        // An edited copy nothing uses is a leftover, not a recording.
        return (audioDir.listFiles { f -> f.isFile && f.name.endsWith(".wav") } ?: emptyArray())
            .filter { !isRenderedTake(it.name) || "audio/" + it.name in used }
            .sortedByDescending { it.lastModified() }
            .map { f ->
                val rel = "audio/" + f.name
                TakeEntry(
                    rel = rel,
                    name = f.name,
                    frames = Engine.wavInfo(f.absolutePath)[0],
                    usedBy = used[rel] ?: 0,
                    file = f,
                )
            }
    }

    /** Moves a recording to the song's trash, where it stays for a week and
     *  where undo can still find it. Refused while any clip references it, so
     *  a delete can never silence the timeline; the screen confirms first. */
    fun deleteRecording(entry: TakeEntry): Boolean {
        if (notMyTurn()) return false
        // A take being written has no clip yet and would read as unused.
        if (status.recording || status.recPending) {
            message = "Recordings can be deleted once recording stops"
            return false
        }
        val used = song.tracks.any { t -> t.clips.any { it.take == entry.rel || song.renders[it.take]?.source == entry.rel } }
        if (used) {
            message = "Recording is on the timeline. Remove its clips first"
            return false
        }
        if (song.tracks.any { t -> t.samples.any { it.take == entry.rel } }) {
            message = "Recording is a sample. Remove the sample first"
            return false
        }
        if (exporting || measuring) {
            message = "Recordings can be deleted once the export is done"
            return false
        }
        if (!store.trashTake(projectDir, entry.file)) {
            message = "Couldn't delete ${entry.name}"
            return false
        }
        return true
    }

    /** How many deleted recordings can still be brought back. */
    fun trashedCount(): Int = store.trashed(projectDir).size

    fun restoreTrash(): Int = store.trashed(projectDir).count { store.restoreTake(projectDir, "audio/" + it.name) }

    /** Frees the space now. The undo steps that used those recordings go
     *  too: they would bring back clips with no sound. */
    fun emptyTrash() {
        val gone = store.trashed(projectDir).mapTo(HashSet()) { "audio/" + it.name }
        store.purgeTrash(projectDir, 0)
        fun Song.uses() = tracks.any { t -> t.clips.any { it.take in gone } || t.samples.any { it.take in gone } }
        undoStack.removeAll { it.uses() }
        redoStack.removeAll { it.uses() }
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    fun addTakeToTrack(trackId: Int, takeRel: String, atFrame: Long) {
        val track = song.track(trackId) ?: return
        if (track.kind != TRACK_AUDIO) {
            message = when (track.kind) {
                TRACK_BUS -> "A bus mixes its inputs. Choose an audio track for this take."
                TRACK_BEAT -> "Beat tracks hold patterns"
                else -> "Instrument tracks hold notes"
            }
            return
        }
        val frames = takeFrames(takeRel)
        if (frames <= 0) {
            message = "Can't read recording"
            return
        }
        pushUndo()
        val clip = Clip(
            id = song.nextClipId,
            take = takeRel,
            srcStart = 0,
            length = frames,
            start = atFrame.coerceAtLeast(0),
            gain = song.takeGains[takeRel] ?: 1f,
        )
        val updated = track.copy(clips = track.clips + clip)
        // An imported take's first placement is its origin.
        val origins = if (takeRel in song.takeOrigins) song.takeOrigins else song.takeOrigins + (takeRel to clip.start)
        commit(song.withTrack(updated).copy(nextClipId = song.nextClipId + 1, takeOrigins = origins), updated)
        selectClip(trackId, clip.id)
        if (updated.rack?.matchTakes == true) tuneRack(trackId)
    }

    /** Where [takeRel] was first placed on the timeline, or null when that
     *  is not known (takes from before origins were kept). */
    fun originalStartOf(takeRel: String): Long? = song.takeOrigins[takeRel]

    // ---- takes stacked on one track ----
    // Later in a track's clip list plays on top where clips overlap.

    /** The older clips on [trackId] that [clipId] overlaps, the one right
     *  under it first. */
    fun clipsUnder(trackId: Int, clipId: Int): List<Clip> {
        val track = song.track(trackId) ?: return emptyList()
        if (track.kind != TRACK_AUDIO) return emptyList()
        val idx = track.clips.indexOfFirst { it.id == clipId }
        if (idx < 0) return emptyList()
        val clip = track.clips[idx]
        return track.clips.subList(0, idx).filter { it.start < clip.end && clip.start < it.end }.reversed()
    }

    /** Puts [clipId] on top of whatever it overlaps. Undoable. */
    fun bringClipToTop(trackId: Int, clipId: Int) {
        val track = song.track(trackId) ?: return
        val clip = track.clips.find { it.id == clipId } ?: return
        if (track.clips.last() == clip) return
        pushUndo()
        val updated = track.copy(clips = track.clips.filterNot { it.id == clipId } + clip)
        commit(song.withTrack(updated), updated)
    }

    private fun editClip(trackId: Int, clipId: Int, transform: (Clip) -> Clip) {
        val track = song.track(trackId) ?: return
        val clip = track.clips.find { it.id == clipId } ?: return
        val transformed = transform(clip)
        if (transformed == clip) return
        pushUndo()  // clip gestures commit once, on release
        val updated = track.copy(
            clips = track.clips.map { if (it.id == clipId) transformed else it },
        )
        commit(song.withTrack(updated), updated)
    }

    // ---- effects ----

    // Mastering. The page tries things on the running master only; the song
    // and its exports are unchanged until it puts one there. See MasterDesk.
    private var masterHeard: Track? = null

    /** The mastering page's helper; null while nothing may be mastered. The
     *  page closes it. */
    fun openMasterDesk(): MasterDesk? {
        val scope = scope ?: return null
        if (captureActiveNow() || exporting || startingRecord || measuring) {
            message = "Finish the recording or export before mastering"
            return null
        }
        if (song.endFrame == 0L) {
            message = "There is nothing to master yet"
            return null
        }
        return MasterDesk(this, scope, context.cacheDir)
    }

    /** What decides how the mix sounds before the mastering: not its name, its
     *  lyrics or which track is armed. The same number on every device. */
    internal fun mixPrint(): Int {
        val s = song
        return s.copy(
            name = "", lyrics = "", lyricCues = emptyList(), uid = "", takeOrigins = emptyMap(), takeGains = emptyMap(), renders = emptyMap(),
            loopStart = 0, loopEnd = 0, loopEnabled = false, clickEnabled = false, countInBars = 0, micBoostDb = 0f,
            tracks = s.tracks.map { it.copy(name = "", uid = "", part = null, armed = false, monitor = false, backing = false, inputDevice = InputDevice.None, inputMode = INPUT_NONE, rack = null, samples = it.samples.map { p -> p.copy(uid = "") }) },
            patterns = s.patterns.map { it.copy(uid = "") },
            master = Track(id = MASTER_TRACK_ID, name = "", inputDevice = InputDevice.None, inputMode = INPUT_NONE, effects = s.master.beforeMastering),
        ).toJson().toString().hashCode()
    }

    /** Sends [next] to the running master, or the song's own for null. The
     *  song isn't touched. Where only settings differ nothing is rebuilt. */
    internal fun playMaster(next: Track?) {
        val from = masterHeard ?: song.master
        masterHeard = next
        val to = next ?: song.master
        syncParams(to)
        if (from.effects.map { it.pluginId } != to.effects.map { it.pluginId }) return syncChain(to)
        to.effects.forEachIndexed { i, e ->
            val was = from.effects[i]
            for (p in e.values.indices) if (e.values[p] != was.values.getOrNull(p)) Engine.setEffectParam(gen, to.id, i, p, e.values[p])
            if (e.bypass != was.bypass || e.mix != was.mix) Engine.setEffectUnitState(gen, to.id, i, e.bypass, e.mix)
        }
    }

    /** Puts [master] on the song as one step to undo. */
    internal fun putMaster(master: Track): Boolean {
        if (captureActiveNow() || exporting || startingRecord) {
            message = "Finish the recording or export before mastering"
            return false
        }
        if (master != song.master) {
            pushUndo()
            playMaster(master)
            masterHeard = null
            saveSettings(song.withTrack(master))
        } else playMaster(null)
        return true
    }

    /** Switches the song's mastering on or off, as it was applied. */
    fun switchMastering(on: Boolean) {
        val m = song.master.mastering ?: return
        if (m.on == on) return
        putMaster(song.master.withMastering(m.copy(on = on)))
    }

    internal fun deskWorking(on: Boolean) { measuring = on }

    // Mix for me. As with mastering, what the page tries is only in the
    // running engine until it puts it on the song. See MixDesk.
    private var mixHeard: Song? = null

    /** The page's helper; null while nothing may be mixed. The page closes it. */
    fun openMixDesk(style: org.paw.app.model.MixStyle? = null): MixDesk? {
        val scope = scope ?: return null
        if (captureActiveNow() || exporting || startingRecord || measuring) {
            message = "Finish the recording or export first"
            return null
        }
        val cast = castOf(song)
        if (cast.roles.size < 2 && cast.unsure.isEmpty() && cast.roles.values.none { it.voice }) {
            message = "It takes a voice or two tracks. There is nothing to mix yet"
            return null
        }
        stopComparing()
        return MixDesk(this, scope, context.cacheDir, style)
    }

    /** Waits until every rack has been set up for its voice. */
    internal suspend fun racksReady() = tuning.values.toList().forEach { it.join() }

    /** Has the engine play [next], [quieterDb] down, or the song itself for null. */
    internal fun playMix(next: Song?, quieterDb: Float = 0f) {
        val from = mixHeard ?: song
        val to = next?.let { s -> s.copy(tracks = s.tracks.map { if (it.solo) it.copy(solo = false) else it }) } ?: song
        mixHeard = to.takeIf { next != null }
        for (t in to.tracks) syncDiff(from.track(t.id), t)
        syncParams(to.master.copy(gain = to.master.gain * 10f.pow(-quieterDb / 20f)))
    }

    /** Puts [next] on the song as one step to undo. */
    internal fun putMix(next: Song): Boolean {
        if (captureActiveNow() || exporting || startingRecord) {
            message = "Finish the recording or export first"
            return false
        }
        playMix(next)
        pushUndo()
        saveSettings(next)
        playMix(null)
        return true
    }

    /** One track through its effects, its fader at 0 dB and in the middle,
     *  from the song's first frame. Blocking, inside [offline]. */
    internal fun renderAlone(track: Track, out: File, cancel: java.util.concurrent.atomic.AtomicBoolean) {
        val s = song
        prepareMixdown(s, bareMaster, listOf(track.copy(gain = 1f, pan = 0f, mute = false, solo = false)))
        finishRender(s.sampleRate, out, 0, cancel)
    }

    /** The mix of [s] through the master's own effects, before the mastering. */
    internal fun measureMix(s: Song, cancel: java.util.concurrent.atomic.AtomicBoolean): MixMeasurement =
        measureThrough(s.copy(tracks = s.tracks.map { it.copy(solo = false) }), s.master.beforeMastering, cancel)

    /** [track] with [rack] on it, set up for the voice as [tuneRack] does. */
    internal fun dress(track: Track, rack: Rack, cancel: java.util.concurrent.atomic.AtomicBoolean): Track {
        val fresh = rack.copy(trimDb = null).inTime(song.tempoBpm)
        val level = track.withTakeGains(takeGains(track))
        val trim = trimOf(level, fresh.effects().dropLast(1), cancel)
        check(!cancel.get()) { "Stopped" }
        return level.withRack(fresh.copy(trimDb = trim ?: 0f))
    }

    /** How loud a voice is before its effects, in dBFS while it sounds. */
    internal fun sungLevel(track: Track): Float {
        var power = 0.0
        var length = 0L
        for (c in track.clips) {
            if (c.isPattern) continue
            val level = Engine.voiceLevel(absPath(c.take), c.srcStart, c.length)
            if (level <= -100f) continue
            power += c.length * 10.0.pow(level / 10.0) * c.gain * c.gain
            length += c.length
        }
        return if (length == 0L) RACK_VOICE_DB else (10 * log10(power / length)).toFloat()
    }

    internal suspend fun <T> offline(work: suspend () -> T): T = offlineRenderMutex.withLock { work() }

    private val bareMaster = Track(id = MASTER_TRACK_ID, name = "Master", inputDevice = InputDevice.None, inputMode = INPUT_NONE)

    /** All tracks through the master's own effects, before the mastering and
     *  its fader. Blocking, inside [offline]. */
    internal fun renderBus(out: File, cancel: java.util.concurrent.atomic.AtomicBoolean) {
        val s = song
        prepareMixdown(s, bareMaster.copy(effects = s.master.beforeMastering))
        finishRender(s.sampleRate, out, 0, cancel)
    }

    internal fun renderThrough(mix: Song, effects: List<Effect>, out: File, cancel: java.util.concurrent.atomic.AtomicBoolean) {
        prepareMixdown(mix, bareMaster.copy(effects = effects))
        finishRender(mix.sampleRate, out, mix.endFrame, cancel)
    }

    private fun finishRender(rate: Int, out: File, frames: Long, cancel: java.util.concurrent.atomic.AtomicBoolean) {
        check(!cancel.get()) { "Stopped" }
        val error = Engine.mixdownRun(rate, out.absolutePath, 32, frames)
        check(!cancel.get()) { "Stopped" }
        check(error.isEmpty()) { error }
    }

    internal fun measureThrough(mix: Song, effects: List<Effect>, cancel: java.util.concurrent.atomic.AtomicBoolean): MixMeasurement {
        check(!cancel.get()) { "Stopped" }
        prepareMixdown(mix, bareMaster.copy(effects = effects))
        val data = Engine.mixdownMeasure(mix.sampleRate, cancel)
        check(!cancel.get()) { "Stopped" }
        check(data.startsWith("{")) { data.ifBlank { "Analysis failed" } }
        return MixMeasurement.parse(data)
    }

    /** The songs somebody has matched to, for every song here. */
    var masterReferences: List<MasterReference> by mutableStateOf(emptyList())
        private set
    var addingReference: Boolean by mutableStateOf(false)
        private set

    private fun loadReferences() {
        scope?.launch {
            val found = withContext(Dispatchers.IO) { store.loadReferences() }
            if (found == null) message = "Your reference songs couldn't be read. The file is kept as it is"
            else masterReferences = found
        }
    }

    /** Listens to the song at [uri] and keeps what it sounds like, not the
     *  song. [then] gets it. */
    fun addReference(uri: Uri, then: (MasterReference) -> Unit) {
        val scope = scope ?: return
        if (addingReference) return
        addingReference = true
        scope.launch {
            val dir = File(context.cacheDir, "reference")
            try {
                val ref = withContext(Dispatchers.IO) {
                    val name = songTitle(context, uri)
                    val file = importTake(context, uri, dir)
                    MasterReference(name, MasterDesk.toneOf(file, java.util.concurrent.atomic.AtomicBoolean(false)).first)
                }
                storeReferences(listOf(ref) + masterReferences.filterNot { it.name.equals(ref.name, ignoreCase = true) }.take(MAX_REFERENCES - 1))
                then(ref)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Can't read that song"
            } finally {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { dir.deleteRecursively() }
                addingReference = false
            }
        }
    }

    fun deleteReference(name: String) {
        scope?.launch { storeReferences(masterReferences.filterNot { it.name == name }) }
    }

    private suspend fun storeReferences(next: List<MasterReference>) {
        val error = withContext(Dispatchers.IO) { runCatching { store.saveReferences(next) }.exceptionOrNull() }
        if (error != null) message = "Couldn't save the reference: ${error.message}" else masterReferences = next
    }

    /** Replace the selected channel's effects as one undoable edit. */
    /** Puts a factory rack on a track. Its old chain is one undo away. */
    fun applyVocalRack(trackId: Int, rack: VocalRack): Boolean = applyRack(trackId, rack.rack())

    fun applyRack(trackId: Int, rack: Rack): Boolean {
        val track = song.track(trackId) ?: return false
        if (track.id == MASTER_TRACK_ID || track.kind != TRACK_AUDIO) return false
        if (catalog.isNotEmpty() && rack.effects().any { plugin(it.pluginId) == null }) {
            message = "An effect in that rack is missing. The old chain is kept"
            return false
        }
        if (rack.inTime(song.tempoBpm).sameSound(track.rack) && rack.name == track.rack?.name) return true
        stopComparing()
        pushUndo()
        val updated = track.withRack(rack.copy(trimDb = null).inTime(song.tempoBpm))
        saveSettings(song.withTrack(updated))
        syncChain(updated)
        tuneRack(trackId)
        return true
    }

    /** What [words] come to on this song: see SaySound. */
    fun readSound(words: String): SaidSound = readSound(words, song.tempoBpm, { id -> plugin(id)?.ports })

    /** Puts what was typed on a track, as a preset where there are such. One step to undo. */
    fun applySaid(trackId: Int, said: SaidSound, words: String): Boolean {
        val track = song.track(trackId) ?: return false
        if (track.id == MASTER_TRACK_ID || said.effects.isEmpty() && said.faderDb == 0f) return false
        if (catalog.isNotEmpty() && said.effects.any { plugin(it.pluginId) == null }) {
            message = "An effect in that is missing. The old chain is kept"
            return false
        }
        val sings = said.effects.any { it.pluginId == HARMONY_ID }
        val key = songKey()
        val effects = said.effects.map { if (it.pluginId == HARMONY_ID && key != null) it.sungIn(key) else it }
        stopComparing()
        pushUndo()
        // Made again from other words, the fader starts from where it was before the first.
        val step = said.faderDb - (track.rack?.saidDb ?: 0f)
        val faded = if (step == 0f) track else track.copy(gain = (track.gain * 10f.pow(step / 20f)).coerceIn(0f, 10f.pow(org.paw.app.model.MAX_FADER_DB / 20f)))
        val updated = if (track.kind == TRACK_AUDIO) faded.withRack(said.copy(effects = effects).rack(words).inTime(song.tempoBpm)) else faded.withShownEffects(effects)
        saveSettings(song.withTrack(updated))
        syncDiff(track, updated)
        if (track.kind == TRACK_AUDIO) tuneRack(trackId)
        if (sings && key == null) keyForHarmonies()
        return true
    }

    // ---- Depth and Space ----

    /** While a finger is on it: the running chain only, nothing is saved. */
    fun previewRack(trackId: Int, depth: Float, space: Float) {
        val track = song.track(trackId) ?: return
        val now = track.asRack()
        pushDifference(trackId, track.shownEffects, now.copy(depth = depth, space = space).effects().dropLast(1))
    }

    /** One step to undo. */
    fun setRack(trackId: Int, depth: Float, space: Float) {
        val track = song.track(trackId) ?: return
        val next = track.asRack().copy(depth = depth.coerceIn(0f, 1f), space = space.coerceIn(0f, 1f))
        if (next == track.rack) return
        pushUndo()
        putRack(track, next)
        tuneRack(trackId)
    }

    fun setMatchTakes(trackId: Int, on: Boolean) {
        val track = song.track(trackId) ?: return
        val rack = track.asRack()
        if (rack.matchTakes == on) return
        pushUndo()
        putRack(track, rack.copy(matchTakes = on))
        if (on) tuneRack(trackId)
    }

    /** Saves [rack] on the track and brings the running chain to it, without a
     *  rebuild when it is the same effects at other settings. */
    private fun putRack(track: Track, rack: Rack) {
        stopComparing()
        val updated = track.withRack(rack)
        saveSettings(song.withTrack(updated))
        val sameShape = track.effects.map { it.pluginId } == updated.effects.map { it.pluginId }
        // A preview may have left the chain anywhere, so every setting is sent.
        if (sameShape) pushDifference(track.id, null, rack.effects()) else syncChain(updated)
    }

    private fun pushDifference(trackId: Int, from: List<Effect>?, to: List<Effect>) {
        to.forEachIndexed { i, e ->
            val was = from?.getOrNull(i)
            // A preview compares with the song, not with the last preview: send
            // whatever this rack moves at all.
            if (was != null && was.values == e.values && was.mix == e.mix && e.scaled(0.37f) == e) return@forEachIndexed
            val at = slot(trackId, i)
            e.values.forEachIndexed { p, v -> Engine.setEffectParam(gen, trackId, at, p, v) }
            Engine.setEffectUnitState(gen, trackId, at, e.bypass || comparing == trackId, e.mix)
        }
    }

    // ---- level matching ----

    private val tuning = HashMap<Int, kotlinx.coroutines.Job>()

    /** A rack is still being set up for its voice. A voice too quiet to go by ends that too, without a number. */
    internal val settingRacks: Boolean get() = tuning.values.any { it.isActive }

    /**
     * Sets a rack up for the voice it is on, off the main thread: brings the
     * takes to the level it is made for, then measures what the chain does to
     * loudness and takes that back out. Neither is an undo step of its own;
     * they finish the edit that asked for them. The next edit starts it over.
     */
    private fun tuneRack(trackId: Int) {
        val scope = scope ?: return
        tuning.remove(trackId)?.cancel()
        tuning[trackId] = scope.launch {
            delay(250)  // a slider is often moved twice
            if (song.track(trackId)?.rack?.matchTakes == true) matchTakes(trackId)
            measureTrim(trackId)
        }
    }

    /**
     * Brings the takes on a track to one level by their clip volume. A clip
     * whose volume was set by hand keeps it.
     */
    private suspend fun matchTakes(trackId: Int) {
        val track = song.track(trackId) ?: return
        val gains = withContext(Dispatchers.IO) { takeGains(track) }
        if (gains.isEmpty()) return
        val now = song.track(trackId) ?: return
        val updated = now.withTakeGains(gains)
        if (updated.clips != now.clips) {
            commit(song.withTrack(updated), updated)
            gains[updated.clips.last().take]?.takeIf { it > HISSY_GAIN }?.let {
                say("That take was very quiet, so it is turned up by %.0f dB. Closer to the mic there is less hiss".format(20f * log10(it)))
            }
        }
    }

    /** What every take still at its own volume needs to come to the level racks are made for. */
    private fun takeGains(track: Track): Map<String, Float> =
        track.clips.filter { !it.isPattern && it.gain == defaultGainOf(it) }.groupBy { it.take }.mapNotNull { (take, clips) ->
            val from = clips.minOf { it.srcStart }
            val length = clips.maxOf { it.srcStart + it.length } - from
            val level = Engine.voiceLevel(absPath(take), from, length)
            if (level <= -100f) return@mapNotNull null
            val peak = Engine.clipPeak(absPath(take), from, length).coerceAtLeast(1e-5f)
            // Never so far that its loudest moment would go over full.
            val gain = minOf(10f.pow((RACK_VOICE_DB - level) / 20f), 0.98f / peak).coerceIn(0.05f, MAX_CLIP_GAIN)
            take to gain
        }.toMap()

    private fun Track.withTakeGains(gains: Map<String, Float>) = copy(clips = clips.map { c ->
        val g = gains[c.take]
        if (g == null || c.isPattern || c.gain != defaultGainOf(c)) c else c.copy(gain = g)
    })

    /** News about the level of the take that just landed. When recording is
     *  carrying on after a device change that is news too, and whichever comes
     *  second is added to the first. */
    private fun say(text: String) {
        levelNews = text
        message = message?.takeIf { it == carriesOn }?.let { "$it. $text" } ?: text
    }
    private var levelNews: String? = null
    private var carriesOn: String? = null

    private suspend fun measureTrim(trackId: Int) {
        // Not while the phone has a take to look after.
        while (captureActiveNow() || startingRecord) delay(300)
        val track = song.track(trackId) ?: return
        val rack = track.rack ?: return
        val never = java.util.concurrent.atomic.AtomicBoolean(false)
        val trim = withContext(Dispatchers.IO) { offlineRenderMutex.withLock { trimOf(track, rack.effects().dropLast(1), never) } } ?: return
        val now = song.track(trackId) ?: return
        // Changed while this listened: the next round is on its way.
        if (!rack.sameSound(now.rack) || now.rack?.trimDb == trim) return
        val updated = now.withRack(now.rack!!.copy(trimDb = trim))
        saveSettings(song.withTrack(updated))
        Engine.setEffectParam(gen, trackId, updated.effects.lastIndex, 0, trim)
    }

    /** What takes the loudness [effects] add to this voice back out, in dB.
     *  Null where there is nothing to go by. Blocking, inside [offline]. */
    private fun trimOf(track: Track, effects: List<Effect>, cancel: java.util.concurrent.atomic.AtomicBoolean): Float? {
        // The fullest dozen seconds of the voice stand for all of it.
        val clip = track.clips.filterNot { it.isPattern }.maxByOrNull { it.length } ?: return null
        val length = minOf(clip.length, 12L * song.sampleRate)
        val part = clip.copy(id = 1, srcStart = clip.srcStart + (clip.length - length) / 2, length = length, start = 0, fadeIn = 0, fadeOut = 0)
        val solo = Track(id = 1, name = track.name, clips = listOf(part))
        val bare = Track(id = MASTER_TRACK_ID, name = "Master", inputDevice = InputDevice.None, inputMode = INPUT_NONE)
        fun loudness(effects: List<Effect>): Double? {
            prepareMixdown(Song(name = "", sampleRate = song.sampleRate), bare, listOf(solo.copy(effects = effects)))
            val data = Engine.mixdownMeasure(song.sampleRate, cancel)
            return if (data.startsWith("{")) runCatching { MixMeasurement.parse(data).lufs }.getOrNull() else null
        }
        val dry = loudness(emptyList()) ?: return null
        val wet = loudness(effects) ?: return null
        return Math.round((dry - wet).toFloat().coerceIn(-18f, 18f) * 10f) / 10f
    }

    // ---- with and without ----

    /** The track being heard without its chain, or null. */
    var comparing: Int? by mutableStateOf(null)
        private set

    /** The voice without the rack, as loud as the rack makes it. Tuning has a
     *  switch of its own and stays as it is. Changes nothing saved. */
    fun compare(trackId: Int) {
        stopComparing()
        val track = song.track(trackId) ?: return
        comparing = trackId
        track.effects.forEachIndexed { i, e ->
            Engine.setEffectUnitState(gen, trackId, i, e.bypass || i >= track.tuneSlot.size, e.mix)
        }
    }

    fun stopComparing() {
        val id = comparing ?: return
        comparing = null
        song.track(id)?.effects?.forEachIndexed { i, e -> Engine.setEffectUnitState(gen, id, i, e.bypass, e.mix) }
    }

    // ---- the musician's own racks ----

    var savedRacks: List<Rack> by mutableStateOf(emptyList())
        private set

    private fun loadRacks() {
        scope?.launch {
            val found = withContext(Dispatchers.IO) { store.loadRacks() }
            if (found == null) message = "Your saved racks couldn't be read. The file is kept as it is"
            else savedRacks = found
        }
    }

    /** Keeps the track's chain under [name] for every song; a name that is
     *  taken is replaced. */
    fun saveRack(trackId: Int, name: String) {
        val rack = song.track(trackId)?.asRack() ?: return
        val clean = name.trim().take(40)
        if (clean.isEmpty() || rack.base.isEmpty()) return
        storeRacks(savedRacks.filterNot { it.name.equals(clean, ignoreCase = true) } + rack.copy(name = clean, trimDb = null)) {
            message = "Saved. $clean is there in every song"
            // The track is on that rack now, by name too.
            val t = song.track(trackId)
            t?.rack?.let { if (it.sameSound(rack)) saveSettings(song.withTrack(t.withRack(it.copy(name = clean)))) }
        }
    }

    fun deleteRack(name: String) = storeRacks(savedRacks.filterNot { it.name == name }) { message = "$name deleted" }

    private fun storeRacks(next: List<Rack>, done: () -> Unit) {
        val scope = scope ?: return
        scope.launch {
            val error = withContext(Dispatchers.IO) { runCatching { store.saveRacks(next) }.exceptionOrNull() }
            if (error != null) message = "Couldn't save: ${error.message}"
            else {
                savedRacks = next
                done()
            }
        }
    }

    // ---- pitch correction ----

    /** Running while the key of a beat is worked out. */
    var findingKey by mutableStateOf(false)
        private set

    /** While a finger is on a slider: the running voice only. */
    fun previewTune(trackId: Int, tune: Tune, style: StylePick? = song.track(trackId)?.tuneStyle) {
        val track = song.track(trackId) ?: return
        if (track.tune != null && track.tuneStyle?.style == style?.style) pushTune(trackId, tune, style)
    }

    /** Only onto a chain that has the tuning and the same style already. */
    private fun pushTune(trackId: Int, tune: Tune, style: StylePick?) {
        (listOf(tune.toEffect()) + style?.effects(tune).orEmpty()).forEachIndexed { i, e ->
            e.values.forEachIndexed { p, v -> Engine.setEffectParam(gen, trackId, i, p, v) }
            Engine.setEffectUnitState(gen, trackId, i, e.bypass, e.mix)
        }
    }

    /** One step to undo. A change of key goes to every tuned track. */
    fun setTune(trackId: Int, tune: Tune, style: StylePick? = song.track(trackId)?.tuneStyle) {
        val track = song.track(trackId) ?: return
        if (track.kind != TRACK_AUDIO || trackId == MASTER_TRACK_ID || (track.tune == tune && track.tuneStyle == style)) return
        pushUndo()
        putTune(trackId, tune, style)
    }

    /** A style with its own speed, all the way. Its singers need to know the
     *  key: with none set, the beat is asked. */
    fun pickStyle(trackId: Int, style: TuneStyle) {
        val tune = song.track(trackId)?.tune ?: return
        setTune(trackId, tune.copy(speedMs = style.speedMs, amount = 1f), StylePick(style))
        if (style.hasVoices && tune.scale == TuneScale.All && beatClip() != null) findKey(trackId, undoable = false)
    }

    private fun putTune(trackId: Int, tune: Tune, style: StylePick? = song.track(trackId)?.tuneStyle) {
        for (t in song.tracks) {
            val was = t.tune
            val next = if (t.id == trackId) tune else was?.inKeyOf(tune) ?: continue
            val along = if (t.id == trackId) style else t.tuneStyle
            if (next == was && along == t.tuneStyle) {
                pushTune(t.id, next, along)  // a preview may have left it elsewhere
                continue
            }
            val updated = t.withTune(next, along)
            saveSettings(song.withTrack(updated))
            if (was != null && along?.style == t.tuneStyle?.style) pushTune(t.id, next, along) else {
                stopComparing()
                syncChain(updated)
            }
        }
        putHarmonies(tune)
    }

    /** On the first time, the key comes from another tuned track, or from the
     *  beat when there is one. */
    fun switchTune(trackId: Int, on: Boolean) {
        val track = song.track(trackId) ?: return
        val had = track.tune
        if (had != null) return setTune(trackId, had.copy(on = on))
        if (!on) return
        if (catalog.isNotEmpty() && plugin(TUNE_ID) == null) return
        val other = song.tracks.firstNotNullOfOrNull { it.tune }
        setTune(trackId, other?.let { Tune().inKeyOf(it) } ?: Tune())
        if (other == null && beatClip() != null) findKey(trackId, undoable = false)
    }

    /** The longest piece of the beat, as audio. */
    private fun beatClip(): Clip? = song.tracks.filter { it.kind == TRACK_AUDIO && it.backing }
        .flatMap { it.clips }.filterNot { it.isPattern }.maxByOrNull { it.length }

    private val keys = HashMap<Triple<String, Long, Long>, FloatArray>()

    private suspend fun keyIn(clip: Clip): FloatArray {
        val what = Triple(clip.take, clip.srcStart, clip.length)
        return keys[what] ?: withContext(Dispatchers.IO) { Engine.findKey(absPath(clip.take), clip.srcStart, clip.length) }
            .also { keys[what] = it }
    }

    private fun FloatArray.asKey(): Tune? = if (size < 4) null else Tune(
        key = this[0].toInt().coerceIn(0, 11),
        scale = if (this[1] > 0.5f) TuneScale.Minor else TuneScale.Major,
        a4 = this[2].coerceIn(415f, 466f),
    )

    /** What a beat that just came in sounds like. An offer, never applied by
     *  itself: half or double the tempo can be as right. */
    data class BeatFound(val take: String, val bpm: Float?, val key: Tune?)

    var beatFound: BeatFound? by mutableStateOf(null)
        private set

    private fun listenToBeat(clip: Clip) {
        val scope = scope ?: return
        beatFound = null
        scope.launch {
            // Not while the phone has a take to look after.
            while (captureActiveNow() || startingRecord) delay(300)
            val tempo = withContext(Dispatchers.IO) { Engine.findTempo(absPath(clip.take), clip.srcStart, clip.length) }
            val key = keyIn(clip).takeIf { it.size >= 4 && it[3] >= 0.15f }?.asKey()
            // Undone or replaced while this listened.
            if (song.tracks.none { t -> t.clips.any { it.take == clip.take } }) return@launch
            val bpm = tempo.getOrNull(0)?.takeIf { kotlin.math.abs(it - song.tempoBpm) > 0.02f }
            if (bpm != null || key != null) beatFound = BeatFound(clip.take, bpm, key)
        }
    }

    /** Takes the tempo the beat was found to have. One step to undo. */
    fun useBeatTempo(bpm: Float) {
        beatFound = null
        setTempo(bpm)
    }

    fun forgetBeatFound() {
        beatFound = null
    }

    /** Listens to the beat, or to the voice itself when there is none, and
     *  sets the song's key to what it hears. */
    fun findKey(trackId: Int, undoable: Boolean = true) {
        val scope = scope ?: return
        if (findingKey) return
        val beat = beatClip()
        val clip = beat ?: song.track(trackId)?.clips?.filterNot { it.isPattern }?.maxByOrNull { it.length }
        if (clip == null) {
            message = "Add a beat first, or choose the key by hand"
            return
        }
        findingKey = true
        scope.launch {
            val found = try {
                keyIn(clip)
            } finally {
                findingKey = false
            }
            val now = song.track(trackId)?.tune ?: return@launch
            val from = if (beat != null) "the beat" else "your voice"
            val key = found.asKey()
            if (key == null) {
                message = "No clear key in $from. Choose it by hand"
                return@launch
            }
            val next = now.inKeyOf(key)
            if (next != now) {
                if (undoable) pushUndo()
                putTune(trackId, next)
            }
            val sure = if (found[3] < 0.3f) ". Not certain, so check it by ear" else ""
            message = "From $from: ${next.keyName}$sure"
        }
    }

    /** How far a compressor or de-esser is turning its track down at this
     *  moment, in dB. [index] is its place in what the screen lists. */
    fun holding(trackId: Int, index: Int): Float = Engine.effectReadout(trackId, slot(trackId, index), 0).coerceIn(0f, 60f)

    /** The last frames that came out of an effect with a picture, into [out];
     *  false while there is none. */
    fun scope(trackId: Int, index: Int, out: FloatArray): Boolean = Engine.effectScope(trackId, slot(trackId, index), out)

    /** The note a tuned track hears now and the one it takes it to, as MIDI
     *  numbers; zeros while nobody sings. */
    fun tuneReadout(trackId: Int): Pair<Float, Float> =
        if (song.track(trackId)?.tune?.on != true) 0f to 0f
        else Engine.effectReadout(trackId, 0, 0) to Engine.effectReadout(trackId, 0, 1)

    // ---- one effect at a time ----
    // These work on the visible chain (Track.shownEffects). Changing a rack by
    // hand makes what is there now its new 100%.

    private fun editEffects(trackId: Int, change: (List<Effect>) -> List<Effect>) {
        val track = song.track(trackId) ?: return
        val next = change(track.shownEffects)
        if (next == track.shownEffects) return
        stopComparing()
        pushUndo()
        val updated = track.withShownEffects(next)
        commit(song.withTrack(updated))
        syncChain(updated)
        if (updated.rack != null) tuneRack(trackId)
    }

    fun addEffect(trackId: Int, plugin: PluginInfo) =
        editEffects(trackId) { chain ->
            val fresh = LibraryEffect.of(plugin.id)?.fresh(plugin.ports, song.tempoBpm) ?: Effect(plugin.id, plugin.ports.map { p -> p.def })
            chain + if (plugin.id == HARMONY_ID) songKey()?.let { fresh.sungIn(it) } ?: fresh else fresh
        }.also { if (plugin.id == HARMONY_ID && songKey() == null) keyForHarmonies() }

    private fun Effect.sungIn(key: Tune) = copy(values = listOf(key.key.toFloat(), key.scale.ordinal.toFloat()) + values.drop(2))

    /** The key somebody has set or the beat was found to have. */
    private fun songKey(): Tune? = song.tracks.firstNotNullOfOrNull { t -> t.tune?.takeIf { it.scale != TuneScale.All } }

    /** Nobody has said what key the song is in: harmonies ask the beat. */
    private fun keyForHarmonies() {
        val clip = beatClip() ?: return
        scope?.launch {
            val key = keyIn(clip).asKey() ?: return@launch
            if (songKey() != null) return@launch
            putHarmonies(key)
            message = "Harmony in ${key.keyName}, from the beat"
        }
    }

    private fun putHarmonies(key: Tune) {
        for (t in song.tracks) {
            val updated = t.harmoniesIn(key)
            if (updated == t) continue
            saveSettings(song.withTrack(updated))
            updated.effects.forEachIndexed { i, e ->
                if (e.pluginId == HARMONY_ID) for (p in 0..1) Engine.setEffectParam(gen, t.id, i, p, e.values[p])
            }
        }
    }

    fun removeEffect(trackId: Int, index: Int) =
        editEffects(trackId) { it.filterIndexed { i, _ -> i != index } }

    /** Move a chain slot one step; rebuilds the chain (brief state reset). */
    fun moveEffect(trackId: Int, index: Int, delta: Int) = editEffects(trackId) { chain ->
        val to = index + delta
        if (index !in chain.indices || to !in chain.indices) chain
        else chain.toMutableList().also { it[index] = chain[to]; it[to] = chain[index] }
    }

    /** Live bypass / wet-dry: writes the running chain slot, no rebuild.
     *  undoable=false for the mix slider (beginGesture covers it). */
    fun setEffectState(trackId: Int, index: Int, bypass: Boolean, mix: Float,
                       undoable: Boolean = true) {
        val track = song.track(trackId) ?: return
        val was = track.shownEffects.getOrNull(index) ?: return
        stopComparing()
        if (undoable) pushUndo()
        val rack = track.rack
        val updated = if (rack != null && was.mix == mix) {
            // A switch is not a change of sound: Depth and Space stay.
            track.withRack(rack.copy(base = rack.base.mapIndexed { i, e -> if (i == index) e.copy(bypass = bypass) else e }))
        } else {
            track.withShownEffects(track.shownEffects.mapIndexed { i, e -> if (i == index) e.copy(bypass = bypass, mix = mix) else e })
        }
        if (!mayBecome(song.withTrack(updated))) return
        song = song.withTrack(updated)
        queueSave(song)
        Engine.setEffectUnitState(gen, trackId, slot(trackId, index), bypass, mix)
        if (rack != null) tuneRack(trackId)
    }

    /** Live tweak: writes the running chain's control directly, no rebuild. */
    fun setEffectValue(trackId: Int, effectIndex: Int, portIndex: Int, value: Float, note: NoteLength? = null) {
        val track = song.track(trackId) ?: return
        val effect = track.shownEffects.getOrNull(effectIndex) ?: return
        // An effect saved before it had this setting stands at its default.
        val ports = plugin(effect.pluginId)?.ports.orEmpty()
        val values = effect.values + ports.drop(effect.values.size).map { it.def }
        if (portIndex !in values.indices) return
        val changed = effect.copy(
            values = values.toMutableList().also { it[portIndex] = value },
            note = if (effect.pluginId in TIMED && portIndex == 0) note else effect.note,
        )
        val updated = track.withShownEffects(track.shownEffects.mapIndexed { i, e -> if (i == effectIndex) changed else e })
        if (!mayBecome(song.withTrack(updated))) return
        song = song.withTrack(updated)
        queueSave(song)
        Engine.setEffectParam(gen, trackId, slot(trackId, effectIndex), portIndex, value)
        if (updated.rack != null) tuneRack(trackId)
    }

    fun plugin(id: String): PluginInfo? = catalog.find { it.id == id }

    // ---- waveform peaks ----

    suspend fun peaksFor(takeRel: String): PeakData? {
        peakMutex.withLock { peakCache[takeRel] }?.let { return it }
        return withContext(Dispatchers.IO) {
            val abs = absPath(takeRel)
            val info = Engine.wavInfo(abs)
            if (info[0] <= 0L) return@withContext null
            val peaks = PeakData(Engine.computePeaks(abs, PEAK_FRAMES), PEAK_FRAMES, info[0])
            peaks.levelFor(4096f)  // built here, not in the first draw
            peakMutex.withLock { peakCache[takeRel] = peaks }
            peaks
        }
    }

    // ---- sampler ----
    //
    // Beat tracks hold a kit of samples; patterns are step grids over a kit,
    // and pattern clips place them on a beat track. The engine sees one bank
    // of every beat track's samples and one sorted list of every hit the
    // pattern clips expand to, both rebuilt here whenever the song changes.

    /** Frames into the pattern preview, or -1 when none plays. */
    var previewFrame: Long by mutableLongStateOf(-1L)
        private set

    /** The pattern looping in the preview, or null. */
    var previewing: Int? by mutableStateOf(null)
        private set
    private var previewTrack: Int = 0

    private class HitArrays(val frames: LongArray, val samples: IntArray, val velocities: FloatArray, val held: IntArray)

    private class HitCollector {
        val frames = ArrayList<Long>()
        val samples = ArrayList<Int>()
        val vels = ArrayList<Float>()
        val held = ArrayList<Int>()
        fun add(frame: Long, index: Int, velocity: Float, hold: Int) {
            frames += frame
            samples += index
            vels += velocity
            held += hold
        }
        fun arrays() = HitArrays(frames.toLongArray(), samples.toIntArray(), vels.toFloatArray(), held.toIntArray())
    }

    val kits = KitStore(context)

    /** Every beat track's samples in bank order, as (trackId, sample). */
    private fun bankOf(s: Song): List<Pair<Int, Sample>> =
        s.tracks.filter { it.kind == TRACK_BEAT }.flatMap { t -> t.samples.map { t.id to it } }

    /** The same with the pad whose knob is being turned as it is now. */
    private fun liveBank(s: Song): List<Pair<Int, Sample>> = shaping.let { live ->
        if (live == null) bankOf(s) else bankOf(s).map { if (it.first == live.first && it.second.id == live.second.id) live else it }
    }

    private fun bankIndex(bank: List<Pair<Int, Sample>>, trackId: Int, sampleId: Int): Int =
        bank.indexOfFirst { it.first == trackId && it.second.id == sampleId }

    private fun shapesOf(bank: List<Pair<Int, Sample>>): FloatArray {
        val out = FloatArray(bank.size * SHAPE_STRIDE)
        bank.forEachIndexed { i, (_, smp) -> smp.shape().copyInto(out, i * SHAPE_STRIDE) }
        return out
    }

    /** The pattern's hits at frame offsets from its start, inside its length. */
    private fun patternHits(
        s: Song,
        p: Pattern,
        trackId: Int,
        bank: List<Pair<Int, Sample>>,
        out: (offset: Long, index: Int, velocity: Float, held: Int) -> Unit,
    ) {
        for (h in p.hits) {
            if (h.tick >= p.lengthTicks) continue
            val idx = bankIndex(bank, trackId, h.sample)
            if (idx < 0) continue
            val held = if (bank[idx].second.hold) s.framesOf(if (h.length > 0) h.length else p.ticksPerStep).toInt() else 0
            out(s.framesOf(h.tick), idx, h.velocity, held)
        }
    }

    /** Every pattern clip, repeated over its length, as timeline hits. */
    private fun hitsOf(s: Song, bank: List<Pair<Int, Sample>>): HitArrays {
        val all = HitCollector()
        for (t in s.tracks) {
            if (t.kind != TRACK_BEAT) continue
            for (c in t.clips) {
                val p = s.pattern(c.pattern) ?: continue
                val len = s.framesOf(p.lengthTicks)
                if (len <= 0) continue
                patternHits(s, p, t.id, bank) { off, idx, vel, held ->
                    var pos = Math.floorMod(off - c.srcStart, len)
                    while (pos < c.length) {
                        all.add(c.start + pos, idx, vel, held)
                        pos += len
                    }
                }
            }
        }
        return all.arrays()
    }

    private var syncedBank: List<Any>? = null
    private var syncedHitsKey: Any? = null

    /** Pushes the bank when the set of slices or the way one is played changed,
     *  then the hits and the preview when anything they depend on changed. */
    private fun syncSampler() {
        // Nothing is pushed without a scope, so nothing may be marked pushed:
        // start() syncs again once it has one.
        val scope = scope ?: return
        val s = song
        // An undo can take away the pattern that is looping.
        previewing?.let { if (s.pattern(it) == null) stopPreview() }
        val bank = liveBank(s)
        val bankKey = bank.map { (tid, smp) -> tid to smp.copy(id = 0, name = "", uid = "") }
        val hitsKey = listOf(s.tempoBpm, s.patterns, s.tracks.filter { it.kind == TRACK_BEAT }.map { t -> t.clips to t.samples.map { it.id to it.hold } }, ahead, recordingPads, previewing, clickEnabled)
        val loadBank = bankKey != syncedBank
        val pushHits = hitsKey != syncedHitsKey
        if (!loadBank && !pushHits) return
        syncedBank = bankKey
        syncedHitsKey = hitsKey
        val hits = if (pushHits) hitsOf(s, bank) else null
        val preview = if (pushHits) previewArgs(s, bank) else null
        scope.launch(samplerIo) {
            if (loadBank) {
                val loaded = Engine.setSamples(
                    gen,
                    IntArray(bank.size) { bank[it].first },
                    Array(bank.size) { absPath(bank[it].second.take) },
                    LongArray(bank.size) { bank[it].second.srcStart },
                    LongArray(bank.size) { bank[it].second.length },
                    shapesOf(bank),
                )
                if (loaded < bank.size) withContext(Dispatchers.Main) {
                    message = "${bank.size - loaded} sample(s) could not be read"
                }
            }
            if (hits != null) Engine.setHits(gen, hits.frames, hits.samples, hits.velocities, hits.held)
            preview?.push()
        }
    }

    private inner class PreviewArgs(val hits: HitArrays, val loop: Long, val lead: Long, val clickFrames: Double, val clicksPerBar: Int, val clickAlong: Boolean) {
        fun push() = Engine.setPreview(gen, hits.frames, hits.samples, hits.velocities, hits.held, loop, lead, clickFrames, clicksPerBar, clickAlong)
    }

    /** What loops while the transport stands still, or null. */
    private fun previewArgs(s: Song, bank: List<Pair<Int, Sample>>): PreviewArgs? {
        val p = s.pattern(previewing) ?: return null
        val all = HitCollector()
        // A hit just played in was heard when it was played: where it was put
        // a little later than the finger, it waits for the next time round.
        val now = if (ahead.isEmpty()) p else p.copy(hits = p.hits.filterNot { (it.sample to it.tick) in ahead })
        patternHits(s, now, previewTrack, bank) { off, idx, vel, held -> all.add(off, idx, vel, held) }
        val take = padTake
        return PreviewArgs(
            all.arrays(), s.framesOf(p.lengthTicks),
            lead = 0L,
            // Something to play along to while there is nothing in it yet.
            clickFrames = if (clickEnabled || take?.empty == true) p.ticksPerBeat * s.framesPerTick else 0.0,
            clicksPerBar = p.beats, clickAlong = clickEnabled || take?.empty == true,
        )
    }

    /** Loops [patternId] through [trackId]'s kit with the transport stopped. */
    fun startPreview(trackId: Int, patternId: Int) {
        // Stopping the transport for a preview would end a take mid-performance.
        if (status.recording || status.recPending) {
            message = "Stop recording to play the pattern on its own"
            return
        }
        if (status.transport != TRANSPORT_STOPPED) stopAll()
        if (previewing != patternId) finishPads()
        previewTrack = trackId
        previewing = patternId
        forgetJam()
        writeIn()
        syncSampler()
    }

    fun stopPreview() {
        if (previewing == null) return
        finishPads()
        previewing = null
        syncedHitsKey = null
        if (status.transport == TRANSPORT_STOPPED) abandonFocus()
        val scope = scope ?: return
        scope.launch(samplerIo) { Engine.setPreview(gen, LongArray(0), IntArray(0), FloatArray(0), IntArray(0), 0, 0, 0.0, 4, false) }
    }

    /** Plays one of [trackId]'s samples now; the finger-drumming path. */
    fun triggerSample(trackId: Int, sampleId: Int, velocity: Float = 1f) {
        if (soundsWait()) return
        val idx = bankIndex(bankOf(song), trackId, sampleId)
        if (idx >= 0) Engine.triggerSample(idx, velocity)
    }

    // ---- a pad's sound as a record: ui/ScratchPage.kt, cpp/ScratchDeck.h ----

    /** Puts a pad on the deck, standing at its start. False while a take runs. */
    fun deckOn(trackId: Int, sampleId: Int): Boolean {
        if (soundsWait()) return false
        val idx = bankIndex(bankOf(song), trackId, sampleId)
        if (idx >= 0) Engine.deck(DECK_ON, idx, 0f, 0f)
        return idx >= 0
    }

    fun deckOff() = Engine.deck(DECK_OFF, 0, 0f, 0f)
    fun deckGrab() = Engine.deck(DECK_GRAB, 0, 0f, 0f)

    /** The hand moved the record by [frames] in [ms]. */
    fun deckTurn(frames: Float, ms: Float) = Engine.deck(DECK_TURN, 0, frames, ms)
    fun deckLetGo() = Engine.deck(DECK_LET_GO, 0, 0f, 0f)
    fun deckMotor(on: Boolean) = Engine.deck(DECK_MOTOR, 0, if (on) 1f else 0f, 0f)
    fun deckCut(on: Boolean) = Engine.deck(DECK_CUT, 0, if (on) 1f else 0f, 0f)

    private var auditioning: kotlinx.coroutines.Job? = null

    /** Plays some pads one after the other, once what was just put on them is
     *  loaded. */
    private fun audition(trackId: Int, sampleIds: List<Int>, gapMs: Long = 230) {
        auditioning?.cancel()
        // Over a beat that runs they would only be in the way.
        if (previewing != null || status.transport != TRANSPORT_STOPPED) return
        auditioning = scope?.launch {
            withContext(samplerIo) { }  // behind the bank that is on its way
            for (id in sampleIds) {
                triggerSample(trackId, id)
                delay(gapMs)
            }
        }
    }

    // ---- playing pads in ----
    //
    // The pattern goes round and what is tapped joins it, as often as it takes:
    // the kick on the first pass, the hats on the next. The song stands still.

    /** Pads that are tapped while their pattern goes round join it. */
    var writePads: Boolean by PrefState(prefs.writePads) { prefs.writePads = it }
        private set

    fun writePads(on: Boolean) {
        writePads = on
        if (previewing == null) return
        if (on) writeIn() else finishPads()
        syncSampler()
    }

    private class PadTake(val track: Int, val pattern: Int, val empty: Boolean) {
        var count = 0
        /** When the running step to undo was begun: every round is one. */
        var stepAt = -1L
        /** The song has stood still since: when it runs, the take is over. */
        var still = false
        /** Pads that are down: the tick they were put on, and when. */
        val down = HashMap<Int, Pair<Int, Long>>()
    }

    private var padTake: PadTake? = null

    /** The beat track whose pads are being written down, or null. */
    var recordingPads: Int? by mutableStateOf(null)
        private set

    /** How many hits have joined since the beat was started. */
    var padCount: Int by mutableIntStateOf(0)
        private set

    /** Hits played in that the loop has yet to come to, by sample and tick. */
    private var ahead: Set<Pair<Int, Int>> = emptySet()

    /** Starts or stops the beat going round, on a new pattern when there is
     *  none yet. What is tapped meanwhile joins it; nothing has to be recorded. */
    fun toggleBeat(trackId: Int, patternId: Int?) {
        if (previewing != null) return stopPreview()
        val track = song.track(trackId) ?: return
        if (track.samples.isEmpty()) {
            message = "Choose a kit first"
            return
        }
        if (captureActiveNow()) {
            message = "Stop recording first"
            return
        }
        stopComparing()
        requestFocus()
        val id = patternId ?: newBeat(trackId)
        partToShow = id
        startPreview(trackId, id)
    }

    /** An empty pattern that counts as the song does, and long enough to get going. */
    private fun newBeat(trackId: Int): Int = newPattern(trackId).also { new ->
        editPattern(new, undoable = false) { it.copy(beats = song.beatsPerBar, unit = song.beatUnit, grouping = defaultGrouping(song.beatsPerBar), bars = 2) }
    }

    private fun writeIn() {
        val id = previewing ?: return
        if (!writePads || padTake?.pattern == id) return
        padTake = PadTake(previewTrack, id, song.pattern(id)?.hits.isNullOrEmpty())
        recordingPads = previewTrack
        padCount = 0
    }

    private fun finishPads() {
        val take = padTake ?: return
        padTake = null
        recordingPads = null
        ahead = emptySet()
        val name = song.pattern(take.pattern)?.name
        if (take.count > 0 && name != null) message = if (take.count == 1) "1 hit in $name" else "${take.count} hits in $name"
    }

    /** Where in the loop the ear was at [atMs], and where the engine is; null
     *  when nothing goes round, or it is still counting in. */
    private fun loopFrames(p: Pattern, atMs: Long): Pair<Long, Long>? {
        Engine.engineState(liveBuf)
        val state = liveBuf[ST_PREVIEW_POS]
        if (state == -1L) return null
        val engine = if (state < 0) state + 1 else state
        val late = Engine.outputLatencyFrames().let { if (it > 0) it else DEFAULT_OUTPUT_LATENCY } + Engine.songLateFrames()
        val ago = (android.os.SystemClock.uptimeMillis() - atMs).coerceIn(0, 200) * song.sampleRate / 1000
        val ear = engine - late - ago
        return when {
            ear >= 0 -> ear
            // Heard at the end of the last round, while this one has begun.
            engine >= 0 -> ear + song.framesOf(p.lengthTicks)
            // In the count-in, a shade early counts for the start.
            ear >= -song.framesOf(p.ticksPerBeat / 2) -> 0L
            else -> return null
        } to engine
    }

    /** A finger lands on a pad. [atMs] is when, on the clock of uptimeMillis. */
    fun padDown(trackId: Int, sampleId: Int, atMs: Long = android.os.SystemClock.uptimeMillis()) {
        triggerSample(trackId, sampleId)
        val take = padTake?.takeIf { it.track == trackId }
        if (take == null) {
            if (previewing == null) strike(trackId, sampleId, 100, atMs)
            return
        }
        val p = song.pattern(take.pattern) ?: return
        val (at, engine) = loopFrames(p, atMs) ?: return
        val tick = p.tapTick(at, song.framesPerTick, tidyNotes)
        val loop = song.framesOf(p.lengthTicks)
        if (engine < 0 || Math.floorMod(engine - song.framesOf(tick), loop) >= loop / 2) ahead = ahead + (sampleId to tick)
        take.down[sampleId] = tick to at
        padCount = ++take.count
        if (p.hits.any { it.sample == sampleId && it.tick == tick }) return
        if (take.stepAt < 0 || atMs - take.stepAt >= loop * 1000 / song.sampleRate) {
            pushUndo()
            take.stepAt = atMs
        }
        editPattern(take.pattern, undoable = false) { it.copy(hits = it.hits.filterNot { h -> h.sample == sampleId && h.tick == tick } + Hit(sampleId, tick)) }
    }

    fun padUp(trackId: Int, sampleId: Int, atMs: Long = android.os.SystemClock.uptimeMillis()) {
        if (song.track(trackId)?.samples?.find { it.id == sampleId }?.hold != true) return
        triggerSample(trackId, sampleId, -1f)
        if (padTake == null) release(trackId, sampleId, atMs)
        val take = padTake?.takeIf { it.track == trackId } ?: return
        val (tick, on) = take.down.remove(sampleId) ?: return
        val p = song.pattern(take.pattern) ?: return
        val (off, _) = loopFrames(p, atMs) ?: return
        val ticks = (Math.floorMod(off - on, song.framesOf(p.lengthTicks)) / song.framesPerTick).toInt()
        val step = p.ticksPerStep
        val length = if (tidyNotes) ((ticks + step / 2) / step).coerceAtLeast(1) * step else ticks.coerceAtLeast(MIN_NOTE_TICKS)
        editPattern(take.pattern, undoable = false) { it.copy(hits = it.hits.map { h -> if (h.sample == sampleId && h.tick == tick) h.copy(length = length) else h }) }
    }

    /** With every poll: hits the loop has come past sound from now on. */
    private fun followPads() {
        padTake?.let { if (status.transport == TRANSPORT_STOPPED) it.still = true else if (it.still) finishPads() }
        if (ahead.isEmpty() || previewFrame < 0) return
        val p = song.pattern(previewing) ?: return
        val loop = song.framesOf(p.lengthTicks)
        val left = ahead.filterTo(HashSet()) { (_, tick) -> Math.floorMod(previewFrame - song.framesOf(tick), loop) >= loop / 2 }
        if (left.size == ahead.size) return
        ahead = left
        syncSampler()
    }

    // ---- playing with nothing running ----
    //
    // The best ones come before anybody has pressed anything. What is played is
    // remembered until a pause, and a tap makes it a pattern: see Jam.kt.

    private class Jam(val track: Int, /** Played along to the song: times are its frames, not ms. */ val along: Boolean) {
        val struck = ArrayList<Struck>()
        var lastMs = 0L
    }

    private var jam: Jam? = null

    /** The track something was just played on, and how much of it could be kept. */
    var jamTrack: Int? by mutableStateOf(null)
        private set
    var jamCount: Int by mutableIntStateOf(0)
        private set

    fun forgetJam() {
        jam = null
        jamTrack = null
        jamCount = 0
    }

    private fun strike(track: Int, what: Int, velocity: Int, atMs: Long) {
        val along = status.transport != TRANSPORT_STOPPED
        val at = if (along) takeFrame(atMs).toDouble() else atMs.toDouble()
        val j = jam?.takeIf { it.track == track && it.along == along && atMs - it.lastMs < JAM_PAUSE_MS && (!along || at > it.struck.last().on - song.sampleRate / 4) } ?: Jam(track, along).also { jam = it }
        if (j.struck.size >= MOST_JAMMED) j.struck.removeAt(0)
        j.struck += Struck(what, velocity, at)
        j.lastMs = maxOf(j.lastMs, atMs)
        jamTrack = track
        jamCount = j.struck.size
    }

    private fun release(track: Int, what: Int, atMs: Long) {
        val j = jam?.takeIf { it.track == track } ?: return
        j.struck.lastOrNull { it.what == what && it.off < 0 }?.off = if (j.along) takeFrame(atMs).toDouble() else atMs.toDouble()
    }

    /** Makes what was just played a pattern: [into] if that is empty, else one
     *  of its own. Played along to the song it goes where it was played. */
    fun keepJam(into: Int? = null) {
        val j = jam ?: return
        val track = song.track(j.track)
        forgetJam()
        if (track == null || j.struck.isEmpty()) return
        // With nothing in the song yet, its speed is the one that was played.
        val heard = if (j.along) null else tempoPlayed(j.struck.map { it.on })
        val bare = song.tracks.all { it.clips.isEmpty() } && song.patterns.all { it.hits.isEmpty() && it.notes.isEmpty() }
        if (heard != null && bare) setTempo(heard)
        val bpm = heard ?: song.tempoBpm
        if (track.kind == TRACK_INSTRUMENT) return keepNotes(track, j, bpm)
        if (track.kind != TRACK_BEAT) return
        val own = song.pattern(into)?.takeIf { p -> p.track == track.id && p.hits.isEmpty() && song.tracks.none { t -> t.clips.any { it.pattern == p.id } } }?.id
        val id = own?.also { pushUndo() } ?: newBeat(track.id)
        val like = song.pattern(id)!!
        val perMs = song.sampleRate / 1000.0
        // Along to the song it starts at the bar the first one was in.
        val near = song.framesOf(like.ticksPerStep / 2)
        val bar = if (j.along) Math.floor((j.struck.minOf { it.on } + near) / song.framesPerBar + 1e-6).toInt().coerceAtLeast(0) else 0
        val from = if (j.along) song.barStartFrame(bar).toDouble() else 0.0
        val laid = if (!j.along) layDown(j.struck, bpm, like, tidyNotes) else {
            val at = j.struck.map { s -> s to ((s.on - from) / song.framesPerTick).let { t -> if (tidyNotes) Math.floorDiv(Math.round(t).toInt() + like.ticksPerStep / 2, like.ticksPerStep) * like.ticksPerStep else Math.round(t).toInt() }.coerceAtLeast(0) }
            Jammed((at.maxOf { it.second } / like.ticksPerBar + 1).coerceAtMost(8), at.filter { it.second < 8 * like.ticksPerBar })
        }
        val ticksPerUnit = if (j.along) 1 / song.framesPerTick else bpm * org.paw.app.model.TICKS_PER_QUARTER / 60_000.0
        val holds = track.samples.filter { it.hold }.map { it.id }.toSet()
        val hits = laid.at.map { (s, tick) -> Hit(s.what, tick, length = if (s.what in holds && s.off > s.on) ((s.off - s.on) * ticksPerUnit).toInt().coerceAtLeast(MIN_NOTE_TICKS) else 0) }.distinctBy { it.sample to it.tick }
        editPattern(id, undoable = false) { it.copy(bars = laid.bars, hits = hits) }
        partToShow = id
        val name = song.pattern(id)!!.name
        if (j.along) {
            placePatternAt(track.id, id, bar, undoable = false)
            message = "$name is in the song at bar ${bar + 1}"
        } else {
            startPreview(track.id, id)
            message = (if (heard != null && bare) "$name, at ${if (heard % 1f == 0f) heard.toInt().toString() else heard.toString()} BPM" else name) + ". Tap along to add to it"
        }
    }

    /** The same for keys: onto the timeline, as a recorded part would be. */
    private fun keepNotes(track: Track, j: Jam, bpm: Float) {
        val start = j.struck.minOf { it.on }
        val from = if (j.along) start.toLong() else song.barStartFrame(Math.floor(livePlayhead() / song.framesPerBar + 1e-6).toInt())
        val per = if (j.along) 1.0 else bpm * org.paw.app.model.TICKS_PER_QUARTER / 60_000.0 * song.framesPerTick
        val first = if (j.along) 0.0 else start
        val base = if (j.along) 0L else from
        val take = NoteTake(track.id, from)
        for (s in j.struck) take.played += NoteTake.Played(base + ((s.on - first) * per).toLong(), s.what, s.velocity, if (s.off > s.on) base + ((s.off - first) * per).toLong() else base + ((s.on - first) * per).toLong() + song.framesOf(240))
        putNotes(track, take, end = take.played.maxOf { it.off }, looped = false)
    }

    // ---- pads and kits ----

    /** A new beat track, with the kit that was chosen last unless [kit] is null. */
    fun addBeatTrack(kit: String? = lastKit): Int {
        pushUndo()
        val id = song.nextTrackId
        val names = song.tracks.mapTo(HashSet()) { it.name }
        val n = generateSequence(song.tracks.count { it.kind == TRACK_BEAT } + 1) { it + 1 }
            .first { "Beats $it" !in names }
        val from = song.nextSampleId
        val pads = (kits.kit(kit ?: "") ?: kits.kit(FIRST_KIT).takeIf { kit != null })?.let { k -> k.sounds.indices.map { k.pad(from + it, it) } }.orEmpty()
        val track = Track(
            id = id, name = "Beats $n", kind = TRACK_BEAT, samples = pads,
            inputDevice = InputDevice.None, inputMode = INPUT_NONE,
        )
        commit(song.copy(tracks = song.tracks + track, nextTrackId = id + 1, nextSampleId = from + pads.size), track)
        return id
    }

    /** The kit new beat tracks begin with: the one chosen last. */
    private var lastKit: String by PrefState(prefs.lastKit) { prefs.lastKit = it }

    /** The kit a track plays: the one most of its pads come from. */
    fun kitOf(track: Track): Kit? = track.samples.filter { it.place >= 0 }
        .groupingBy { it.take.removePrefix(KIT_PREFIX).substringBefore('/') }.eachCount().maxByOrNull { it.value }?.let { kits.kit(it.key) }

    /**
     * Puts a whole kit on a track. Each place gets the kit's sound for it, so
     * the patterns go on as they are; levels and sides stay, the rest of a
     * pad's settings was about the old sound. Pads of the musician's own stay.
     */
    fun setKit(trackId: Int, kitId: String) {
        val t = song.track(trackId)?.takeIf { it.kind == TRACK_BEAT } ?: return
        val kit = kits.kit(kitId) ?: return
        lastKit = kitId
        var next = song.nextSampleId
        val pads = kit.sounds.indices.map { place ->
            val was = t.samples.find { it.place == place }
            kit.pad(was?.id ?: next++, place).copy(gain = was?.gain ?: 1f, pan = was?.pan ?: 0f, uid = was?.uid ?: "")
        }
        val all = pads + t.samples.filter { it.place < 0 }
        if (all != t.samples) {
            pushUndo()
            commit(song.withTrack(t.copy(samples = all)).copy(nextSampleId = next))
        }
        audition(trackId, listOf(0, 3, 1, 3).map { pads[it].id })
    }

    /** Gives a pad a sound out of a kit. It keeps its place, its steps, its
     *  level and its side. */
    fun swapSound(trackId: Int, sampleId: Int, kit: Kit, place: Int) {
        val was = song.track(trackId)?.samples?.find { it.id == sampleId } ?: return
        val now = kit.pad(sampleId, place).copy(place = was.place, gain = was.gain, pan = was.pan, uid = was.uid)
        if (now != was) changePad(trackId, now)
        audition(trackId, listOf(sampleId))
    }

    /** Another pad with a sound out of a kit. It stays when the kit changes. */
    fun addSound(trackId: Int, kit: Kit, place: Int): Int? {
        val t = song.track(trackId)?.takeIf { it.kind == TRACK_BEAT } ?: return null
        if (t.samples.size >= MAX_PADS) {
            message = "A track has room for $MAX_PADS pads"
            return null
        }
        pushUndo()
        val id = song.nextSampleId
        commit(song.withTrack(t.copy(samples = t.samples + kit.pad(id, place).copy(place = -1))).copy(nextSampleId = id + 1))
        audition(trackId, listOf(id))
        return id
    }

    /** Sounds from the phone: onto pads of their own, or, when there is one and
     *  [into] says so, onto a pad that is there. */
    fun importPads(trackId: Int, uris: List<Uri>, into: Int? = null, done: (Int) -> Unit = {}) {
        val scope = scope ?: return
        if (importing || uris.isEmpty()) return
        importing = true
        scope.launch {
            val sounds = ArrayList<Sample>()
            var problem: String? = null
            for (uri in uris) try {
                val file = withContext(Dispatchers.IO) { importTake(context, uri, audioDir) }
                val rel = "audio/" + file.name
                val frames = withContext(Dispatchers.IO) { takeFrames(rel) }
                if (frames <= 0) throw java.io.IOException("Can't read that file")
                if (frames > MAX_SAMPLE_FRAMES) problem = "A pad holds ${MAX_SAMPLE_FRAMES / SAMPLE_RATE} seconds. Pick the part with Start and End"
                val name = withContext(Dispatchers.IO) { songTitle(context, uri) }.take(24)
                sounds += Sample(0, name, rel, 0, frames.coerceAtMost(MAX_SAMPLE_FRAMES))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                problem = e.message ?: "Import failed"
            }
            importing = false
            val ids = placePads(trackId, sounds, into)
            ids.firstOrNull()?.let(done)
            message = problem ?: when (ids.size) {
                0 -> null
                1 -> "${sounds[0].name} is on a pad"
                else -> "${ids.size} new pads"
            }
        }
    }

    internal fun placePads(trackId: Int, sounds: List<Sample>, into: Int?): List<Int> {
        val t = song.track(trackId)?.takeIf { it.kind == TRACK_BEAT } ?: return emptyList()
        val was = t.samples.find { it.id == into }
        if (was != null && sounds.size == 1) {
            // Its own from now on: another kit leaves it alone.
            changePad(trackId, sounds[0].copy(id = was.id, gain = was.gain, pan = was.pan, group = was.group, uid = was.uid))
            audition(trackId, listOf(was.id))
            return listOf(was.id)
        }
        val fit = sounds.take(MAX_PADS - t.samples.size)
        if (fit.isEmpty()) return emptyList()
        pushUndo()
        val from = song.nextSampleId
        val pads = fit.mapIndexed { i, smp -> smp.copy(id = from + i) }
        commit(song.withTrack(t.copy(samples = t.samples + pads)).copy(nextSampleId = from + pads.size))
        audition(trackId, pads.take(4).map { it.id }, gapMs = 400)
        return pads.map { it.id }
    }

    /** The pad whose knob is being turned, as it is now. */
    private var shaping: Pair<Int, Sample>? = null

    /** Lets a pad be heard with settings the song doesn't have yet. */
    fun previewPad(trackId: Int, pad: Sample) {
        shaping = trackId to pad
        syncSampler()
    }

    /** Takes over the settings of a pad, one undo step. */
    fun changePad(trackId: Int, pad: Sample) {
        shaping = null
        val t = song.track(trackId) ?: return
        if (t.samples.none { it.id == pad.id }) return
        if (pad in t.samples) {
            syncSampler()
            return
        }
        pushUndo()
        commit(song.withTrack(t.copy(samples = t.samples.map { if (it.id == pad.id) pad else it })))
    }

    /** The first beat track, or null when the song has none. */
    fun firstBeatTrack(): Int? = song.tracks.firstOrNull { it.kind == TRACK_BEAT }?.id

    /**
     * Turns an audio clip's slice into a sample named [name] on the beat
     * track [targetTrackId], or on a new beat track when that is null. Trim
     * and split on the timeline are how a sample gets cut. One undo step,
     * the new track included. Returns the new sample's id.
     */
    fun sampleFromClip(trackId: Int, clipId: Int, targetTrackId: Int?, name: String): Int? {
        val src = song.track(trackId) ?: return null
        val clip = src.clips.find { it.id == clipId } ?: return null
        if (clip.isPattern) return null
        if (targetTrackId != null && song.track(targetTrackId)?.kind != TRACK_BEAT) {
            message = "Samples go on beat tracks"
            return null
        }
        val sample = Sample(
            id = 0,
            name = name.trim().take(24).ifEmpty { "${src.name} ${src.clips.sortedBy { it.start }.indexOf(clip) + 1}" },
            take = clip.take,
            srcStart = clip.srcStart,
            length = clip.length.coerceAtMost(MAX_SAMPLE_FRAMES),
            gain = clip.gain.coerceAtMost(MAX_PAD_GAIN),
        )
        val done = putOnPads(targetTrackId, listOf(sample)) ?: return null
        message = "Added ${sample.name} to ${song.track(done.track)?.name}"
        return done.pads.single()
    }

    /** Where some sounds went: the beat track and the pads on it. */
    class OnPads(val track: Int, val pads: List<Int>, val replaced: Int, val left: Int, val heavy: Boolean)

    /** What [putOnPads] would do with these, without doing it. */
    internal fun padFill(targetTrackId: Int?, sounds: List<Sample>, over: Set<Int> = emptySet()): PadFill =
        (song.track(targetTrackId ?: -1)?.samples ?: emptyList()).filledWith(sounds, over, song.nextSampleId, song.padFrames(targetTrackId))

    /**
     * Puts [sounds] on the pads of a beat track in their order, or of a new
     * one when [targetTrackId] is null: over the pads in [over] first, then on
     * free ones. What finds no pad is left off. One undo step, the new track
     * included. Null, with the reason said, when nothing was put anywhere.
     */
    internal fun putOnPads(targetTrackId: Int?, sounds: List<Sample>, over: Set<Int> = emptySet()): OnPads? {
        endAudition()
        if (!canWorkOnPhrase()) {
            message = "Finish the recording or export first"
            return null
        }
        if (sounds.isEmpty() || notMyTurn()) return null
        if (targetTrackId != null && song.track(targetTrackId)?.kind != TRACK_BEAT) {
            message = "Samples go on beat tracks"
            return null
        }
        val fill = padFill(targetTrackId, sounds, over)
        if (fill.got.isEmpty()) {
            message = if (fill.heavy) "The pads hold ${MAX_PADS_FRAMES / SAMPLE_RATE / 60} minutes of recordings already" else "A track has room for $MAX_PADS pads"
            return null
        }
        stopComparing()
        // addBeatTrack pushes this step's undo entry itself.
        val id = targetTrackId ?: addBeatTrack(kit = null)
        val track = song.track(id) ?: return null
        if (targetTrackId != null) pushUndo()
        commit(song.withTrack(track.copy(samples = fill.pads)).copy(nextSampleId = fill.nextId))
        return OnPads(id, fill.got, fill.replaced, fill.left, fill.heavy)
    }

    fun renameSample(trackId: Int, sampleId: Int, name: String) {
        val t = song.track(trackId) ?: return
        val sample = t.samples.find { it.id == sampleId } ?: return
        val trimmed = name.trim().take(24)
        if (trimmed.isEmpty() || trimmed == sample.name) return
        pushUndo()
        commit(song.withTrack(t.copy(samples = t.samples.map { if (it.id == sampleId) it.copy(name = trimmed) else it })))
    }

    fun removeSample(trackId: Int, sampleId: Int) {
        val t = song.track(trackId) ?: return
        pushUndo()
        // Its hits stay in the patterns and come back with an undo; with the
        // sample gone they are silent.
        commit(song.withTrack(t.copy(samples = t.samples.filterNot { it.id == sampleId })))
    }

    // ---- instruments ----
    //
    // An instrument track holds patterns of notes, placed like any pattern.
    // What the engine plays is a file those notes were frozen to; it is made
    // again, off the main thread, whenever the notes, their place, the tempo
    // or the sound changed, and the old one plays until the new one is there.

    val sounds = SoundStore(context, store.root)
    private val freezer = NoteFreezer(projectDir, sounds)
    private val freezeIo = Dispatchers.IO.limitedParallelism(1)
    private val syncedNotes = HashMap<Int, List<Any?>>()
    private var frozen: Map<Int, Frozen> = emptyMap()
    private var freezing: kotlinx.coroutines.Job? = null

    /** The instrument tracks whose sound is being made. */
    var renderingNotes: Set<Int> by mutableStateOf(emptySet())
        private set

    /** Why an instrument track is silent, by track. */
    var soundProblems: Map<Int, String> by mutableStateOf(emptyMap())
        private set

    private fun syncInstruments() {
        val scope = scope ?: return
        val s = song
        val mine = s.tracks.filter { it.kind == TRACK_INSTRUMENT }
        if (mine.isEmpty() && syncedNotes.isEmpty()) return
        val gone = syncedNotes.keys - mine.mapTo(HashSet()) { it.id }
        for (id in gone) {
            syncedNotes.remove(id)
            frozen = frozen - id
            renderingNotes = renderingNotes - id
            soundProblems = soundProblems - id
        }
        val changed = mine.filter { t -> notesOf(s, t) != syncedNotes[t.id] }
        if (changed.isEmpty()) return
        for (t in changed) syncedNotes[t.id] = notesOf(s, t)
        renderingNotes = renderingNotes + changed.map { it.id }
        // What was under way is out of date for one of these tracks, and picks
        // up again where the others are concerned.
        freezer.cancel()
        freezing?.cancel()
        freezing = scope.launch {
            delay(60)  // a drag commits once, but taps come in runs
            for (id in renderingNotes.toList()) {
                val t = song.track(id) ?: continue
                val now = song
                val result = withContext(freezeIo) { runCatching { freezer.freeze(now, t, cancellable = true) } }
                if (!isActive) return@launch
                renderingNotes = renderingNotes - id
                result.onSuccess { f ->
                    soundProblems = soundProblems - id
                    if (frozen[id] != f) {
                        frozen = frozen + (id to f)
                        syncFrozen(id, f)
                    }
                }.onFailure { e ->
                    soundProblems = soundProblems + (id to (e.message ?: "Couldn't play the notes"))
                    frozen = frozen + (id to Frozen.Nothing)
                    syncFrozen(id, Frozen.Nothing)
                }
            }
            val live = frozen.values.mapTo(HashSet()) { it.key }
            withContext(freezeIo) { runCatching { freezer.prune(live, recent = 4) } }
        }
    }

    /** Everything about a track that decides what its notes sound like. */
    private fun notesOf(s: Song, t: Track): List<Any?> {
        val used = t.clips.mapNotNullTo(HashSet()) { it.pattern }
        return listOf(t.sound, s.tempoBpm, t.clips.map { listOf(it.pattern, it.srcStart, it.length, it.start) }, s.patterns.filter { it.id in used }.map { listOf(it.id, it.lengthTicks, it.notes) })
    }

    fun addInstrumentTrack(sound: Sound? = null): Int {
        pushUndo()
        val id = song.nextTrackId
        val with = sound ?: Sound(STARTER_FONT, 0, 1, "Soft keys")
        val track = Track(
            id = id, name = freeTrackName(with.name), kind = TRACK_INSTRUMENT, sound = with, gain = 0.8f,
            inputDevice = InputDevice.None, inputMode = INPUT_NONE,
        )
        commit(song.copy(tracks = song.tracks + track, nextTrackId = id + 1), track)
        return id
    }

    private fun freeTrackName(base: String): String {
        val names = song.tracks.mapTo(HashSet()) { it.name }
        if (base !in names) return base
        return generateSequence(2) { it + 1 }.map { "$base $it" }.first { it !in names }
    }

    /** Gives a track another sound. Its name follows while it is the sound's. */
    fun setSound(trackId: Int, sound: Sound) {
        val t = song.track(trackId) ?: return
        if (t.kind != TRACK_INSTRUMENT || t.sound == sound) return
        pushUndo()
        val named = t.sound?.name?.let { was -> Regex(Regex.escape(was) + "( \\d+)?").matches(t.name) } == true
        val updated = t.copy(sound = sound, name = if (named) freeTrackName(sound.name) else t.name)
        commit(song.withTrack(updated), updated)
        // The keyboard takes it with the next key.
    }

    /** Lets go of every key, for when the keyboard goes off the screen. */
    fun quietKeys() {
        touching?.cancel()
        touched = -1
        Engine.keysOff()
    }

    /** Plays the song from where a part comes in; stops it when it runs. */
    fun playPart(trackId: Int, patternId: Int) {
        if (status.transport != TRANSPORT_STOPPED) {
            playPause()
            return
        }
        val clip = song.track(trackId)?.clips?.filter { it.pattern == patternId }?.minByOrNull { it.start }
        if (clip == null) {
            message = "This part isn't on the timeline yet"
            return
        }
        seek(clip.start)
        playPause()
    }

    // ---- the keyboard ----

    /** The track the keyboard plays, and the sound it has loaded. */
    private var keysOn: Pair<Int, Sound?>? = null

    /** Loads the track's sound for playing by hand. Cheap when it is there. */
    fun openKeys(trackId: Int) {
        val sound = song.track(trackId)?.sound ?: return
        if (keysOn == trackId to sound) return
        keysOn = trackId to sound
        loadKeys(trackId, sound)
    }

    /** The sound for the keyboard is on its way. */
    var keysLoading: Boolean by mutableStateOf(false)
        private set
    private var loadingKeys: kotlinx.coroutines.Job? = null

    private fun loadKeys(trackId: Int, sound: Sound, thenPlay: List<Int> = emptyList()) {
        loadingKeys?.cancel()
        keysLoading = true
        loadingKeys = scope?.launch {
            val file = withContext(Dispatchers.IO) { runCatching { sounds.file(sound.font) }.getOrNull() }
            if (file == null) {
                Engine.keysSelect(trackId, "", 0, 0, 1f)
                keysLoading = false
                message = "The SoundFont of this track isn't on this phone. Choose another sound"
                return@launch
            }
            Engine.keysSelect(trackId, file.absolutePath, sound.bank, sound.program, NoteFreezer.gainOf(sound))
            // The first time a big font is read it takes a while.
            for (i in 0 until 1500) { if (Engine.keysReady() || Engine.keysError().isNotEmpty()) break; delay(20) }
            keysLoading = false
            Engine.keysError().takeIf { it.isNotEmpty() }?.let { message = it; return@launch }
            for (p in thenPlay) Engine.keysNote(p, 96)
            delay(700)
            for (p in thenPlay) Engine.keysNote(p, 0)
        }
    }

    /** Lets a sound be heard before it is chosen, through the track it is for. */
    fun auditionSound(trackId: Int, sound: Sound) {
        if (soundsWait()) return
        // The keyboard needs its own sound back, unless this is it now.
        keysOn = (trackId to sound).takeIf { song.track(trackId)?.sound == sound }
        val low = Regex("bass|808", RegexOption.IGNORE_CASE).containsMatchIn(sound.name)
        loadKeys(trackId, sound, thenPlay = if (low) listOf(36) else listOf(60, 64, 67))
    }

    /** [atMs] is when the finger landed, on the clock of uptimeMillis. */
    fun keyDown(trackId: Int, pitch: Int, velocity: Int, atMs: Long = android.os.SystemClock.uptimeMillis()) {
        if (soundsWait()) return
        openKeys(trackId)
        Engine.keysNote(pitch, velocity)
        if (noteTake == null) strike(trackId, pitch, velocity, atMs)
        noteTake?.takeIf { it.track == trackId }?.let { take ->
            val at = takeFrame(atMs)
            take.up(pitch, at)
            // A shade early counts for the start, or for the top of the loop
            // once it is going round. Earlier than that is the count-in.
            val early = song.framesPerTick * 480
            val counting = liveBuf[ST_COUNTDOWN] > 0
            if (at >= take.from - early) take.down(pitch, velocity, at.coerceAtLeast(take.from))
            else if (!counting && song.loopEnabled && at >= song.loopStart - early) take.down(pitch, velocity, at.coerceAtLeast(song.loopStart))
            noteCount = take.count
        }
    }

    fun keyUp(pitch: Int, atMs: Long = android.os.SystemClock.uptimeMillis()) {
        Engine.keysNote(pitch, 0)
        if (noteTake == null) jamTrack?.let { release(it, pitch, atMs) }
        noteTake?.up(pitch, takeFrame(atMs))
    }

    private var touching: kotlinx.coroutines.Job? = null
    private var touched = -1

    /** A note sounds for a moment while it is drawn or moved. */
    fun touchNote(trackId: Int, pitch: Int, velocity: Int) {
        // Over a running song it would only be in the way.
        if (status.transport != TRANSPORT_STOPPED) return
        openKeys(trackId)
        touching?.cancel()
        if (touched >= 0) Engine.keysNote(touched, 0)
        touched = pitch
        Engine.keysNote(pitch, velocity)
        touching = scope?.launch {
            delay(260)
            Engine.keysNote(pitch, 0)
            touched = -1
        }
    }

    /** Where in the song the ear was at [atMs]: what is heard left the engine
     *  a moment ago. In a count-in, before the start. */
    private fun takeFrame(atMs: Long): Long {
        Engine.engineState(liveBuf)
        val late = Engine.outputLatencyFrames().let { if (it > 0) it else DEFAULT_OUTPUT_LATENCY } + Engine.songLateFrames()
        val ago = (android.os.SystemClock.uptimeMillis() - atMs).coerceIn(0, 200) * song.sampleRate / 1000
        return liveBuf[ST_PLAYHEAD] - liveBuf[ST_COUNTDOWN] - late - ago
    }

    // ---- playing notes in ----

    private class NoteTake(val track: Int, val from: Long) {
        class Played(var on: Long, val pitch: Int, val velocity: Int, var off: Long = -1)
        val played = ArrayList<Played>()
        val count: Int get() = played.size
        /** The playhead while it ran: stopping may take it back. */
        var seen = from
        fun down(pitch: Int, velocity: Int, frame: Long) { played += Played(frame, pitch, velocity) }
        fun up(pitch: Int, frame: Long) { played.lastOrNull { it.pitch == pitch && it.off < 0 }?.off = frame }
    }

    private var noteTake: NoteTake? = null

    /** The instrument track that is being played in, or null. */
    var recordingNotes: Int? by mutableStateOf(null)
        private set

    /** How many notes the running take has. */
    var noteCount: Int by mutableStateOf(0)
        private set

    /** Notes played in are moved onto the sixteenths, as a step of its own:
     *  one undo has them back as they were played. */
    var tidyNotes: Boolean by PrefState(prefs.tidyNotes) { prefs.tidyNotes = it }

    /** The effects that stand first in the list, by plugin id. */
    var starredEffects: Set<String> by PrefState(prefs.starredEffects) { prefs.starredEffects = it }
        private set

    fun starEffect(id: String, on: Boolean) {
        starredEffects = if (on) starredEffects + id else starredEffects - id
    }

    private fun startNotes(track: Track) {
        openKeys(track.id)
        stopComparing()
        requestFocus()
        val rolling = status.transport != TRANSPORT_STOPPED
        val from = livePlayhead()
        val countIn = if (countInBars > 0) countInBars * song.beatsPerBar * framesPerBeat else 0L
        if (!rolling && !Engine.transportPlayAfter(countIn)) {
            message = "Couldn't start. Try again"
            return
        }
        if (!rolling) status = status.copy(transport = TRANSPORT_PLAYING)
        forgetJam()
        noteTake = NoteTake(track.id, from)
        recordingNotes = track.id
        noteCount = 0
    }

    /** Ends a note take and puts what was played on the timeline. */
    private fun finishNotes() {
        val take = noteTake ?: return
        noteTake = null
        recordingNotes = null
        val track = song.track(take.track) ?: return
        val end = maxOf(livePlayhead(), take.seen)
        if (take.played.isEmpty()) {
            message = "Nothing was played"
            return
        }
        putNotes(track, take, end)
    }

    private fun putNotes(track: Track, take: NoteTake, end: Long, looped: Boolean = true) {
        val s = song
        val loopEnd = if (looped && s.loopEnabled && s.loopEnd > take.from) s.loopEnd else Long.MAX_VALUE
        // Fingers run ahead of the beat: this close before a bar means the bar.
        val near = s.framesOf(120)
        for (p in take.played) {
            if (p.off < 0) p.off = end  // still down when it stopped
            val round = p.off <= p.on && loopEnd != Long.MAX_VALUE  // held over the end of the loop
            if (loopEnd != Long.MAX_VALUE && p.on >= loopEnd - near) {
                p.on = s.loopStart
                p.off = maxOf(if (round) p.off else 0L, p.on + s.sampleRate / 20)
            } else if (round) {
                p.off = loopEnd
            } else if (p.off <= p.on) {
                p.off = p.on + s.sampleRate / 20
            }
        }
        val first = take.played.minOf { it.on }
        val last = take.played.maxOf { it.off }
        val tick = s.framesPerTick
        fun notesFrom(start: Long) = take.played.map {
            Note(((it.on - start) / tick).toInt().coerceAtLeast(0), ((it.off - it.on) / tick).toInt().coerceAtLeast(MIN_NOTE_TICKS), it.pitch, it.velocity)
        }.sortedWith(compareBy({ it.tick }, { it.pitch }))

        pushUndo()
        // Played over a part that is there once, the notes join it.
        val home = track.clips.lastOrNull { c ->
            val p = s.pattern(c.pattern)
            p != null && first + near >= c.start && take.played.all { it.on < c.end } && c.srcStart == 0L && c.length <= s.framesOf(p.lengthTicks) + 1 &&
                last <= c.end + s.framesOf(TICKS_PER_QUARTER) && s.tracks.sumOf { t -> t.clips.count { it.pattern == p.id } } == 1
        }
        val patternId: Int
        if (home != null) {
            patternId = home.pattern!!
            commit(s.copy(patterns = s.patterns.map { p -> if (p.id == patternId) p.copy(notes = (p.notes + notesFrom(home.start)).sortedWith(compareBy({ it.tick }, { it.pitch }))) else p }))
        } else {
            val bar = Math.floor((first + near) / s.framesPerBar + 1e-6).toInt()
            val start = s.barStartFrame(bar)
            // To the end of the bar the last note starts in, at least.
            val lastOn = take.played.maxOf { it.on }
            val bars = (Math.floor((lastOn + near - start) / s.framesPerBar + 1e-6).toInt() + 1).coerceIn(1, MAX_PART_BARS)
            patternId = s.nextPatternId
            val p = Pattern(
                id = patternId, name = partName(track.id), track = track.id, beats = s.beatsPerBar, unit = s.beatUnit,
                grouping = org.paw.app.model.defaultGrouping(s.beatsPerBar), bars = bars, notes = notesFrom(start),
            )
            val clip = Clip(id = s.nextClipId, take = "", srcStart = 0, length = s.framesOf(p.lengthTicks), start = start, pattern = patternId)
            commit(s.withTrack(track.copy(clips = track.clips + clip)).copy(patterns = s.patterns + p, nextPatternId = patternId + 1, nextClipId = s.nextClipId + 1))
        }
        partToShow = patternId
        val n = take.played.size
        if (tidyNotes) tidyPart(patternId, NoteGrid.Sixteenth)
        message = if (n == 1) "1 note" else "$n notes"
        if (tidyNotes) message += ", timing tidied. Undo has it as you played it"
    }

    /** The part a take just went into, for the screen to open. */
    var partToShow: Int? by mutableStateOf(null)

    private fun partName(trackId: Int): String {
        val names = patternsFor(trackId).mapTo(HashSet()) { it.name }
        return generateSequence(1) { it + 1 }.map { "Part $it" }.first { it !in names }
    }

    // ---- parts ----

    /** An empty part of [bars] bars, on the timeline at the first free bar
     *  from the playhead on. One undo step. Returns its pattern. */
    fun newPart(trackId: Int, bars: Int = 4): Int {
        val track = song.track(trackId) ?: return -1
        pushUndo()
        val id = song.nextPatternId
        val p = Pattern(
            id = id, name = partName(trackId), track = trackId, beats = song.beatsPerBar, unit = song.beatUnit,
            grouping = org.paw.app.model.defaultGrouping(song.beatsPerBar), bars = bars.coerceIn(1, MAX_PART_BARS),
        )
        commit(song.copy(patterns = song.patterns + p, nextPatternId = id + 1))
        placePatternAt(track.id, id, freeBarFor(track.id, id), undoable = false)
        return id
    }

    /** Changes the notes of a part, one undo step. */
    fun editNotes(patternId: Int, undoable: Boolean = true, change: (List<Note>) -> List<Note>) =
        editPattern(patternId, undoable) { p -> p.copy(notes = change(p.notes).sortedWith(compareBy({ it.tick }, { it.pitch }))) }

    fun tidyPart(patternId: Int, grid: NoteGrid) {
        val p = song.pattern(patternId) ?: return
        editNotes(patternId) { it.tidied(grid, p.lengthTicks) }
    }

    /** Makes a part [bars] long. Clips that play it once grow or shrink with
     *  it, as far as the next clip lets them. */
    fun setPartBars(patternId: Int, bars: Int) {
        val p = song.pattern(patternId) ?: return
        val to = bars.coerceIn(1, MAX_PART_BARS)
        if (to == p.bars) return
        pushUndo()
        val was = song.framesOf(p.lengthTicks)
        val next = p.copy(bars = to)
        val len = song.framesOf(next.lengthTicks)
        val tracks = song.tracks.map { t ->
            if (t.id != p.track) t
            else t.copy(clips = t.clips.map { c ->
                if (c.pattern != patternId || c.srcStart != 0L || Math.abs(c.length - was) > 2) c
                else {
                    val room = t.clips.filter { it.id != c.id && it.start >= c.end }.minOfOrNull { it.start - c.start } ?: Long.MAX_VALUE
                    c.copy(length = minOf(len, maxOf(room, was))).clampFades()
                }
            })
        }
        commit(song.copy(patterns = song.patterns.map { if (it.id == patternId) next else it }, tracks = tracks))
    }

    // ---- SoundFonts ----

    var importingFont: Boolean by mutableStateOf(false)
        private set

    /** Bumped when a font came or went, so what lists them reads again. */
    var fontsVersion: Int by mutableStateOf(0)
        private set

    fun importFont(uri: Uri, done: (SoundFont) -> Unit = {}) {
        val scope = scope ?: return
        if (importingFont) return
        importingFont = true
        scope.launch {
            try {
                val font = withContext(Dispatchers.IO) { sounds.import(uri) }
                fontsVersion++
                message = "${font.name} is in your sounds"
                // A track that was missing it plays again.
                for (t in song.tracks) if (t.sound?.font == font.id) syncedNotes.remove(t.id)
                syncInstruments()
                done(font)
            } catch (e: Exception) {
                message = e.message ?: "Import failed"
            } finally {
                importingFont = false
            }
        }
    }

    /** The songs that would go silent without [font], this one first. */
    suspend fun songsPlaying(font: SoundFont): List<String> {
        val here = if (song.tracks.any { it.sound?.font == font.id }) listOf(song.name) else emptyList()
        // What is on disk of this song can be an edit behind.
        return here + withContext(Dispatchers.IO) { store.playing(font.id) }.filter { it != projectDir.name }
    }

    /** Only one that no song plays goes. */
    fun deleteFont(font: SoundFont) {
        if (font.builtIn) return
        val scope = scope ?: return
        scope.launch {
            if (songsPlaying(font).isNotEmpty()) return@launch
            val ok = withContext(Dispatchers.IO) { sounds.delete(font.id) }
            fontsVersion++
            message = if (ok) "${font.name} deleted" else "Couldn't delete ${font.name}"
        }
    }

    // ---- patterns ----

    /** The patterns owned by [trackId], in creation order. */
    fun patternsFor(trackId: Int): List<Pattern> = song.patterns.filter { it.track == trackId }

    /** A new pattern owned by [trackId], empty or a copy of [from]. Nothing
     *  goes on the timeline. Returns its id. */
    fun newPattern(trackId: Int, from: Pattern? = null): Int {
        pushUndo()
        val id = song.nextPatternId
        val p = (from ?: Pattern(id = id, name = "")).copy(id = id, name = if (song.track(trackId)?.kind == TRACK_INSTRUMENT) partName(trackId) else "Pattern $id", track = trackId)
        commit(song.copy(patterns = song.patterns + p, nextPatternId = id + 1))
        return id
    }

    fun renamePattern(patternId: Int, name: String) {
        val trimmed = name.trim().take(24)
        if (trimmed.isEmpty()) return
        editPattern(patternId) { it.copy(name = trimmed) }
    }

    /** Deletes a pattern no clip uses. Refused, with a message, while any
     *  clip still plays it. */
    fun deletePattern(patternId: Int): Boolean {
        if (song.pattern(patternId) == null) return false
        if (song.tracks.any { t -> t.clips.any { it.pattern == patternId } }) {
            message = "Pattern is on the timeline. Remove its clips first"
            return false
        }
        if (previewing == patternId) stopPreview()
        pushUndo()
        commit(song.copy(patterns = song.patterns.filterNot { it.id == patternId }))
        return true
    }

    /** The 0-based song bar [placePattern] uses: the bar at or after the
     *  playhead. */
    fun nextBarIndex(): Int {
        val i = Math.floor(playheadFrame / song.framesPerBar).toInt()
        return if (song.barStartFrame(i) < playheadFrame) i + 1 else i
    }

    /**
     * The 0-based bar at or after the playhead where one clip of [patternId]
     * fits on [trackId] without overlapping a clip already there. Placing
     * twice in a row then puts the second clip after the first instead of on
     * top of it, where every hit would play twice.
     */
    fun freeBarFor(trackId: Int, patternId: Int): Int {
        val s = song
        val clips = s.track(trackId)?.clips.orEmpty()
        val p = s.pattern(patternId) ?: return nextBarIndex()
        val length = s.framesOf(p.lengthTicks).coerceAtLeast(MIN_CLIP_FRAMES)
        var bar = nextBarIndex()
        while (true) {
            val start = s.barStartFrame(bar)
            val blocking = clips.filter { it.start < start + length && it.end > start }
            if (blocking.isEmpty()) return bar
            // On to the first bar that starts at or after the last overlap ends.
            val end = blocking.maxOf { it.end }
            var next = Math.floor(end / s.framesPerBar).toInt()
            if (s.barStartFrame(next) < end) next++
            bar = maxOf(next, bar + 1)
        }
    }

    /** Puts a clip of [patternId], one pattern long, on [trackId] at the
     *  0-based song bar [barIndex]. The pattern must belong to the track. */
    fun placePatternAt(trackId: Int, patternId: Int, barIndex: Int) =
        placePatternAt(trackId, patternId, barIndex, undoable = true)

    private fun placePatternAt(trackId: Int, patternId: Int, barIndex: Int, undoable: Boolean) {
        val t = song.track(trackId) ?: return
        val p = song.pattern(patternId) ?: return
        if (p.track != trackId) {
            message = "${p.name} belongs to another track"
            return
        }
        if (undoable) pushUndo()
        val clip = Clip(
            id = song.nextClipId, take = "", srcStart = 0,
            length = song.framesOf(p.lengthTicks).coerceAtLeast(MIN_CLIP_FRAMES),
            start = song.barStartFrame(barIndex.coerceAtLeast(0)), pattern = patternId,
        )
        val updated = t.copy(clips = t.clips + clip)
        commit(song.withTrack(updated).copy(nextClipId = song.nextClipId + 1), updated)
        selectClip(trackId, clip.id)
    }

    /** Puts a clip of [patternId] on [trackId], one pattern long, at the
     *  first free bar at or after the playhead. */
    fun placePattern(trackId: Int, patternId: Int, undoable: Boolean = true) =
        placePatternAt(trackId, patternId, freeBarFor(trackId, patternId), undoable)

    /** Makes the pattern clip [clipId] play [patternId] instead, keeping its
     *  place and length. The pattern must belong to the track. Undoable. */
    fun setClipPattern(trackId: Int, clipId: Int, patternId: Int) {
        val p = song.pattern(patternId) ?: return
        if (p.track != trackId) {
            message = "${p.name} belongs to another track"
            return
        }
        editClip(trackId, clipId) { if (it.isPattern) it.copy(pattern = patternId) else it }
    }

    /**
     * Copies the pattern clip [clipId] plays into a new pattern named
     * "<name> 2" (or the next free number; a variation of a variation counts
     * on from the original's name) and gives it to that clip alone,
     * so it can change without touching the other clips. One undo step.
     * Returns the new pattern's id, or -1 when [clipId] is no pattern clip.
     */
    fun makeVariation(trackId: Int, clipId: Int): Int {
        val track = song.track(trackId) ?: return -1
        val clip = track.clips.find { it.id == clipId } ?: return -1
        val src = song.pattern(clip.pattern) ?: return -1
        val names = song.patterns.mapTo(HashSet()) { it.name }
        // A variation of "Groove 2" is "Groove 3", not "Groove 2 2".
        val base = Regex("^(.+) \\d+$").find(src.name)?.groupValues?.get(1)?.takeIf { it in names } ?: src.name
        var n = 2
        while ("$base $n" in names) n++
        pushUndo()
        val id = song.nextPatternId
        val copy = src.copy(id = id, name = "$base $n".take(24), track = trackId)
        val updated = track.copy(clips = track.clips.map { if (it.id == clipId) it.copy(pattern = id) else it })
        commit(
            song.withTrack(updated).copy(patterns = song.patterns + copy, nextPatternId = id + 1),
            updated,
        )
        return id
    }

    /** How many times [clip]'s pattern plays over it, a partial pass counted
     *  as one. 1 for anything that is not a pattern clip. */
    fun patternRepeats(clip: Clip): Int {
        val p = song.pattern(clip.pattern) ?: return 1
        val len = song.framesOf(p.lengthTicks)
        if (len <= 0) return 1
        // A frame of slack for clips whose length was rounded by a tempo change.
        return ((clip.length - 1 + len - 1) / len).toInt().coerceAtLeast(1)
    }

    /** Stretches or shrinks a pattern clip to exactly [repeats] passes of its
     *  pattern. Undoable. */
    fun setPatternRepeats(trackId: Int, clipId: Int, repeats: Int) {
        editClip(trackId, clipId) { c ->
            val p = song.pattern(c.pattern) ?: return@editClip c
            val len = song.framesOf(p.lengthTicks).coerceAtLeast(MIN_CLIP_FRAMES)
            c.copy(length = len * repeats.coerceAtLeast(1)).clampFades()
        }
    }

    /** undoable=false for a gesture that already pushed (beginGesture). */
    fun editPattern(patternId: Int, undoable: Boolean = true, transform: (Pattern) -> Pattern) {
        val p = song.pattern(patternId) ?: return
        val next = transform(p)
        if (next == p) return
        if (undoable) pushUndo()
        commit(song.copy(patterns = song.patterns.map { if (it.id == patternId) next else it }))
    }

    /** Sets or clears the hit for [sampleId] on grid step [step]. */
    fun setStep(patternId: Int, sampleId: Int, step: Int, on: Boolean, undoable: Boolean = true) {
        editPattern(patternId, undoable) { p ->
            // Anything inside the step counts, so a hit left between steps by
            // a change of resolution can still be cleared.
            val rest = p.hits.filterNot { it.sample == sampleId && p.stepOf(it.tick) == step }
            p.copy(hits = if (on) rest + Hit(sampleId, step * p.ticksPerStep) else rest)
        }
    }

    /** A new time signature resets the grouping to that beat count's default. */
    fun setPatternMeter(patternId: Int, beats: Int, unit: Int) {
        editPattern(patternId) {
            val b = beats.coerceIn(1, 16)
            it.copy(beats = b, unit = unit, grouping = if (b == it.beats) it.grouping else defaultGrouping(b))
        }
    }

    /**
     * The whole layout of a pattern in one undo step: [beats] (1 to 16) of
     * [unit] (4, 8 or 16) per bar, [bars] (1 to 16), [stepsPerBeat] (1 to 4)
     * and the [grouping] of the beats, which falls back to the default when
     * it does not add up to [beats]. When the unit changes the step keeps its
     * length where it can, so sixteenth steps stay sixteenths: 4 steps of a
     * quarter become 2 of an eighth and 1 of a sixteenth.
     */
    fun setPatternLayout(patternId: Int, beats: Int, unit: Int, bars: Int, stepsPerBeat: Int, grouping: List<Int>) {
        editPattern(patternId) { p ->
            val b = beats.coerceIn(1, 16)
            val u = if (unit in listOf(4, 8, 16)) unit else p.unit
            var steps = stepsPerBeat.coerceIn(1, 4)
            if (u != p.unit && steps * p.unit % u == 0 && steps * p.unit / u in 1..4) steps = steps * p.unit / u
            p.copy(
                beats = b,
                unit = u,
                bars = bars.coerceIn(1, 16),
                stepsPerBeat = steps,
                grouping = if (grouping.sum() == b && grouping.all { it > 0 }) grouping else defaultGrouping(b),
            )
        }
    }

    // ---- import ----

    var importing: Boolean by mutableStateOf(false)
        private set

    /**
     * Copies audio files the user picked (a recorder's card, Downloads, a
     * cloud drive) into the song as recordings. They land on the Recordings
     * screen, ready to place; nothing goes on the timeline by itself. Runs
     * on the controller's scope, so leaving the screen doesn't stop it.
     */
    fun importRecordings(uris: List<android.net.Uri>) {
        val scope = scope ?: return
        if (importing || uris.isEmpty() || notMyTurn()) return
        importing = true
        scope.launch {
            try {
                var done = 0
                var lastError: String? = null
                withContext(Dispatchers.IO) {
                    for (uri in uris) {
                        try {
                            importTake(context, uri, audioDir)
                            done++
                        } catch (e: Exception) {
                            lastError = e.message ?: "Import failed"
                        }
                    }
                }
                message = when {
                    lastError == null -> if (done == 1) "Imported 1 recording" else "Imported $done recordings"
                    done == 0 -> lastError
                    else -> "Imported $done of ${uris.size}. $lastError"
                }
            } finally {
                importing = false
            }
        }
    }

    /** How far an import is, for the timeline to say. */
    var importStep: String? by mutableStateOf(null)
        private set

    /**
     * Tracks from files: every one gets a track of its own, all of them from
     * bar 1, which is how stems line up. A zip of stems counts as its files.
     * A single file in a song with nothing in it is the beat. One undo step.
     */
    fun importTracks(uris: List<Uri>) {
        val scope = scope ?: return
        if (importing || uris.isEmpty() || notMyTurn()) return
        importing = true
        importStep = "Importing"
        scope.launch {
            val scratch = File(context.cacheDir, "stems")
            try {
                val came = ArrayList<Pair<String, String>>()  // the take, and what the file was called
                var trouble: String? = null
                withContext(Dispatchers.IO) {
                    scratch.deleteRecursively()
                    scratch.mkdirs()
                    val files = ArrayList<Pair<String, () -> Uri>>()
                    for ((i, uri) in uris.withIndex()) try {
                        val name = org.paw.app.model.fileName(context, uri)
                        if (!name.endsWith(".zip", ignoreCase = true)) { files += name to { uri }; continue }
                        val zip = File(scratch, "stems-$i.zip")
                        (context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Could not open $name")).use { from -> zip.outputStream().use { to -> val b = ByteArray(1 shl 16); while (true) { val n = from.read(b, 0, b.size); if (n < 0) break; to.write(b, 0, n) } } }
                        if (!org.paw.app.model.isZip(zip)) throw java.io.IOException("$name isn't a zip that can be opened")
                        val inside = org.paw.app.model.soundsIn(zip)
                        if (inside.isEmpty()) throw java.io.IOException("There are no sounds in $name")
                        for (x in inside) files += x.name to {
                            val out = File(scratch, x.name)
                            org.paw.app.model.unzip(zip, x, out)
                            Uri.fromFile(out)
                        }
                    } catch (e: Exception) { trouble = e.message ?: "Import failed" }
                    for ((i, f) in files.withIndex()) {
                        if (files.size > 1) importStep = "Importing ${i + 1} of ${files.size}"
                        try { came += ("audio/" + importTake(context, f.second(), audioDir).name) to f.first } catch (e: Exception) { trouble = e.message ?: "Import failed" }
                    }
                }
                if (came.isEmpty()) { message = trouble ?: "Import failed"; return@launch }
                if (came.size == 1 && song.tracks.all { it.clips.isEmpty() }) placeBeat(came[0].first) else placeTracks(came)
                if (trouble != null) message = "$message. One didn't work: $trouble"
            } finally {
                importing = false
                importStep = null
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { scratch.deleteRecursively() }
            }
        }
    }

    internal fun placeTracks(files: List<Pair<String, String>>) {
        val there = files.map { Triple(it.first, it.second, takeFrames(it.first)) }.filter { it.third > 0 }
        if (there.isEmpty()) { message = "Can't read ${if (files.size == 1) "that file" else "those files"}"; return }
        val names = org.paw.app.model.trackNames(there.map { it.second })
        // One of them can be what the others go over; a song has one of those.
        val beat = if (there.size > 1 && song.tracks.none { it.backing && it.clips.isNotEmpty() }) there.indexOfFirst { org.paw.app.model.saysBeat(it.second) } else -1
        val input = inputOptions.firstOrNull()?.device ?: InputDevice.Mic
        val fresh = song.tracks.all { it.clips.isEmpty() } && song.tempoBpm == Song(name = "").tempoBpm
        val bpm = there.firstNotNullOfOrNull { org.paw.app.model.tempoIn(it.second) }
        pushUndo()
        val before = song
        val made = there.mapIndexed { i, (take, _, frames) ->
            val clip = Clip(id = song.nextClipId + i, take = take, srcStart = 0, length = frames, start = 0)
            val t = Track(id = song.nextTrackId + i, name = names[i], inputDevice = input, inputMode = INPUT_CH1, clips = listOf(clip))
            if (i != beat) return@mapIndexed t
            // A new song has an empty place for it.
            song.tracks.firstOrNull { it.kind == TRACK_AUDIO && it.clips.isEmpty() && !recordsFrom(it) }?.copy(clips = listOf(clip), backing = true)
                ?: t.copy(name = "Beat", inputDevice = InputDevice.None, inputMode = INPUT_NONE, backing = true)
        }
        val (under, rest) = made.partition { it.backing }
        // Above the tracks that are still empty, which stay for recording.
        val old = song.tracks.map { t -> under.firstOrNull { it.id == t.id } ?: t }.let { all -> under.filter { u -> all.none { it.id == u.id } } + all }
        val after = old.indexOfLast { it.clips.isNotEmpty() || it.kind != TRACK_AUDIO } + 1
        commit(
            song.copy(
                tracks = old.take(after) + rest + old.drop(after), nextTrackId = song.nextTrackId + made.size, nextClipId = song.nextClipId + made.size,
                takeOrigins = song.takeOrigins + there.associate { it.first to 0L }, tempoBpm = if (fresh && bpm != null) bpm else song.tempoBpm,
            ).inTime(),
            *made.toTypedArray(),
        )
        pushEchoTimes(before)
        syncMetronome()
        selectedClip = null
        selectedTrack = (rest.firstOrNull() ?: made.first()).id
        seek(0)
        message = if (made.size == 1) "${made[0].name} has a track of its own, from bar 1" else "${made.size} tracks added, all from bar 1"
    }

    /** The same track once more, with its recordings and effects: for a double, or to try something. */
    fun duplicateTrack(trackId: Int): Int? {
        val track = song.track(trackId)?.takeUnless { it.isBus || it.id == MASTER_TRACK_ID } ?: return null
        if (notMyTurn()) return null
        val id = song.nextTrackId
        val next = song.duplicateLane(track, freeTrackName(track.name.take(17).trim() + " copy"))
        val duplicate = next.track(id) ?: return null
        pushUndo()
        commit(next, duplicate)
        selectedClip = null
        selectedTrack = id
        message = "Created ${duplicate.name}"
        return id
    }

    /** One place up or down in the list. It sounds the same wherever it stands. */
    fun moveTrack(trackId: Int, by: Int) {
        val list = song.tracks.toMutableList()
        val i = list.indexOfFirst { it.id == trackId }
        val to = i + by
        if (i < 0 || to !in list.indices) return
        pushUndo()
        list.add(to, list.removeAt(i))
        commit(song.copy(tracks = list))
    }

    /**
     * Brings in one audio file as the beat: onto the song's empty backing
     * track (or a new one at the top), at bar 1, with Record pointed at the
     * vocal track. A tempo in the file's name sets the song's, while it has
     * none of its own yet. One undo step.
     */
    /** The cypher this song is a verse for. Whoever opens the song says so. */
    var cypher: CypherPlan? by mutableStateOf(null)

    /** The stretch of the beat, found again from the song itself: the middle one of its three pieces. */
    private fun Song.cypherLoop(plan: CypherPlan): CypherLoop? = tracks.firstOrNull { it.backing }?.clips?.getOrNull(1)
        ?.let { CypherLoop(it.srcStart, it.length, plan.bars) }

    private suspend fun loopIn(take: String, plan: CypherPlan): Pair<CypherLoop, Long> {
        val peaks = peaksFor(take) ?: throw java.io.IOException("Can't read that beat")
        val shape = FloatArray(peaks.data.size / 2) { i ->
            val root = maxOf(abs(peaks.data[2 * i].toInt()), abs(peaks.data[2 * i + 1].toInt())) / PeakData.FULL
            root * root
        }
        val loop = findCypherLoop(plan, shape, peaks.bucketFrames, peaks.frames)
        if (loop.length > peaks.frames) throw java.io.IOException("That beat is shorter than ${plan.bars} bars")
        return loop to peaks.frames
    }

    /** Puts a cypher's beat under a verse: two bars to come in, the stretch, two bars after it. */
    fun importCypher(uri: Uri, plan: CypherPlan) = bringIn {
        val take = "audio/" + withContext(Dispatchers.IO) { importTake(context, uri, audioDir) }.name
        val (loop, _) = loopIn(take, plan)
        val clips = loop.under(take, song.nextClipId)
        val track = Track(id = song.nextTrackId, name = "Beat", gain = 0.75f, inputDevice = InputDevice.None, inputMode = INPUT_NONE, clips = clips, backing = true)
        // The session's empty beat track is this one's place.
        val rest = song.tracks.filterNot { it.kind == TRACK_AUDIO && it.clips.isEmpty() && !recordsFrom(it) }
        cypher = plan
        pushUndo()
        commit(song.copy(tracks = listOf(track) + rest, nextTrackId = song.nextTrackId + 1, nextClipId = song.nextClipId + clips.size, tempoBpm = loop.bpm, takeOrigins = song.takeOrigins + (take to 0L)).inTime(), track)
        syncMetronome()
        selectedClip = null
        selectedTrack = song.tracks.filter { it.kind == TRACK_AUDIO && !it.backing && recordsFrom(it) }.let { all -> all.firstOrNull { it.armed } ?: all.firstOrNull() }?.id
        seek(0)
        "Your ${plan.bars} bars start at bar ${1 + loop.around / loop.bar}"
    }

    /** Puts everybody's verse after one another on the beat, in the order of [verses]: who, and the file. */
    fun assembleCypher(beat: Uri, plan: CypherPlan, verses: List<Pair<String, Uri>>) = bringIn {
        val take = "audio/" + withContext(Dispatchers.IO) { importTake(context, beat, audioDir) }.name
        val (loop, frames) = loopIn(take, plan)
        val came = verses.map { (who, uri) ->
            val file = "audio/" + withContext(Dispatchers.IO) { importTake(context, uri, audioDir) }.name
            CypherVerse(who, file, takeFrames(file))
        }
        pushUndo()
        val made = song.asCypher(take, loop, came, frames)
        commit(made, *made.tracks.toTypedArray())
        syncMetronome()
        selectedClip = null
        selectedTrack = song.tracks.getOrNull(1)?.id
        seek(0)
        "All ${came.size} verses are in. Mix it, then export it to post"
    }

    /** One import at a time; [work] says how it went. */
    private fun bringIn(work: suspend () -> String) {
        val scope = scope ?: return
        if (importing) return
        importing = true
        scope.launch {
            try {
                message = work()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Import failed"
            } finally {
                importing = false
            }
        }
    }

    fun importBeat(uri: Uri) {
        val scope = scope ?: return
        if (importing || notMyTurn()) return
        importing = true
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) { importTake(context, uri, audioDir) }
                placeBeat("audio/" + file.name)
            } catch (e: Exception) {
                message = e.message ?: "Import failed"
            } finally {
                importing = false
            }
        }
    }

    internal fun placeBeat(takeRel: String) {
        val frames = takeFrames(takeRel)
        if (frames <= 0) {
            message = "Can't read that file"
            return
        }
        pushUndo()
        val clip = Clip(id = song.nextClipId, take = takeRel, srcStart = 0, length = frames, start = 0)
        val empty = song.tracks.firstOrNull { it.kind == TRACK_AUDIO && it.clips.isEmpty() && !recordsFrom(it) }
        val track = (empty ?: Track(
            id = song.nextTrackId, name = "Beat", gain = 0.75f,
            inputDevice = InputDevice.None, inputMode = INPUT_NONE,
        )).copy(clips = listOf(clip), backing = true)
        val bpm = Regex("(\\d{2,3})[ _-]?bpm", RegexOption.IGNORE_CASE).find(takeRel)
            ?.groupValues?.get(1)?.toFloatOrNull()?.takeIf { it in 40f..240f }
        val fresh = song.tracks.all { it.clips.isEmpty() } && song.tempoBpm == Song(name = "").tempoBpm
        val s = if (empty != null) song.withTrack(track)
        else song.copy(tracks = listOf(track) + song.tracks, nextTrackId = song.nextTrackId + 1)
        val before = song
        commit(
            s.copy(
                nextClipId = song.nextClipId + 1,
                takeOrigins = song.takeOrigins + (takeRel to 0L),
                tempoBpm = if (fresh && bpm != null) bpm else song.tempoBpm,
            ).inTime(),
            track,
        )
        pushEchoTimes(before)
        syncMetronome()
        val voice = song.tracks.filter { it.kind == TRACK_AUDIO && !it.backing && recordsFrom(it) }
            .let { all -> all.firstOrNull { it.armed } ?: all.firstOrNull() }
        selectedClip = null
        selectedTrack = voice?.id
        seek(0)
        message = "Beat is at bar 1." + (voice?.let { " Rec goes to ${it.name}" } ?: "")
        listenToBeat(clip)
    }

    // ---- latency test ----

    var latencyTesting: Boolean by mutableStateOf(false)
        private set

    /** Bumped when the compensation changed, so what shows it reads it again. */
    var latencyVersion: Int by mutableStateOf(0)
        private set

    fun setLatencyTrim(ms: Int) {
        Latency.setTrimMs(context, activeOutputRoute, currentInput, ms)
        latencyVersion++
    }

    /** Measures the round trip through the speaker (or a headphone held to the
     *  mic) and the input that is open, and uses it for the takes that follow. */
    fun runLatencyTest() {
        val scope = scope ?: return
        if (latencyTesting || captureActiveNow() || startingRecord) return
        latencyTesting = true
        scope.launch {
            stopPreview()
            if (status.transport != TRANSPORT_STOPPED) stopAll()
            // Monitoring would play the test back into itself.
            val monitored = song.tracks.filter { it.monitor }
            for (t in monitored) syncParams(t.copy(monitor = false))
            try {
                delay(150)
                var started = Engine.latencyTestStart()
                if (!started) {
                    delay(200)  // a cancelled run may still be letting go
                    started = Engine.latencyTestStart()
                }
                if (!started) {
                    message = "The test needs a connected input and output"
                    return@launch
                }
                val done = withTimeoutOrNull(9_000) {
                    while (Engine.latencyTestState() == 1) delay(50)
                    Engine.latencyTestState() == 2
                } == true
                val frames = if (done) withContext(Dispatchers.Default) { Engine.latencyTestResult() } else -1
                if (frames < 0) {
                    Engine.latencyTestCancel()
                    message = "Couldn't hear the test. Turn the volume up, or hold a headphone to the mic"
                } else {
                    Latency.setMeasured(context, activeOutputRoute, currentInput, frames)
                    latencyVersion++
                    message = "Measured %.0f ms. New takes line up with that".format(frames * 1000f / SAMPLE_RATE)
                }
            } finally {
                for (t in monitored) song.track(t.id)?.let { syncParams(it) }
                latencyTesting = false
            }
        }
    }

    // ---- mixdown ----

    /** The whole song is being listened to: no recording or export meanwhile. */
    var measuring: Boolean by mutableStateOf(false)
        private set

    /** Studio Check only works on a private, stopped song with a simple routing graph. */
    internal fun studioCheckReady(): Boolean = canWorkOnPhrase() && !importing &&
        status.transport == TRANSPORT_STOPPED && !tryingOut && shared == null && lookOnly == null &&
        org.paw.app.model.SharedLink.of(projectDir) == null && mixHeard == null && masterHeard == null

    internal suspend fun studioCheck(snapshot: Song, vocals: Set<Int>, cancel: java.util.concurrent.atomic.AtomicBoolean): org.paw.app.model.StudioEvidence {
        check(studioCheckReady() && song === snapshot) { "Stop playback and finish any recording or render first" }
        val audible = snapshot.tracks.filterNot { it.mute }
        check(vocals.isNotEmpty() && vocals.all { id -> audible.any { it.id == id && it.kind == TRACK_AUDIO } } &&
            audible.any { it.id !in vocals }) { "Choose audible vocal tracks and leave at least one other track" }
        check(!snapshot.master.mute && snapshot.tracks.none { it.solo || it.isBus || it.output != MASTER_TRACK_ID || it.sends.isNotEmpty() ||
            it.effects.any { e -> e.pluginId == MAKE_ROOM_ID && !e.bypass } } &&
            snapshot.master.effects.none { it.pluginId == MAKE_ROOM_ID && !it.bypass }) { "This check needs a direct mix without solos, buses, sends or Make Room" }
        val rate = snapshot.sampleRate
        check(rate in 8000..48000 && snapshot.endFrame in rate.toLong() * 2..rate.toLong() * 300) { "Use a song between 2 seconds and 5 minutes" }
        val count = ((snapshot.endFrame + rate - 1) / rate).toInt()
        measuring = true
        try {
            return withContext(Dispatchers.IO) {
                offlineRenderMutex.withLock {
                    val file = File.createTempFile("studio-check-", ".wav", context.cacheDir)
                    try {
                        fun scan(master: Track, tracks: List<Track>): List<org.paw.app.model.StudioWindow> {
                            check(!cancel.get()) { "Check stopped" }
                            prepareMixdown(snapshot, master, tracks)
                            finishRender(rate, file, 0, cancel)
                            val result = mutableListOf<org.paw.app.model.StudioWindow>()
                            val complete = (snapshot.endFrame / rate).toInt()
                            for (first in 0 until complete step 15) {
                                check(!cancel.get()) { "Check stopped" }
                                val n = minOf(15, complete - first)
                                val map = Engine.soundMap(file.absolutePath, 0L, rate, first.toLong(), n)
                                check(map.size == n * 10) { "Incomplete measurement" }
                                for (i in 0 until n) result += org.paw.app.model.StudioWindow(map[i * 10], map[i * 10 + 1])
                            }
                            if (complete < count) {
                                val left = (snapshot.endFrame - complete.toLong() * rate).toInt()
                                val tail = if (left >= 16) Engine.soundMap(file.absolutePath, complete.toLong() * rate, left, 0L, 1) else floatArrayOf(-140f, -140f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
                                check(tail.size == 10) { "Incomplete final measurement" }
                                result += org.paw.app.model.StudioWindow(tail[0], tail[1])
                            }
                            return result
                        }
                        val v = scan(bareMaster, snapshot.tracks.map { if (it.id in vocals) it else it.copy(mute = true) })
                        val b = scan(bareMaster, snapshot.tracks.map { if (it.id !in vocals) it else it.copy(mute = true) })
                        val m = scan(snapshot.master, snapshot.tracks)
                        org.paw.app.model.StudioEvidence(rate, snapshot.endFrame, vocals.toSet(),
                            org.paw.app.model.studioFindings(rate, snapshot.endFrame, v, b, m))
                    } finally { file.delete() }
                }
            }.also { check(song === snapshot) { "The song changed; check again" } }
        } finally { measuring = false }
    }

    /** Existing mix preview + audition loop, never writes the project. */
    internal fun previewStudioCheck(snapshot: Song, next: Song, vocals: Set<Int>, finding: org.paw.app.model.StudioFinding): Boolean {
        if (!studioCheckReady() || song !== snapshot) return false
        val track = next.tracks.firstOrNull { it.id in vocals } ?: return false
        playMix(next)
        if (auditionTrack(track, VocalPhrase(finding.from, finding.to))) return true
        playMix(null)
        return false
    }

    internal fun endStudioCheckPreview() {
        endAudition()
        if (mixHeard != null) playMix(null)
    }

    internal fun applyStudioCheck(snapshot: Song, next: Song): Boolean =
        studioCheckReady() && song === snapshot && putMix(next)

    internal fun undoStudioCheck(applied: Song): Boolean {
        if (!studioCheckReady() || song !== applied || !canUndo) return false
        undo()
        return true
    }

    /** What the song measures as it would be exported now. */
    suspend fun measureSong(): Result<MixMeasurement> {
        if (exporting || measuring || captureActiveNow() || startingRecord)
            return Result.failure(IllegalStateException("Finish the recording or render first"))
        val snapshot = song
        val cancel = java.util.concurrent.atomic.AtomicBoolean(false)
        measuring = true
        return try {
            withContext(Dispatchers.IO) {
                offlineRenderMutex.withLock {
                    prepareMixdown(snapshot, snapshot.master)
                    val data = Engine.mixdownMeasure(snapshot.sampleRate, cancel)
                    if (!data.startsWith("{")) Result.failure(IllegalStateException(data.ifBlank { "Analysis failed" }))
                    else runCatching { MixMeasurement.parse(data) }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancel.set(true)
            throw cancelled
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            measuring = false
        }
    }

    /** [heard] are voices that are only listened to and not in the mix. */
    private fun prepareMixdown(snapshot: Song, master: Track, tracks: List<Track> = snapshot.tracks, heard: List<Track> = emptyList()) {
        Engine.mixdownBegin()
        val bank = bankOf(snapshot)
        val hits = hitsOf(snapshot, bank)
        Engine.mixdownSetSampler(
            IntArray(bank.size) { bank[it].first },
            Array(bank.size) { absPath(bank[it].second.take) },
            LongArray(bank.size) { bank[it].second.srcStart },
            LongArray(bank.size) { bank[it].second.length },
            shapesOf(bank),
            hits.frames, hits.samples, hits.velocities, hits.held,
        )
        for (t in tracks) mixdownAdd(t, isMaster = false, if (t.kind != TRACK_INSTRUMENT) null else if (t.mute) Frozen.Nothing else freezer.freeze(snapshot, t))
        for (t in heard) mixdownAdd(t.copy(effects = emptyList(), rack = null, solo = false), isMaster = false, voice = 2)
        mixdownAdd(master, isMaster = true)
    }

    /** How far the running export is, 0..1. */
    var exportProgress: Float by mutableFloatStateOf(0f)
        private set
    private val exportCancelled = java.util.concurrent.atomic.AtomicBoolean(false)

    fun cancelExport() {
        exportCancelled.set(true)
        Engine.mixdownCancel()
    }

    /** Renders the song as [kind] and hands the finished file to the share
     *  sheet through [lastExport], unless whoever asked takes it from here ([tell]). Null, with [message] saying why, when there
     *  is no file. */
    suspend fun exportMixdown(kind: ExportKind = ExportKind.Wav16, forPost: Boolean = false, trackId: Int? = null, tell: Boolean = true): File? {
        if ((forPost || trackId != null) && (captureActiveNow() || startingRecord || recordWhenOpen || recordingNotes != null)) {
            message = "Finish recording before exporting"
            return null
        }
        if (exporting || measuring) return null
        val source = song
        // Export this strip with its inserts, pan, level and automation. No returns,
        // other lanes or master processing. Don't alter mute or solo on the live song.
        val isolated = trackId?.let { id ->
            if (forPost || kind !in listOf(ExportKind.Wav24, ExportKind.M4a)) return null
            source.tracks.firstOrNull { it.id == id && !it.isBus && it.clips.isNotEmpty() } ?: return null
        }
        val snapshot = if (isolated == null) source else source.copy(
            tracks = listOf(isolated.copy(mute = false, solo = false, output = MASTER_TRACK_ID, sends = emptyList())),
            master = Track(id = MASTER_TRACK_ID, name = "Master", inputDevice = InputDevice.None, inputMode = INPUT_NONE),
        )
        val label = isolated?.let { " - " + it.name.filter { ch -> ch.isLetterOrDigit() || ch in " -_" }.take(40).ifBlank { "Track ${it.id}" } }.orEmpty()
        exporting = true
        exportProgress = 0f
        exportCancelled.set(false)
        // The renderer reports from its own thread; the bar follows it here.
        val follow = scope?.launch {
            while (isActive) {
                if (kind == ExportKind.Wav16 || kind == ExportKind.Wav24 || kind == ExportKind.Verse) exportProgress = Engine.mixdownPermille() / 1000f
                delay(100)
            }
        }
        return try {
            val out = withContext(Dispatchers.IO) {
                offlineRenderMutex.withLock { renderExport(snapshot, kind, label) }
            }
            if (tell) lastExport = CompletedExport(out, forPost, isolated != null)
            out
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            message = if (exportCancelled.get()) "Export cancelled" else e.message ?: "Export failed"
            null
        } finally {
            follow?.cancel()
            exporting = false
        }
    }

    private fun run(path: File, bits: Int, exactFrames: Long = 0) {
        if (exportCancelled.get()) throw java.io.IOException("Export cancelled")
        val error = Engine.mixdownRun(song.sampleRate, path.absolutePath, bits, exactFrames)
        if (error.isNotEmpty()) throw java.io.IOException(error)
    }

    /** "Name 2026-12-23.wav", then "Name 2026-12-23 (2).wav". */
    private fun exportFile(suffix: String): File {
        val base = projectDir.name + " " + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val dir = store.mixdownDir(projectDir)
        var f = File(dir, base + suffix)
        var n = 2
        while (f.exists()) f = File(dir, "$base (${n++})$suffix")
        return f
    }

    // An interrupted render must never leave a finished-looking download.
    // Publish the result in mixdowns only after the renderer closes the file.
    private inline fun finishExport(suffix: String, write: (File) -> Unit): File {
        val out = exportFile(suffix)
        val part = File(out.path + ".part")
        try {
            write(part)
            if (exportCancelled.get()) throw java.io.IOException("Export cancelled")
            if (!part.renameTo(out)) throw java.io.IOException("Can't create the export file")
            return out
        } finally {
            part.delete()
        }
    }

    private fun renderExport(snapshot: Song, kind: ExportKind, label: String): File = when (kind) {
        ExportKind.Wav16, ExportKind.Wav24 -> finishExport("$label.wav") {
            prepareMixdown(snapshot, snapshot.master)
            run(it, if (kind == ExportKind.Wav24) 24 else 16)
        }
        ExportKind.M4a -> {
            val wav = File(context.cacheDir, "export.wav")
            try {
                prepareMixdown(snapshot, snapshot.master)
                run(wav, 16)
                finishExport("$label.m4a") { out ->
                    encodeM4a(wav, out, snapshot.sampleRate) { p ->
                        exportProgress = p
                        !exportCancelled.get()
                    }
                }
            } finally {
                wav.delete()
            }
        }
        ExportKind.Stems -> renderStems(snapshot, dry = false)
        ExportKind.DryStems -> renderStems(snapshot, dry = true)
        ExportKind.Verse -> {
            val loop = cypher?.let { snapshot.cypherLoop(it) } ?: throw java.io.IOException("This song isn't for a cypher any more")
            if (snapshot.tracks.none { !it.backing && !it.mute && it.clips.isNotEmpty() }) throw java.io.IOException("Record your verse first")
            finishExport(VERSE_FILE) {
                // Without the beat and without mastering: the host mixes them all together.
                val voices = snapshot.tracks.map { t -> if (t.backing) t.copy(mute = true, solo = false) else t }
                prepareMixdown(snapshot, Track(id = MASTER_TRACK_ID, name = "Master", inputDevice = InputDevice.None, inputMode = INPUT_NONE), voices)
                run(it, 24, loop.verse)
            }
        }
    }

    /** One file per audible output into the master, including shared buses.
     *  All start at frame zero and end together. Dry stems keep each source
     *  separate and retain the performance edits without mixer processing. */
    private fun renderStems(snapshot: Song, dry: Boolean): File {
        val stems = snapshot.stemPlan(dry)
        if (stems.isEmpty()) throw java.io.IOException("Nothing to export")
        val voices = stems.flatMap { it.tracks }.filter { it.isVoice }.distinctBy { it.id }
        val out = exportFile(if (dry) " dry stems.zip" else " stems.zip")
        val part = File(out.path + ".part")
        val wav = File(context.cacheDir, "stem.wav")
        val bare = Track(id = MASTER_TRACK_ID, name = "Master", inputDevice = InputDevice.None, inputMode = INPUT_NONE)
        try {
            // How long they are together, found by listening to them together.
            prepareMixdown(snapshot, bare, if (dry) stems.flatMap { it.tracks } else snapshot.tracks)
            val whole = Engine.mixdownMeasure(snapshot.sampleRate, exportCancelled)
            if (exportCancelled.get()) throw java.io.IOException("Export cancelled")
            if (!whole.startsWith("{")) throw java.io.IOException(whole.ifBlank { "Export failed" })
            val frames = MixMeasurement.parse(whole).frames
            java.util.zip.ZipOutputStream(part.outputStream().buffered()).use { zip ->
                zip.setLevel(1)
                stems.forEachIndexed { i, t ->
                    // Feed every audible sidechain voice once, including those outside this group.
                    val needsVoice = t.tracks.any { strip -> strip.effects.any { it.pluginId == MAKE_ROOM_ID && !it.bypass } }
                    val heard = if (!needsVoice) emptyList() else voices.filter { v -> t.tracks.none { it.id == v.id } }
                    prepareMixdown(snapshot, bare, t.tracks, heard)
                    run(wav, 24, frames)
                    val got = Engine.wavInfo(wav.absolutePath)[0]
                    if (got != frames) throw java.io.IOException("The stem of ${t.name} came out the wrong length")
                    val name = t.name.replace(Regex("[^\\w .+-]"), "_")
                    zip.putNextEntry(java.util.zip.ZipEntry("%02d %s.wav".format(i + 1, name)))
                    wav.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    exportProgress = (i + 1f) / stems.size
                }
            }
            if (!part.renameTo(out)) throw java.io.IOException("Can't create the export file")
            return out
        } finally {
            part.delete()
            wav.delete()
        }
    }

    private fun mixdownAdd(track: Track, isMaster: Boolean, notes: Frozen? = null, voice: Int = if (!isMaster && track.isVoice) 1 else 0) {
        val clips = notes?.let { f -> f.at.indices.map { Clip(id = it, take = f.path, srcStart = f.inFile[it], length = f.frames[it], start = f.at[it]) } }
            ?: track.clips.filterNot { it.isPattern }
        Engine.mixdownAddTrack(
            track.id,
            isMaster,
            track.gain, track.pan, track.mute, track.solo,
            clips.map { absPath(it.take) }.toTypedArray(),
            clips.map { it.srcStart }.toLongArray(),
            clips.map { it.length }.toLongArray(),
            clips.map { it.start }.toLongArray(),
            clips.map { it.fadeIn }.toLongArray(),
            clips.map { it.fadeOut }.toLongArray(),
            clips.map { it.gain }.toFloatArray(),
            track.effects.map { it.pluginId }.toTypedArray(),
            track.effects.map { it.values.toFloatArray() }.toTypedArray(),
            track.effects.map { it.bypass }.toBooleanArray(),
            track.effects.map { it.mix }.toFloatArray(),
            track.name,
            voice,
            track.routingWords(),
        )
    }
}
