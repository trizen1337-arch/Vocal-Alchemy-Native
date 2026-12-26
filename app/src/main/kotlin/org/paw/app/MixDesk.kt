package org.paw.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.paw.app.model.Clip
import org.paw.app.model.Effect
import org.paw.app.model.LibraryEffect
import org.paw.app.model.MixChoice
import org.paw.app.model.MixPlan
import org.paw.app.model.MixRole
import org.paw.app.model.MixStep
import org.paw.app.model.Song
import org.paw.app.model.Track
import org.paw.app.model.TrackTone
import org.paw.app.model.VocalRack
import org.paw.app.model.VoicePlace
import org.paw.app.model.beforeMastering
import org.paw.app.model.guessRoles
import org.paw.app.model.mixPlan
import org.paw.app.model.rackFor
import org.paw.app.model.shownEffects

/**
 * "Mix for me" at work. It listens to every track on its own, once, and works
 * out from that what the mix needs (AutoMix.kt). Every choice is heard at once;
 * the song itself changes only with [apply].
 */
@Stable
class MixDesk internal constructor(private val c: SongController, private val scope: CoroutineScope, cache: File) {
    /** The song as it was when the page opened, its racks set up. */
    private var song: Song = c.song

    var choice: MixChoice by mutableStateOf(MixChoice(guessRoles(song)))
        private set

    /** What is to be done, and the song with it; null until it has been heard. */
    var plan: MixPlan? by mutableStateOf(null)
        private set
    var working: Boolean by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** The track being listened to for the first time. */
    var listeningTo: String? by mutableStateOf(null)
        private set

    /** How far everything was turned down together so that nothing goes over. */
    var loweredDb: Float by mutableStateOf(0f)
        private set

    /** Plays the song as it was, as loud as the new mix. */
    var before: Boolean by mutableStateOf(false)
        private set

    /** The tracks that take part. */
    val tracks: List<Track> get() = song.tracks.filter { it.id in choice.roles }

    /** Tracks with too little on them to go by. */
    var silent: Set<Int> by mutableStateOf(emptySet())
        private set

    private data class Sound(val id: Int, val effects: List<Effect>, val clips: List<Clip>)

    private val part = File(cache, "mix-part.wav")
    private val heard = HashMap<Sound, TrackTone?>()
    private val dressed = HashMap<Pair<Int, VocalRack>, Track>()
    private val overs = HashMap<MixChoice, Float>()
    private var job: Job? = null
    private var stop = AtomicBoolean(false)
    private var closed = false

    private val guarded = song.master.mastering?.on == true ||
        song.master.beforeMastering.any { !it.bypass && it.pluginId in setOf(LibraryEffect.Limiter.id, LibraryEffect.CleanLimiter.id, LibraryEffect.Maximizer.id) }

    val ready: Boolean get() = !working && plan?.changes == true

    init { work() }

    fun place(p: VoicePlace) = choose(choice.copy(place = p))

    /** Another role is another job: what was taken back for the old one is forgotten. */
    fun role(track: Int, role: MixRole) = choose(choice.copy(roles = choice.roles + (track to role), off = choice.off.filterNot { it.first == track }.toSet()))

    fun take(track: Int, step: MixStep, on: Boolean) = choose(choice.copy(off = if (on) choice.off - (track to step) else choice.off + (track to step)))

    private fun choose(next: MixChoice) {
        if (closed || next == choice) return
        choice = next
        before = false
        work()
    }

    fun hearBefore(on: Boolean) {
        before = on
        play()
    }

    /** Tries again after an [error]. */
    fun retry() = work()

