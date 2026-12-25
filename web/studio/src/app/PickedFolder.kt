// A folder of songs from the browser's own picker, for the app's SongRescue:
// songs from the Android app, another device or a backup.
package org.paw.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.paw.app.model.Doc
import org.paw.app.model.ProjectStore
import org.paw.app.model.SongRescue
import org.paw.app.ui.RescueState
import web.page
import web.waitFor

private class Picked(override val name: String, override val parent: Picked?, private val file: dynamic = null) : Doc {
    private val inside = ArrayList<Picked>()
    private var held: ByteArray? = null
    override val folder: Boolean get() = file == null
    override val bytes: Long get() = if (file == null) -1L else (file.size as Double).toLong()
    override val modified: Long get() = if (file == null) 0L else (file.time as Double).toLong()
    override val path: File? get() = null
    override fun list(): List<Doc> = inside
    override fun open(): InputStream = ByteArrayInputStream(held ?: throw IOException("Can't open $name"))
    override suspend fun fetch() { if (held == null) held = try { waitFor(file.read()).unsafeCast<ByteArray>() } catch (_: Throwable) { throw IOException("Can't read $name") } }
    override fun done() { if (!small) held = null }
    override fun setAside(child: Doc, folder: String) = false
    private val small get() = name.endsWith(".json") || name.endsWith(".bak")

    /** The song files, which are looked at before anything is copied. */
    suspend fun fetchSmall() { for (d in inside) if (d.folder) d.fetchSmall() else if (d.small) d.fetch() }

    companion object {
        /** From the names the browser gives, each with its whole way from the folder that was picked. */
        fun of(files: Array<dynamic>): Picked {
            val top = Picked((files[0].path as String).substringBefore('/'), null)
            val folders = HashMap<String, Picked>()
            fun folder(at: String): Picked = if (at.isEmpty()) top else folders.getOrPut(at) { val up = folder(at.substringBeforeLast('/', "")); Picked(at.substringAfterLast('/'), up).also { up.inside += it } }
            for (f in files) {
                val at = (f.path as String).substringAfter('/')
                val up = folder(at.substringBeforeLast('/', ""))
                up.inside += Picked(at.substringAfterLast('/'), up, f)
            }
            return top
        }
    }
}

/** Bringing songs in: goes on whatever is on the screen, one at a time. */
object RescueDesk {
    var state: RescueState? by mutableStateOf(null)
        private set

    fun pick(store: ProjectStore) {
        if (state is RescueState.Working) return
        page.pickFolder { files: Array<dynamic> ->
            state = RescueState.Working(0, 0, "")
            MainScope().launch {
                state = try {
                    val picked = Picked.of(files)
                    picked.fetchSmall()
                    RescueState.Done(SongRescue(store).bring(picked) { done, of, name -> state = RescueState.Working(done, of, name) })
                } catch (e: Exception) {
                    RescueState.Failed(e.message ?: "Can't read that folder")
                }
            }
        }
    }

    fun seen() { if (state !is RescueState.Working) state = null }
}
