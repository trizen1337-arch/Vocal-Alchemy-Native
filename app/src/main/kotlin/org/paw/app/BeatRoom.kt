package org.paw.app

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.paw.app.model.BeatEngine
import org.paw.app.model.BeatLayer
import org.paw.app.model.BeatLength
import org.paw.app.model.BeatRecipe
import org.paw.app.model.BeatStyle
import org.paw.app.model.HUMAN_BODY_KIT
import org.paw.app.model.MadeBeat
import org.paw.app.model.ProjectStore
import org.paw.app.model.Shape
import org.paw.app.model.Song
import org.paw.app.model.Touches
import org.paw.app.model.another
import org.paw.app.model.barStartFrame
import org.paw.app.model.beatRecipeOf
import org.paw.app.model.isVoice
import org.paw.app.model.lock
import org.paw.app.model.makeBeat
import org.paw.app.model.note
import org.paw.app.model.renewed
import org.paw.app.model.shaped
import org.paw.app.model.toText
import org.paw.app.model.unlock
import org.paw.app.model.varied

/** A beat of one's own as a finished file, with what is known of it, for the form that shares it. [note] is what the beat maker wrote down about it, for the parts of Deivox that find music. */
class BeatToShare(val file: File, val title: String, val bpm: Int? = null, val key: String = "", val genre: String = "", val note: String? = null)

/** Whether this could be given out as a beat: something plays, and nobody sings on it. */
val Song.isBeat: Boolean get() = tracks.any { it.clips.isNotEmpty() } && tracks.none { it.isVoice && it.clips.isNotEmpty() }
/** A finished file of this song for the form that shares it. Its tempo is known when something was played or programmed to it. */
fun Song.toShare(file: File) = BeatToShare(file, name, tempoBpm.toInt().takeIf { patterns.isNotEmpty() })

/**
 * "Make a beat" at work: rolls a beat, puts "Mix for me" over it and plays it
 * from its hook. The song lives in a drawer of its own and on no list until
 * [keep] makes a real one of it. Nothing leaves the phone.
 */
