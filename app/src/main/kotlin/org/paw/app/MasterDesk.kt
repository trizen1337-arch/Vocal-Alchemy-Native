package org.paw.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.paw.app.model.Clip
import org.paw.app.model.Effect
import org.paw.app.model.LeveledMaster
import org.paw.app.model.MASTER_INPUT_LUFS
import org.paw.app.model.MasterBench
import org.paw.app.model.Mastering
import org.paw.app.model.MixMeasurement
import org.paw.app.model.Song
import org.paw.app.model.SongTone
import org.paw.app.model.Track
import org.paw.app.model.excerptOf
import org.paw.app.model.levelMaster
import org.paw.app.model.roughFor
import org.paw.app.model.withMastering

/**
 * The mastering page at work. It listens to the mix once, and from then on
 * every choice is heard at once with a good guess at its loudness, while the
 * exact settings are worked out behind it and slipped in when they are found.
 * The song itself changes only with [apply].
 */
@Stable
class MasterDesk internal constructor(private val c: SongController, private val scope: CoroutineScope, cache: File) {
    /** What the page shows. The figures worked out for it are in [found]. */
    var choice: Mastering by mutableStateOf(c.song.master.mastering ?: Mastering())
        private set

    /** The settings for [choice] on this mix, measured; null while they are looked for. */
    var found: LeveledMaster? by mutableStateOf(null)
        private set
    var working: Boolean by mutableStateOf(false)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** How loud the mix is without a master, once it has been heard. */
    var mixLufs: Float? by mutableStateOf(null)
        private set

    /** Plays the master no louder than the mix, so that the ear judges the
     *  sound. Only here: what is applied has its full loudness. */
    var sameVolume: Boolean by mutableStateOf(false)
        private set

    private class Heard(val mix: Song, val excerpt: Song?, val tone: SongTone)

    private val bus = File(cache, "master-bus.wav")
    private val part = File(cache, "master-part.wav")
    private var heard: Heard? = null
    private val known = HashMap<Mastering, LeveledMaster>()
    private val print = c.mixPrint()
    private var job: Job? = null
    private var stop = AtomicBoolean(false)
    private var closed = false

    /** The mix has changed since the song was mastered. */
    val outdated: Boolean = c.song.master.mastering?.let { it.heard != print } ?: false

    val changed: Boolean
        get() {
            val was = c.song.master.mastering
            return if (was == null) choice.on else outdated || was.on != choice.on || !was.sameChoices(choice)
        }

    /** Ready to be put on the song. */
    val ready: Boolean get() = changed && !working && (!choice.on || found != null)

    init { find() }

    fun choose(next: Mastering) {
        if (closed || next.on == choice.on && next.sameChoices(choice)) return
        val same = next.sameChoices(choice)
        choice = next
        error = null
        if (!same) found = null
        play()
        if (!same || found == null) find()
    }

    fun compareAtSameVolume(on: Boolean) {
        sameVolume = on
        play()
    }

    /** Tries again after an [error]. */
    fun retry() {
        error = null
        find()
    }

    /** Only what the musician chose; the rest differs from mix to mix. */
    private fun Mastering.key() = Mastering(style, step, low, mid, high, reference)

