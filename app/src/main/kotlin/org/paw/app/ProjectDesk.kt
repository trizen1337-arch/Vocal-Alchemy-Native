package org.paw.app

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

/** Making and opening project files: goes on whatever is on the screen, one at a time. */
object ProjectDesk {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    var state: ProjectState? by mutableStateOf(null)
        private set

    @Volatile private var stopping = false
    private var offered: Uri? = null

    private const val NOT_MADE = "The file wasn't made"
    private const val NOT_OPENED = "That file wasn't opened"

    private fun folder(context: Context) = File(context.cacheDir, "projects")

    private fun run(failed: String, start: ProjectState?, work: () -> ProjectState?) {
        if (state is ProjectState.Working) return
        stopping = false
        state = start
        scope.launch {
            state = try {
                work()
            } catch (e: Stopped) {
                null
            } catch (e: OutOfMemoryError) {
                ProjectState.Failed(failed, "It has more in it than this phone can hold at once")
            } catch (e: Exception) {
                ProjectState.Failed(failed, e.message?.takeIf { e is IOException } ?: "Storage is full or failing")
            }
        }
    }

    /** What to take along of the song in [dir]; [song] is the one that is open. */
    fun ask(context: Context, store: ProjectStore, dir: File, song: Song? = null) = run(NOT_MADE, ProjectState.Working("Looking at the song…", song?.name ?: dir.name, 0f)) {
        val packer = ProjectPacker(store, SoundStore(context, store.root))
        val what = (if (song != null) packer.look(dir, song) else packer.look(dir)) ?: throw IOException("The song file can't be read")
        ProjectState.Asking(dir, what)
    }

    fun make(context: Context, store: ProjectStore, dir: File, what: ProjectContents, fonts: Boolean, spare: Boolean) {
        val shown = ProjectState.Working("Making the file…", what.song.name, 0f)
        run(NOT_MADE, shown) {
            // The last one has been sent by now, or never will be.
            val folder = folder(context).apply { deleteRecursively(); mkdirs() }
            val bytes = what.bytes(fonts, spare)
            if (folder.usableSpace in 1 until bytes + (64L shl 20)) throw IOException("There isn't enough free space on this phone")
            val part = File(folder, "making.part")
            try {
                BufferedOutputStream(part.outputStream(), 1 shl 16).use { out ->
                    ProjectPacker(store, SoundStore(context, store.root)).pack(dir, what, fonts, spare, "${BuildConfig.VERSION_NAME} Android", out, { stopping }) { tell(shown, it) }
                }
                val name = what.song.name.replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").replace(Regex(" +"), " ").trim(' ', '.').take(60).ifEmpty { "Song" }
                val file = File(folder, "$name.$PROJECT_ENDING")
                if (!part.renameTo(file)) throw IOException("Storage is full or failing")
                ProjectState.Made(file, file.length())
            } finally {
                part.delete()
            }
        }
    }

    /** Puts the finished [file] where someone chose. True when all of it is there. */
    fun save(context: Context, file: File, to: Uri): Boolean = try {
        val out = context.contentResolver.openOutputStream(to, "w") ?: throw IOException()
        out.use { o -> file.inputStream().use { it.copyTo(o, 1 shl 16) } }
        true
    } catch (e: Exception) {
        runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, to) }
        false
    }

    /** One that came in from another app: says what it is and asks. */
    fun offer(context: Context, uri: Uri) = run(NOT_OPENED, null) {
        val card = reading(context, uri) { ProjectOpener(ProjectStore(context), SoundStore(context, ProjectStore(context).root), KitStore(context)).peek(it) }
        offered = uri
        ProjectState.Offered(card)
    }

    fun addOffered(context: Context, store: ProjectStore, input: InputDevice) { offered?.let { open(context, store, it, input) } }

    fun open(context: Context, store: ProjectStore, uri: Uri, input: InputDevice) {
        val shown = ProjectState.Working("Opening the project…", "", 0f)
        run(NOT_OPENED, shown) {
            val here by lazy { parseEffectCatalog(Engine.scanEffects(File(context.getExternalFilesDir(null), "effects").absolutePath)).mapTo(HashSet()) { it.id } }
            val opener = ProjectOpener(store, SoundStore(context, store.root), KitStore(context))
            ProjectState.Opened(reading(context, uri) { from -> opener.open(from, input, { it in here }, { stopping }) { tell(shown, it) } })
        }
    }

    private fun <T> reading(context: Context, uri: Uri, work: (Feed) -> T): T {
        val from: InputStream = try { context.contentResolver.openInputStream(uri) } catch (e: Exception) { null } ?: throw IOException("Can't read that file. Save it to this phone first and open it from there")
        return from.buffered(1 shl 16).use { s -> work(Feed { b, at, n -> s.read(b, at, n) }) }
    }

    /** Not more often than anyone could see. */
    private fun tell(was: ProjectState.Working, done: Float) {
        val now = state as? ProjectState.Working ?: return
        if (done - now.done >= 0.01f || done < now.done) state = was.copy(done = done)
    }

    fun stop() { stopping = true }

    fun close() { if (state !is ProjectState.Working) { state = null; offered = null } }
}
