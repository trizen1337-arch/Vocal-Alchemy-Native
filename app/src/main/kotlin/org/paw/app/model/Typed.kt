package org.paw.app.model

import kotlin.math.roundToInt

/**
 * What a knob takes when its value is typed instead of turned.
 *
 * @param unit what it counts in: Hz, ms, s, dB, %, st, ct, deg, :1, Q or
 *   nothing; [PAN] for left to right, -100 to 100
 * @param place where a value stands on the knob, 0 to 1
 */
class Typed(val unit: String, val min: Float, val max: Float, val place: (Float) -> Float) {
    /** It goes both ways, so the sign has to be in reach of every keyboard. */
    val signed get() = min < 0f && max > 0f

    /**
     * The value that [text] names, kept inside the ends, or null when it is no
     * number with a unit of this knob. Without a unit it is the one in
     * [shown], what stands under the knob now, and a number that can't be
     * in that one is taken in the knob's own: 800 under "2.0 kHz" is 800 Hz.
     */
    fun read(text: String, shown: String = ""): Float? {
        val t = text.trim().lowercase().replace('−', '-').replace('–', '-').replace('∞', 'i')
        if (unit == PAN) return pan(t, shown)
        if (unit == "dB" && SILENT.matches(t)) return min
        val (number, named) = numberIn(t) ?: return null
        // All of it is below zero: nobody has to look for the minus.
        val v = if (max <= 0f && number > 0f && t[0] != '+') -number else number
        if (named.isNotEmpty()) return scale(named)?.let { (v * it).coerceIn(min, max) }
        val inSight = v * (scale(unitOf(shown)) ?: 1f)
        return (if (inSight in min..max || v !in min..max) inSight else v).coerceIn(min, max)
    }

    /** A bare number stays on the side it is on. */
    private fun pan(t: String, shown: String): Float? {
        if (t in MIDDLE) return 0f
        val side = SIDES.firstOrNull { t.startsWith(it.first) } ?: SIDES.firstOrNull { t.endsWith(it.first) }
        val bare = if (side == null) t else t.removePrefix(side.first).removeSuffix(side.first).trim()
        val (number, named) = numberIn(bare) ?: return null
        if (named.isNotEmpty() && named != "%") return null
        val way = side?.second ?: if (bare[0] !in "+-" && shown.startsWith("L")) -1f else 1f
        return (number * way).coerceIn(min, max)
    }

    private fun scale(named: String): Float? = when (named) {
        "" -> 1f
        "hz" -> 1f.takeIf { unit == "Hz" }
        "k", "khz" -> 1000f.takeIf { unit == "Hz" }
        "ms" -> when (unit) { "ms" -> 1f; "s" -> 0.001f; else -> null }
        "s", "sec" -> when (unit) { "ms" -> 1000f; "s" -> 1f; else -> null }
        "°", "deg" -> 1f.takeIf { unit == "deg" }
        "to 1" -> 1f.takeIf { unit == ":1" }
        else -> 1f.takeIf { named == unit.lowercase() }
    }

    /** What the field starts with: the number alone. */
    fun number(shown: String): String = when {
        unit == PAN -> shown
        else -> NUMBER.find(shown.trim())?.groupValues?.get(1)?.removePrefix("+") ?: ""
    }

    /** What stands beside the field. */
    fun unitShown(shown: String): String = when (unit) {
        PAN, "Q" -> ""
        else -> tailOf(shown).ifEmpty { if (unit == "deg") "°" else unit }
    }

    /** The same, the other way: a minus, or right for left. */
    fun flipped(text: String, shown: String): String {
        if (unit != PAN) return text.trim().let { if (it.startsWith("-") || it.startsWith("−")) it.drop(1) else "-" + it.removePrefix("+") }
        val v = read(text, shown) ?: return text
        return if (v == 0f) text else said(-v)
    }

    val ends: String get() = if (unit == PAN) "From ${said(min)} to ${said(max)}, C in the middle" else "From ${said(min)} to ${said(max)}"

    private fun said(v: Float): String = when {
        unit == PAN -> if (v < 0f) "L${plain(-v)}" else if (v > 0f) "R${plain(v)}" else "C"
        unit == "Hz" && v >= 1000f -> plain(v / 1000) + " kHz"
        unit == "ms" && v >= 1000f -> plain(v / 1000) + " s"
        unit == "" || unit == "Q" -> plain(v)
        unit == "%" || unit == ":1" -> plain(v) + unit
        unit == "deg" -> plain(v) + "°"
        else -> plain(v) + " " + unit
    }

    companion object {
        const val PAN = "pan"
        private val NUMBER = Regex("""^([+-]?\s*(?:\d+(?:[.,]\d*)?|[.,]\d+))\s*(.*)$""")
        private val THOUSANDS = Regex("""^([+-]?[1-9]\d{0,2}(?:,\d{3})+)(?!\d)""")
        private val SILENT = Regex("""-?\s*(inf|i|infinity|off)(\s*db)?""")
        private val MIDDLE = setOf("c", "center", "centre", "middle")
        private val SIDES = listOf("left" to -1f, "right" to 1f, "l" to -1f, "r" to 1f)

        /** The number a line begins with, and what comes after it. */
        private fun numberIn(t: String): Pair<Float, String>? {
            val whole = THOUSANDS.find(t)?.let { t.replaceRange(it.range, it.value.replace(",", "")) } ?: t
            val m = NUMBER.find(whole) ?: return null
            val v = m.groupValues[1].replace(" ", "").replace(',', '.').toFloatOrNull() ?: return null
            return v to m.groupValues[2].trim()
        }

        private fun tailOf(shown: String) = NUMBER.find(shown.trim())?.groupValues?.get(2)?.trim() ?: ""
        private fun unitOf(shown: String) = tailOf(shown).lowercase()

        private fun plain(v: Float): String {
            val cents = (v * 100).roundToInt()
            return if (cents % 100 == 0) "${cents / 100}" else "${cents / 100.0}"
        }
    }
}
