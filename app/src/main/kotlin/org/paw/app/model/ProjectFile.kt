package org.paw.app.model

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

// A song as one file, to go on with somewhere else: on another phone, on the
// website, by someone else, with or without an account. docs/project-file.md
// has the format for whoever reads it with something else.
//
// It is a zip whose files are stored as they are, one after the other, so it
// can be written and read in one go without holding any of it in memory:
//
//   manifest.json          what is inside, each file with its size and SHA-256
//   project.json           the song as the app saves it, less what belongs to
//                          the device it was made on
//   audio/<name>.wav       the recordings, never changed
//   sounds/<sha256>.sf2    SoundFonts of the musician's own
//
// Drum kits and the starter sounds come with every Deivox and are only named.
//
// Nothing of a file that comes in is trusted. It is unpacked to one side, every
// file checked against the manifest and the song against what the studio can
// play, and only then becomes a song, beside the others and never over one.

const val PROJECT_ENDING = "deivox"

private const val FORMAT = "deivox-project"
/** What this app writes, and the newest it can read. A file says itself how
 *  new an app has to be to open it, so a small addition doesn't lock out all
 *  that came before. */
private const val VERSION = 3

/** A Deivox from before 3 opens no song with a clip above this, whoever turned it up. */
private const val OLD_CLIP_GAIN = 64f

/** What opening this song takes: 1 since the first, 2 for buses, sends and curves, 3 for very loud clips. */
internal fun Song.needs(): Int = when {
    tracks.any { t -> t.clips.any { it.gain > OLD_CLIP_GAIN } } || takeGains.values.any { it > OLD_CLIP_GAIN } -> 3
    tracks.any { it.hasMixRouting } -> 2
    else -> 1
}

private const val MANIFEST = "manifest.json"
private const val SONG = "project.json"
private const val MAX_BYTES = 4_000_000_000L  // a plain zip ends at 4 GB
private const val MAX_FILES = 5_000
private const val MAX_MANIFEST = 2 shl 20
private const val MAX_SONG = 8L shl 20
private const val PIECE = 1 shl 18
private const val SPARE = 64L shl 20

internal val TAKE_PATH = Regex("audio/[^./\\\\:*?\"<>|\\u0000-\\u001f][^/\\\\:*?\"<>|\\u0000-\\u001f]{0,180}\\.wav")
private val FONT_PATH = Regex("sounds/[0-9a-f]{64}\\.sf2")
private val KIT_PATH = Regex("kit/[a-z0-9-]{1,40}/\\d\\d\\.wav")
private val HASH = Regex("[0-9a-f]{64}")

private const val NOT_ONE = "That isn't a Deivox project file"
private const val CUT = "The file is incomplete. Have it sent again"

/** What a project file says is in it, before any of it is unpacked. */
data class ProjectCard(
    val name: String,
    val tracks: Int,
    val seconds: Double,
    val bpm: Float,
    /** Unpacked. */
    val bytes: Long,
)

/** What a song would take along, for the question before it is packed. */
data class ProjectContents(
    val song: Song,
    val takes: List<File>,
    /** Recordings in the folder that the song doesn't use. */
    val spare: List<File>,
    val fonts: List<SoundFont>,
    /** Used by the song and not there, or not something that plays. */
    val lost: List<String>,
) {
    /** Only the newest Deivox opens it, and whoever sends it should know. */
    val newestOnly: Boolean get() = song.needs() > 2

    fun bytes(withFonts: Boolean, withSpare: Boolean): Long =
        takes.sumOf { it.length() } + (if (withSpare) spare.sumOf { it.length() } else 0L) + (if (withFonts) fonts.sumOf { it.file.length() } else 0L)
}

/** A project file that became a song. */
data class OpenedProject(
    val name: String,
    val dir: File,
    /** It was here before, the very same: nothing was added. */
    val already: Boolean = false,
    /** The song it is another version of, which is still there. */
    val besides: String? = null,
    /** What isn't as it was where it comes from, in words. */
    val notes: List<String> = emptyList(),
)

/** Thrown when someone stops it halfway; nothing is left behind. */
class Stopped : IOException("Stopped")

/** Where a project file comes from: up to [count] bytes at a time, -1 at its end. */
fun interface Feed { fun read(into: ByteArray, from: Int, count: Int): Int }

/** The song without what only means something on this device: the microphone,
 *  its boost, what is armed and heard while recording, and the click. */
