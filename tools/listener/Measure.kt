import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.paw.app.listener.SongFacts

/** Raw stereo floats at 48 kHz in, one line of numbers out for each file. */
fun main(args: Array<String>) {
    for (path in args) {
        val f = SongFacts()
        val buf = ByteArray(8 * 4096)
        File(path).inputStream().buffered().use { s ->
            while (true) {
                val n = s.readNBytes(buf, 0, buf.size)
                if (n < 8) break
                val x = FloatArray(n / 4)
                ByteBuffer.wrap(buf, 0, n).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(x)
                f.add(x, n / 8)
            }
        }
        println(f.finish()?.json() ?: "null")
    }
}
