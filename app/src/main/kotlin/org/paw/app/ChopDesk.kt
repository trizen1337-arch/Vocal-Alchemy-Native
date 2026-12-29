package org.paw.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.paw.app.model.BeatGrid
import org.paw.app.model.ChopMode
import org.paw.app.model.ChopSettings
import org.paw.app.model.Chopped
import org.paw.app.model.Clip
import org.paw.app.model.Cut
import org.paw.app.model.CutWhy
import org.paw.app.model.LevelHint
import org.paw.app.model.MIN_CLIP_FRAMES
import org.paw.app.model.PadPiece
import org.paw.app.model.PieceEdit
import org.paw.app.model.SAMPLE_RATE
import org.paw.app.model.Segment
import org.paw.app.model.SegmentChange
import org.paw.app.model.SegmentKind
import org.paw.app.model.Song
import org.paw.app.model.SoundMap
import org.paw.app.model.SoundRead
import org.paw.app.model.VocalPhrase
import org.paw.app.model.chopSummary
import org.paw.app.model.chopped
import org.paw.app.model.cuts
import org.paw.app.model.gridOver
import org.paw.app.model.inRecording
import org.paw.app.model.layersUnder
import org.paw.app.model.levelHints
import org.paw.app.model.onTimeline
import org.paw.app.model.padPieces
import org.paw.app.model.segmentChanges
import org.paw.app.model.segments
import org.paw.app.model.sharedCuts
import org.paw.app.model.usualMinMs

/** What was found in a clip, on the timeline; nothing of it is in the song. */
class ChopView(
    val clip: Clip,
    /** Where it would be cut, frames of the timeline. */
    val cuts: List<Long>,
    /** Those of them with something struck right behind. */
    val attacks: Set<Long>,
    /** The pieces between them, one more than there are cuts. */
    val segments: List<Segment>,
    val grid: BeatGrid?,
    val hints: List<LevelHint>,
    val changes: List<SegmentChange>,
) {
    fun from(piece: Int): Long = if (piece == 0) clip.start else cuts[piece - 1]
    fun to(piece: Int): Long = cuts.getOrNull(piece) ?: clip.end
}

/**
 * AutoChop at work on one clip. It listens to the clip once, off the audio thread and a minute at a time, and works
 * out from that where to cut (Segments.kt) for every setting that is tried. The timeline shows it, the engine can play
 * it, and the song changes only with [apply], in one step to undo. With [level] it evens out loud and soft pieces
 * instead of cutting.
 */
@Stable
class ChopDesk internal constructor(private val c: SongController, private val scope: CoroutineScope, val trackId: Int, val clipId: Int, val level: Boolean, start: ChopSettings) {
    var settings: ChopSettings by mutableStateOf(start)
        private set
    var view: ChopView? by mutableStateOf(null)
        private set
    /** How much has been listened to, 0 to 1; null when there is nothing to wait for. */
    var progress: Float? by mutableStateOf(0f)
        private set
    var error: String? by mutableStateOf(null)
        private set
    /** Hints that were switched off, by segment. */
    var left: Set<Int> by mutableStateOf(emptySet())
        private set
    /** What is played: a piece, [ALL] of it, or null. */
    var hearing: Int? by mutableStateOf(null)
        private set
    /** Plays the clip as it was. */
    var before: Boolean by mutableStateOf(false)
        private set
    /** The recording keeps a beat of its own that isn't the song's, and whether it is cut on that. */
    var ownBeat: Boolean by mutableStateOf(false)
        private set
    var onOwnBeat: Boolean by mutableStateOf(false)
        private set

    private val clip: Clip? get() = c.song.track(trackId)?.clips?.find { it.id == clipId }
    private data class Heard(val take: String, val from: Long, val length: Long)
    private val reads = HashMap<Heard, SoundRead>()
    private var own: Pair<Heard, BeatGrid?>? = null
    private var wantOwn: Boolean? = null
    private var job: Job? = null
    private var closed = false
    private var seen: Any? = null

