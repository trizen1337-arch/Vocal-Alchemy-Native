// The little of the app around its model that a desktop needs, in place of the
// parts that ask Android for folders and settings.
package org.paw.app.model
import java.io.File
import java.io.InputStream
import org.json.JSONObject

const val STARTER_FONT = "starter-1"
data class SoundFont(val id: String, val name: String, val file: File, val builtIn: Boolean = false)
class SoundStore(private val font: File) {
    fun file(id: String): File? = font.takeIf { id == STARTER_FONT }
    fun fonts() = listOf(SoundFont(STARTER_FONT, "Starter sounds", font, builtIn = true))
    fun import(from: InputStream, name: String): SoundFont = error("Not here")
}
object SongRescue { fun size(bytes: Long) = "$bytes bytes" }
class ProjectStore(val root: File) {
    class Entry(val name: String, val dir: File)
    fun load(dir: File): Song? = File(dir, "project.json").takeIf { it.isFile }?.let { songFromJson(JSONObject(it.readText())) }
    fun save(dir: File, song: Song): Boolean { dir.mkdirs(); File(dir, "project.json").writeText(song.toJson().toString()); return true }
    fun list(): List<Entry> = root.listFiles { f -> File(f, "project.json").isFile }.orEmpty().map { Entry(it.name, it) }
    fun dirFor(name: String) = File(root, name)
    val usualBoost = 16f
    fun moved(from: File, to: File) {}
}
