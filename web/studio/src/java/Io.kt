// java.io over the engine's files (page/store.js, engine/files.cpp). What is
// read here has to be in memory already: the song's files are when it opens,
// and web.bring() fetches others.
package java.io

import web.store

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
class FileNotFoundException(message: String? = null) : IOException(message)
interface Closeable : AutoCloseable { override fun close() }

class File(path: String) {
    val path: String = ("/$path").replace(Regex("/+"), "/").let { if (it.length > 1) it.trimEnd('/') else it }
    constructor(parent: File?, child: String) : this((parent?.path ?: "") + "/" + child)
    constructor(parent: String?, child: String) : this((parent ?: "") + "/" + child)

    val name: String get() = path.substringAfterLast('/')
    val absolutePath: String get() = path
    val absoluteFile: File get() = this
    /** There are no links to follow here, only names. */
    val canonicalFile: File get() = File(path.split('/').fold(ArrayList<String>()) { l, x -> if (x == "..") l.removeLastOrNull() else if (x.isNotEmpty() && x != ".") l += x; l }.joinToString("/"))
    /** A page isn't told; a full disk says so when it is written to. */
    val usableSpace: Long get() = 0
    val parentFile: File? get() = path.substringBeforeLast('/').let { if (path == "/") null else File(it.ifEmpty { "/" }) }
    val nameWithoutExtension: String get() = name.substringBeforeLast(".")
    val extension: String get() = name.substringAfterLast('.', "")
    private val kind: Int get() = store.kind(path) as Int
    val isDirectory: Boolean get() = kind == 2
    val isFile: Boolean get() = kind.let { it == 1 || it == 3 }
    fun exists(): Boolean = kind != 0
    fun length(): Long = (store.size(path) as Double).toLong()
    fun lastModified(): Long = (store.time(path) as Double).toLong()
    fun setLastModified(ms: Long): Boolean = store.setTime(path, ms.toDouble()) as Boolean
    fun mkdir(): Boolean = store.mkdir(path) as Boolean
    fun mkdirs(): Boolean {
        if (exists()) return false
        parentFile?.mkdirs()
        return mkdir()
    }
    fun delete(): Boolean = store.remove(path) as Boolean
    fun deleteRecursively(): Boolean { listFiles()?.forEach { it.deleteRecursively() }; return delete() || !exists() }
    fun renameTo(to: File): Boolean = store.rename(path, to.path) as Boolean
    fun createNewFile(): Boolean = !exists() && store.empty(path) as Boolean
    fun listFiles(): Array<File>? = if (!isDirectory) null else store.list(path).unsafeCast<Array<String>>().map { File(this, it) }.toTypedArray()
    fun listFiles(which: (File) -> Boolean): Array<File>? = listFiles()?.filter(which)?.toTypedArray()

    fun inputStream() = FileInputStream(this)
    fun outputStream() = FileOutputStream(this)
    fun readBytes(): ByteArray = FileInputStream(this).use { it.readBytes() }
    fun readText(): String = readBytes().decodeToString()
    fun writeBytes(b: ByteArray) = FileOutputStream(this).use { it.write(b) }
    fun writeText(s: String) = writeBytes(s.encodeToByteArray())
    fun copyTo(to: File, overwrite: Boolean = false): File {
        if (to.exists() && !overwrite) throw IOException("${to.name} is there already")
        to.parentFile?.mkdirs()
        inputStream().use { from -> to.outputStream().use { from.copyTo(it) } }
        return to
    }
    fun copyRecursively(to: File, overwrite: Boolean = false): Boolean {
        if (!isDirectory) { copyTo(to, overwrite); return true }
        to.mkdirs()
        listFiles()?.forEach { it.copyRecursively(File(to, it.name), overwrite) }
        return true
    }
    fun walkTopDown(): Sequence<File> = sequence { yield(this@File); listFiles()?.forEach { yieldAll(it.walkTopDown()) } }
    fun relativeTo(base: File) = File(path.removePrefix(base.path))
    fun toPath() = java.nio.file.Path(this)

    override fun equals(other: Any?) = other is File && other.path == path
    override fun hashCode() = path.hashCode()
    override fun toString() = path

    companion object {
        private var made = 0
        fun createTempFile(prefix: String, suffix: String?, dir: File): File {
            dir.mkdirs()
            while (true) File(dir, "$prefix${made++}${suffix ?: ".tmp"}").let { if (it.createNewFile()) return it }
        }
    }
}

