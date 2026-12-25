// Where the app asks Android to decode and encode, the site asks the browser.
package org.paw.app.model

import java.io.File
import java.io.IOException
import web.host
import web.waitFor

/** Songs left by an earlier install: a browser has no such folder. */
data class Rescued(val songs: List<String>, val failed: List<String> = emptyList(), val here: Int = 0, val extras: Int = 0, val asideBytes: Long = 0)
object SongRescue { const val ASIDE = ""; fun size(bytes: Long) = "$bytes" }

/** AAC in an M4A, as the app's export makes it. Throws with why not, and leaves no file. */
suspend fun encodeM4a(wav: File, out: File, @Suppress("UNUSED_PARAMETER") sampleRate: Int, bitrate: Int = 256_000, progress: (Float) -> Boolean) {
    val part = File(out.path + ".part")
    try {
        try { waitFor(host.encodeM4a(wav.path, part.path, bitrate, progress)) } catch (e: Throwable) { throw IOException(e.message ?: "The M4A didn't work") }
        if (!part.renameTo(out)) throw IOException("Can't create ${out.name}")
    } finally {
        part.delete()
    }
}
