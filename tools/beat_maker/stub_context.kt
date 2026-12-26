package android.content
import java.io.File
/** The assets as they lie in the source, and a folder to write to. */
open class Context(private val from: File, val filesDir: File) { val assets = Assets(from); class Assets(private val from: File) { fun open(name: String): java.io.InputStream = File(from, name).inputStream() } }