internal fun Song.portable(): Song {
    fun Track.plain() = copy(
        armed = false, monitor = false, inputPicked = false,
        inputDevice = if (inputDevice == InputDevice.None || inputMode == INPUT_NONE) InputDevice.None else InputDevice.Mic,
        inputMode = if (inputDevice == InputDevice.None || inputMode == INPUT_NONE) INPUT_NONE else INPUT_CH1,
    )
    val plain = Song(name = "")
    return copy(
        tracks = tracks.map { it.plain() }, master = master.plain(),
        clickEnabled = plain.clickEnabled, countInBars = plain.countInBars, micBoostDb = plain.micBoostDb,
    )
}

/** Every recording the song needs: on the timeline, on pads, and what an
 *  edited copy was made from, so that it can be edited again. */
internal fun Song.takesUsed(): Set<String> {
    val used = LinkedHashSet<String>()
    fun add(take: String) { if (take.isNotEmpty() && !take.startsWith(KIT_PREFIX) && used.add(take)) renders[take]?.let { add(it.source) } }
    for (t in tracks) { for (c in t.clips) if (!c.isPattern) add(c.take); for (s in t.samples) add(s.take) }
    return used
}

private fun Song.withTakes(kept: Set<String>) = copy(
    takeOrigins = takeOrigins.filterKeys { it in kept }, takeGains = takeGains.filterKeys { it in kept },
    renders = renders.filter { it.key in kept && it.value.source in kept },
)

/** The frames of a WAV as the engine would read it, or null when it couldn't. */
internal fun wavLength(f: File): Long? = f.inputStream().use { from ->
    fun fill(b: ByteArray, n: Int): Boolean { var at = 0; while (at < n) { val k = from.read(b, at, n - at); if (k < 0) return false; at += k }; return true }
    fun u16(b: ByteArray, at: Int) = (b[at].toInt() and 255) or (b[at + 1].toInt() and 255 shl 8)
    fun u32(b: ByteArray, at: Int) = u16(b, at).toLong() or (u16(b, at + 2).toLong() shl 16)
    fun name(b: ByteArray, at: Int) = CharArray(4) { Char(b[at + it].toInt() and 255) }.concatToString()
    val head = ByteArray(40)
    if (!fill(head, 12) || name(head, 0) != "RIFF" || name(head, 8) != "WAVE") return null
    var frame = 0
    var at = 12L
    while (fill(head, 8)) {
        val id = name(head, 0)
        val size = u32(head, 4)
        at += 8
        if (id == "data") {
            // The format comes first in every WAV the app has ever made or taken in.
            if (frame == 0) return null
            val there = (f.length() - at).coerceAtLeast(0)
            return (if (size == 0L || size > there) there else size) / frame
        }
        var skip = size + (size and 1)
        if (id == "fmt " && size in 16..40) {
            if (!fill(head, size.toInt())) return null
            skip -= size
            at += size
            val kind = u16(head, 0); val channels = u16(head, 2); val rate = u32(head, 4); val bits = u16(head, 14)
            if (channels !in 1..2 || rate != SAMPLE_RATE.toLong()) return null
            if (!(kind == 1 && bits in setOf(16, 24, 32)) && !(kind == 3 && bits == 32)) return null
            frame = channels * bits / 8
        }
        at += skip
        while (skip > 0) { val k = from.skip(skip); if (k <= 0) return null; skip -= k }
    }
    null
}

// ---- packing ----

class ProjectPacker(private val store: ProjectStore, private val sounds: SoundStore) {
    /** What the saved song in [dir] would take along; null when it can't be read. */
    fun look(dir: File): ProjectContents? {
        val saved = store.load(dir) ?: return null
        val named = saved.withUids()
        // From before patterns and pads had a lasting name: they get one now, and keep
        // it, or the same song packed twice would come out as two.
        if (named !== saved) {
            val f = File(dir, SONG)
            val at = f.lastModified()
            store.save(dir, named)
            f.setLastModified(at)
        }
        return look(dir, named)
    }

