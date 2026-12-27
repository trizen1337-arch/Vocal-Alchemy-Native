package org.paw.app.social

import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.paw.app.SharedRefusal
import org.paw.app.SharedWire

/** The app's way to the server for a song made together. [scratch] is a folder of its own. */
class SocialWire(private val api: SocialApi, private val scratch: File) : SharedWire {
    private suspend fun <T> asked(work: suspend () -> T): T = try { work() } catch (e: ApiException) {
        // No answer from Deivox itself is a line that is down, not a no.
        if (e.status == 0 || e.status >= 500) throw IOException(e.message)
        throw SharedRefusal(e.code, e.message ?: "", e.missing)
    }

    override suspend fun call(method: String, path: String, body: JSONObject?): JSONObject = asked { api.call(method, path, body) }

    override suspend fun text(path: String): String {
        val f = File(scratch, "project.json")
        fetch(path, f) {}
        return withContext(Dispatchers.IO) { f.readText().also { _ -> f.delete() } }
    }

    override suspend fun fetch(path: String, to: File, progress: (Float) -> Unit) = asked { patiently { api.download(path, to, progress) } }

    override suspend fun send(path: String, wav: File, progress: (Float) -> Unit): JSONObject {
        val at = File(scratch, "opus")
        try {
            // Making it small is the first third.
            val song = withContext(Dispatchers.IO) { OpusExport.make(wav, at, withPreview = false) { progress(it / 3); true } }.song
            return asked { api.inPieces(path, song, "audio/ogg", { progress((1 + 2 * it) / 3) }) { step -> patiently { step() } } }
        } finally { withContext(Dispatchers.IO) { at.deleteRecursively() } }
    }

    /** A line that breaks gets a few more tries. */
    private suspend fun <T> patiently(work: suspend () -> T): T {
        var tries = 0
        while (true) {
            try { return work() } catch (e: IOException) {
                if (e is ApiException && e.status in 400..499 || ++tries > 4) throw e
                delay(1_000L * tries * tries)
            }
        }
    }
}
