package org.paw.app.model

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream

// Stems from other studios mostly come as one zip. This takes the sounds out
// of it. It reads the list at the end of the file, as everything that opens a
// zip does, and only plain Kotlin, because a browser has no zip of its own.

/** A sound inside a zip: its [name] without folders, and where it lies. */
internal class InZip(val name: String, val packed: Long, val size: Long, val at: Long, val deflated: Boolean, val crc: Int)

private val SOUNDS = setOf("wav", "wave", "mp3", "m4a", "aac", "flac", "ogg", "opus", "aif", "aiff")
private const val BROKEN = "That zip is damaged or not complete"

/** Whether [f] is a zip. */
internal fun isZip(f: File): Boolean = f.length() > 22 && f.inputStream().use { val b = ByteArray(4); it.read(b, 0, 4) == 4 && num(b, 0, 4) == 0x04034b50L }

private fun num(b: ByteArray, at: Int, n: Int): Long { var x = 0L; for (k in 0 until n) x = x or ((b[at + k].toLong() and 255) shl (8 * k)); return x }

private fun piece(f: File, at: Long, count: Int): ByteArray = FileInputStream(f).use { from ->
    if (at < 0 || from.skip(at) != at) throw IOException(BROKEN)
    val b = ByteArray(count)
    var got = 0
    while (got < count) { val n = from.read(b, got, count - got); if (n <= 0) throw IOException(BROKEN); got += n }
    b
}

/** The sounds in [zip], in the order they lie in there. */
internal fun soundsIn(zip: File): List<InZip> {
    val tail = piece(zip, maxOf(0, zip.length() - 65_557), minOf(zip.length(), 65_557).toInt())
    val end = (tail.size - 22 downTo 0).firstOrNull { num(tail, it, 4) == 0x06054b50L } ?: throw IOException(BROKEN)
    val size = num(tail, end + 12, 4)
    val from = num(tail, end + 16, 4)
    if (from == 0xffffffffL || size > 16_000_000) throw IOException("That zip is too big. Unzip it first and pick the stems themselves")
    val list = piece(zip, from, size.toInt())
    val all = ArrayList<InZip>()
    var at = 0
    while (at + 46 <= list.size && num(list, at, 4) == 0x02014b50L) {
        val flags = num(list, at + 8, 2).toInt()
        val way = num(list, at + 10, 2).toInt()
        val named = num(list, at + 28, 2).toInt()
        val path = list.copyOfRange(at + 46, minOf(list.size, at + 46 + named)).decodeToString()
        val name = path.substringAfterLast('/')
        // A Mac puts a shadow of every file beside it.
        if (name.substringAfterLast('.', "").lowercase() in SOUNDS && !name.startsWith("._") && "__MACOSX" !in path) {
            if (flags and 1 != 0) throw IOException("That zip has a password. Unzip it first and pick the stems themselves")
            if (way != 0 && way != 8) throw IOException("That zip is packed in a way Deivox can't open. Unzip it first and pick the stems themselves")
            all += InZip(name, num(list, at + 20, 4), num(list, at + 24, 4), num(list, at + 42, 4), way == 8, num(list, at + 16, 4).toInt())
        }
        at += 46 + named + num(list, at + 30, 2).toInt() + num(list, at + 32, 2).toInt()
    }
    return all
}

/** Writes [what] out of [zip] to [to]. */
internal fun unzip(zip: File, what: InZip, to: File) {
    val head = piece(zip, what.at, 30)
    if (num(head, 0, 4) != 0x04034b50L) throw IOException(BROKEN)
    val start = what.at + 30 + num(head, 26, 2) + num(head, 28, 2)
    FileInputStream(zip).use { from ->
        if (from.skip(start) != start) throw IOException(BROKEN)
        to.outputStream().use { o ->
            val out = Summed(o)
            if (what.deflated) Inflate(what.packed, { b -> from.read(b, 0, b.size) }, out).run()
            else {
                val b = ByteArray(1 shl 16)
                var left = what.size
                while (left > 0) { val n = from.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (n <= 0) throw IOException(BROKEN); out.put(b, n); left -= n }
            }
            if (out.count != what.size || out.crc != what.crc) throw IOException(BROKEN)
        }
    }
}

private class Summed(private val to: OutputStream) {
    var count = 0L
        private set
    private var c = -1
    val crc: Int get() = c.inv()
    fun put(b: ByteArray, n: Int) {
        var x = c
        for (i in 0 until n) x = TABLE[(x xor b[i].toInt()) and 255] xor (x ushr 8)
        c = x
        count += n
        to.write(b, 0, n)
    }
    companion object { private val TABLE = IntArray(256) { var c = it; repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }; c } }
}

/** RFC 1951, read [packed] bytes long. */
private class Inflate(private var packed: Long, private val more: (ByteArray) -> Int, private val out: Summed) {
    private val input = ByteArray(1 shl 16)
    private var have = 0
    private var at = 0
    private var hold = 0
    private var bits = 0
    private val window = ByteArray(1 shl 16)
    private var w = 0

