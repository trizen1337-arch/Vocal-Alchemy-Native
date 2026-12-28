package org.paw.app.model

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.json.JSONObject

// A song made together, as it goes from one studio to the next: the song
// without what only means something on one phone, its recordings by name, and
// the words others wrote meanwhile. The server keeps it (social/worker/src/shared.js);
// SharedDesk does the sending. The same code on the phone and on the website.

/** What a song on this device is a copy of. Lies beside it, in its folder. */
data class SharedLink(
    val id: String, val title: String,
    /** The version it was last the same as. */
    val version: Int = 0,
    /** How it was then, to see whether something was done to it since. */
    val print: String = "",
    /** Whether whoever has this phone started it, and may publish it. */
    val yours: Boolean = false,
    val host: String = "",
) {
    fun write(dir: File) = File(dir, NAME).writeText(
        JSONObject().put("id", id).put("title", title).put("version", version).put("print", print).put("yours", yours).put("host", host).toString())

    companion object {
        const val NAME = "together.json"
        /** From now on the song is one's own like any other. */
        fun gone(dir: File) { File(dir, NAME).delete() }
        fun of(dir: File): SharedLink? = runCatching {
            val o = JSONObject(File(dir, NAME).readText())
            SharedLink(o.getString("id"), o.optString("title"), o.optInt("version"), o.optString("print"), o.optBoolean("yours"), o.optString("host"))
        }.getOrNull()
    }
}

/** Words somebody wrote while they weren't in the studio. */
data class SharedWords(val id: String, val who: String, val heading: String, val body: String) {
    /** The line above them in the song's lyrics. The same person's "Verse" is always the same place. */
    val title: String get() = "[${heading.trim()}: $who]"
}

private val HEADING = Regex("\\[[^\\[\\]]{1,120}\\]")

/**
 * [lyrics] with [words] in them. Whoever wrote that part before gets it
 * replaced where it stands; a new part goes to the end. Everything else stays
 * as it is, so the lines that are timed to the music keep their times.
 */
internal fun mergedWords(lyrics: String, words: List<SharedWords>): String {
    val lines = if (lyrics.isBlank()) ArrayList() else ArrayList(lyrics.trimEnd().lines())
    for (w in words) {
        val body = w.body.trim().lines().map { it.trimEnd() }
        val at = lines.indexOfFirst { it.trim().equals(w.title, ignoreCase = true) }
        if (at < 0) {
            if (lines.isNotEmpty()) lines += ""
            lines += w.title
            lines += body
            continue
        }
        var end = at + 1
        while (end < lines.size && !HEADING.matches(lines[end].trim())) end++
        val more = end < lines.size
        // The gap before the next part stays.
        while (end > at + 1 && lines[end - 1].isBlank()) end--
        for (i in end - 1 downTo at + 1) lines.removeAt(i)
        lines.addAll(at + 1, body)
        if (more && lines.getOrNull(at + 1 + body.size)?.isNotBlank() == true) lines.add(at + 1 + body.size, "")
    }
    return lines.joinToString("\n")
}

/** The song as everybody gets it. */
internal fun Song.forEverybody(title: String): Song {
    val used = takesUsed()
    return copy(
        name = title, loopEnabled = false,
        takeOrigins = takeOrigins.filterKeys { it in used }, takeGains = takeGains.filterKeys { it in used },
        renders = renders.filter { it.key in used && it.value.source in used },
        tracks = tracks.map { it.copy(solo = false) },
    ).portable()
}

/** What is sent. */
internal fun Song.sharedText(title: String): String = forEverybody(title).toJson().apply { for (k in listOf("clickEnabled", "countInBars", "micBoostDb")) remove(k) }.toString()
internal fun printOf(text: String) = "${text.hashCode()}.${text.length}"

/** The recordings it needs, as their files are called. */
internal fun Song.sharedTakes(): List<String> = takesUsed().map { it.substringAfter('/') }

/**
 * A song as it came, for this device: checked like any song from elsewhere,
 * with the microphone and the switches [mine] has here. [takes] are the
 * recordings that are here ("audio/x.wav").
 */
