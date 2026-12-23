package org.paw.app.model

/** One clip a finished recording becomes: [length] frames of the take from
 *  [srcStart], placed at [start] on the timeline. */
data class Pass(val srcStart: Long, val length: Long, val start: Long)

/** A last loop pass shorter than this is the moment it took to hit stop. */
private const val MIN_PASS_FRAMES = SAMPLE_RATE / 2L

/**
 * Where a finished recording goes. [startFrame] is the playhead at its first
 * frame, [frames] its length and [latency] how late sound heard at the
 * playhead arrives in it.
 *
 * A linear take is one pass. A take recorded over the loop
 * [[loopStart], [loopEnd]) is one continuous file in which playback wrapped:
 * it is cut where the performer heard each wrap, one pass per time around.
 *
 * The passes come back in stacking order, last on top. The newest is on top,
 * except a last one that was broken off early: it goes to the bottom, so
 * stopping late never hides the finished take under a second of silence.
 */
fun cutTake(startFrame: Long, frames: Long, latency: Long, loopStart: Long = -1, loopEnd: Long = -1): List<Pass> {
    // Nothing plays before the start of the song or of the file.
    fun pass(src: Long, length: Long, at: Long): Pass? {
        val cut = maxOf(0L, -at, -src)
        return Pass(src + cut, length - cut, at + cut).takeIf { it.length >= MIN_CLIP_FRAMES }
    }

    val loop = loopEnd - loopStart
    val first = loopEnd - startFrame + latency  // frames until the first wrap was heard
    if (loopStart < 0 || loop <= 0 || startFrame >= loopEnd || first <= 0 || frames <= first) {
        return listOfNotNull(pass(0, frames, startFrame - latency))
    }
    val out = mutableListOf<Pass>()
    pass(0, first, startFrame - latency)?.let { out += it }
    var src = first
    while (src < frames) {
        val length = minOf(loop, frames - src)
        val p = pass(src, length, loopStart)
        if (p != null) when {
            length == loop || length >= loop * 3 / 4 -> out += p
            length >= MIN_PASS_FRAMES -> out.add(0, p)
        }
        src += loop
    }
    return out
}