    /** What [song] in [dir] would take along. Reads files: keep it off the main thread. */
    fun look(dir: File, song: Song): ProjectContents {
        val takes = ArrayList<File>()
        val lost = ArrayList<String>()
        for (t in song.takesUsed()) {
            val f = File(dir, t)
            if (TAKE_PATH.matches(t) && f.isFile && plays(f)) takes += f else lost += t
        }
        val used = takes.mapTo(HashSet()) { it.name }
        val spare = (File(dir, "audio").listFiles() ?: emptyArray()).filter { it.isFile && it.name !in used && TAKE_PATH.matches("audio/" + it.name) }
            .filter { plays(it) }.sortedBy { it.name }
        val wanted = song.tracks.mapNotNullTo(LinkedHashSet()) { it.sound?.font }
        return ProjectContents(song, takes, spare, sounds.fonts().filter { !it.builtIn && it.id in wanted }, lost)
    }

    private fun plays(f: File): Boolean = runCatching { wavLength(f) }.getOrNull() != null

    private class Item(val path: String, val file: File?, val text: ByteArray? = null, val note: JSONObject? = null) {
        var bytes = 0L
        var sha = ""
        var crc = 0
    }

    /**
     * Writes [what] to [out], with the SoundFonts and the unused recordings
     * only when asked for. Reads every file twice: once to say in front what is
     * in it, once to put it in, and says so when one changed in between.
     */
    fun pack(
        dir: File, what: ProjectContents, withFonts: Boolean, withSpare: Boolean, app: String, out: OutputStream,
        cancelled: () -> Boolean = { false }, onProgress: (Float) -> Unit = {},
    ) {
        val takes = what.takes + if (withSpare) what.spare else emptyList()
        // What came with a song's beat, and has to be named when it is posted.
        val beat = runCatching { JSONObject(File(dir, NOTE).readText()).optJSONObject("beat") }.getOrNull()?.let(::beatCredit)
        val song = what.song.portable().withTakes(takes.mapTo(HashSet()) { "audio/" + it.name })
        val text = song.toJson().apply { for (k in DEVICE_KEYS) remove(k) }.toString(2).encodeToByteArray()
        if (text.size > MAX_SONG) throw IOException("This song has more in it than a project file can hold")
        // Looked at as whoever opens it will: what they would be refused isn't sent off.
        try {
            songFromJson(parsed(text.decodeToString())).portable().checked(takes.mapTo(HashSet()) { "audio/" + it.name }, what.lost.toSet())
        } catch (e: Exception) {
            throw IOException("There is something in this song that no Deivox could open again, so no file was made. Your song is safe here. Tell us under “Report a problem” and we'll find it")
        }
        val items = ArrayList<Item>()
        items += Item(SONG, null, text)
        for (t in takes) items += Item("audio/" + t.name, t)
        val fonts = if (withFonts) what.fonts else emptyList()
        for (f in fonts) items += Item("", f.file, note = JSONObject().put("name", f.name).put("id", f.id))
        var all = 0L
        for (i in items) all += i.file?.length() ?: i.text!!.size.toLong()
        if (all > MAX_BYTES - SPARE) throw IOException("This song is over 4 GB, which is more than one file can hold")
        var done = 0L
        fun step(n: Int) { done += n; if (cancelled()) throw Stopped(); onProgress((done / 2.0 / all.coerceAtLeast(1)).toFloat().coerceAtMost(1f)) }

        for (i in items) {
            val md = MessageDigest.getInstance("SHA-256")
            val crc = Crc()
            each(i.file, i.text) { b, n -> md.update(b, 0, n); crc.add(b, n); i.bytes += n; step(n) }
            i.sha = hex(md.digest())
            i.crc = crc.value
        }
        val files = JSONArray()
        for (i in items) files.put(
            (i.note ?: JSONObject()).put("path", pathOf(i)).put("bytes", i.bytes).put("sha256", i.sha),
        )
        val manifest = JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("needs", song.needs())
            .put("app", app).put("made", System.currentTimeMillis())
            .put("song", JSONObject().put("name", song.name).put("uid", song.uid).put("tracks", song.tracks.size)
                .put("seconds", song.endFrame.toDouble() / song.sampleRate).put("bpm", song.tempoBpm.toDouble()))
            .put("files", files)
        if (what.lost.isNotEmpty()) manifest.put("lost", JSONArray(what.lost))
        val away = what.fonts - fonts.toSet()
        if (away.isNotEmpty()) manifest.put("without", JSONArray(away.map { JSONObject().put("id", it.id).put("name", it.name).put("bytes", it.file.length()) }))
        if (beat != null) manifest.put("beat", beat)

        val zip = StoredZip(out)
        val front = manifest.toString(2).encodeToByteArray()
        zip.start(MANIFEST, front.size.toLong(), Crc().also { it.add(front, front.size) }.value)
        zip.put(front, front.size)
        for (i in items) {
            zip.start(pathOf(i), i.bytes, i.crc)
            val crc = Crc()
            var n = 0L
            each(i.file, i.text) { b, k -> crc.add(b, k); n += k; if (n <= i.bytes) zip.put(b, k); step(k) }
            if (n != i.bytes || crc.value != i.crc) throw IOException("${i.file?.name ?: "The song"} changed while it was being packed. Try again")
        }
        zip.end()
    }