    val silent: Int get() = view?.segments?.count { it.kind == SegmentKind.Silent } ?: 0

    /** What each piece becomes. */
    private val edits: List<PieceEdit> by derivedStateOf {
        val v = view ?: return@derivedStateOf emptyList()
        val gains = if (level) v.hints.filter { it.segment !in left }.associate { it.segment to it.gainDb } else emptyMap()
        v.segments.mapIndexed { i, g -> PieceEdit(gains[i] ?: 0f, out = !level && settings.takeOut && g.kind == SegmentKind.Silent) }
    }

    fun edit(piece: Int): PieceEdit = edits.getOrNull(piece) ?: PieceEdit()

    /** There is something to put into the song. */
    val ready: Boolean get() = progress == null && error == null && view != null && if (level) edits.any { it.gainDb != 0f } else view!!.cuts.isNotEmpty() || edits.any { it.out }

    /** What was found, in one line. */
    val summary: String get() {
        val v = view ?: return ""
        if (level) return if (v.hints.isEmpty()) "Nothing sticks out" else if (v.hints.size == 1) "1 part sticks out" else "${v.hints.size} parts stick out"
        return chopSummary(settings.mode, v.segments, v.grid)
    }

    init { follow() }

    fun set(next: ChopSettings) {
        if (closed || next == settings) return
        // Each way of cutting has its own shortest piece.
        val to = if (next.mode != settings.mode) next.copy(minMs = next.mode.usualMinMs) else next
        val same = to.copy(takeOut = settings.takeOut, fadeMs = settings.fadeMs, fadeAll = settings.fadeAll) == settings
        settings = to
        quiet()
        if (!same) work(wait = 40)
    }

    fun useOwnBeat(on: Boolean) { wantOwn = on; quiet(); work() }

    fun take(segment: Int, on: Boolean) {
        left = if (on) left - segment else left + segment
        quiet()
    }

    /** Looks again when the clip or what lies under it is another one than before. */
    fun follow() {
        val now = clip
        val sight = now to c.song.track(trackId)?.let { t -> now?.let(t::layersUnder) } to (c.song.tempoBpm to c.song.beatsPerBar)
        if (closed || sight == seen) return
        seen = sight
        quiet()
        work()
    }

    fun retry() = work()

    private fun work(wait: Long = 0) {
        job?.cancel()
        if (closed) return
        error = null
        val clip = clip
        if (clip == null || clip.isPattern) { view = null; progress = null; error = "There is no recording here"; return }
        val s = settings
        progress = 0f  // looked at anew; what was found before stays in view until then
        job = scope.launch {
            val me = coroutineContext[Job]
            try {
                if (wait > 0) delay(wait)
                val next = withContext(Dispatchers.IO) { look(clip, s) }
                if (job === me) { view = next; left = emptySet(); progress = null }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (job === me) { view = null; progress = null; error = e.message ?: "That didn't work" }
            }
        }
    }

