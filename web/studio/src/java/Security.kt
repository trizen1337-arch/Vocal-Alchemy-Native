package java.security

/** SHA-256, which is all that is asked for. */
class MessageDigest private constructor() {
    private val h = intArrayOf(0x6a09e667, 0xbb67ae85.toInt(), 0x3c6ef372, 0xa54ff53a.toInt(), 0x510e527f, 0x9b05688c.toInt(), 0x1f83d9ab, 0x5be0cd19)
    private val block = ByteArray(64)
    private val w = IntArray(64)
    private var held = 0
    private var all = 0L

    fun update(b: ByteArray) = update(b, 0, b.size)
    fun update(b: ByteArray, off: Int, len: Int) {
        all += len
        var at = off
        var left = len
        while (left > 0) {
            val n = minOf(left, 64 - held)
            b.copyInto(block, held, at, at + n)
            held += n; at += n; left -= n
            if (held == 64) { mix(); held = 0 }
        }
    }
    fun digest(): ByteArray {
        val bits = all * 8
        update(byteArrayOf(0x80.toByte()))
        while (held != 56) update(byteArrayOf(0))
        update(ByteArray(8) { (bits ushr (56 - 8 * it)).toByte() })
        return ByteArray(32) { (h[it / 4] ushr (24 - 8 * (it % 4))).toByte() }
    }
    private fun mix() {
        for (i in 0 until 16) w[i] = (block[4 * i].toInt() and 255 shl 24) or (block[4 * i + 1].toInt() and 255 shl 16) or (block[4 * i + 2].toInt() and 255 shl 8) or (block[4 * i + 3].toInt() and 255)
        for (i in 16 until 64) {
            val a = w[i - 15]; val b = w[i - 2]
            w[i] = w[i - 16] + (a.rotateRight(7) xor a.rotateRight(18) xor (a ushr 3)) + w[i - 7] + (b.rotateRight(17) xor b.rotateRight(19) xor (b ushr 10))
        }
        var (a, b, c, d) = h
        var e = h[4]; var f = h[5]; var g = h[6]; var x = h[7]
        for (i in 0 until 64) {
            val t = x + (e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)) + (e and f xor (e.inv() and g)) + K[i] + w[i]
            val u = (a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)) + (a and b xor (a and c) xor (b and c))
            x = g; g = f; f = e; e = d + t; d = c; c = b; b = a; a = t + u
        }
        h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += x
    }
    companion object {
        // The first 32 bits of what follows the point in the cube roots of the first 64 primes.
        private val K = IntArray(64).also { k ->
            var n = 0
            var p = 2
            while (n < 64) {
                if ((2 until p).none { p % it == 0 }) {
                    val r = js("Math.cbrt(p)") as Double
                    k[n++] = ((r - kotlin.math.floor(r)) * 4294967296.0).toLong().toInt()
                }
                p++
            }
        }
        fun getInstance(name: String): MessageDigest { require(name == "SHA-256"); return MessageDigest() }
    }
}
