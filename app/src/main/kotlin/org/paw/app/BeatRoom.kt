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
import org.paw.app.model.BeatLayer
import org.paw.app.model.BeatLength
import org.paw.app.model.BeatRecipe
import org.paw.app.model.BeatStyle
import org.paw.app.model.MadeBeat
import org.paw.app.model.ProjectStore
import org.paw.app.model.Song
import org.paw.app.model.barStartFrame
import org.paw.app.model.cutOut
import org.paw.app.model.makeBeat

/**
 * "Make a beat" at work: rolls a beat, puts "Mix for me" over it and plays it
 * from its hook. The song lives in a drawer of its own and on no list until
 * [keep] makes a real one of it. Nothing leaves the phone.
 */
@Stable
class BeatRoom(context: Context, private val store: ProjectStore, first: BeatRecipe = BeatRecipe(lastStyle, roll(), length = lastLength)) {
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

    private val before = ArrayList<BeatRecipe>()

    /** Beats heard before this one that can be gone back to. */
    var canGoBack: Boolean by mutableStateOf(false)
        private set

    /** Somebody wants it, and it is being looked over a last time. */
    var opening: Boolean by mutableStateOf(false)
        private set

    private var job: Job? = null
    private var desk: MixDesk? = null
    private var check: Job? = null
    private var halt = AtomicBoolean(false)

    /** Whether the whole of it has been measured, not only its hook. */
    val checked: Boolean get() = check?.isActive != true

    init { make() }

    fun style(s: BeatStyle) { lastStyle = s; next(BeatRecipe(s, roll(), length = recipe.length)) }
    fun another() = next(BeatRecipe(recipe.style, roll(), length = recipe.length))
    fun newMelody() = next(recipe.copy(fresh = recipe.fresh + (BeatLayer.Melody to roll())))
    fun newDrums() = next(recipe.copy(fresh = recipe.fresh + (BeatLayer.Drums to roll())))

    /** The same beat to the ear, with other small decisions. */
    fun variation() = next(recipe.copy(variant = recipe.variant + 1))
    fun length(l: BeatLength) { if (l != recipe.length) { lastLength = l; next(recipe.copy(length = l)) } }

    fun back() {
        val last = before.removeLastOrNull() ?: return
        canGoBack = before.isNotEmpty()
        recipe = last
        make()
    }

    fun again() = make()

    private fun next(r: BeatRecipe) {
        if (made?.recipe == recipe) before += recipe
        if (before.size > 50) before.removeAt(0)
        canGoBack = before.isNotEmpty()
        recipe = r
        make()
    }

    private fun make() {
        val r = recipe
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

    /** With "Mix for me" on it. It listens to the hook alone: that is where
     *  everything plays, and it is a fraction of the wait. */
    private suspend fun mixed(beat: MadeBeat): Song {
        controller.become(beat.song.cutOut(beat.hook.bar, 8))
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
        if (making || opening) return
        opening = true
        scope.launch {
            check?.join()
            val dir = keep()
            opening = false
            if (dir != null) done(dir)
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
        scope.cancel()
        desk?.close()
        controller.stop()
    }

    companion object {
        /** 3 dB under the hook's own ceiling: where a verse meets a hook the kick
         *  falls into the last 808, and a voice still has to go on top. */
        private const val HEADROOM = 0.708f
        private const val CEILING = -0.5

        /** Short enough to read out to somebody. */
        private fun roll() = Random.nextInt(1, 100_000)
        private var lastStyle = BeatStyle.Trap
        private var lastLength = BeatLength.Full
    }
}