    private suspend fun look(clip: Clip, s: ChopSettings): ChopView {
        val read = read(Heard(clip.take, clip.srcStart, clip.length))
        val grid = gridFor(read, clip, s)
        var found = read.cuts(s, grid)
        val track = c.song.track(trackId)
        val layers = if (s.under && track != null) track.layersUnder(clip).takeLast(LAYERS) else emptyList()
        if (layers.isNotEmpty() && found.isNotEmpty() && s.mode != ChopMode.Beat) {
            // One set of cuts for all of the takes, in a place where none of them is in a word.
            val all = listOf(read to clip.srcStart - clip.start) + layers.map { l ->
                val a = maxOf(l.start, clip.start); val b = minOf(l.end, clip.end)
                read(Heard(l.take, l.inRecording(a), b - a)) to l.srcStart - l.start
            }
            val moved = sharedCuts(found.map { clip.onTimeline(it.at) }, all)
            found = found.mapIndexed { i, x -> clip.inRecording(moved[i]).let { if (it == x.at) x else Cut(it, CutWhy.Pause, x.strength) } }
        }
        yield()
        val exact = if (found.isEmpty()) LongArray(0) else c.chopSpots(clip.take, LongArray(found.size) { found[it].at }, IntArray(found.size) { val x = found[it]; if (x.struck) 1 else if (x.why == CutWhy.Pause) 0 else 2 })
        val cuts = ArrayList<Cut>()
        for ((i, x) in found.withIndex()) {
            val at = exact.getOrElse(i) { x.at }
            if (at - (cuts.lastOrNull()?.at ?: clip.srcStart) >= MIN_CLIP_FRAMES && clip.srcStart + clip.length - at >= MIN_CLIP_FRAMES) cuts += x.copy(at = at)
        }
        val parts = read.segments(clip.take, cuts, clip.srcStart + clip.length, grid, s.sensitivity)
        return ChopView(
            clip, cuts.map { clip.onTimeline(it.at) }, cuts.filter { it.struck }.map { clip.onTimeline(it.at) }.toSet(), parts, grid,
            hints = if (level) levelHints(parts, gain = clip.gain).filter { it.gainDb != 0f } else emptyList(),
            changes = if (s.mode == ChopMode.Auto) segmentChanges(parts) else emptyList(),
        )
    }

    /** The curves of a stretch, a minute at a time so that it can be stopped. */
    private suspend fun read(h: Heard): SoundRead {
        reads[h]?.let { return it }
        if (h.length > LONGEST * SAMPLE_RATE) throw IllegalStateException("This recording is over ${LONGEST / 3600} hours long. Cut it into two first")
        val hop = SAMPLE_RATE / 100
        val hops = ((h.length + hop - 1) / hop).toInt()
        val all = FloatArray(hops * org.paw.app.model.MAP_VALUES)
        var at = 0
        while (at < hops) {
            yield()
            if (c.takeRunning) throw IllegalStateException("Finish the recording first")
            val n = minOf(6000, hops - at)
            val got = c.chopMap(h.take, h.from, hop, at.toLong(), n)
            if (got.isEmpty()) break
            got.copyInto(all, at * org.paw.app.model.MAP_VALUES, 0, minOf(got.size, n * org.paw.app.model.MAP_VALUES))
            at += got.size / org.paw.app.model.MAP_VALUES
            if (got.size < n * org.paw.app.model.MAP_VALUES) break
            progress = at.toFloat() / hops
        }
        if (at == 0) throw IllegalStateException("This recording can't be read")
        // Only the clip in hand and the takes under it are kept.
        if (reads.size > LAYERS) reads.clear()
        return SoundRead(SoundMap(SAMPLE_RATE, hop, h.from, if (at == hops) all else all.copyOf(at * org.paw.app.model.MAP_VALUES))).also { reads[h] = it }
    }

    /** The song's beat, or the recording's own where it plainly keeps another one. */
    private suspend fun gridFor(read: SoundRead, clip: Clip, s: ChopSettings): BeatGrid {
        val songs = c.song.gridOver(clip, s.perBeat)
        if (s.mode != ChopMode.Beat && !s.snap) return songs
        val key = Heard(clip.take, clip.srcStart, clip.length)
        val mine = if (own?.first == key) own?.second else {
            yield()
            val bpm = c.chopTempo(clip.take, clip.srcStart, minOf(clip.length, 180L * SAMPLE_RATE))
            (if (bpm != null && bpm in 30f..300f) read.lay(SAMPLE_RATE * 60.0 / bpm, 1.0) else null).also { own = key to it }
        }
        val fit = read.fits(c.song.gridOver(clip, 1f))
        val better = mine != null && fit < 1.6f && read.fits(mine) > 1.25f * fit
        ownBeat = better || mine != null && wantOwn == true
        onOwnBeat = mine != null && (wantOwn ?: better)
        return if (onOwnBeat && mine != null) BeatGrid(mine.first, mine.step / s.perBeat, 1.0 / s.perBeat, own = true) else songs
    }

