package org.paw.app.model

import android.media.MediaCodec

/**
 * Runs a codec flat out, from the first buffer to the last: it gets all the
 * input it takes and is rid of all the output it has, and there is a wait only
 * when neither moves. Waiting for one side while the other had work cost 5 to
 * 10 ms for every 20 ms of sound, most of a minute for a song.
 *
 * [feed] fills and queues input buffer number i, and returns whether there is
 * more to come after it. [take] reads an output buffer, which is given back
 * for it. A codec that does nothing for [patienceNs] ends in an
 * IllegalStateException, like any other codec trouble.
 */
internal inline fun MediaCodec.pump(
    feed: (i: Int) -> Boolean,
    onFormat: () -> Unit,
    take: (i: Int, info: MediaCodec.BufferInfo) -> Unit,
    patienceNs: Long = 15_000_000_000L,
) {
    val info = MediaCodec.BufferInfo()
    var more = true
    var done = false
    var last = System.nanoTime()
    while (!done) {
        var moved = false
        while (more) {
            val i = dequeueInputBuffer(0)
            if (i < 0) break
            more = feed(i)
            moved = true
        }
        while (!done) {
            val o = dequeueOutputBuffer(info, if (moved) 0 else 10_000)
            if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break
            moved = true
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) onFormat()
            else if (o >= 0) {
                done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                try { take(o, info) } finally { releaseOutputBuffer(o, false) }
            }
        }
        val now = System.nanoTime()
        if (moved) last = now else if (now - last > patienceNs) throw IllegalStateException("The codec stopped responding")
    }
}