    private fun work() {
        halt()
        if (closed) return
        error = null
        val want = choice
        val mine = AtomicBoolean(false)
        stop = mine
        working = true
        c.deskWorking(true)
        job = scope.launch {
            try {
                if (heard.isNotEmpty()) delay(120)  // the next tap may be on its way
                if (heard.isEmpty()) {
                    // A rack that is still being set up for its voice would move the level afterwards.
                    c.racksReady()
                    song = c.song
                }
                withContext(Dispatchers.IO) {
                    c.offline {
                        val was = HashMap<Int, TrackTone>()
                        val tones = HashMap<Int, TrackTone>()
                        val racks = HashMap<Int, VocalRack>()
                        val clothes = HashMap<Int, Track>()
                        for (t in tracks) {
                            val role = want.roles.getValue(t.id)
                            if (role == MixRole.Leave) continue
                            val tone = listen(t, role, mine) ?: continue
                            was[t.id] = tone
                            tones[t.id] = tone
                            // A voice without effects gets some. One that has them keeps them.
                            if (!role.voice || t.shownEffects.isNotEmpty()) continue
                            val rack = rackFor(role, tone)
                            racks[t.id] = rack
                            if (!want.has(t.id, MixStep.Effects)) continue
                            val made = dressed[t.id to rack] ?: c.dress(t, rack.rack(), mine).also { dressed[t.id to rack] = it }
                            tones[t.id] = listen(made, role, mine) ?: continue
                            clothes[t.id] = made
                        }
                        fun plan(lower: Float) = mixPlan(song, want, was, tones, clothes, racks, lower)
                        val rough = plan(overs[want] ?: 0f)
                        withContext(Dispatchers.Main.immediate) {
                            if (stop === mine) {
                                listeningTo = null
                                silent = tracks.filter { want.roles[it.id] != MixRole.Leave && it.id !in tones }.map { it.id }.toSet()
                                show(rough, overs[want] ?: 0f)
                            }
                        }
                        // The sum can go over where no single track does. A limiter on the
                        // master or a mastering looks after that by itself.
                        if (want !in overs && !guarded && rough.changes) {
                            val peak = c.measureMix(rough.song, mine).truePeakDbtp?.toFloat() ?: -120f
                            val over = if (peak > CEILING_DB + 0.1f) kotlin.math.ceil((peak - CEILING_DB) * 2f) / 2f else 0f
                            overs[want] = over
                            if (over > 0f) {
                                val lower = plan(over)
                                withContext(Dispatchers.Main.immediate) { if (stop === mine) show(lower, over) }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (stop === mine && !mine.get()) error = e.message ?: "That didn't work"
            } finally {
                if (stop === mine) {
                    working = false
                    listeningTo = null
                    c.deskWorking(false)
                }
            }
        }
    }

    private fun show(next: MixPlan, lowered: Float) {
        plan = next
        loweredDb = lowered
        play()
    }

    /** What a track sounds like through its effects; null when there is too little. */
    private fun listen(track: Track, role: MixRole, cancel: AtomicBoolean): TrackTone? {
        val key = Sound(track.id, track.effects, track.clips)
        if (key in heard) return heard[key]
        listeningTo = track.name
        c.renderAlone(track, part, cancel)
        val tone = try {
            val (tone, stretches) = MasterDesk.toneOf(part, cancel)
            TrackTone(tone.lufs, tone.bandDb, stretches.map { it.first }, if (role.voice) c.sungLevel(track) else 0f)
        } catch (e: IllegalStateException) {
            if (cancel.get()) throw e
            null
        }
        heard[key] = tone
        return tone
    }

    private fun halt() {
        stop.set(true)
        if (working) Engine.mixdownCancel()
        job?.cancel()
        job = null
        if (working) {
            working = false
            c.deskWorking(false)
        }
    }

    /** Louder always sounds better, so the louder of the two is played down to the other. */
    private fun play() {
        if (closed) return
        val p = plan ?: return
        if (before) c.playMix(song, (-p.louderDb).coerceAtLeast(0f)) else c.playMix(p.song, p.louderDb.coerceAtLeast(0f))
    }

    /** Puts what is heard on the song, as one step to undo. */
    fun apply(): Boolean {
        val p = plan
        if (!ready || p == null) return false
        return c.putMix(p.song)
    }

    fun close() {
        if (closed) return
        halt()
        closed = true
        c.playMix(null)
        // A render that is being stopped may still hold it for a moment.
        scope.launch(Dispatchers.IO) { c.offline { part.delete() } }
    }

    companion object {
        const val CEILING_DB = -1f
    }
}