    private fun byte(): Int {
        if (at == have) { have = more(input); at = 0; if (have <= 0) throw IOException(BROKEN) }
        if (packed-- <= 0) throw IOException(BROKEN)
        return input[at++].toInt() and 255
    }
    private fun take(n: Int): Int {
        while (bits < n) { hold = hold or (byte() shl bits); bits += 8 }
        val v = hold and ((1 shl n) - 1)
        hold = hold ushr n
        bits -= n
        return v
    }
    private fun put(v: Int) {
        window[w++] = v.toByte()
        // The last 32 K stay, for what is said again.
        if (w == window.size) { flush(); window.copyInto(window, 0, HALF, window.size); w = HALF; sent = HALF }
    }
    private var sent = 0
    private fun flush() { if (w > sent) { out.put(if (sent == 0) window else window.copyOfRange(sent, w), w - sent); sent = w } }

    /** How many codes there are of each length, and which they are in order. */
    private class Tree(lengths: IntArray, from: Int, n: Int) {
        val count = IntArray(16)
        val symbol = IntArray(n)
        init {
            for (i in 0 until n) count[lengths[from + i]]++
            val next = IntArray(16)
            for (k in 1 until 15) next[k + 1] = next[k] + count[k]
            for (i in 0 until n) if (lengths[from + i] != 0) symbol[next[lengths[from + i]]++] = i
            count[0] = 0
        }
    }
    private fun read(t: Tree): Int {
        var code = 0
        var first = 0
        var index = 0
        for (len in 1..15) {
            code = code or take(1)
            val n = t.count[len]
            if (code - n < first) return t.symbol[index + code - first]
            index += n
            first = (first + n) shl 1
            code = code shl 1
        }
        throw IOException(BROKEN)
    }

    fun run() {
        do {
            val last = take(1)
            when (take(2)) {
                0 -> {
                    hold = 0; bits = 0
                    val n = byte() or (byte() shl 8)
                    if ((byte() or (byte() shl 8)) != n.inv() and 0xffff) throw IOException(BROKEN)
                    repeat(n) { put(byte()) }
                }
                1 -> codes(FIXED, FIXED_AWAY)
                2 -> {
                    val nl = take(5) + 257
                    val nd = take(5) + 1
                    val nc = take(4) + 4
                    val lengths = IntArray(320)
                    for (i in 0 until nc) lengths[ORDER[i]] = take(3)
                    val small = Tree(lengths, 0, 19)
                    lengths.fill(0)
                    var i = 0
                    while (i < nl + nd) {
                        val s = read(small)
                        if (s < 16) { lengths[i++] = s; continue }
                        val v = if (s == 16) { if (i == 0) throw IOException(BROKEN); lengths[i - 1] } else 0
                        val n = when (s) { 16 -> 3 + take(2); 17 -> 3 + take(3); else -> 11 + take(7) }
                        if (i + n > nl + nd) throw IOException(BROKEN)
                        repeat(n) { lengths[i++] = v }
                    }
                    codes(Tree(lengths, 0, nl), Tree(lengths, nl, nd))
                }
                else -> throw IOException(BROKEN)
            }
        } while (last == 0)
        flush()
    }

    private fun codes(lit: Tree, away: Tree) {
        while (true) {
            var s = read(lit)
            if (s < 256) { put(s); continue }
            if (s == 256) return
            s -= 257
            if (s >= 29) throw IOException(BROKEN)
            val n = LENGTH[s] + take(LENGTH_MORE[s])
            val d = read(away)
            if (d >= 30) throw IOException(BROKEN)
            val back = AWAY[d] + take(AWAY_MORE[d])
            if (back > w) throw IOException(BROKEN)
            repeat(n) { put(window[w - back].toInt()) }
        }
    }

    companion object {
        private const val HALF = 1 shl 15
        private val ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)
        private val LENGTH = intArrayOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258)
        private val LENGTH_MORE = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0)
        private val AWAY = intArrayOf(1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577)
        private val AWAY_MORE = intArrayOf(0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13)
        private val FIXED = Tree(IntArray(288) { if (it < 144) 8 else if (it < 256) 9 else if (it < 280) 7 else 8 }, 0, 288)
        private val FIXED_AWAY = Tree(IntArray(30) { 5 }, 0, 30)
    }
}

// What the tracks are called -----------------------------------------------------

/**
 * Names for tracks that came as files: without the ending, and without what
 * every one of them begins with, which is mostly the song's name.
 */
internal fun trackNames(files: List<String>): List<String> {
    val plain = files.map { f ->
        f.substringAfterLast('/').substringAfterLast(':').replace(Regex("\\.[A-Za-z0-9]{2,4}$"), "").replace(Regex("[_\\s]+"), " ").trim()
    }
    var same = if (plain.size > 1) plain.reduce { a, b -> a.commonPrefixWith(b, ignoreCase = true) } else ""
    // Only whole words go.
    same = same.substring(0, same.indexOfLast { it == ' ' || it == '-' } + 1)
    return plain.map { p -> p.drop(same.length).trim(' ', '-').replace(Regex("^\\d{1,2}[ .-]+(?=\\D)"), "").ifBlank { p }.replaceFirstChar { it.uppercaseChar() }.take(24).trim().ifBlank { "Track" } }
}

private val BACKING = Regex("(^|[^a-z])(beat|instrumental|backing|inst)([^a-z]|$)", RegexOption.IGNORE_CASE)
/** Whether a file's name says that it is what one raps over. */
internal fun saysBeat(file: String): Boolean = BACKING.containsMatchIn(file.substringBeforeLast('.').replace('_', ' '))
internal fun tempoIn(file: String): Float? = Regex("(\\d{2,3})[ _-]?bpm", RegexOption.IGNORE_CASE).find(file)?.groupValues?.get(1)?.toFloatOrNull()?.takeIf { it in 40f..240f }
