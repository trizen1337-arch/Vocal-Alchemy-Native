package org.paw.app.social

import android.content.Context
import android.media.MediaDataSource
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred

/**
 * Songs from Deivox, kept in the app's own cache. Android's player can start on
 * Opus while it is still coming in, but it can't jump in it: only a whole file
 * has a length to it. So a song plays from what is here so far, and jumps as
 * soon as all of it is. Heard again, it comes from the phone.
 */
class SongCache(context: Context) {
    private val folder = File(context.cacheDir, "songs")

    /** The song at [url], on its way from now on unless it is here already. */
    fun open(url: String, headers: Map<String, String>): Incoming {
        folder.mkdirs()
        val file = File(folder, url.substringAfter("://").substringAfter('/').replace(Regex("[^A-Za-z0-9]"), "_"))
        return Incoming(file, url, headers).also { if (file.length() > 0) file.setLastModified(System.currentTimeMillis()) else { tidy(); it.fetch() } }
    }

    /** Someone else may sign in here next. */
    fun clear() { folder.listFiles()?.forEach { it.delete() } }

    /** Under 200 MB, about fifty songs; the longest unheard go first. What was cut off when the app was closed goes too. */
    private fun tidy() {
        val all = folder.listFiles()?.map { it to it.lastModified() } ?: return
        val old = System.currentTimeMillis() - 24 * 3600_000L
        for ((f, at) in all) if (f.extension == "part" && at < old) f.delete()
        var over = all.sumOf { it.first.length() } - (200L shl 20)
        for ((f, _) in all.sortedBy { it.second }) { if (over <= 0) break; if (f.extension == "part") continue; over -= f.length(); f.delete() }
    }
}

/** One song on its way to the phone, or there. */
class Incoming internal constructor(private val file: File, private val url: String, private val headers: Map<String, String>) {
    private val lock = Object()
    private val part = File("${file.path}.${System.nanoTime()}.part")
    private var have = 0L
    private var total = -1L
    private var over = false
    @Volatile private var dropped = false
    private val done = CompletableDeferred<File?>()

    /** The song, if all of it is here. */
    val whole: File? get() = file.takeIf { it.length() > 0 }
    /** Given up on before all of it was here. */
    val broken: Boolean get() = synchronized(lock) { over } && whole == null

    /** Waits for the rest; null when it won't come. */
    suspend fun rest(): File? = whole ?: done.await()

    /** Nobody listens any more: what is only half here isn't finished. */
    fun drop() = synchronized(lock) { dropped = true; lock.notifyAll() }

    /** It wouldn't play, so the next try gets it fresh. */
    fun forget() { file.delete() }

    internal fun fetch() {
        // There before anyone reads it.
        part.createNewFile()
        thread(isDaemon = true, name = "song") {
            var tries = 0
            try {
                RandomAccessFile(part, "rw").use { out ->
                    while (true) {
                        val before = have
                        try {
                            read(out)
                            break
                        } catch (e: IOException) {
                            // A lost connection picks up where it broke off. A no from the server stands.
                            if (have > before) tries = 0
                            if (e is ApiException || dropped || ++tries > 5) throw e
                            Thread.sleep(300L shl tries)
                        }
                    }
                }
                if (!part.renameTo(file)) throw IOException("Couldn't keep it")
            } catch (e: IOException) {
                part.delete()
            }
            synchronized(lock) { over = true; lock.notifyAll() }
            done.complete(whole)
        }
    }

    private fun read(out: RandomAccessFile) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
            val status = conn.responseCode
            if (status >= 500) throw IOException("The server said $status")
            if (status != 200 && status != 206) throw ApiException(status, "no_song", "That song isn't there any more")
            val from = if (status == 206) have else 0L
            val length = conn.contentLengthLong
            synchronized(lock) { if (length >= 0) total = from + length }
            conn.inputStream.use { i ->
                val b = ByteArray(16 * 1024)
                var at = from
                while (true) {
                    val n = i.read(b)
                    if (dropped) throw IOException("Nobody listens")
                    if (n < 0) break
                    out.seek(at)
                    out.write(b, 0, n)
                    at += n
                    synchronized(lock) { if (at > have) { have = at; lock.notifyAll() } }
                }
            }
            if (have < total || have == 0L) throw IOException("Cut off at $have of $total")
        } finally {
            conn.disconnect()
        }
    }

    /** What a player reads while the rest is coming; it waits where it runs ahead. Close it before letting go of the player, or the player waits too. */
    fun stream(): MediaDataSource = object : MediaDataSource() {
        // A short song can be whole by now, and have its own name.
        private val from = try { RandomAccessFile(part, "r") } catch (e: IOException) { RandomAccessFile(file, "r") }
        private var closed = false

        // Unknown, or the player would first want to read the song to its end.
        override fun getSize() = -1L

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = synchronized(lock) {
            // A short answer means the end to the player, so it only gets one there.
            while (!closed && !over && !dropped && (total < 0 || position < total) && have < (position + size).let { if (total < 0) it else minOf(it, total) }) lock.wait(1_000)
            if (closed || (position >= have && size > 0)) return -1
            from.seek(position)
            return from.read(buffer, offset, minOf(size.toLong(), have - position).toInt())
        }

        override fun close() = synchronized(lock) {
            if (!closed) from.close()
            closed = true
            lock.notifyAll()
        }
    }
}
