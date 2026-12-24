package org.paw.app

import java.io.File
import java.io.IOException
import org.paw.app.model.STARTER_FONT
import org.paw.app.model.Song
import org.paw.app.model.Sound
import org.paw.app.model.SoundStore
import org.paw.app.model.Track
import org.paw.app.model.freezeKey
import org.paw.app.model.noteEvents

/** An instrument track as the audio it plays: a file and which piece of it
 *  belongs where. An empty one is a track with nothing to play. */
data class Frozen(val key: String, val path: String, val inFile: LongArray, val at: LongArray, val frames: LongArray) {
    override fun equals(other: Any?) = other is Frozen && other.key == key && other.path == path
    override fun hashCode() = key.hashCode()

    companion object { val Nothing = Frozen("", "", LongArray(0), LongArray(0), LongArray(0)) }
}

/**
 * Turns the notes of an instrument track into audio. Playback, export and
 * mastering then treat it like any recording, and all hear the same file. The
 * files live in the song's "notes" folder, named after the music in them; they
 * can be made again at any time and are nobody's only copy of anything. The
 * notes and the choice of sound are what the song saves.
 */
class NoteFreezer(projectDir: File, private val sounds: SoundStore) {
    private val dir = File(projectDir, "notes")

    /** The frozen [track] of [song], from the folder or made now. Blocks, for
     *  a second or so a song. Throws with a reason fit to read; a
     *  [cancellable] one also when [cancel] is called. */
    @Synchronized
    fun freeze(song: Song, track: Track, cancellable: Boolean = false): Frozen {
        val sound = track.sound ?: return Frozen.Nothing
        val events = song.noteEvents(track)
        if (events.isEmpty) return Frozen.Nothing
        val gain = gainOf(sound)
        val key = freezeKey(sound, gain, events)
        load(key)?.let { return it }
        dir.mkdirs()
        val wav = File(dir, "$key.wav")
        wav.delete()  // without its list it can't be used
        val font = sounds.file(sound.font) ?: throw IOException("The SoundFont of ${track.name} isn't on this phone")
        val made = Engine.freezeNotes(
            font.absolutePath, sound.bank, sound.program, gain, events.frames, events.pitches, events.velocities,
            events.end + TAIL_FRAMES, wav.absolutePath, cancellable,
        )
        if (made.startsWith("!")) throw IOException(made.substring(1))
        val list = File(dir, "$key.spans")
        val part = File(dir, "$key.spans.part")
        part.writeText(made)
        if (!part.renameTo(list)) throw IOException("Storage is full or failing")
        return load(key) ?: throw IOException("Storage is full or failing")
    }

    fun cancel() = Engine.freezeCancel()

    private fun load(key: String): Frozen? {
        val list = File(dir, "$key.spans")
        val wav = File(dir, "$key.wav")
        if (!list.isFile) return null
        val rows = list.readText().split(';').filter { it.isNotEmpty() }.map { r -> r.split(',').map { it.toLongOrNull() ?: return null } }
        if (rows.any { it.size != 3 }) return null
        if (rows.isNotEmpty() && Engine.wavInfo(wav.absolutePath)[0] < rows.last().let { it[0] + it[2] }) return null
        val now = System.currentTimeMillis()
        list.setLastModified(now)
        wav.setLastModified(now)
        return Frozen(key, wav.absolutePath, LongArray(rows.size) { rows[it][0] }, LongArray(rows.size) { rows[it][1] }, LongArray(rows.size) { rows[it][2] })
    }

    /** Lets go of what was frozen for music that is no longer there, keeping
     *  the [recent] newest for undo. */
    @Synchronized
    fun prune(live: Set<String>, recent: Int) {
        val keys = dir.listFiles { f -> f.name.endsWith(".spans") }.orEmpty().sortedByDescending { it.lastModified() }
            .map { it.name.removeSuffix(".spans") }.filter { it !in live }
        val keep = live + keys.take(recent)
        dir.listFiles().orEmpty().forEach { if (it.name.substringBefore('.') !in keep) it.delete() }
    }

    companion object {
        /** The longest a sound may ring after its last note. */
        const val TAIL_FRAMES = 12L * 48_000

        /** The starter sounds leave headroom that others don't. */
        fun gainOf(sound: Sound) = if (sound.font == STARTER_FONT) 2f else 1f
    }
}