    private fun chop(v: ChopView, seen: Song): Chopped? {
        val e = edits
        val cuts = ArrayList<Long>(); val kept = arrayListOf(e.firstOrNull() ?: PieceEdit())
        // Evening out cuts only where the level changes.
        for ((i, at) in v.cuts.withIndex()) if (!level || e[i + 1] != e[i]) { cuts += at; kept += e[i + 1] }
        return seen.chopped(trackId, clipId, cuts, if (kept.all { it == PieceEdit() }) emptyList() else kept, under = settings.under && !level, fade = settings.fadeMs * SAMPLE_RATE / 1000L, fadeAll = settings.fadeAll && !level, attacks = v.attacks)
    }

    /** Plays a piece by itself, or [ALL] of the clip in the song as it would be; again stops it. */
    fun hear(piece: Int) {
        val v = view ?: return
        if (hearing == piece) { quiet(); return }
        val song = c.song
        val track = song.track(trackId) ?: return
        val made = if (before) track else chop(v, song)?.song?.track(trackId) ?: return
        val ok = if (piece == ALL) c.auditionTrack(made, VocalPhrase(v.clip.start, v.clip.end)) else {
            val a = v.from(piece); val b = v.to(piece)
            val part = v.clip.copy(srcStart = v.clip.srcStart + (a - v.clip.start), start = a, length = b - a, fadeIn = 0, fadeOut = 0, gain = v.clip.gain * dbToGain(edit(piece).gainDb))
            c.auditionTrack(track.copy(clips = listOf(part)), VocalPhrase(a, b), alone = true)
        }
        hearing = if (ok) piece else null
    }

    fun hearBefore(on: Boolean) {
        val was = hearing
        quiet()
        before = on
        if (was == ALL) hear(ALL)
    }

    /** What was found, as sounds for pads. Nothing has to be cut on the timeline for it. */
    fun padPieces(): List<PadPiece> {
        val v = view ?: return emptyList()
        return padPieces(v.clip, v.cuts, v.attacks, v.segments.map { it.kind }, c.song.track(trackId)?.name.orEmpty(), settings.fadeMs)
    }

    /** Stops what is played. */
    fun quiet() {
        if (hearing == null) return
        hearing = null
        c.endAudition()
    }

    /** It was stopped from somewhere else: the play button, Record, Undo. */
    internal fun heardOut() { hearing = null }

    /** Puts it into the song, as one step to undo. */
    fun apply(): Boolean {
        val v = view
        if (!ready || v == null || closed) return false
        quiet()
        val song = c.song
        if (clip != v.clip) { follow(); return false }
        val next = chop(v, song) ?: return false
        if (!c.putChop(song, next, trackId)) return false
        val n = next.pieces.size
        c.message = if (level) edits.count { it.gainDb != 0f }.let { if (it == 1) "1 part evened out" else "$it parts evened out" }
            else if (edits.any { it.out }) "${edits.count { it.out }} silent ${if (edits.count { it.out } == 1) "part" else "parts"} taken out. Nothing else moved"
            else "Cut into $n pieces. It sounds as it did"
        return true
    }

    /** Lets go of it. The song is as it was unless [apply] was called. */
    fun close() {
        if (closed) return
        quiet()
        closed = true
        job?.cancel()
        reads.clear()
        view = null
    }

    companion object {
        const val ALL = -1
        /** Takes under a clip that are listened to for one set of cuts. */
        const val LAYERS = 8
        /** Seconds. An hour's curves are about 15 MB; this is as much as an older phone can spare. */
        const val LONGEST = 7200L
        private fun dbToGain(db: Float) = Math.pow(10.0, db / 20.0).toFloat()
    }
}