    private fun pathOf(i: Item) = i.path.ifEmpty { "sounds/${i.sha}.sf2" }

    private fun each(f: File?, text: ByteArray?, take: (ByteArray, Int) -> Unit) {
        if (f == null) { take(text!!, text.size); return }
        f.inputStream().use { from ->
            val b = ByteArray(PIECE)
            while (true) { val n = from.read(b); if (n < 0) break; take(b, n) }
        }
    }
}

// ---- opening ----

class ProjectOpener(private val store: ProjectStore, private val sounds: SoundStore, private val kits: KitStore) {
    private class Part(val path: String, val bytes: Long, val sha: String, val name: String, val id: String)
    private class Manifest(val card: ProjectCard, val parts: List<Part>, val lost: Set<String>, val without: Map<String, String>, val beat: JSONObject?)

    /** What is in the file, reading no more than its beginning. */
    fun peek(from: Feed): ProjectCard = manifest(Zipped(from)).card

    /**
     * Unpacks the file into a song of its own and returns it. [input] is what
     * its tracks record from here; [knows] whether this Deivox has an effect.
     * Throws with a reason fit to read, and then leaves nothing behind.
     */
    fun open(
        from: Feed, input: InputDevice, knows: (String) -> Boolean = { true },
        cancelled: () -> Boolean = { false }, onProgress: (Float) -> Unit = {},
    ): OpenedProject {
        val root = store.root
        root.mkdirs()
        val temp = File(root, TEMP)
        temp.deleteRecursively()
        try {
            val zip = Zipped(from)
            val m = manifest(zip)
            val room = root.usableSpace
            if (room in 1 until m.card.bytes + SPARE) {
                throw IOException("That needs ${SongRescue.size(m.card.bytes + SPARE)} free and there is ${SongRescue.size(room)}. Nothing was added")
            }
            File(temp, "audio").mkdirs()
            File(temp, "sounds").mkdirs()
            var done = 0L
            fun step(n: Int) { done += n; if (cancelled()) throw Stopped(); onProgress((done.toDouble() / m.card.bytes.coerceAtLeast(1)).toFloat().coerceAtMost(1f)) }
            val takes = HashSet<String>()
            for (p in m.parts) {
                zip.expect(p.path, p.bytes)
                // Something a newer Deivox added, and says this one can do without.
                val ours = p.path == SONG || TAKE_PATH.matches(p.path) || FONT_PATH.matches(p.path)
                val to = File(temp, p.path)
                unpack(zip, p, if (ours) to else null) { n -> step(n) }
                if (TAKE_PATH.matches(p.path)) {
                    if (wavLength(to) == null) throw IOException("${p.path.substringAfter('/')} in the file isn't a recording the studio can play")
                    takes += p.path
                }
            }
            zip.finish()
            val made = read(File(temp, SONG), takes, m.lost)
            val notes = ArrayList<String>()

            // The very same song, here already: another copy helps nobody.
            var besides: String? = null
            for (e in store.list()) {
                val mine = store.load(e.dir)?.takeIf { it.uid.isNotEmpty() && it.uid == made.uid } ?: continue
                val had = mine.portable()
                val there = had.takesUsed().filterTo(HashSet()) { File(e.dir, it).isFile }
                val same = made.copy(name = "")
                if (had.withTakes(there).copy(name = "") == same || had.withTakes(takes).copy(name = "") == same && takes.all { File(e.dir, it).isFile }) {
                    return OpenedProject(e.name, e.dir, already = true)
                }
                besides = besides ?: e.name
            }

            val unread = HashSet<String>()
            for (p in m.parts) if (FONT_PATH.matches(p.path)) {
                val f = File(temp, p.path)
                try {
                    f.inputStream().use { sounds.import(it, "${p.name}.sf2") }
                } catch (e: IOException) {
                    notes += "The SoundFont ${p.name} couldn't be read, so what plays it is silent"
                    unread += p.id
                }
                f.delete()
            }
            File(temp, "sounds").deleteRecursively()
            val here = sounds.fonts().mapTo(HashSet()) { it.id }
            for ((font, on) in made.tracks.filter { it.sound != null }.groupBy { it.sound!!.font }) if (font !in here && font !in unread) {
                val which = m.without[font]?.let { "the SoundFont $it" } ?: "a SoundFont that wasn't sent along"
                notes += "${on.joinToString(" and ") { it.name }} ${if (on.size == 1) "plays" else "play"} $which. Import it under Sounds and ${if (on.size == 1) "it plays" else "they play"} again"
            }
            if (m.lost.isNotEmpty()) notes += if (m.lost.size == 1) "One recording was missing where it was made" else "${m.lost.size} recordings were missing where it was made"
            if (made.tracks.any { t -> t.samples.any { s -> s.take.startsWith(KIT_PREFIX) && kits.kit(s.take.split('/')[1]) == null } }) {
                notes += "Some drum sounds come with a newer Deivox. Update and they play"
            }
            val strange = (made.tracks + made.master).flatMap { it.effects }.map { it.pluginId }.distinct().filter { !knows(it) }
            if (strange.isNotEmpty()) notes += if (strange.size == 1) "One effect isn't in this Deivox. It is kept, but not heard" else "${strange.size} effects aren't in this Deivox. They are kept, but not heard"

            val title = made.name.ifBlank { "Song" }
            var dir = store.dirFor(title)
            var n = 2
            while (dir.exists()) dir = store.dirFor("$title ${n++}")
            val song = made.copy(
                name = if (n == 2) title else "$title ${n - 1}",
                micBoostDb = store.usualBoost,
                tracks = made.tracks.map { if (it.inputDevice == InputDevice.None) it else it.copy(inputDevice = input) },
            ).withUids()
            store.save(temp, song)
            m.beat?.let { b -> runCatching { File(temp, NOTE).writeText(JSONObject().put("beat", b).toString()) } }
            File(root, ".nomedia").let { if (!it.exists()) runCatching { it.createNewFile() } }
            if (!temp.renameTo(dir)) throw IOException("Can't put the song in place. Storage is full or failing")
            store.moved(temp, dir)
            return OpenedProject(dir.name, dir, besides = besides, notes = notes)
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun unpack(zip: Zipped, p: Part, to: File?, step: (Int) -> Unit) {
        val md = MessageDigest.getInstance("SHA-256")
        val out = to?.outputStream()
        try {
            var left = p.bytes
            val b = ByteArray(PIECE)
            while (left > 0) {
                val n = zip.some(b, minOf(left, b.size.toLong()).toInt())
                md.update(b, 0, n)
                out?.write(b, 0, n)
                left -= n
                step(n)
            }
            out?.fd?.sync()
        } finally {
            out?.close()
        }
        if (hex(md.digest()) != p.sha) throw IOException("The file was damaged on the way. Have it sent again")
        if (to != null && to.length() != p.bytes) throw IOException("Storage is full or failing")
    }

    private fun manifest(zip: Zipped): Manifest {
        val size = zip.first()
        val text = ByteArray(size)
        var at = 0
        while (at < size) {
            val b = ByteArray(minOf(size - at, PIECE))
            val n = zip.some(b, b.size)
            b.copyInto(text, at, 0, n)
            at += n
        }
        val o = try { parsed(text.decodeToString()) } catch (e: Exception) { throw IOException(NOT_ONE) }
        if (o.optString("format") != FORMAT) throw IOException(NOT_ONE)
        if (o.optInt("needs", o.optInt("version", Int.MAX_VALUE)) > VERSION) throw IOException("This project was made with a newer Deivox. Update to open it")
        try {
            val s = o.getJSONObject("song")
            val list = o.getJSONArray("files")
            if (list.length() !in 1..MAX_FILES) throw IOException(NOT_ONE)
            val parts = List(list.length()) { i ->
                val f = list.getJSONObject(i)
                Part(f.getString("path"), f.getLong("bytes"), f.getString("sha256"), f.optString("name").take(60), f.optString("id"))
            }
            val seen = HashSet<String>()
            // Folders on a phone don't tell A from a, so two such files would be one.
            for (p in parts) if (p.path.length > 300 || p.path == MANIFEST || !seen.add(p.path.lowercase()) || p.bytes !in 0..MAX_BYTES || !HASH.matches(p.sha)) throw IOException(NOT_ONE)
            if (parts[0].path != SONG || parts[0].bytes > MAX_SONG) throw IOException(NOT_ONE)
            for (p in parts) if (FONT_PATH.matches(p.path) && p.path != "sounds/${p.sha}.sf2") throw IOException(NOT_ONE)
            val bytes = parts.sumOf { it.bytes }
            if (bytes > MAX_BYTES) throw IOException(NOT_ONE)
            val lost = o.optJSONArray("lost")
            val without = o.optJSONArray("without")
            return Manifest(
                ProjectCard(titleFrom(s.optString("name")), s.optInt("tracks").coerceIn(0, 999), s.optDouble("seconds", 0.0).takeIf { it.isFinite() }?.coerceIn(0.0, 360_000.0) ?: 0.0,
                    s.optDouble("bpm", 0.0).toFloat().takeIf { it.isFinite() } ?: 0f, bytes),
                parts,
                lost?.let { a -> (0 until minOf(a.length(), MAX_FILES)).mapTo(HashSet()) { a.optString(it) } } ?: emptySet(),
                without?.let { a -> (0 until minOf(a.length(), 200)).mapNotNull { a.optJSONObject(it) }.associate { it.optString("id") to it.optString("name").take(60) } } ?: emptyMap(),
                o.optJSONObject("beat")?.let(::beatCredit),
            )
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(NOT_ONE)
        }
    }

    private fun read(f: File, takes: Set<String>, lost: Set<String>): Song {
        val song = try {
            songFromJson(parsed(f.readText()))
        } catch (e: Exception) {
            throw IOException("The song in the file can't be read")
        }
        f.delete()
        return song.copy(name = titleFrom(song.name)).portable().checked(takes, lost).withTakes(takes)
    }

    companion object { private const val TEMP = ".opening a project" }
}

private const val NOTE = "deivox.json"
private val DEVICE_KEYS = listOf("clickEnabled", "countInBars", "micBoostDb")

private fun beatCredit(b: JSONObject) = JSONObject().apply { for (k in listOf("id", "title", "by", "name")) put(k, b.optString(k).take(120)) }

/** Text from elsewhere as JSON. Something nested without end would bring down
 *  whoever reads it, so that is looked at first. */
private fun parsed(text: String): JSONObject {
    var deep = 0
    var quoted = false
    var i = 0
    while (i < text.length) {
        when (text[i]) {
            '\\' -> if (quoted) i++
            '"' -> quoted = !quoted
            '{', '[' -> if (!quoted && ++deep > 40) throw IOException("Nested too deep")
            '}', ']' -> if (!quoted) deep--
        }
        i++
    }
    return JSONObject(text)
}

/** A name from elsewhere, as one line that a list can show. */
private fun titleFrom(s: String) = s.map { if (it.isISOControl() || it == '/' || it == '\\') ' ' else it }.joinToString("").trim().take(80)

/**
 * This song if the studio can hold and play it, with small slips put right.
 * Throws otherwise: a file from elsewhere can say anything, and the engine
 * takes the numbers of a song as they are.
 */
internal fun Song.checked(takes: Set<String>, lost: Set<String> = emptySet()): Song {
    fun no(): Nothing = throw IOException("The song in the file isn't one the studio can open")
    fun need(ok: Boolean) { if (!ok) no() }
    fun fine(x: Float, from: Float, to: Float) = need(x.isFinite() && x in from..to)
    fun <T> once(all: List<T>) = need(all.size == all.toSet().size)
    need(sampleRate == SAMPLE_RATE && tracks.size <= 500 && patterns.size <= 5_000 && lyrics.length <= 1_000_000)
    fine(tempoBpm, 10f, 1000f)
    need(beatsPerBar in 1..64)
    need(loopStart in 0..MAX_FRAMES && loopEnd in 0..MAX_FRAMES)
    need(master.id == MASTER_TRACK_ID && tracks.all { it.id > 0 && it.kind in TRACK_AUDIO..TRACK_BUS })
    need(validMixRouting() && validLyricCues())
    once(tracks.map { it.id })
    once(patterns.map { it.id })
    once(tracks.flatMap { t -> t.clips.map { it.id } })
    once(tracks.flatMap { t -> t.samples.map { it.id } })
    need(tracks.sumOf { it.clips.size } <= 50_000 && tracks.sumOf { it.samples.size } <= 5_000 && master.clips.isEmpty())
    val known = takes + lost
    for (p in patterns) {
        need(p.beats in 1..64 && p.unit in setOf(1, 2, 4, 8, 16) && p.bars in 1..MAX_PART_BARS && p.stepsPerBeat in 1..32 && p.ticksPerStep > 0)
        need(p.grouping.all { it in 1..64 } && p.hits.size <= 100_000 && p.notes.size <= 100_000)
        for (h in p.hits) { need(h.tick in 0..10_000_000 && h.length in 0..10_000_000); fine(h.velocity, 0f, 4f) }
        for (n in p.notes) need(n.tick in 0..10_000_000 && n.length in 1..10_000_000)
    }
    val byId = patterns.associateBy { it.id }
    var played = 0.0
    for (t in tracks + master) {
        fine(t.gain, 0f, 64f)
        fine(t.pan, -1f, 1f)
        need(t.effects.size <= 64 && (t.rack?.base?.size ?: 0) <= 64)
        for (e in t.effects + t.rack?.base.orEmpty()) {
            need(e.pluginId.length in 1..200 && e.values.size <= 128 && e.values.all { it.isFinite() })
            fine(e.mix, 0f, 1f)
        }
        t.rack?.trimDb?.let { fine(it, -200f, 200f) }
        t.mastering?.let { m -> need(m.curve.all { it.isFinite() } && listOf(m.low, m.mid, m.high, m.inputDb, m.driveDb, m.ceilingDb, m.widthPct).all { it.isFinite() }) }
        t.sound?.let { need(it.font.length in 1..64 && it.bank in 0..16_383 && it.program in 0..127) }
        for (s in t.samples) {
            need(KIT_PATH.matches(s.take) || s.take in known)
            need(s.srcStart in 0..MAX_FRAMES && s.length in 1..MAX_FRAMES && s.group in 0..999)
            fine(s.gain, 0f, 64f); fine(s.pan, -1f, 1f); fine(s.pitch, -96f, 96f)
            fine(s.from, 0f, 1f); fine(s.to, 0f, 1f); need(s.from <= s.to)
            fine(s.fadeIn, 0f, 60_000f); fine(s.fadeOut, 0f, 60_000f)
        }
        for (c in t.clips) {
            need(c.start in 0..MAX_FRAMES && c.length in 1..MAX_FRAMES && c.srcStart in -MAX_FRAMES..MAX_FRAMES)
            fine(c.gain, 0f, MAX_CLIP_GAIN)
            if (c.isPattern) {
                val p = byId[c.pattern] ?: no()
                played += (c.length / framesOf(p.lengthTicks).coerceAtLeast(1).toDouble() + 1) * (p.hits.size + p.notes.size)
            } else need(c.srcStart >= 0 && c.take in known)
        }
    }
    // A short pattern under a clip of hours is more notes than any phone holds.
    need(played <= 3_000_000)
    for ((_, frame) in takeOrigins) need(frame in 0..MAX_FRAMES)
    for ((_, gain) in takeGains) fine(gain, 0f, MAX_CLIP_GAIN)
    for ((_, r) in renders) {
        need(r.srcFrom in 0..MAX_FRAMES && r.srcLength in 0..MAX_FRAMES)
        fine(r.semitones, -96f, 96f); fine(r.stretch, 0.01f, 100f)
    }
    return copy(
        nextTrackId = maxOf(nextTrackId, (tracks.maxOfOrNull { it.id } ?: 0) + 1),
        nextClipId = maxOf(nextClipId, (tracks.maxOfOrNull { t -> t.clips.maxOfOrNull { it.id } ?: 0 } ?: 0) + 1),
        nextPatternId = maxOf(nextPatternId, (patterns.maxOfOrNull { it.id } ?: 0) + 1),
        nextSampleId = maxOf(nextSampleId, (tracks.maxOfOrNull { t -> t.samples.maxOfOrNull { it.id } ?: 0 } ?: 0) + 1),
        tracks = tracks.map { t -> t.copy(name = t.name.take(200), clips = t.clips.clampFades()) },
    )
}

/** Twelve hours. */
private const val MAX_FRAMES = 12L * 3600 * SAMPLE_RATE

// ---- the zip ----

private fun hex(b: ByteArray) = b.joinToString("") { val v = it.toInt() and 255; "0123456789abcdef"[v ushr 4].toString() + "0123456789abcdef"[v and 15] }

/** The sum a zip keeps of each of its files. */
private class Crc {
    private var c = -1
    val value: Int get() = c.inv()
    fun add(b: ByteArray, n: Int) { var x = c; for (i in 0 until n) x = TABLE[(x xor b[i].toInt()) and 255] xor (x ushr 8); c = x }
    companion object { private val TABLE = IntArray(256) { var c = it; repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }; c } }
}

/** Files one after the other, as they are, with their sizes in front. */
private class StoredZip(private val out: OutputStream) {
    private class Done(val name: ByteArray, val crc: Int, val size: Long, val at: Long)
    private val done = ArrayList<Done>()
    private var at = 0L

