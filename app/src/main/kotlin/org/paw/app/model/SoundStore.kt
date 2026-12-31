package org.paw.app.model

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import org.json.JSONArray
import org.paw.app.Engine

const val STARTER_FONT = "starter-1"
const val BEATBOX_FONT = "beatbox-keys-1"

/** One patch of a font. */
data class Patch(val bank: Int, val program: Int, val name: String)

/** A font that can be played. */
data class SoundFont(val id: String, val name: String, val file: File, val builtIn: Boolean = false)

/**
 * The SoundFonts on this phone: the starter sounds that come with the app, and
 * the musician's own, copied into a folder beside the songs. A copy is named
 * "<name>__<id>.sf2", the id being a hash of what is in it. All of this reads
 * and writes files: keep it off the main thread.
 */
class SoundStore(private val context: Context, root: File) {
    private val dir = File(root, "sounds")
    private val starter = File(context.filesDir, "$STARTER_FONT.sf2")
    private val beatbox = File(context.filesDir, "$BEATBOX_FONT.sf2")
    private val patches = java.util.concurrent.ConcurrentHashMap<String, List<Patch>>()

    fun fonts(): List<SoundFont> = listOf(SoundFont(STARTER_FONT, "Starter sounds", starter, builtIn = true), SoundFont(BEATBOX_FONT, "Vocal beatbox (CC BY 4.0)", beatbox, builtIn = true)) + own()

    private fun own(): List<SoundFont> = (dir.listFiles { f -> f.isFile && f.name.endsWith(".sf2") } ?: emptyArray())
        .mapNotNull { f ->
            val base = f.name.removeSuffix(".sf2")
            val cut = base.lastIndexOf("__")
            if (cut <= 0) null else SoundFont(base.substring(cut + 2), base.substring(0, cut), f)
        }.sortedBy { it.name.lowercase() }

    /** The file of [id], or null when this phone doesn't have it. */
    fun file(id: String): File? {
        if (id == STARTER_FONT) return assetFile("starter.sf2", starter)
        if (id == BEATBOX_FONT) return assetFile("$BEATBOX_FONT.sf2", beatbox)
        return own().firstOrNull { it.id == id }?.file
    }

    @Synchronized
    private fun assetFile(asset: String, target: File): File {
        // For an asset this is all of it.
        val size = context.assets.open(asset).use { it.available().toLong() }
        if (target.length() != size) {
            val part = File(target.path + ".part")
            context.assets.open(asset).use { from -> part.outputStream().use { from.copyTo(it) } }
            if (!part.renameTo(target)) throw IOException("No room for the instrument sounds")
        }
        return target
    }

    /** The patches of a font, by bank and number. Throws with a reason fit to
     *  read when it can't be opened. */
    fun patches(id: String): List<Patch> = patches[id] ?: run {
        val file = file(id) ?: throw IOException("That SoundFont isn't on this phone")
        read(file).also { patches[id] = it }
    }

    private fun read(file: File): List<Patch> {
        val json = Engine.soundPatches(file.absolutePath)
        if (json.startsWith("!")) throw IOException(json.substring(1))
        val a = JSONArray(json)
        return (0 until a.length()).map { i -> a.getJSONArray(i).let { Patch(it.getInt(0), it.getInt(1), it.getString(2).trim().ifEmpty { "Patch ${it.getInt(1) + 1}" }) } }
            .sortedWith(compareBy({ it.bank }, { it.program }))
    }

    /** Copies in the SoundFont behind [uri] and returns it. One that is there
     *  already is returned as it is. Nothing is left behind on failure. */
    fun import(uri: Uri): SoundFont {
        val shown = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: "SoundFont"
        val from = context.contentResolver.openInputStream(uri) ?: throw IOException("Can't open that file")
        return from.use { import(it, shown) }
    }

    fun import(from: java.io.InputStream, shownName: String): SoundFont {
        if (shownName.endsWith(".sf3", ignoreCase = true)) throw IOException("SF3 is the packed kind. Look for the same sound as an SF2")
        dir.mkdirs()
        val part = File.createTempFile("import", ".part", dir)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            part.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = from.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
            val id = md.digest().take(6).joinToString("") { "%02x".format(it) }
            own().firstOrNull { it.id == id }?.let { return it }
            val found = read(part)
            val name = shownName.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N} ._-]"), " ").filterNot { it.isSurrogate() }.replace("__", "_").trim().take(60).ifEmpty { "SoundFont" }
            val file = File(dir, "${name}__$id.sf2")
            if (!part.renameTo(file)) throw IOException("Storage is full or failing")
            patches[id] = found
            return SoundFont(id, name, file)
        } finally {
            part.delete()
        }
    }

    fun delete(id: String): Boolean {
        patches.remove(id)
        return own().firstOrNull { it.id == id }?.file?.delete() == true
    }
}
