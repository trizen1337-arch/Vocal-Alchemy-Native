package java.util

class Locale private constructor() { companion object { val US = Locale(); val ROOT = Locale(); fun getDefault() = US } }

class Date(val time: Long = web.System.currentTimeMillis())

class Calendar private constructor(private val d: dynamic) {
    fun get(what: Int): Int = if (what == YEAR) d.getFullYear() as Int else throw IllegalArgumentException()
    var timeInMillis: Long
        get() = (d.getTime() as Double).toLong()
        set(v) { d.setTime(v.toDouble()) }
    companion object { const val YEAR = 1; fun getInstance() = Calendar(js("new Date()")) }
}

class UUID private constructor(private val s: String) {
    override fun toString() = s
    companion object {
        fun randomUUID(): UUID {
            val b = js("crypto.getRandomValues(new Uint8Array(16))")
            val x = (0 until 16).joinToString("") { i ->
                val v = b[i] as Int
                (when (i) { 6 -> v and 0x0F or 0x40; 8 -> v and 0x3F or 0x80; else -> v }).toString(16).padStart(2, '0')
            }
            return UUID("${x.substring(0, 8)}-${x.substring(8, 12)}-${x.substring(12, 16)}-${x.substring(16, 20)}-${x.substring(20)}")
        }
    }
}
