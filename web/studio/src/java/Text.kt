package java.text

import java.util.Date
import java.util.Locale

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

class SimpleDateFormat(private val pattern: String, @Suppress("UNUSED_PARAMETER") locale: Locale) {
    fun format(at: Long): String = format(Date(at))
    fun format(at: Date): String {
        val ms = at.time.toDouble()
        val d = js("new Date(ms)")
        return Regex("([a-zA-Z])\\1*").replace(pattern) { m ->
            val v = when (m.value[0]) {
                'y' -> d.getFullYear() as Int
                'M' -> if (m.value.length == 3) return@replace MONTHS[d.getMonth() as Int] else (d.getMonth() as Int) + 1
                'd' -> d.getDate() as Int
                'H' -> d.getHours() as Int
                'm' -> d.getMinutes() as Int
                's' -> d.getSeconds() as Int
                'S' -> d.getMilliseconds() as Int
                else -> throw IllegalArgumentException(pattern)
            }
            v.toString().padStart(m.value.length, '0')
        }
    }
    /** For the time in a take's name. */
    fun parse(s: String): Date? {
        val (y, mo, d, h, mi, se) = Regex("(\\d{4})(\\d\\d)(\\d\\d)-(\\d\\d)(\\d\\d)(\\d\\d)").find(s)?.destructured ?: return null
        val n = listOf(y, mo, d, h, mi, se).map { it.toInt() }
        val t = js("(function (n) { return new Date(n[0], n[1] - 1, n[2], n[3], n[4], n[5]).getTime() })")(n.toTypedArray()) as Double
        return Date(t.toLong())
    }
}
