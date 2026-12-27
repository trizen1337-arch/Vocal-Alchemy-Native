package org.paw.app.model

import android.content.ContentResolver
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

// Songs stay on the phone when the app is removed, but Android then treats
// them as someone else's: a freshly installed app sees the folders and can't
// open what is in them. Pointing at the folder once in the system's folder
// picker lets the app read it, and everything is copied so it is the app's own
// again. The files from before are only ever moved to one side, never deleted.
// Songs come over from the app's older self the same way (ProjectStore.inOldApp).

/** A file or folder as the system's folder picker hands it over. */
interface Doc {
    val name: String
    val folder: Boolean
    /** Its size, or less than 0 when the other side doesn't say. */
    val bytes: Long
    val modified: Long
    val parent: Doc?
    /** Where it is on this phone, when that can be known. */
    val path: File?
    fun list(): List<Doc>
    fun open(): InputStream
    /** Moves [child], somewhere inside this folder, into a folder called
     *  [folder] in it. False when that couldn't be done. */
    fun setAside(child: Doc, folder: String): Boolean
}

/** What bringing songs in came to. */
data class Rescued(
    val songs: List<String>,
    val failed: List<String> = emptyList(),
    /** Songs in the folder that the app has already. */
    val here: Int = 0,
    /** Saved racks, mastering references and SoundFonts that came along. */
    val extras: Int = 0,
    /** How much the files from before still take, now in [SongRescue.ASIDE]. */
    val asideBytes: Long = 0,
    /** The folder they were copied from, when that is another one than the app's own. */
    val from: String? = null,
)

class SongRescue(private val store: ProjectStore) {
    private val root = store.root

    /** Every song in [picked]: the folder itself, the folders in it, or, when
     *  someone picks one level too high, the folders in those. */
    private fun songsIn(picked: Doc): List<Doc> {
        if (isSong(picked)) return listOf(picked)
        val inside = picked.list().filter { it.folder && !it.name.startsWith(".") }
        return inside.filter(::isSong).ifEmpty { inside.flatMap { f -> f.list().filter { it.folder && isSong(it) } } }
    }

    private fun isSong(d: Doc) = d.folder && d.list().any { !it.folder && it.name in MANIFESTS }

    private fun weight(d: Doc): Long = files(d).sumOf { it.bytes.coerceAtLeast(0L) }

    private fun files(d: Doc): List<Doc> = d.list().flatMap { if (it.folder) files(it) else listOf(it) }

    /** In the app's own songs folder, left there by an earlier install. */
    private fun inPlace(d: Doc) = d.parent?.path?.absoluteFile == root.absoluteFile

    /** The app has this one: the same folder, or the same song under that name. */
    private fun here(d: Doc): Boolean {
        if (inPlace(d)) return store.opens(File(root, d.name))
        val mine = File(store.dirFor(d.name), "project.json")
        val theirs = d.list().firstOrNull { it.name == "project.json" } ?: return false
        return store.opens(mine.parentFile!!) && mine.exists() && theirs.bytes == mine.length() &&
            runCatching { theirs.open().use { it.readBytes() }.contentEquals(mine.readBytes()) }.getOrDefault(false)
    }

    /**
     * Copies every song in [picked] into the app's folder, with its saved racks,
     * mastering references and SoundFonts. Slow: keep it off the main thread.
     * Throws with a reason fit to read when nothing could be started.
     */
    fun bring(picked: Doc, onProgress: (done: Int, of: Int, name: String) -> Unit = { _, _, _ -> }): Rescued {
        val songs = songsIn(picked)
        val (mine, wanted) = songs.partition(::here)
        // What lies beside the songs: in the folder they were found in.
        val beside = (songs.firstOrNull()?.takeIf { it !== picked }?.parent ?: picked).takeIf { !isSong(it) }
        val loose = beside?.list().orEmpty()
        if (songs.isEmpty() && loose.none { it.name in LISTS || it.name == SOUNDS }) {
            throw IOException("No Deivox songs in that folder")
        }
        val need = wanted.sumOf(::weight)
        root.mkdirs()
        val room = root.usableSpace
        if (room in 1 until need + SPARE) {
            throw IOException("That needs ${size(need + SPARE)} free and the phone has ${size(room)}. Nothing was changed")
        }
        val back = mutableListOf<String>()
        val failed = mutableListOf<String>()
        var aside = 0L
        wanted.forEachIndexed { i, s ->
            onProgress(i, wanted.size, s.name)
            val bytes = weight(s)
            Log.i(TAG, "${i + 1} of ${wanted.size}: $bytes bytes")
            try {
                val (dir, moved) = copy(s, beside)
                back += dir.name
                if (moved) aside += bytes
            } catch (e: Exception) {
                Log.w(TAG, "${i + 1} of ${wanted.size} couldn't be copied: ${e.message}")
                failed += s.name
            }
        }
        var extras = 0
        for (d in loose) {
            val moved = try {
                when {
                    d.folder && d.name == SOUNDS -> d.list().filter { !it.folder && it.name.endsWith(".sf2") }
                        .sumOf { f -> sound(f, beside!!)?.also { extras++ } ?: 0L }
                    !d.folder && d.name in LISTS -> { val n = list(d, beside!!); extras += n.first; n.second }
                    else -> 0L
                }
            } catch (e: Exception) {
                0L  // what comes along is a bonus; the songs are what matters
            }
            aside += moved
        }
        onProgress(wanted.size, wanted.size, "")
        return Rescued(back, failed, mine.size, extras, aside, beside?.takeIf { it.path?.absoluteFile != root.absoluteFile }?.name)
    }

