package org.paw.app.model

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject

// One folder per song: project.json beside audio/ (immutable takes) and
// mixdowns/ (exports). The manifest is tiny and saved on every edit, so there
// is no explicit save. Writes go through a temp file so a crash mid-write
// can't corrupt the last good manifest, and takes are never touched here.
//
// Songs live in Documents/Deivox, where the Files app and a computer over USB
// can find them. Older installs kept them in the app's private folder;
// migrate() brings those over.
/** Why a song can't be used for something, in words for whoever wanted to. */
class SongTrouble(message: String) : IOException(message)

class ProjectStore(
    context: Context,
    val root: File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), folderName(context),
    ),
) {
    private val legacyRoot: File = File(context.getExternalFilesDir(null), "projects")
    private val prefs = org.paw.app.AppPrefs.of(context)

    data class Entry(val name: String, val dir: File, val lastModified: Long, val favorite: Boolean = false)

    /** What the song list shows of a song without opening it: each track's
     *  clips as (start, end) frames, the length and the tempo. */
    data class Summary(
        val clips: List<List<Pair<Long, Long>>>,
        val patternTracks: Set<Int>,
        val lengthFrames: Long,
        val sampleRate: Int,
        val tempoBpm: Float,
    )

    /** Reads the manifest; null when it cannot be read. Call off the UI thread. */
    fun summary(dir: File): Summary? = load(dir)?.let { song ->
        Summary(
            clips = song.tracks.map { t -> t.clips.map { it.start to it.end } },
            patternTracks = song.tracks.indices.filterTo(mutableSetOf()) { song.tracks[it].kind != TRACK_AUDIO },
            lengthFrames = song.endFrame,
            sampleRate = song.sampleRate,
            tempoBpm = song.tempoBpm,
        )
    }

    private fun songDirs(parent: File): Array<File> =
        // A song whose main manifest is mid-rotation (or torn) still lists via
        // its .bak; load() recovers from the same file.
        // One that starts with a dot is still being unpacked or copied in.
        parent.listFiles { f ->
            f.isDirectory && !f.name.startsWith(".") &&
                (File(f, "project.json").exists() || File(f, "project.json.bak").exists())
        } ?: emptyArray()

    /** Files this app has opened before stay its own. */
    private val opened: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Whether the app may read [f]. After the app has been removed and put
     *  back, files from before are still there and Android won't open them. */
    fun reads(f: File): Boolean = f.path in opened && f.exists() ||
        runCatching { java.io.FileInputStream(f).close() }.isSuccess.also { if (it) opened += f.path }

    /** Whether the song in [dir] is this install's to open. */
    fun opens(dir: File): Boolean = reads(File(dir, "project.json")) || reads(File(dir, "project.json.bak"))

    /**
     * Songs an earlier install left in the songs folder, which this one can
     * see and can't open; [SongRescue] brings them back. A folder that only
     * holds the recordings of a deleted song isn't one: its audio is ours.
     */
    fun leftBehind(): List<String> = (root.listFiles { f -> f.isDirectory } ?: emptyArray())
        .filter { d ->
            !opens(d) && (File(d, "project.json").exists() || File(d, "project.json.bak").exists())
        }
        .map { it.name }.sorted()

    /**
     * Songs in the folder of the app from before it was com.deivox. That one is
     * another app to Android, still there or not, so its songs can be seen and
     * not opened. [SongRescue] copies them, and they stay there as well. One
     * that has come over already isn't named again.
     */
    fun inOldApp(): List<String> {
        val old = File(root.parentFile ?: return emptyList(), OLD_FOLDER)
        if (old.absoluteFile == root.absoluteFile) return emptyList()
        return songDirs(old).map { it.name }.filter { it != SongRescue.ASIDE && !File(root, it).exists() }.sorted()
    }

    fun list(): List<Entry> {
        // A song that failed to migrate is still listed from where it is.
        val dirs = songDirs(root).filter(::opens) + songDirs(legacyRoot)
        return dirs
            .map {
                val main = File(it, "project.json")
                val stamp =
                    if (main.exists()) main.lastModified()
                    else File(it, "project.json.bak").lastModified()
                Entry(it.name, it, stamp, File(it, ".favorite").exists())
            }
            .sortedByDescending { it.lastModified }
    }

    // Removed folders are invisible to songDirs. Never evict a recording on a timer.
    fun removed(): List<Entry> = listOf(root, legacyRoot).distinct().flatMap { base ->
        File(base, ".deivox-removed").listFiles().orEmpty().flatMap { bin ->
            if (bin.name.toLongOrNull() == null) emptyList()
            else songDirs(bin).map { Entry(it.name, it, bin.name.toLong()) }
        }
    }.sortedByDescending { it.lastModified }

    fun libraryAction(entry: Entry, action: LibraryAction) {
        val dir = entry.dir
        val base = dir.parentFile ?: throw SongTrouble("Missing project folder")
        if (action == LibraryAction.Restore || action == LibraryAction.Erase) {
            require(removed().any { it.dir == dir })
            val target = File(base.parentFile?.parentFile, entry.name)
            if (action == LibraryAction.Restore) {
                if (target.exists()) throw SongTrouble("Rename the active project with this name first")
                if (!dir.renameTo(target)) throw SongTrouble("Could not restore this project")
            } else if (!dir.deleteRecursively()) throw SongTrouble("Could not remove every file")
            base.delete()
            return
        }
        require((base == root || base == legacyRoot) && opens(dir))
        when (action) {
            LibraryAction.Favorite -> {
                val marker = File(dir, ".favorite")
                if (!(if (entry.favorite) marker.delete() else marker.createNewFile()))
                    throw SongTrouble("Could not change favorite")
            }
            LibraryAction.Remove -> {
                val bin = File(File(base, ".deivox-removed"), System.currentTimeMillis().toString())
                if (!bin.mkdirs()) throw SongTrouble("Could not create recovery folder")
                slotFor(dir).let { slot -> synchronized(slot) {
                    slot.last = nextSave()
                    if (!dir.renameTo(File(bin, dir.name))) {
                        bin.delete()
                        throw SongTrouble("Could not move project to Recently deleted")
                    }
                } }
            }
            LibraryAction.Duplicate -> {
                val original = load(dir) ?: throw SongTrouble("Cannot read project")
                val copy = original.copy(uid = "", name = entry.name.take(52) + " copy").withUids()
                val temp = File(root, ".copy-" + nextSave())
                ensureRoot()
                if (!temp.mkdir()) throw SongTrouble("Cannot create copy")
                try {
                    val audio = File(dir, "audio").canonicalFile
                    audioDir(temp)
                    for (take in copy.takesUsed().distinct()) {
                        val source = File(dir, take)
                        if (!TAKE_PATH.matches(take) || source.canonicalFile.parentFile != audio || !source.isFile)
                            throw SongTrouble("Missing recording. Original unchanged.")
                        val dest = source.copyTo(File(temp, take))
                        if (dest.length() != source.length()) throw SongTrouble("Recording copy failed")
                    }
                    var name = copy.name
                    var n = 2
                    while (dirFor(name).exists()) name = "${copy.name} ${n++}"
                    if (!save(temp, copy.copy(name = name)) || !temp.renameTo(dirFor(name)))
                        throw SongTrouble("Could not save copy")
                } finally { if (temp.exists()) temp.deleteRecursively() }
            }
            else -> error("Unknown project action")
        }
    }

    enum class LibraryAction { Favorite, Duplicate, Remove, Restore, Erase }

    fun dirFor(name: String): File = File(root, sanitize(name))

    // Takes are WAVs in a shared folder; without this every music player on
    // the phone would list them.
    private fun ensureRoot() {
        root.mkdirs()
        File(root, ".nomedia").let { if (!it.exists()) runCatching { it.createNewFile() } }
    }

    /** Make an independent collaboration folder, leaving the original and spare takes private. */
    internal fun copyForCollab(source: File, title: String): File {
        val song = load(source) ?: throw SongTrouble("This song can't be opened")
        if (SharedLink.of(source) != null) throw SongTrouble("This song is made together already")
        if (song.endFrame <= 0) throw SongTrouble("There is nothing in this song yet")
        val copy = song.forEverybody(title).copy(uid = "")
        val takes = copy.takesUsed()
        val audio = File(source, "audio")
        for (take in takes) {
            val file = File(source, take)
            if (!TAKE_PATH.matches(take) || file.canonicalFile.parentFile != audio.canonicalFile || !file.isFile)
                throw SongTrouble("A recording of this song isn't on this device any more, so it can't be shared")
        }
        val dir = createFrom(copy)
        try {
            if (!opens(dir)) throw SongTrouble("There is no room for a copy of this song")
            for (take in takes) File(source, take).copyTo(File(dir, take))
            return dir
        } catch (e: IOException) {
            dir.deleteRecursively()
            throw e
        }
    }

    fun audioDir(dir: File): File = File(dir, "audio").apply { mkdirs() }

    fun mixdownDir(dir: File): File = File(dir, "mixdowns").apply { mkdirs() }

    fun exists(name: String): Boolean =
        File(dirFor(name), "project.json").exists() ||
            File(dirFor(name), "project.json.bak").exists()

    /**
     * A new song with two tracks on [input], the input that is actually
     * available right now: an interface gets one track per channel, the phone
     * mic both tracks. Opened later with something else plugged in, the tracks
     * follow that ([inputFrom]).
     */
    fun create(name: String, input: InputDevice): Song {
        ensureRoot()
        val dir = dirFor(name)
        audioDir(dir)
        val second = if (input.isUsb) INPUT_CH2 else INPUT_CH1
        val song = Song(
            name = name,
            tracks = listOf(
                Track(id = 1, name = "Track 1", inputDevice = input, inputMode = INPUT_CH1),
                Track(id = 2, name = "Track 2", inputDevice = input, inputMode = second),
            ),
            nextTrackId = 3,
        )
        save(dir, song)
        return song
    }

    /**
     * A new song named for the moment it was started ("Idea 1 Nov, 14.05",
     * with " 2", " 3" appended when that is taken) holding one audio track on
     * [input], or on the phone mic when there is none. The track starts armed
     * only when [armed] is true, so the song can record straight away.
     */
    fun createIdea(input: InputDevice?, armed: Boolean): Song {
        val base = "Idea " + java.text.SimpleDateFormat("d MMM, HH.mm", java.util.Locale.getDefault())
            .format(java.util.Date())
        var name = base
        var n = 2
        while (dirFor(name).exists()) name = "$base ${n++}"
        ensureRoot()
        val dir = dirFor(name)
        audioDir(dir)
        val song = Song(
            name = name,
            tracks = listOf(
                Track(
                    id = 1, name = "Track 1", inputDevice = input ?: InputDevice.Mic,
                    inputMode = INPUT_CH1, armed = armed,
                ),
            ),
            nextTrackId = 2,
        ).withUids()
        save(dir, song)
        return song
    }

    /** A one-tap vocal project: named lanes, original editable factory FX and
     *  no imported audio. Default monitoring is off to avoid speaker feedback. */
    fun createVocalSession(input: InputDevice, title: String? = null): Song {
        // [title] can come from someone else's beat, so only what a folder takes stays.
        val named = title?.replace(Regex("[^\\p{L}\\p{N} _-]"), "")?.trim()?.take(40)?.ifEmpty { null }
        val base = (named ?: "Vocal Session") + " " + java.text.SimpleDateFormat("d MMM, HH.mm", java.util.Locale.getDefault())
            .format(java.util.Date())
        var name = base
        var n = 2
        while (dirFor(name).exists()) name = "$base ${n++}"
        ensureRoot()
        val dir = dirFor(name)
        audioDir(dir)
        val song = vocalSession(name, input).withUids()
        save(dir, song)
        return song
    }

    /** [song] as a new one on the list, under its name or that with a number. */
    fun createFrom(song: Song): File {
        val base = song.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(60).ifEmpty { "Song" }
        var name = base
        var n = 2
        while (dirFor(name).exists()) name = "$base, ${n++}"
        ensureRoot()
        val dir = dirFor(name)
        audioDir(dir)
        save(dir, song.copy(name = name).withUids())
        return dir
    }

    /** Renames the song and its folder. False if the name is taken or invalid. */
    fun rename(dir: File, newName: String): Boolean {
        val song = load(dir) ?: return false
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        val newDir = dirFor(trimmed)
        if (newDir.absolutePath == dir.absolutePath) {
            return runCatching { save(dir, song.copy(name = trimmed)) }.isSuccess
        }
        if (newDir.exists() || !dir.renameTo(newDir)) return false
        // The folder carries the name; the one inside catches up on the next save.
        runCatching { save(newDir, song.copy(name = trimmed)) }
        return true
    }

    /** Deletes a song. keepTakes removes only the manifest; the folder stays
     *  on disk with its recorded audio, it just stops being a song. */
    fun delete(dir: File, keepTakes: Boolean) {
        // A save of this song still waiting for the disk must not bring it back.
        slotFor(dir).let { synchronized(it) { it.last = nextSave() } }
        if (keepTakes) {
            File(dir, "project.json.tmp").delete()
            File(dir, "project.json.bak").delete()
            File(dir, "project.json").delete()
        } else {
            dir.deleteRecursively()
        }
    }

    fun load(dir: File): Song? =
        readSong(File(dir, "project.json")) ?: readSong(File(dir, "project.json.bak"))

    private fun readSong(f: File): Song? = try {
        val legacy = Song(
            name = "",
            clickEnabled = prefs.legacyClickEnabled,
            countInBars = prefs.legacyCountInBars,
            micBoostDb = prefs.legacyMicBoostDb,
        )
        songFromJson(JSONObject(f.readText()), legacy)
    } catch (e: Exception) {
        null
    }

    /** How much a phone mic is boosted in a song that doesn't say. */
    val usualBoost: Float get() = prefs.legacyMicBoostDb

    /** The song saved in [from] is in [to] from now on; the next one saved in [from] is another. */
    fun moved(from: File, to: File) { slots.remove(from.absolutePath); opened += File(to, "project.json").path }

    /** The songs, by folder name, that play the SoundFont [id]. */
    fun playing(id: String): List<String> =
        list().filter { e -> load(e.dir)?.tracks?.any { it.sound?.font == id } == true }.map { it.name }

    /** The main manifest is gone or torn and [load] would open the backup. */
    fun opensFromBackup(dir: File): Boolean = readSong(File(dir, "project.json")) == null

    /**
     * Writes the manifest, keeping the last good one as the backup. Throws when
     * it could not, with the song on disk still what it was.
     *
     * [seq] orders saves of one song: they come from more than one thread, and
     * an older one that was still waiting for the disk must not land on top of
     * a newer one. Take it with [nextSave] at the moment of the edit. Returns
     * false for a save that was overtaken.
     */
    fun save(dir: File, song: Song, seq: Long = nextSave()): Boolean {
        val slot = slotFor(dir)
        synchronized(slot) {
            if (seq < slot.last) return false
            dir.mkdirs()
            val tmp = File(dir, "project.json.$seq.tmp")
            val real = File(dir, "project.json")
            val bak = File(dir, "project.json.bak")
            try {
                FileOutputStream(tmp).use { out ->
                    out.write(song.toJson().toString(2).toByteArray())
                    // The rename below makes this file current; its bytes must be on
                    // disk first or a power loss can leave a well-named empty manifest.
                    out.fd.sync()
                }
                // Read back as a song before it counts as one, so a full or
                // failing disk is found out now and not on the next opening.
                val back = readSong(tmp)
                if (back == null || back.tracks.size != song.tracks.size ||
                    back.tracks.sumOf { it.clips.size } != song.tracks.sumOf { it.clips.size }
                ) throw IOException("The song didn't read back after saving")
                // Only a manifest that opens may become the backup: one that is
                // torn, or whole but not a song, would push out the last good one.
                if (readSong(real) != null) Files.move(real.toPath(), bak.toPath(), REPLACE_EXISTING)
                try {
                    Files.move(tmp.toPath(), real.toPath(), REPLACE_EXISTING)
                } catch (e: IOException) {
                    if (!real.exists() && bak.exists()) bak.copyTo(real)
                    throw e
                }
            } finally {
                tmp.delete()
            }
            slot.last = seq
            return true
        }
    }

    // ---- saved racks ----
    // One file beside the songs, so it survives like they do and can be copied
    // to another phone with them.

    private val racksFile = File(root, "vocal-racks.json")

    /** Null when there is a file that can't be read; nothing is changed. */
    fun loadRacks(): List<Rack>? {
        if (!racksFile.exists()) return emptyList()
        return runCatching { racksFromJson(racksFile.readText()) }.getOrNull()
    }

    fun saveRacks(racks: List<Rack>) {
        ensureRoot()
        // One that can't be read may hold racks someone can still rescue.
        if (loadRacks() == null) racksFile.renameTo(File(root, "vocal-racks unreadable ${System.currentTimeMillis()}.json"))
        val tmp = File(root, "vocal-racks.json.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(racksToJson(racks).toByteArray())
                out.fd.sync()
            }
            if (racksFromJson(tmp.readText()).size != racks.size) throw IOException("the file didn't read back")
            Files.move(tmp.toPath(), racksFile.toPath(), REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    // ---- songs to master like ----

    private val referencesFile = File(root, "references.json")

    /** Null when there is a file that can't be read; nothing is changed. */
    fun loadReferences(): List<MasterReference>? {
        if (!referencesFile.exists()) return emptyList()
        return runCatching { referencesFromJson(referencesFile.readText()) }.getOrNull()
    }

    fun saveReferences(all: List<MasterReference>) {
        ensureRoot()
        val tmp = File(root, "references.json.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(referencesToJson(all).toByteArray())
                out.fd.sync()
            }
            if (referencesFromJson(tmp.readText()).size != all.size) throw IOException("the file didn't read back")
            Files.move(tmp.toPath(), referencesFile.toPath(), REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }

    // ---- deleted recordings ----
    // A deleted take moves to the song's trash first. Undo can still reach the
    // clips that used it, so it has to be possible to bring the audio back.

    private fun trashDir(dir: File) = File(dir, "trash")

    /** Moves [take] (a file in the audio folder) to the trash. */
    fun trashTake(dir: File, take: File): Boolean {
        val trash = trashDir(dir).apply { mkdirs() }
        val to = File(trash, take.name)
        if (to.exists() || !take.renameTo(to)) return false
        to.setLastModified(System.currentTimeMillis())  // when it was deleted
        return true
    }

    /** Puts "audio/x.wav" back if it is in the trash. */
    fun restoreTake(dir: File, rel: String): Boolean {
        val name = rel.substringAfterLast('/')
        val from = File(trashDir(dir), name)
        val to = File(audioDir(dir), name)
        return from.exists() && !to.exists() && from.renameTo(to)
    }

    fun trashed(dir: File): List<File> =
        trashDir(dir).listFiles { f -> f.isFile && f.name.endsWith(".wav") }?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    /** Deletes for good what has been in the trash longer than [maxAgeMs]. */
    fun purgeTrash(dir: File, maxAgeMs: Long = TRASH_KEEP_MS) {
        val before = System.currentTimeMillis() - maxAgeMs
        for (f in trashed(dir)) if (f.lastModified() <= before) f.delete()
    }

    companion object {
        /** Seven days. */
        const val TRASH_KEEP_MS = 7L * 24 * 60 * 60 * 1000

        private class Slot { var last = 0L }

        private val slots = ConcurrentHashMap<String, Slot>()
        private val saves = AtomicLong(0)

        private fun slotFor(dir: File) = slots.getOrPut(dir.absolutePath) { Slot() }

        /** The place in line of an edit made now; see [save]. */
        fun nextSave(): Long = saves.incrementAndGet()

        /** The songs folder of the app from before it was com.deivox. */
        const val OLD_FOLDER = "VocalAlchemyAlpha"

        /** Preview builds install beside the real one and keep to a folder of
         *  their own, so neither can touch the other's songs. The website runs
         *  this too, and people's songs there are where they always were. */
        fun folderName(context: Context): String = when (context.packageName) {
            "com.deivox" -> "Deivox"
            "com.deivox.preview" -> "DeivoxPreview"
            "com.deivox.studio.preview" -> "DeivoxStudioPreview"
            "com.deivox.founder" -> "DeivoxTest"
            else -> OLD_FOLDER
        }
    }

    /**
     * Moves songs out of the old private folder into [root]. Each song is
     * copied whole and every file's size checked before the old copy is
     * removed, so a failure part way leaves the original untouched (and
     * still listed). Returns how many songs failed to move.
     */
    fun migrate(): Int {
        val old = songDirs(legacyRoot)
        if (old.isEmpty()) return 0
        ensureRoot()
        var failed = 0
        for (src in old) {
            var dst = File(root, src.name)
            var n = 2
            while (dst.exists()) dst = File(root, "${src.name} ${n++}")
            val ok = try {
                src.copyRecursively(dst, overwrite = false)
                src.walkTopDown().filter { it.isFile }.all { f ->
                    File(dst, f.relativeTo(src).path).length() == f.length()
                }
            } catch (e: Exception) {
                false
            }
            if (ok) {
                src.deleteRecursively()
            } else {
                dst.deleteRecursively()
                failed++
            }
        }
        return failed
    }

    // Commas and dots are kept so an idea's folder reads like its name; a
    // leading dot would hide the folder and a trailing one upsets Windows.
    private fun sanitize(name: String): String =
        name.trim().replace(Regex("[^A-Za-z0-9 _.,-]"), "_")
            .replace(Regex("^\\.|\\.$"), "_")
            .ifBlank { "Song" }
}
