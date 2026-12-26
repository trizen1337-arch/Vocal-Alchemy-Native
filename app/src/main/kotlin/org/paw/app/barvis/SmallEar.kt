package org.paw.app.barvis

import kotlin.math.exp
import kotlin.math.sqrt

// The trained part. It learned from about a thousand lines people might say
// which of Barvis's ids each one meant, and has a say in every line beside the
// cues: they are exact where they know the words, it is better where somebody
// puts it in a way nobody wrote down. Made by tools/barvis/train.py, which
// says how; made again whenever Acts.kt or HowTo.kt gets a line.
//
// It is a table: pieces of words on one side, ids on the other, and how much
// each piece speaks for each id. A line is looked up and added together, which
// takes no engine, no library and under a millisecond.

/** Pieces of a line, as places in the table. The training calls this very function. */
internal object Pieces {
    const val SIZE = 4096
    private fun place(s: String): Int { var h = -2128831035; for (c in s) h = (h xor c.code) * 16777619; return (h xor (h ushr 15)) and (SIZE - 1) }

    fun of(ts: List<Tok>, line: String, where: Where): IntArray {
        val out = ArrayList<Int>()
        out += place(if (where == Where.Song) "#song" else "#app")
        val ws = ts.map { it.w }
        for (w in ws) out += place("w $w")
        ws.firstOrNull()?.let { out += place("first $it") }
        for (i in 1 until ws.size) out += place("p ${ws[i - 1]} ${ws[i]}")
        val said = ws.filterIndexed { i, _ -> !ts[i].filler }
        for (i in 1 until said.size) out += place("s ${said[i - 1]} ${said[i]}")
        for (t in ts) { val w = "<" + line.substring(t.from, t.to).lowercase() + ">"; for (n in 3..4) for (i in 0..w.length - n) out += place(w.substring(i, i + n)) }
        return out.toIntArray()
    }
}

/** Reads what train.py wrote: the ids, how many numbers each piece has, and the two tables in single bytes. */
class SmallEar(bytes: ByteArray) {
    private val ids: List<String>
    private val wide: Int
    private val pieces: ByteArray
    private val heads: ByteArray
    private val scale: Float
    private val base: FloatArray

    init {
        // "BRV1", then a line of text: wide, scale, ids and what each starts from.
        val end = bytes.indexOf('\n'.code.toByte())
        val head = bytes.decodeToString(0, end).split('\t')
        require(head[0] == "BRV1" && head[1].toInt() == Pieces.SIZE) { "Not a table for this Barvis" }
        wide = head[2].toInt()
        scale = head[3].toFloat()
        ids = head[4].split(' ')
        base = head[5].split(' ').map { it.toFloat() }.toFloatArray()
        pieces = bytes.copyOfRange(end + 1, end + 1 + Pieces.SIZE * wide)
        heads = bytes.copyOfRange(end + 1 + Pieces.SIZE * wide, end + 1 + (Pieces.SIZE + ids.size) * wide)
    }

    /** How likely each id is, together 1. */
    internal fun weigh(places: IntArray): Map<String, Float> {
        val sum = FloatArray(wide)
        for (p in places) for (k in 0 until wide) sum[k] += pieces[p * wide + k].toFloat()
        val by = scale / sqrt(places.size.toFloat())
        val x = FloatArray(ids.size) { i -> var s = 0f; for (k in 0 until wide) s += sum[k] * heads[i * wide + k]; s * by + base[i] }
        val top = x.max()
        var all = 0f
        for (i in x.indices) { x[i] = exp(x[i] - top); all += x[i] }
        return ids.indices.associate { ids[it] to x[it] / all }
    }
}
