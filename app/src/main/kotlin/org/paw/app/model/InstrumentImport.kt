// SPDX-License-Identifier: GPL-3.0-or-later
package org.paw.app.model

import android.content.Context
import android.net.Uri
import org.paw.app.Engine
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private const val MAX_FONT_BYTES = 128L * 1024 * 1024
private const val MAX_MIDI_BYTES = 16L * 1024 * 1024
private const val MAX_CACHE_BYTES = 48000L * 60 * 30 * 8 + 4096

/** Copies only into an exclusively owned new file; verifies the stored bytes.
 * Never touches or overwrites an imported source, another take or a project manifest. */
private fun copyVerified(input: InputStream, target: File, cap: Long, cancel: AtomicBoolean): String {
    val digest = MessageDigest.getInstance("SHA-256")
    var count = 0L
    check(target.createNewFile()) { "Instrument destination already exists" }
    FileOutputStream(target).use { out ->
        val bytes = ByteArray(64 * 1024)
        while (true) {
            check(!cancel.get()) { "Instrument import cancelled" }
            val n = input.read(bytes)
            if (n < 0) break
            count += n
            require(count <= cap) { "Instrument asset exceeds preview size limit" }
            out.write(bytes, 0, n)
            digest.update(bytes, 0, n)
        }
        out.fd.sync()
    }
    require(count > 0 && target.length() == count) { "Instrument asset copy incomplete" }
    val expected = digest.digest()
    digest.reset()
    target.inputStream().use { saved ->
        val bytes = ByteArray(64 * 1024)
        while (true) {
            check(!cancel.get()) { "Instrument import cancelled" }
            val n = saved.read(bytes)
            if (n < 0) break
            digest.update(bytes, 0, n)
        }
    }
    check(expected.contentEquals(digest.digest())) { "Instrument asset copy verification failed" }
    return expected.joinToString("") { "%02x".format(it.toInt() and 255) }
}

/** Worker only. Entirely stage in app-private storage first, then copy the
 * verified immutable bundle to its own project directory. Only the caller's
 * subsequent manifest transaction makes it visible on the timeline. */
fun prepareInstrument(context: Context, projectDir: File, font: Uri, midi: Uri,
                      bank: Int, program: Int, cancel: AtomicBoolean): InstrumentRecipe {
    require(bank in 0..16383 && program in 0..127) { "Choose a valid bank and program" }
    check(Engine.instrumentAvailable()) { "Instrument preview not built" }
    val tmp = Files.createTempDirectory(context.cacheDir.toPath(), "instrument-").toFile()
    var own: File? = null
    var done = false
    try {
        val fontFile = File(tmp, "source.sf2")
        val midiFile = File(tmp, "source.mid")
        val wavFile = File(tmp, "frozen.wav")
        val resolver = context.contentResolver
        val fontHash = (resolver.openInputStream(font) ?: error("Cannot open SoundFont")).use {
            copyVerified(it, fontFile, MAX_FONT_BYTES, cancel)
        }
        val midiHash = (resolver.openInputStream(midi) ?: error("Cannot open MIDI")).use {
            copyVerified(it, midiFile, MAX_MIDI_BYTES, cancel)
        }
        val error = Engine.freezeMidiInstrument(fontFile.absolutePath, midiFile.absolutePath, bank, program, wavFile.absolutePath, cancel)
        check(error.isEmpty()) { error }
        val info = Engine.wavInfo(wavFile.absolutePath)
        val frames = info.firstOrNull() ?: 0L
        require(frames in 1..(48000L * 60 * 30)) { "Invalid rendered instrument length" }
        check(!cancel.get()) { "Instrument import cancelled" }
        val parent = File(projectDir, "instruments")
        check(parent.mkdirs() || parent.isDirectory) { "Cannot make instrument folder" }
        val id = UUID.randomUUID().toString()
        val directory = File(parent, id)
        check(directory.mkdir()) { "Cannot reserve instrument asset directory" }
        own = directory
        check(fontFile.inputStream().use { copyVerified(it, File(directory, "source.sf2"), MAX_FONT_BYTES, cancel) } == fontHash)
        check(midiFile.inputStream().use { copyVerified(it, File(directory, "source.mid"), MAX_MIDI_BYTES, cancel) } == midiHash)
        val wavHash = wavFile.inputStream().use { copyVerified(it, File(directory, "frozen.wav"), MAX_CACHE_BYTES, cancel) }
        check(Engine.wavInfo(File(directory, "frozen.wav").absolutePath).firstOrNull() == frames) { "Instrument cache could not be reopened" }
        check(!cancel.get()) { "Instrument import cancelled" }
        return InstrumentRecipe(id, fontHash, midiHash, wavHash, bank, program, frames).also { done = true }
    } finally {
        if (!done) own?.deleteRecursively()
        tmp.deleteRecursively()
    }
}
