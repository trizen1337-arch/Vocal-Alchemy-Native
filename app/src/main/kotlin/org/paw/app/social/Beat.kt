package org.paw.app.social

import android.provider.Settings
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// The cover moves with the music. It stays the one picture it is: what is kept
// of a song is only when its low end hits and how hard, about a thousand
// letters, measured once where the song is posted. While it plays, the picture
// leans into each hit and settles again. The website does it alike
// (web/public/js/hits.js and beat.js).

/** One hit: when, and how hard from 0 to 1. */
data class Hit(val ms: Int, val hard: Float)

object Hits {
    private const val ABC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private const val STEP_MS = 10
    private const val LONGEST = 4095
    private const val MOST = 2000

    /** Three letters a hit: how long after the one before, in hundredths of a second, and how hard. */
    fun write(hits: List<Hit>): String = buildString {
        var last = 0
        var n = 0
        for (h in hits) {
            var gap = (h.ms / STEP_MS.toFloat()).roundToInt() - last
            while (gap > LONGEST && n < MOST) { append("__A"); gap -= LONGEST; last += LONGEST; n++ }
            if (n >= MOST) break
            append(ABC[gap shr 6]).append(ABC[gap and 63]).append(ABC[(h.hard * 63).roundToInt().coerceIn(1, 63)])
            last += gap
            n++
        }
    }

    fun read(text: String): List<Hit> = buildList {
        var at = 0
        for (i in 0 until text.length / 3) {
            val (a, b, c) = Triple(ABC.indexOf(text[3 * i]), ABC.indexOf(text[3 * i + 1]), ABC.indexOf(text[3 * i + 2]))
            if (a < 0 || b < 0 || c < 0) return@buildList
            at += a * 64 + b
            if (c > 0) add(Hit(at * STEP_MS, c / 63f))
        }
    }

    /** When the song hits: its drums and bass, and where there are none, whatever starts. [pcm] is stereo, 16 bits. */
    fun of(pcm: File, rate: Int = 48_000): String {
        val low = jumps(level(pcm, rate, 130.0))
        val seconds = pcm.length() / 4.0 / rate
        return write(if (low.size >= seconds * 0.3) low else jumps(level(pcm, rate, null)))
    }

    /** How loud it is every hundredth of a second, below [hz] if that is given. */
    private fun level(pcm: File, rate: Int, hz: Double?): FloatArray {
        val hop = rate * STEP_MS / 1000
        val out = FloatArray((pcm.length() / 4 / hop).toInt())
        val k = if (hz != null) 1 - exp(-2 * PI * hz / rate) else 1.0
        var a = 0.0
        var b = 0.0
        val buf = ByteArray(hop * 4)
        pcm.inputStream().buffered(1 shl 16).use { s ->
            for (i in out.indices) {
                if (s.readNBytes(buf, 0, buf.size) < buf.size) break
                val x = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                var sum = 0.0
                for (j in 0 until hop) {
                    a += k * ((x.get(2 * j) + x.get(2 * j + 1)) / 65536.0 - a)
                    b += k * (a - b)
                    sum += b * b
                }
                out[i] = sqrt(sum / hop).toFloat()
            }
        }
        // A deep note swings slower than a hundredth of a second, and would look like many small ones.
        return if (hz != null) FloatArray(out.size) { (out[maxOf(0, it - 1)] + out[it] + out[min(out.size - 1, it + 1)]) / 3 } else out
    }

    /** Where it jumps up, against how loud the seconds around it are. */
    private fun jumps(e: FloatArray): List<Hit> {
        val top = e.maxOrNull() ?: 0f
        if (top < 1e-4f) return emptyList()
        val near = FloatArray(e.size)
        for (i in e.indices step 20) {
            var m = 0f
            for (j in maxOf(0, i - 200) until min(e.size, i + 200)) m = maxOf(m, e[j])
            for (j in i until min(e.size, i + 20)) near[j] = m
        }
        fun rise(i: Int): Float { var low = if (i < 8) 0f else Float.MAX_VALUE; for (j in maxOf(0, i - 8) until i) low = min(low, e[j]); return e[i] - low }
        var lastAt = -100
        return buildList {
            for (i in e.indices) {
                if (near[i] < top * 0.08f) continue
                val r = rise(i)
                if (r < near[i] * 0.3f) continue
                val best = (maxOf(0, i - 8)..min(e.size - 1, i + 8)).none { j -> j != i && rise(j).let { it > r || (it == r && j < i) } }
                if (!best || i - lastAt < 12) continue
                // It began where it was halfway up.
                var from = i
                while (from > 0 && i - from < 7 && e[from - 1] > e[i] - r / 2) from--
                add(Hit(from * STEP_MS, min(1f, r / near[i])))
                lastAt = i
            }
        }
    }

    /** How far the picture is out of its place at [ms]: 0 at rest, 1 on the hardest hit, and to which side, which changes with every hit. */
    fun swayAt(hits: List<Hit>, ms: Float): Pair<Float, Int> {
        var lo = 0
        var hi = hits.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (hits[m].ms <= ms) lo = m + 1 else hi = m }
        if (lo == 0) return 0f to 1
        // The one before still fades while the next comes, so nothing jumps.
        fun fade(i: Int): Float { val age = ms - hits[i].ms; return hits[i].hard * min(1f, age / 28f + 0.12f) * exp(-age / 170f) }
        return maxOf(fade(lo - 1), if (lo > 1) fade(lo - 2) else 0f) to if (lo % 2 == 1) 1 else -1
    }
}

/** Small choices of this phone: covers that stay still. */
const val STILL_COVERS = "still-covers"

/** Moves a cover with the song [id] while [on]. At rest it does nothing at all. */
@Composable
fun swaying(session: SocialSession, id: String?, on: Boolean): Modifier {
    val context = LocalContext.current
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    var out by remember(id) { mutableStateOf(0f) }
    var lean by remember(id) { mutableStateOf(0f) }
    // A little larger while it moves, so that no edge shows. It grows into that.
    var up by remember(id) { mutableStateOf(0f) }
    val move = on && id != null && !calm && !session.flag(STILL_COVERS)
    LaunchedEffect(id, move) {
        if (!move) {
            // Back to its place, not at once.
            while (up > 0.004f || out > 0.004f) withFrameMillis { out *= 0.82f; lean *= 0.82f; up *= 0.88f }
            out = 0f; lean = 0f; up = 0f
            return@LaunchedEffect
        }
        val hits = session.hits(id!!)
        if (hits.isEmpty()) return@LaunchedEffect
        var at = session.player.nowMs
        var since = withFrameMillis { it }
        // A test that waits for the screen to settle would wait for ever on this one, and this kind it knows.
        while (true) withInfiniteAnimationFrameMillis { t ->
            // Asking the player is dear, so in between it goes by the clock.
            if (t - since > 250) { at = session.player.nowMs; since = t }
            val (o, side) = Hits.swayAt(hits, (at + (t - since)).toFloat())
            out = o
            lean += (side * o - lean) * 0.35f
            up += (1f - up) * 0.08f
        }
    }
    return if (!move && up == 0f) Modifier else Modifier.graphicsLayer {
        val s = 1f + 0.04f * up + 0.06f * out * up
        scaleX = s
        scaleY = s
        rotationZ = 0.9f * lean * up
        translationY = -0.008f * out * up * size.height
    }
}