@Stable
class BeatRoom(context: Context, private val store: ProjectStore, first: BeatRecipe = BeatRecipe(lastStyle, roll(), length = lastLength, engine = 2, shape = lastShape)) {
    /** Plays it. The screen opens the output for it as for any song. */
    val controller = SongController(context, store, File(context.cacheDir, "beat"), Song(name = "Beat")).also {
        it.putMicAway(true)
        it.start()
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var recipe: BeatRecipe by mutableStateOf(first)
        private set

    /** What came of it; the last one while the next is being made. */
    var made: MadeBeat? by mutableStateOf(null)
        private set
    var making: Boolean by mutableStateOf(true)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** Said under a beat that plays without its mix. */
    var unmixed: String? by mutableStateOf(null)
        private set

    private val kept = context.getSharedPreferences("beats", Context.MODE_PRIVATE)
    /** Kept from one visit to the next, as lines of text: the last ones, newest at the end. */
    private val before = ArrayList(kept.getString("before", null).orEmpty().split('\n').mapNotNull { beatRecipeOf(it) })
    private val after = ArrayList<BeatRecipe>()

    /** Beats heard before this one that can be gone back to. */
    var canGoBack: Boolean by mutableStateOf(before.isNotEmpty())
        private set
    /** And from there forward again. */
    var canGoOn: Boolean by mutableStateOf(false)
        private set

    /** Something was asked for that a locked part stands on. Nothing has changed yet. */
    var asking: Touches? by mutableStateOf(null)
        private set

    /** Somebody wants it, and it is being looked over a last time. */
    var opening: Boolean by mutableStateOf(false)
        private set

    /** It is on its way to being shared as a beat: its file is being made. */
    var sharing: Boolean by mutableStateOf(false)
        private set
    private var share: Job? = null

    private var job: Job? = null
    private var desk: MixDesk? = null
    private var check: Job? = null
    private var halt = AtomicBoolean(false)

    /** Whether the whole of it has been measured, not only its hook. */
    val checked: Boolean get() = check?.isActive != true

    init { make() }

    fun style(s: BeatStyle) {
        lastStyle = s
        val to = BeatRecipe(s, roll(), length = recipe.length, engine = recipe.engine, shape = recipe.shape.copy(bpm = null, blend = recipe.shape.blend?.takeIf { it.with != s }), change = recipe.change, drumKit = recipe.drumKit)
        if (recipe.locks.isEmpty()) next(to) else asking = Touches(recipe.locks, to)
    }
    /** A new one; what is locked stays. */
    fun another() = next(if (recipe.engine == 1) BeatRecipe(recipe.style, roll(), length = recipe.length) else recipe.another(roll()))
    fun newMelody() = fresh(BeatLayer.Melody)
    fun newDrums() = fresh(BeatLayer.Drums)
    /** A drum lock also locks its sounds. */
    fun humanPercussion(on: Boolean) = drumPalette(if (on) HUMAN_BODY_KIT else null)
    fun drumPalette(kit: String?) {
        if (recipe.engine != 2 || BeatLayer.Drums in recipe.locks || (kit != null && !org.paw.app.model.isHumanPercussionKit(kit))) return
        if (kit != recipe.drumKit && (kit == null || controller.kits.kit(kit) != null)) next(recipe.copy(drumKit = kit))
    }
    /** One part new. Nothing happens to one that is locked. */
    fun fresh(l: BeatLayer) { if (recipe.engine == 1) next(recipe.copy(fresh = recipe.fresh + (l to roll()))) else recipe.renewed(l, roll())?.let(::next) }

    /** The same beat to the ear, with other small decisions. */
    fun variation() = next(if (recipe.engine == 1) recipe.copy(variant = recipe.variant + 1) else recipe.varied())
    fun length(l: BeatLength) { if (l != recipe.length) { lastLength = l; if (recipe.engine == 1) next(recipe.copy(length = l)) else change(recipe.shape, l) } }

    /** Another mood, tempo, key. What a lock stands on is asked about first. */
    fun shape(to: Shape) { if (to != recipe.shape) change(to, recipe.length) }
    private fun change(to: Shape, l: BeatLength) {
        val (r, touches) = recipe.shaped(to, l)
        if (touches != null) { asking = touches; return }
        lastShape = to.copy(bpm = null, key = null)
        next(r)
    }
    /** The answer to [asking]: yes, change what is locked too, or leave everything as it is. */
    fun answer(yes: Boolean) { val a = asking ?: return; asking = null; if (yes) next(a.recipe) }

    /** How far a close variation goes, in percent of the small decisions. Heard from the next one on. */
    fun strength(percent: Int) = silently(recipe.copy(change = percent))
    fun lock(l: BeatLayer) = silently(if (l in recipe.locks) recipe.unlock(l) else recipe.lock(l))
    /** Another recipe for the very same sound. */
    private fun silently(r: BeatRecipe) { val same = made?.recipe == recipe; recipe = r; if (same) made = made?.copy(recipe = r) }

    /** The maker of before, for a beat that somebody knows by its number, or the new one. */
    fun engine(n: Int) { if (n != recipe.engine) { asking = null; next(BeatRecipe(recipe.style, recipe.seed, length = recipe.length.let { if (n == 1 && it != BeatLength.Short) BeatLength.Full else it }, engine = n, shape = if (n == 2) lastShape else Shape())) } }

    fun back() { val last = before.removeLastOrNull() ?: return; after += recipe; go(last) }
    fun on() { val next = after.removeLastOrNull() ?: return; before += recipe; go(next) }
    private fun go(r: BeatRecipe) { asking = null; recipe = r; remember(); make() }
    private fun remember() {
        while (before.size > 50) before.removeAt(0)
        canGoBack = before.isNotEmpty(); canGoOn = after.isNotEmpty()
        kept.edit().putString("before", before.joinToString("\n") { it.toText() }).apply()
    }

    fun again() = make()

    private fun next(r: BeatRecipe) {
        if (made?.recipe == recipe) before += recipe
        after.clear(); asking = null
        recipe = r
        remember()
        make()
    }

    private fun make() {
        val r = recipe
        if (sharing) { share?.cancel(); controller.cancelExport(); sharing = false }
        job?.cancel()
        halt.set(true)
        if (!checked) Engine.mixdownCancel()
        check?.cancel()
        desk?.close()
        desk = null
        making = true
        error = null
        unmixed = null
        controller.stopAll()
        job = scope.launch {
            try {
                val beat = withContext(Dispatchers.Default) { makeBeat(r, controller.kits::kit) }
                made = beat
                val song = mixed(beat)
                controller.become(song)
                // Its instruments are played into files once: then it can run.
                snapshotFlow { controller.renderingNotes.isEmpty() }.first { it }
                making = false
                controller.seek(song.barStartFrame(beat.hook.bar))
                if (controller.status.transport == TRANSPORT_STOPPED) controller.playPause()
                look(song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "That didn't work"
                making = false
            }
        }
    }

    /** With "Mix for me" on it. It listens to eight bars with everything in
     *  them, which is a fraction of the wait. */
    private suspend fun mixed(beat: MadeBeat): Song {
        controller.become(beat.forMixing())
        val d = controller.openMixDesk(beat.recipe.style.mix) ?: return beat.song
        desk = d
        snapshotFlow { d.working }.first { !it }
        val mix = d.plan?.song
        if (mix == null) unmixed = "Mix for me didn't work here: ${d.error ?: "it heard nothing"}"
        d.close()
        desk = null
        return beat.song.copy(tracks = beat.song.tracks.map { t -> mix?.track(t.id)?.let { m -> t.copy(gain = m.gain * HEADROOM, pan = m.pan, effects = m.effects, part = m.part) } ?: t })
    }

    /** Once in fifty beats a kick lands where the hook didn't show it coming.
     *  The whole of it is measured while it already plays, and turned down by
     *  what is over. */
    private fun look(song: Song) {
        val stop = AtomicBoolean(false)
        halt = stop
        check = scope.launch {
            val peak = withContext(Dispatchers.IO) { runCatching { controller.offline { controller.measureMix(song, stop).truePeakDbtp } }.getOrNull() } ?: return@launch
            if (!stop.get() && peak > CEILING) controller.turnDown((peak - CEILING).toFloat())
        }
    }

    /** Opens it as a song: [done] gets where it is. */
    fun open(done: (File) -> Unit) {
        if (making || opening || sharing) return
        opening = true
        scope.launch {
            check?.join()
            val dir = keep()
            opening = false
            if (dir != null) done(dir)
        }
    }

    /**
     * Makes a file of it to share as a beat, for others to record on. It is a song in the studio from then on as well,
     * with that file among its exports, so nothing is lost when it isn't shared after all.
     */
    fun share(done: (BeatToShare) -> Unit) {
        val beat = made
        if (making || opening || sharing || beat == null) return
        sharing = true
        share = scope.launch {
            try {
                check?.join()
                controller.stopAll()
                val out = controller.exportMixdown(tell = false)
                val dir = if (out == null) null else keep()
                if (out == null || dir == null) { unmixed = "Couldn't make its file: ${controller.message ?: error ?: "storage error"}"; controller.message = null; return@launch }
                val file = File(store.mixdownDir(dir), "${dir.name}.${out.extension}")
                withContext(Dispatchers.IO) { out.copyTo(file, overwrite = true); out.delete() }
                sharing = false
                done(BeatToShare(file, beat.recipe.name, beat.song.tempoBpm.toInt(), shortKey(beat.key), genreOf(beat.recipe.style), noteOf(beat)))
            } catch (e: java.io.IOException) {
                unmixed = "Couldn't make its file: ${e.message ?: "storage error"}"
            } finally { sharing = false }
        }
    }

    /** Makes it a song of its own, ready to be opened, and says where it is. */
    fun keep(): File? {
        if (making || made == null) return null
        return try {
            store.createFrom(controller.song.copy(name = recipe.name)).also { dir ->
                // What its instruments were played into comes along, or it would be done again.
                File(controller.projectDir, "notes").takeIf { it.isDirectory }?.copyRecursively(File(dir, "notes"), overwrite = true)
            }
        } catch (e: java.io.IOException) {
            error = "Can't save it: ${e.message ?: "storage error"}"
            null
        }
    }

    fun close() {
        halt.set(true)
        if (!checked) Engine.mixdownCancel()
        if (sharing) controller.cancelExport()
        scope.cancel()
        desk?.close()
        controller.stop()
    }

    companion object {
        /** 3 dB under the hook's own ceiling: where a verse meets a hook the kick
         *  falls into the last 808, and a voice still has to go on top. */
        private const val HEADROOM = 0.708f
        private const val CEILING = -0.5

        /** A beat's page has room for twelve letters: "C# phrygian dominant" is "C#" there. */
        internal fun shortKey(key: String) = if (key.length <= 12) key else key.substringBefore(' ') + if (key.endsWith("minor")) " minor" else ""
        /** Only the maker of now writes one that the server can read. Sharing goes on without it. */
        internal fun noteOf(b: MadeBeat): String? = if (b.recipe.engine == 1) null else runCatching { BeatEngine.note(b).toString() }.getOrNull()
        /** The kind of beat it is, as the beats of Deivox are sorted (GENRES). */
        internal fun genreOf(s: BeatStyle) = when (s) {
            BeatStyle.Trap -> "trap"; BeatStyle.BoomBap -> "boom-bap"; BeatStyle.Drill -> "drill"; BeatStyle.Lofi -> "lo-fi"
            BeatStyle.RnB -> "r-and-b"; BeatStyle.Rock, BeatStyle.Metal -> "rock"; BeatStyle.Country -> "other"
        }

        /** Short enough to read out to somebody. */
        private fun roll() = Random.nextInt(1, 100_000)
        private var lastStyle = BeatStyle.Trap
        private var lastLength = BeatLength.Full
        private var lastShape = Shape()
    }
}
