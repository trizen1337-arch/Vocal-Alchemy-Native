// What Kotlin on Android takes from Java without asking. sync.mjs puts
// `import web.*` at the top of the app's files.
package web

import kotlin.math.floor

object Math {
    const val PI = kotlin.math.PI
    fun round(x: Double): Long = floor(x + 0.5).toLong()
    fun round(x: Float): Int = floor(x.toDouble() + 0.5).toInt()
    fun floor(x: Double): Double = kotlin.math.floor(x)
    fun ceil(x: Double): Double = kotlin.math.ceil(x)
    fun pow(a: Double, b: Double): Double = js("Math.pow(a, b)") as Double
    fun abs(x: Long): Long = kotlin.math.abs(x)
    fun abs(x: Int): Int = kotlin.math.abs(x)
    fun abs(x: Float): Float = kotlin.math.abs(x)
    fun floorMod(a: Int, b: Int): Int = a.mod(b)
    fun floorMod(a: Long, b: Long): Long = a.mod(b)
    fun floorMod(a: Long, b: Int): Int = a.mod(b)
    fun floorDiv(a: Int, b: Int): Int = a.floorDiv(b)
}

object System {
    fun currentTimeMillis(): Long = (js("Date.now()") as Double).toLong()
    fun nanoTime(): Long = ((js("performance.now()") as Double) * 1e6).toLong()
    fun arraycopy(from: ByteArray, at: Int, to: ByteArray, toAt: Int, n: Int) { from.copyInto(to, toAt, at, at + n) }
    fun arraycopy(from: FloatArray, at: Int, to: FloatArray, toAt: Int, n: Int) { from.copyInto(to, toAt, at, at + n) }
}

/** One thread, so nothing else is ever inside. */
inline fun <T> synchronized(@Suppress("UNUSED_PARAMETER") lock: Any, work: () -> T): T = work()
@Target(AnnotationTarget.FUNCTION) annotation class Synchronized
@Target(AnnotationTarget.PROPERTY) annotation class Volatile

fun String.toByteArray(): ByteArray = encodeToByteArray()

object Charsets { val UTF_8 = "utf-8"; val US_ASCII = "ascii" }
fun ByteArray.toString(@Suppress("UNUSED_PARAMETER") charset: String): String = decodeToString()

fun String.Companion.format(@Suppress("UNUSED_PARAMETER") locale: java.util.Locale, pattern: String, vararg args: Any?): String = pattern.format(*args)

private val SPEC = Regex("%([-+0]*)(\\d*)(?:\\.(\\d+))?([dfsx%])")

/** The part of printf that the app uses. */
fun String.format(vararg args: Any?): String {
    var next = 0
    return SPEC.replace(this) { m ->
        val (flags, width, digits, kind) = m.destructured
        if (kind == "%") return@replace "%"
        val v = args[next++]
        var negative = false
        var body = when (kind) {
            "f" -> {
                val d = (v as Number).toDouble()
                if (d.isNaN()) "NaN" else {
                    negative = d < 0 || d == 0.0 && 1 / d < 0
                    val a = kotlin.math.abs(d)
                    if (a.isInfinite()) "Infinity" else a.asDynamic().toFixed(digits.toIntOrNull() ?: 6) as String
                }
            }
            "d" -> v.toString().let { if (it.startsWith("-")) { negative = true; it.substring(1) } else it }
            // A byte is written as what it is without a sign.
            "x" -> (if (v is Byte) v.toInt() and 0xFF else (v as Number).toInt()).toUInt().toString(16)
            else -> v.toString()
        }
        val sign = if (negative) "-" else if ('+' in flags) "+" else ""
        val w = width.toIntOrNull() ?: 0
        if ('0' in flags) body = body.padStart(w - sign.length, '0')
        (sign + body).let { if ('-' in flags) it.padEnd(w) else it.padStart(w) }
    }
}

fun String.lowercase(@Suppress("UNUSED_PARAMETER") l: java.util.Locale): String = lowercase()
fun String(b: ByteArray, off: Int, len: Int, @Suppress("UNUSED_PARAMETER") charset: String): String = b.decodeToString(off, off + len)
fun <K, V : Any> MutableMap<K, V>.merge(k: K, v: V, with: (V, V) -> V) { this[k] = this[k]?.let { with(it, v) } ?: v }
