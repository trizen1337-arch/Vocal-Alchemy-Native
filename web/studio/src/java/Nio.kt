package java.nio

class ByteOrder private constructor() { companion object { val LITTLE_ENDIAN = ByteOrder(); val BIG_ENDIAN = ByteOrder() } }

/** Enough of a buffer for headers and samples, little endian or big. */
class ByteBuffer private constructor(private val b: ByteArray, private val from: Int, private var end: Int) {
    private val view = org.khronos.webgl.DataView(b.unsafeCast<org.khronos.webgl.Int8Array>().buffer, b.unsafeCast<org.khronos.webgl.Int8Array>().byteOffset, b.size)
    private var at = from
    private var little = false
    fun order(o: ByteOrder): ByteBuffer { little = o === ByteOrder.LITTLE_ENDIAN; return this }
    fun array() = b
    fun capacity() = b.size
    fun limit() = end - from
    fun remaining() = end - at
    fun clear(): ByteBuffer { at = from; return this }
    fun put(x: ByteArray): ByteBuffer { x.copyInto(b, at); at += x.size; return this }
    fun put(x: ByteArray, off: Int, len: Int): ByteBuffer { x.copyInto(b, at, off, off + len); at += len; return this }
    fun putInt(v: Int): ByteBuffer { view.setInt32(at, v, little); at += 4; return this }
    fun putInt(i: Int, v: Int): ByteBuffer { view.setInt32(from + i, v, little); return this }
    fun putShort(v: Short): ByteBuffer { view.setInt16(at, v, little); at += 2; return this }
    fun putLong(v: Long): ByteBuffer {
        val hi = (v shr 32).toInt(); val lo = v.toInt()
        view.setInt32(at, if (little) lo else hi, little); view.setInt32(at + 4, if (little) hi else lo, little)
        at += 8
        return this
    }
    fun getInt(i: Int): Int = view.getInt32(from + i, little)
    val int: Int get() = view.getInt32(at, little).also { at += 4 }
    fun getShort(i: Int): Short = view.getInt16(from + i, little)
    fun getDouble(i: Int): Double = view.getFloat64(from + i, little)
    fun asFloatBuffer() = FloatBuffer(view, at, little)

    companion object {
        fun allocate(n: Int) = ByteBuffer(ByteArray(n), 0, n)
        fun wrap(b: ByteArray) = ByteBuffer(b, 0, b.size)
        fun wrap(b: ByteArray, off: Int, len: Int) = ByteBuffer(b, off, off + len)
    }
}

class FloatBuffer(private val v: org.khronos.webgl.DataView, private var at: Int, private val little: Boolean) {
    fun get(to: FloatArray, off: Int, n: Int): FloatBuffer { for (i in 0 until n) to[off + i] = v.getFloat32(at + 4 * i, little); at += 4 * n; return this }
    fun put(from: FloatArray, off: Int, n: Int): FloatBuffer { for (i in 0 until n) v.setFloat32(at + 4 * i, from[off + i], little); at += 4 * n; return this }
}