    private fun numbers(vararg v: Pair<Long, Int>) {
        val b = ByteArray(v.sumOf { it.second })
        var i = 0
        for ((x, n) in v) for (k in 0 until n) b[i++] = (x ushr (8 * k)).toByte()
        put(b, b.size)
    }

    fun put(b: ByteArray, n: Int) { out.write(b, 0, n); at += n }

    fun start(path: String, size: Long, crc: Int) {
        val name = path.encodeToByteArray()
        done += Done(name, crc, size, at)
        // Names are UTF-8; the date is the first one a zip can say.
        numbers(0x04034b50L to 4, 20L to 2, 0x0800L to 2, 0L to 2, 0L to 2, 0x21L to 2, crc.toLong() to 4, size to 4, size to 4, name.size.toLong() to 2, 0L to 2)
        put(name, name.size)
    }

    fun end() {
        val from = at
        for (d in done) {
            numbers(
                0x02014b50L to 4, 20L to 2, 20L to 2, 0x0800L to 2, 0L to 2, 0L to 2, 0x21L to 2, d.crc.toLong() to 4, d.size to 4, d.size to 4,
                d.name.size.toLong() to 2, 0L to 2, 0L to 2, 0L to 2, 0L to 2, 0L to 4, d.at to 4,
            )
            put(d.name, d.name.size)
        }
        val end = at
        numbers(0x06054b50L to 4, 0L to 2, 0L to 2, done.size.toLong() to 2, done.size.toLong() to 2, end - from to 4, from to 4, 0L to 2)
        out.flush()
    }
}

/** Reads what [StoredZip] writes, front to back. A file packed again by some
 *  other program isn't one: nothing in it has to be guessed at. */
private class Zipped(private val from: Feed) {
    /** At least one byte, at most [count]. */
    fun some(b: ByteArray, count: Int): Int {
        val n = from.read(b, 0, count)
        if (n <= 0) throw IOException(CUT)
        return n
    }