internal fun sharedSong(text: String, takes: Set<String>, mine: Song?, input: InputDevice, boost: Float): Song {
    val came = try { songFromJson(JSONObject(text)) } catch (e: Exception) { throw IOException("The song can't be read. Update Deivox and try again") }
    val lost = came.takesUsed() - takes
    val song = came.portable().checked(takes, lost)
    val here = mine?.tracks.orEmpty().associateBy { it.uid }
    return song.copy(
        clickEnabled = mine?.clickEnabled ?: song.clickEnabled, countInBars = mine?.countInBars ?: song.countInBars, micBoostDb = mine?.micBoostDb ?: boost,
        tracks = song.tracks.map { t ->
            val was = here[t.uid]?.takeIf { t.uid.isNotEmpty() }
            when {
                t.inputDevice == InputDevice.None -> t
                was != null && was.inputDevice != InputDevice.None -> t.copy(inputDevice = was.inputDevice, inputMode = was.inputMode, inputPicked = was.inputPicked, armed = was.armed, monitor = was.monitor)
                else -> t.copy(inputDevice = input, inputPicked = false)
            }
        },
    )
}

// Recordings on the way ---------------------------------------------------------

/** A recording made ready to be squeezed: how long it is, and how much it was turned up for it. */
data class Packed(val frames: Long, val channels: Int, val gain: Float)

/**
 * Copies the recording [take] to [out], as loud as it goes without clipping.
 * A phone's microphone records a voice near -65 dB, which a codec would take
 * for silence; [Packed.gain] says how to turn it down again.
 */
internal fun packTake(take: File, out: File, stop: () -> Boolean = { false }): Packed {
    var peak = 0f
    var frames = 0L
    var channels = 1
    readWav(take) { s, n, ch -> if (stop()) throw Stopped(); channels = ch; frames += n / ch; for (i in 0 until n) { val a = abs(s[i]); if (a > peak) peak = a } }
    if (frames == 0L) throw IOException("${take.name} is empty")
    val gain = if (peak < 1e-7f) 1f else (0.89f / peak).coerceIn(1e-3f, 100_000f)
    // Not every codec takes less than a second. What is added is cut off again there.
    val all = max(frames, SAMPLE_RATE.toLong())
    writeWav(out, channels, float = false, all) { put ->
        readWav(take) { s, n, _ -> if (stop()) throw Stopped(); for (i in 0 until n) s[i] *= gain; put(s, n) }
        val quiet = FloatArray(PIECE_FRAMES * channels)
        var left = all - frames
        while (left > 0) { val f = min(left, PIECE_FRAMES.toLong()).toInt(); put(quiet, f * channels); left -= f }
    }
    return Packed(frames, channels, gain)
}

/** Undoes [packTake] for a sound that came back as [came]: exactly as long, as loud and with as many channels as it was. */
internal fun unpackTake(came: File, out: File, was: Packed) {
    val part = File(out.path + ".part")
    try {
        writeWav(part, was.channels, float = true, was.frames) { put ->
            var left = was.frames
            val to = FloatArray(PIECE_FRAMES * 2)
            readWav(came) { s, n, ch ->
                val f = min(left, (n / ch).toLong()).toInt()
                for (i in 0 until f) {
                    if (was.channels == ch) for (c in 0 until ch) to[i * ch + c] = s[i * ch + c] / was.gain
                    else if (was.channels == 1) to[i] = (s[i * ch] + s[i * ch + 1]) / 2 / was.gain
                    else { to[i * 2] = s[i] / was.gain; to[i * 2 + 1] = s[i] / was.gain }
                }
                left -= f
                if (f > 0) put(to, f * was.channels)
            }
            // A codec may give a few samples less than it got.
            to.fill(0f)
            while (left > 0) { val f = min(left, PIECE_FRAMES.toLong()).toInt(); put(to, f * was.channels); left -= f }
        }
        if (!part.renameTo(out)) throw IOException("Storage is full or failing")
    } finally {
        part.delete()
    }
}

private const val PIECE_FRAMES = 8192