abstract class InputStream : Closeable {
    abstract fun read(b: ByteArray, off: Int, len: Int): Int
    fun read(b: ByteArray): Int = read(b, 0, b.size)
    fun read(): Int { val one = ByteArray(1); return if (read(one, 0, 1) < 1) -1 else one[0].toInt() and 0xFF }
    open fun available(): Int = 0
    open fun skip(n: Long): Long {
        val b = ByteArray(minOf(n, 65536L).toInt().coerceAtLeast(1))
        var left = n
        while (left > 0) { val k = read(b, 0, minOf(left, b.size.toLong()).toInt()); if (k < 0) break; left -= k }
        return n - left
    }
    open fun mark(limit: Int) {}
    open fun reset() { throw IOException("Can't go back") }
    override fun close() {}
    fun readBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        copyTo(out)
        return out.toByteArray()
    }
    fun copyTo(out: OutputStream, @Suppress("UNUSED_PARAMETER") piece: Int = 0): Long {
        val b = ByteArray(1 shl 18)
        var all = 0L
        while (true) { val n = read(b, 0, b.size); if (n < 0) return all; out.write(b, 0, n); all += n }
    }
    fun buffered(): BufferedInputStream = BufferedInputStream(this)
}

class FileDescriptor { fun sync() {} }

class FileInputStream(val file: File) : InputStream() {
    constructor(path: String) : this(File(path))
    private var at = 0.0
    private var marked = 0.0
    val fd = FileDescriptor()
    init { if (!file.isFile) throw FileNotFoundException("${file.name} isn't there") }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val n = store.read(file.path, at, b, off, len) as Int
        if (n < 0) throw IOException("Can't read ${file.name}")
        if (n == 0) return -1
        at += n
        return n
    }
    override fun available(): Int = (file.length().toDouble() - at).toInt()
    override fun skip(n: Long): Long { val k = minOf(n.toDouble(), file.length().toDouble() - at); at += k; return k.toLong() }
    override fun mark(limit: Int) { marked = at }
    override fun reset() { at = marked }
}

class ByteArrayInputStream(private val b: ByteArray) : InputStream() {
    private var at = 0
    private var marked = 0
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (at >= this.b.size) return if (len == 0) 0 else -1
        val n = minOf(len, this.b.size - at)
        this.b.copyInto(b, off, at, at + n)
        at += n
        return n
    }
    override fun available() = b.size - at
    override fun mark(limit: Int) { marked = at }
    override fun reset() { at = marked }
}

/** Files are in memory, so this only has to hold what was looked at ahead. */
class BufferedInputStream(private val from: InputStream, @Suppress("UNUSED_PARAMETER") size: Int = 0) : InputStream() {
    private val buf = ByteArray(1 shl 16)
    private var at = 0
    private var end = 0
    private var marked = -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (at == end) {
            if (marked < 0 && len >= buf.size) return from.read(b, off, len)
            if (marked < 0 || end == buf.size) { at = 0; end = 0; marked = if (marked < 0) -1 else 0 }
            val n = from.read(buf, end, buf.size - end)
            if (n < 0) return -1
            end += n
        }
        val n = minOf(len, end - at)
        buf.copyInto(b, off, at, at + n)
        at += n
        return n
    }
    override fun mark(limit: Int) { marked = at }
    override fun reset() { at = marked; marked = -1 }
    override fun close() = from.close()
}

abstract class OutputStream : Closeable {
    abstract fun write(b: ByteArray, off: Int, len: Int)
    fun write(b: ByteArray) = write(b, 0, b.size)
    fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    open fun flush() {}
    override fun close() {}
    fun buffered(): OutputStream = BufferedOutputStream(this)
}

class FileChannel(private val path: String) {
    fun write(b: java.nio.ByteBuffer, at: Long): Int = store.write(path, at.toDouble(), b.array(), 0, b.limit()) as Int
}

class FileOutputStream(val file: File) : OutputStream() {
    private var at = 0.0
    val fd = FileDescriptor()
    val channel = FileChannel(file.path)
    init { if (!(store.empty(file.path) as Boolean)) throw IOException("Can't write ${file.name}. Storage is full or failing") }
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len == 0) return
        if (store.write(file.path, at, b, off, len) as Int != len) throw IOException("Storage is full or failing")
        at += len
    }
}

class ByteArrayOutputStream : OutputStream() {
    private var buf = ByteArray(1024)
    private var n = 0
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (n + len > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + len))
        b.copyInto(buf, n, off, off + len)
        n += len
    }
    fun toByteArray() = buf.copyOf(n)
}

class BufferedOutputStream(private val to: OutputStream, size: Int = 1 shl 16) : OutputStream() {
    private val buf = ByteArray(size)
    private var n = 0
    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len > buf.size - n) flush()
        if (len > buf.size) return to.write(b, off, len)
        b.copyInto(buf, n, off, off + len)
        n += len
    }
    override fun flush() { if (n > 0) to.write(buf, 0, n); n = 0; to.flush() }
    override fun close() { flush(); to.close() }
}
