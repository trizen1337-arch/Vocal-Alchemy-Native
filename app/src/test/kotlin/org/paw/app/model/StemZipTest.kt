package org.paw.app.model

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stems out of a zip, and what their tracks are called. */
class StemZipTest {
    private val dir = File(System.getProperty("java.io.tmpdir"), "stemzip-${System.nanoTime()}").apply { mkdirs() }

    private fun zip(stored: Boolean, vararg files: Pair<String, ByteArray>): File = File(dir, "x-$stored.zip").also { f ->
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, bytes) in files) {
                val e = ZipEntry(name)
                if (stored) { e.method = ZipEntry.STORED; e.size = bytes.size.toLong(); e.crc = java.util.zip.CRC32().apply { update(bytes) }.value }
                z.putNextEntry(e); z.write(bytes); z.closeEntry()
            }
        }
    }

    @Test fun what_goes_in_comes_out() {
        val r = java.util.Random(4)
        // A tone with some noise, silence, and pure noise: the three ways a zip packs things.
        val tone = ByteArray(400_000) { (100 * Math.sin(it / 37.0)).toInt().toByte() }.also { for (i in it.indices step 97) it[i] = r.nextInt().toByte() }
        val quiet = ByteArray(300_000)
        val noise = ByteArray(150_000).also { r.nextBytes(it) }
        for (stored in listOf(false, true)) {
            val f = zip(stored, "Song/readme.txt" to "hi".encodeToByteArray(), "Song/Lead.wav" to tone, "__MACOSX/Song/._Lead.wav" to quiet, "Song/Beat.WAV" to quiet, "Song/Hook.mp3" to noise)
            assertTrue(isZip(f))
            val all = soundsIn(f)
            assertEquals(listOf("Lead.wav", "Beat.WAV", "Hook.mp3"), all.map { it.name })
            for ((x, bytes) in all.zip(listOf(tone, quiet, noise))) { val out = File(dir, "out"); unzip(f, x, out); assertArrayEquals(bytes, out.readBytes()) }
        }
        dir.deleteRecursively()
    }

    @Test fun a_cut_off_zip_says_so() {
        val f = zip(false, "a.wav" to ByteArray(50_000) { (it * it / 7).toByte() })
        val cut = File(dir, "cut.zip").apply { writeBytes(f.readBytes().copyOf((f.length() / 2).toInt())) }
        assertThrows(java.io.IOException::class.java) { soundsIn(cut) }
        assertFalse(isZip(File(dir, "no.wav").apply { writeBytes(ByteArray(100)) }))
        dir.deleteRecursively()
    }

    @Test fun names_leave_out_what_they_share() {
        assertEquals(listOf("Lead", "Ad-libs", "Beat"), trackNames(listOf("Night Shift_Lead.wav", "Night Shift_Ad-libs.wav", "Night Shift_beat.wav")))
        assertEquals(listOf("Track3 VoiceAudio"), trackNames(listOf("Track3_VoiceAudio.wav")))
        assertEquals(listOf("Kick", "Snare"), trackNames(listOf("01 Kick.wav", "02_Snare.wav")))
        assertEquals(listOf("Lead", "Lead 2"), trackNames(listOf("Lead.wav", "Lead 2.wav")))
        assertEquals(listOf("01", "02"), trackNames(listOf("01.wav", "02.wav")))
        assertTrue(saysBeat("My song (Instrumental) 92bpm.mp3")); assertTrue(saysBeat("song_beat.wav")); assertFalse(saysBeat("Beatrice lead.wav"))
        assertEquals(92f, tempoIn("My song 92 BPM.mp3"))
    }
}