/** Reads a WAV of the studio's as samples from -1 to 1, a piece at a time: the samples, how many, and the channels. */
private fun readWav(f: File, piece: (FloatArray, Int, Int) -> Unit) {
    BufferedInputStream(f.inputStream(), 1 shl 16).use { from ->
        fun fill(b: ByteArray, n: Int): Int { var at = 0; while (at < n) { val k = from.read(b, at, n - at); if (k < 0) break; at += k }; return at }
        fun u16(b: ByteArray, at: Int) = (b[at].toInt() and 255) or (b[at + 1].toInt() and 255 shl 8)
        fun whole(b: ByteArray, at: Int) = u16(b, at) or (u16(b, at + 2) shl 16)
        fun u32(b: ByteArray, at: Int) = whole(b, at).toLong() and 0xFFFFFFFFL
        fun bad(): Nothing = throw IOException("${f.name} can't be read")
        val head = ByteArray(40)
        if (fill(head, 12) != 12) bad()
        var kind = 0; var channels = 0; var bits = 0
        while (fill(head, 8) == 8) {
            val id = CharArray(4) { Char(head[it].toInt() and 255) }.concatToString()
            val size = u32(head, 4)
            if (id == "fmt ") {
                if (size !in 16..40 || fill(head, size.toInt()) != size.toInt()) bad()
                kind = u16(head, 0); channels = u16(head, 2); bits = u16(head, 14)
                continue
            }
            if (id != "data") { var skip = size + (size and 1); while (skip > 0) { val k = from.skip(skip); if (k <= 0) bad(); skip -= k }; continue }
            if (channels !in 1..2 || bits !in setOf(16, 24, 32)) bad()
            val one = bits / 8
            var left = f.length().let { if (size == 0L || size > it) it else size }
            val b = ByteArray(PIECE_FRAMES * channels * one)
            val s = FloatArray(PIECE_FRAMES * channels)
            while (left > 0) {
                val n = fill(b, min(left, b.size.toLong()).toInt()) / (one * channels) * channels
                if (n == 0) break
                left -= n * one
                for (i in 0 until n) {
                    val at = i * one
                    s[i] = when {
                        kind == 3 -> Float.fromBits(whole(b, at))
                        bits == 16 -> u16(b, at).toShort() / 32768f
                        bits == 24 -> ((u16(b, at) shl 8) or (b[at + 2].toInt() shl 24)) / 2147483648f
                        else -> whole(b, at) / 2147483648f
                    }
                }
                piece(s, n, channels)
            }
            return
        }
        bad()
    }
}

/** Writes a WAV of [frames] at 48 kHz: 24-bit, or 32-bit float. */
private fun writeWav(f: File, channels: Int, float: Boolean, frames: Long, work: ((FloatArray, Int) -> Unit) -> Unit) {
    val one = if (float) 4 else 3
    BufferedOutputStream(f.outputStream(), 1 shl 16).use { to ->
        head(to, channels, one, float, frames * channels * one)
        var b = ByteArray(0)
        work { s, n ->
            if (b.size < n * one) b = ByteArray(n * one)
            for (i in 0 until n) {
                val at = i * one
                val v = if (float) s[i].toRawBits() else (s[i].coerceIn(-1f, 1f) * 8388607f).toInt()
                for (k in 0 until one) b[at + k] = (v shr (8 * k)).toByte()
            }
            to.write(b, 0, n * one)
        }
    }
}

private fun head(to: OutputStream, channels: Int, one: Int, float: Boolean, bytes: Long) {
    val h = ByteArray(44)
    fun word(at: Int, s: String) { for (i in s.indices) h[at + i] = s[i].code.toByte() }
    fun num(at: Int, v: Long, n: Int) { for (k in 0 until n) h[at + k] = (v shr (8 * k)).toByte() }
    word(0, "RIFF"); num(4, 36 + bytes, 4); word(8, "WAVEfmt "); num(16, 16, 4)
    num(20, if (float) 3 else 1, 2); num(22, channels.toLong(), 2); num(24, SAMPLE_RATE.toLong(), 4)
    num(28, SAMPLE_RATE.toLong() * channels * one, 4); num(32, (channels * one).toLong(), 2); num(34, one * 8L, 2)
    word(36, "data"); num(40, bytes, 4)
    to.write(h, 0, h.size)
}

/** The biggest difference between two recordings, for tests. */
internal fun farthest(a: File, b: File): Float {
    val x = ArrayList<Float>(); val y = ArrayList<Float>()
    readWav(a) { s, n, _ -> for (i in 0 until n) x += s[i] }
    readWav(b) { s, n, _ -> for (i in 0 until n) y += s[i] }
    if (x.size != y.size) return Float.MAX_VALUE
    var most = 0f
    for (i in x.indices) most = max(most, abs(x[i] - y[i]))
    return most
}
