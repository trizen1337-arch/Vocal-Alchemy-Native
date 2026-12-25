// Making and opening project files on the site: the app's own packing and
// checking, with the browser's file picker, share sheet and downloads.
package org.paw.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.paw.app.model.Feed
import org.paw.app.model.InputDevice
import org.paw.app.model.KitStore
import org.paw.app.model.PROJECT_ENDING
import org.paw.app.model.ProjectContents
import org.paw.app.model.ProjectOpener
import org.paw.app.model.ProjectPacker
import org.paw.app.model.ProjectStore
import org.paw.app.model.Song
import org.paw.app.model.SoundStore
import org.paw.app.model.Stopped
import org.paw.app.model.parseEffectCatalog
import org.paw.app.ui.ProjectState
import web.context
import web.page
import web.waitFor

/** A file the browser puts together, which it may keep out of memory. */
private class Pieces(private val file: dynamic) : OutputStream() {
    override fun write(b: ByteArray, off: Int, len: Int) { file.add(b, off, len) }
}

object ProjectDesk {
    var state: ProjectState? by mutableStateOf(null)
        private set
    private var stopping = false
    private var made: dynamic = null

    private fun run(failed: String, start: ProjectState, work: suspend () -> ProjectState?) {
        if (state is ProjectState.Working) return
        stopping = false
        state = start
        MainScope().launch {
            state = try {
                work()
            } catch (e: Stopped) {
                null
            } catch (e: Throwable) {
                if (e !is IOException) console.warn(e)
                ProjectState.Failed(failed, e.message?.takeIf { e is IOException } ?: "This browser has no room for it, or it stopped halfway")
            }
        }
    }

    fun ask(store: ProjectStore, dir: File, song: Song? = null) = run(NOT_MADE, ProjectState.Working("Looking at the song…", song?.name ?: dir.name, 0f)) {
        val packer = ProjectPacker(store, SoundStore(context, store.root))
        val what = (if (song != null) packer.look(dir, song) else packer.look(dir)) ?: throw IOException("The song file can't be read")
        ProjectState.Asking(dir, what)
    }

    fun make(store: ProjectStore, dir: File, what: ProjectContents, fonts: Boolean, spare: Boolean) {
        val shown = ProjectState.Working("Making the file…", what.song.name, 0f)
        run(NOT_MADE, shown) {
            val file: dynamic = page.newFile()
            ProjectPacker(store, SoundStore(context, store.root)).pack(dir, what, fonts, spare, "${web.APP_VERSION} web", Pieces(file), { stopping }) { tell(shown, it) }
            val name = what.song.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").replace(Regex(" +"), " ").trim(' ', '.').take(60).ifEmpty { "Song" }
            made = file.done("$name.$PROJECT_ENDING")
            ProjectState.Made(File(made.name as String), (made.size as Double).toLong())
        }
    }

    fun send() { page.sendFile(made) }
    fun save() { page.saveFile(made) }

    /** Asks for a file, and makes a song of it. */
    fun pick(store: ProjectStore, input: InputDevice) {
        if (state is ProjectState.Working) return
        page.pickFile { file: dynamic ->
            val shown = ProjectState.Working("Opening the project…", "", 0f)
            run(NOT_OPENED, shown) {
                val here = parseEffectCatalog(Engine.scanEffects("")).mapTo(HashSet()) { it.id }
                val opener = ProjectOpener(store, SoundStore(context, store.root), KitStore(context))
                ProjectState.Opened(opener.open(FromFile(file), input, { it in here }, { stopping }) { tell(shown, it) })
            }
        }
    }

    /** The picked file, a megabyte at a time. */
    private class FromFile(private val file: dynamic) : Feed {
        private var held = ByteArray(0)
        private var at = 0
        private var next = 0.0
        override suspend fun read(into: ByteArray, from: Int, count: Int): Int {
            if (at == held.size) {
                val left = (file.size as Double) - next
                if (left <= 0) return -1
                held = try { waitFor(file.read(next, minOf(left, 1048576.0))).unsafeCast<ByteArray>() } catch (_: Throwable) { throw IOException("Can't read that file") }
                next += held.size
                at = 0
            }
            val n = minOf(count, held.size - at)
            held.copyInto(into, from, at, at + n)
            at += n
            return n
        }
    }

    private fun tell(was: ProjectState.Working, done: Float) {
        val now = state as? ProjectState.Working ?: return
        if (done - now.done >= 0.01f || done < now.done) state = was.copy(done = done)
    }

    fun stop() { stopping = true }
    fun close() { if (state !is ProjectState.Working) { state = null; made = null } }

    private const val NOT_MADE = "The file wasn't made"
    private const val NOT_OPENED = "That file wasn't opened"
}
