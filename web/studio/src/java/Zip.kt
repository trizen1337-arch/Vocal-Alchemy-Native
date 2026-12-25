package java.util.zip

import java.io.OutputStream

class ZipEntry(val name: String)

/** Files put together as they are, in a zip that anything opens. */
class ZipOutputStream(private val to: OutputStream) : OutputStream() {
    private class Done(val name: ByteArray, val crc: Int, val size: Double, val at: Double)
    private val done = ArrayList<Done>()
    private var at = 0.0
    private var name = ByteArray(0)
    private var from = 0.0
    private var crc = -1
    private var size = 0.0

    fun setLevel(@Suppress("UNUSED_PARAMETER") n: Int) {}
    private fun raw(b: ByteArray, off: Int = 0, len: Int = b.size) { to.write(b, off, len); at += len }
    private fun numbers(vararg v: Pair<Number, Int>) {
        for ((x, n) in v) { var d = x.toDouble(); if (d < 0) d += 4294967296.0; raw(ByteArray(n) { val b = (d % 256).toInt().toByte(); d = kotlin.math.floor(d / 256); b }) }
    }
    fun putNextEntry(e: ZipEntry) {
        name = e.name.encodeToByteArray(); from = at; crc = -1; size = 0.0
        // How long it is and its sum follow the file; names are UTF-8.
        numbers(0x04034b50 to 4, 20 to 2, 0x0808 to 2, 0 to 2, 0 to 2, 0x21 to 2, 0 to 4, 0 to 4, 0 to 4, name.size to 2, 0 to 2)
        raw(name)
    }
    override fun write(b: ByteArray, off: Int, len: Int) {
        var c = crc
        for (i in off until off + len) c = TABLE[c xor b[i].toInt() and 255] xor (c ushr 8)
        crc = c
        size += len
        raw(b, off, len)
    }
    fun closeEntry() {
        crc = crc.inv()
        numbers(0x08074b50 to 4, crc to 4, size to 4, size to 4)
        done += Done(name, crc, size, from)
    }
    override fun close() {
        val dir = at
        for (d in done) {
            numbers(0x02014b50 to 4, 20 to 2, 20 to 2, 0x0808 to 2, 0 to 2, 0 to 2, 0x21 to 2, d.crc to 4, d.size to 4, d.size to 4, d.name.size to 2, 0 to 2, 0 to 2, 0 to 2, 0 to 2, 0 to 4, d.at to 4)
            raw(d.name)
        }
        val end = at
        numbers(0x06054b50 to 4, 0 to 2, 0 to 2, done.size to 2, done.size to 2, end - dir to 4, dir to 4, 0 to 2)
        to.close()
    }
    companion object {
        private val TABLE = IntArray(256) { var c = it; repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }; c }
    }
}