    private fun find() {
        halt()
        if (!choice.on || closed) return
        val want = choice
        // On the song already, for this very mix.
        c.song.master.mastering?.takeIf { it.heard == print && it.sameChoices(want) && it.lufs != null && it.peakDb != null }?.let {
            mixLufs = mixLufs ?: (MASTER_INPUT_LUFS - it.inputDb)
            show(LeveledMaster(it.copy(on = true), MixMeasurement(it.lufs!!.toDouble(), it.peakDb!!.toDouble(), it.peakDb.toDouble(), 1, 0), true))
            return
        }
        known[want.key()]?.let { show(it); return }
        val mine = AtomicBoolean(false)
        stop = mine
        working = true
        c.deskWorking(true)
        job = scope.launch {
            try {
                if (heard != null) delay(250)  // a finger may still be on its way
                val done = withContext(Dispatchers.IO) {
                    c.offline {
                        val h = heard ?: listen(mine).also { heard = it }
                        withContext(Dispatchers.Main.immediate) {
                            mixLufs = h.tone.lufs
                            if (stop === mine) play()
                        }
                        val bench = MasterBench(
                            h.tone,
                            quick = h.excerpt?.let { e -> { fx -> c.measureThrough(e, fx, mine) } },
                            heard = { fx -> c.renderThrough(h.excerpt ?: h.mix, fx, part, mine); toneOf(part, mine).first },
                            whole = { fx -> c.measureThrough(h.mix, fx, mine) },
                        )
                        levelMaster(want, bench) { guess -> withContext(Dispatchers.Main.immediate) { if (stop === mine) play(guess) } }
                    }
                }
                known[want.key()] = done
                if (stop === mine) show(done)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (stop === mine && !mine.get()) error = e.message ?: "That didn't work"
            } finally {
                if (stop === mine) {
                    working = false
                    c.deskWorking(false)
                }
            }
        }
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

    /** The tracks and the master's own effects as one file, and what it sounds like. */
    private fun listen(cancel: AtomicBoolean): Heard {
        c.renderBus(bus, cancel)
        val (tone, stretches) = toneOf(bus, cancel)
        val rate = c.song.sampleRate
        val length = STRETCH_SECONDS * rate
        fun mix(clips: List<Clip>) = Song(name = "", sampleRate = rate, tracks = listOf(Track(id = 1, name = "Mix", clips = clips)))
        val frames = Engine.wavInfo(bus.absolutePath)[0]
        return Heard(
            mix(listOf(Clip(1, bus.absolutePath, 0, frames, 0))),
            excerptOf(stretches)?.let { picked ->
                mix(picked.mapIndexed { i, at -> Clip(i + 1, bus.absolutePath, at * length, length, i * length, fadeIn = 240, fadeOut = 240) })
            },
            tone,
        )
    }

    private fun show(it: LeveledMaster) {
        found = it
        play()
    }

    /** What the speakers have right now: [exact] settings, or the best there are. */
    private fun play(exact: Mastering? = null) {
        if (closed) return
        val tone = heard?.tone
        val m = when {
            !choice.on -> (found?.mastering ?: tone?.let { choice.roughFor(it) } ?: c.song.master.mastering ?: return).copy(on = false)
            exact != null -> exact
            found != null -> found!!.mastering
            tone != null -> choice.roughFor(tone)
            else -> return  // nothing is known about this mix yet
        }
        val before = mixLufs
        val after = if (m.on) m.lufs ?: m.targetLufs else null
        val down = if (sameVolume && before != null && after != null) (before - after).coerceAtMost(0f) else 0f
        val own = c.song.master
        c.playMaster(own.withMastering(m).copy(gain = own.gain.coerceAtMost(1f) * 10f.pow(down / 20f)))
    }

    /** Puts what is heard on the song, as one step to undo. */
    fun apply(): Boolean {
        if (!ready) return false
        val f = found
        val next = when {
            !choice.on -> (f?.mastering ?: c.song.master.mastering ?: return false).copy(on = false)
            f == null || !f.peakSafe -> return false
            else -> f.mastering
        }
        val own = c.song.master
        return c.putMaster(own.withMastering(next.copy(heard = print)).copy(gain = own.gain.coerceAtMost(1f)))
    }

    /** The master's own fader comes after all this. */
    val faderDb: Float get() = 20f * log10(c.song.master.gain.coerceIn(1e-4f, 1f))

    fun close() {
        if (closed) return
        halt()
        closed = true
        c.playMaster(null)
        // A render that is being stopped may still hold them for a moment.
        scope.launch(Dispatchers.IO) { c.offline { bus.delete(); part.delete() } }
    }

    companion object {
        /** As long as MixTone's stretches. */
        const val STRETCH_SECONDS = 3L

        /** What Engine.listenTo says, in words, and loudness and peak of every stretch. */
        internal fun toneOf(file: File, cancel: AtomicBoolean): Pair<SongTone, List<Pair<Float, Float>>> {
            val v = Engine.listenTo(file.absolutePath, cancel)
            check(!cancel.get()) { "Stopped" }
            val n = SongTone.BANDS_HZ.size
            check(v.size >= 3 + n) { "There is too little in it to go by" }
            return SongTone(v[0], v[2], v.slice(3 until 3 + n)) to v.drop(3 + n).chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }
        }
    }
}