    /** One song, whole and checked before it counts, and only then under its
     *  name. Returns its folder and whether the one from before was moved. */
    private fun copy(song: Doc, beside: Doc?): Pair<File, Boolean> {
        // One that was left by an install that is gone can't be cleared away by this one, and nothing would ever get past it.
        val temp = generateSequence(1) { it + 1 }.map { File(root, if (it == 1) TEMP else "$TEMP $it") }.first { it.deleteRecursively(); !it.exists() }
        try {
            copyInto(song, temp)
            Log.i(TAG, "copied, reading it")
            if (store.load(temp) == null) throw IOException("The song file can't be read")
            // The old folder has this song's name. Out of its way first.
            val moved = beside != null && inPlace(song) && beside.setAside(song, ASIDE)
            if (moved) waitGone(File(root, song.name))
            var dir = store.dirFor(song.name)
            var n = 2
            while (dir.exists()) dir = store.dirFor("${song.name} ${n++}")
            Log.i(TAG, "putting it in place")
            if (!temp.renameTo(dir)) throw IOException("Can't put ${song.name} in place")
            Log.i(TAG, "in place")
            // The folder carries the name; the one inside follows it.
            if (dir.name != song.name) store.load(dir)?.let { s ->
                val at = File(dir, "project.json").lastModified()
                runCatching { store.save(dir, s.copy(name = dir.name)) }
                if (at > 0) File(dir, "project.json").setLastModified(at)
            }
            return dir to moved
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun copyInto(from: Doc, to: File) {
        if (!to.isDirectory && !to.mkdirs()) throw IOException("Can't make a folder")
        for (d in from.list()) {
            if (d.name == "." || d.name == ".." || '/' in d.name) continue
            if (d.folder) copyInto(d, File(to, d.name)) else if (!d.name.endsWith(".tmp")) copyFile(d, File(to, d.name))
        }
    }

    private fun copyFile(from: Doc, to: File) {
        var n = 0L
        from.open().use { a -> to.outputStream().use { b -> n = a.copyTo(b, 1 shl 16); b.fd.sync() } }
        if ((from.bytes >= 0 && n != from.bytes) || to.length() != n) throw IOException("${from.name} didn't copy whole")
        if (from.modified > 0) to.setLastModified(from.modified)
    }

    /** A SoundFont the app doesn't have yet. Returns the bytes moved aside, or
     *  null when there was nothing to do. */
    private fun sound(f: Doc, beside: Doc): Long? {
        val to = File(File(root, SOUNDS).apply { mkdirs() }, f.name)
        if (readable(to)) return null
        val part = File(to.parentFile, "bringing.part")
        try {
            copyFile(f, part)
            val moved = f.path?.absoluteFile == to.absoluteFile && beside.setAside(f, ASIDE)
            if (moved) waitGone(to)
            Files.move(part.toPath(), to.toPath(), REPLACE_EXISTING)
            return if (moved) f.bytes else 0L
        } finally {
            part.delete()
        }
    }

    /** Saved racks or mastering references, added to the app's own. Returns how
     *  many were new and the bytes moved aside. */
    private fun list(f: Doc, beside: Doc): Pair<Int, Long> {
        val text = f.open().use { it.readBytes().toString(Charsets.UTF_8) }
        val mine = File(root, f.name)
        if (inPlace(f) && readable(mine)) return 0 to 0L
        fun outOfTheWay() = (inPlace(f) && beside.setAside(f, ASIDE)).also { if (it) waitGone(mine) }
        val moved: Boolean
        val fresh: Int
        if (f.name == RACKS) {
            val all = racksFromJson(text)
            val own = if (readable(mine)) store.loadRacks() ?: return 0 to 0L else emptyList()
            val new = all.filter { r -> own.none { it.name == r.name } }
            moved = outOfTheWay()
            if (new.isNotEmpty()) store.saveRacks(own + new)
            fresh = new.size
        } else {
            val all = referencesFromJson(text)
            val own = if (readable(mine)) store.loadReferences() ?: return 0 to 0L else emptyList()
            val new = all.filter { r -> own.none { it.name == r.name } }
            moved = outOfTheWay()
            if (new.isNotEmpty()) store.saveReferences(own + new)
            fresh = new.size
        }
        return fresh to if (moved) f.bytes else 0L
    }

    /** Moved by another app, so it can take a moment to be gone from here. */
    private fun waitGone(f: File) {
        var tries = 0
        while (f.exists() && tries++ < 20) Thread.sleep(50)
    }

    private fun readable(f: File) = store.reads(f)

    companion object {
        /** Where the files from before go, inside the songs folder. */
        const val ASIDE = "Old copies"
        private const val TEMP = ".bringing back"
        private const val TAG = "SongRescue"
        private const val SOUNDS = "sounds"
        private const val RACKS = "vocal-racks.json"
        private val LISTS = setOf(RACKS, "references.json")
        private val MANIFESTS = setOf("project.json", "project.json.bak")
        private const val SPARE = 64L shl 20

        /** "340 MB", "1.2 GB". */
        fun size(bytes: Long): String =
            if (bytes >= 1_000_000_000L) "%.1f GB".format(bytes / 1e9) else "${(bytes / 1_000_000L).coerceAtLeast(1)} MB"
    }
}

/** A folder from the system's picker, read through the grant that came with it. */
class PickedDoc private constructor(
    private val resolver: ContentResolver,
    private val tree: Uri,
    private val id: String,
    override val name: String,
    override val folder: Boolean,
    override val bytes: Long,
    override val modified: Long,
    override val parent: PickedDoc?,
) : Doc {
    private val uri: Uri get() = DocumentsContract.buildDocumentUriUsingTree(tree, id)
    private var children: List<PickedDoc>? = null

    @Suppress("DEPRECATION")
    override val path: File? =
        if (tree.authority == STORAGE && id.startsWith("primary:")) File(Environment.getExternalStorageDirectory(), id.substringAfter(':')) else null

    override fun list(): List<Doc> = children ?: read(resolver, tree, DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), this)
        .also { children = it }

    override fun open(): InputStream = resolver.openInputStream(uri) ?: throw IOException("Can't open $name")

    override fun setAside(child: Doc, folder: String): Boolean = runCatching {
        child as PickedDoc
        // A folder that has something of this name already is left alone.
        var into: Uri? = null
        var n = 1
        while (into == null) {
            val want = if (n == 1) folder else "$folder $n"
            n++
            val there = list().firstOrNull { it.name == want } as PickedDoc?
            if (there != null && (!there.folder || there.list().any { it.name == child.name })) continue
            into = there?.uri ?: DocumentsContract.createDocument(resolver, uri, Document.MIME_TYPE_DIR, want) ?: return false
        }
        val done = DocumentsContract.moveDocument(resolver, child.uri, child.parent!!.uri, into) != null
        children = null
        done
    }.getOrDefault(false)

    companion object {
        private const val STORAGE = "com.android.externalstorage.documents"
        private val COLUMNS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
        )

        private fun read(resolver: ContentResolver, tree: Uri, from: Uri, parent: PickedDoc?): List<PickedDoc> =
            resolver.query(from, COLUMNS, null, null, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) add(
                        PickedDoc(
                            resolver, tree, c.getString(0), c.getString(1) ?: "", c.getString(2) == Document.MIME_TYPE_DIR,
                            if (c.isNull(3)) -1L else c.getLong(3), if (c.isNull(4)) 0L else c.getLong(4), parent,
                        ),
                    )
                }
            } ?: emptyList()

        /** What the picker returned. Throws when it can't be read. */
        fun of(resolver: ContentResolver, tree: Uri): PickedDoc =
            read(resolver, tree, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), null)
                .firstOrNull() ?: throw IOException("Can't open that folder")

        /** Opens the picker on the songs folder itself. */
        fun startAt(folderName: String): Uri = DocumentsContract.buildDocumentUri(STORAGE, "primary:Documents/$folderName")
    }
}