    private fun exactly(count: Int, or: String = CUT): ByteArray {
        val b = ByteArray(count)
        var at = 0
        while (at < count) { val n = from.read(b, at, count - at); if (n <= 0) throw IOException(or); at += n }
        return b
    }

    private fun num(b: ByteArray, at: Int, n: Int): Long { var x = 0L; for (k in 0 until n) x = x or ((b[at + k].toLong() and 255) shl (8 * k)); return x }

    /** The next file's name and size. */
    private fun next(or: String): Pair<String, Long> {
        val h = exactly(30, or)
        if (num(h, 0, 4) != 0x04034b50L) throw IOException(or)
        val plain = (num(h, 6, 2) and 0x0800L.inv()) == 0L && num(h, 8, 2) == 0L && num(h, 18, 4) == num(h, 22, 4)
        val name = num(h, 26, 2).toInt()
        if (!plain || name !in 1..600 || num(h, 28, 2) != 0L) throw IOException(or)
        return exactly(name, or).decodeToString() to num(h, 22, 4)
    }

    /** Reads up to the manifest, which comes first, and returns its size. */
    fun first(): Int {
        val (name, size) = next(NOT_ONE)
        if (name != MANIFEST || size !in 2..MAX_MANIFEST) throw IOException(NOT_ONE)
        return size.toInt()
    }

    fun expect(path: String, bytes: Long) {
        if (next(CUT) != path to bytes) throw IOException("The file was changed by another program. Use the one that was sent")
    }

    /** After the last file comes the list of them, and nothing else. */
    fun finish() { if (num(exactly(4), 0, 4) != 0x02014b50L) throw IOException("The file was changed by another program. Use the one that was sent") }
}
