package org.paw.app

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.social.OpusExport

/**
 * The social upload's encoder on a real Android: a mixdown in, Ogg Opus out,
 * the song and its preview both readable by Android's own extractor.
 */
@RunWith(AndroidJUnit4::class)
class OpusExportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun sineWav(file: File, seconds: Int, rate: Int, bits: Int = 16) {
        val frames = seconds * rate
        val bytesPer = bits / 8
        val data = ByteBuffer.allocate(frames * 2 * bytesPer).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val v = 0.5 * sin(2 * PI * 440.0 * i / rate)
            repeat(2) {
                if (bits == 16) data.putShort((v * 32767).toInt().toShort())
                else { val s = (v * 8388607).toInt(); data.put(s.toByte()); data.put((s shr 8).toByte()); data.put((s shr 16).toByte()) }
            }
        }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.capacity()); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(2); putInt(rate)
            putInt(rate * 2 * bytesPer); putShort((2 * bytesPer).toShort()); putShort(bits.toShort())
            put("data".toByteArray()); putInt(data.capacity())
        }
        file.outputStream().use { it.write(header.array()); it.write(data.array()) }
    }

    private fun opusDurationUs(f: File): Long {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(f.path)
            val fmt = ex.getTrackFormat(0)
            assertEquals(MediaFormat.MIMETYPE_AUDIO_OPUS, fmt.getString(MediaFormat.KEY_MIME))
            var last = 0L
            ex.selectTrack(0)
            while (ex.sampleTime >= 0) { last = ex.sampleTime; ex.advance() }
            return last
        } finally {
            ex.release()
        }
    }

    @Test
    fun mixdownBecomesSongAndPreview() {
        val dir = File(context.cacheDir, "opus-test").apply { deleteRecursively(); mkdirs() }
        val wav = File(dir, "mix.wav")
        sineWav(wav, 40, 48_000)
        val made = OpusExport.make(wav, File(dir, "work"))
        assertTrue(OpusExport.looksLikeOggOpus(made.song))
        assertTrue(OpusExport.looksLikeOggOpus(made.preview))
        assertEquals(40_000L, made.durationMs)
        // 128 kbps for 40 s is about 640 KB; well under a WAV's 7.7 MB.
        assertTrue("song is ${made.song.length()} bytes", made.song.length() in 300_000L..1_000_000L)
        assertTrue(abs(opusDurationUs(made.song) / 1000 - 40_000) < 300)
        assertTrue(abs(opusDurationUs(made.preview) / 1000 - 30_000) < 300)
        // The shape of its sound: 120 steps, level for a level tone.
        assertEquals(120, made.peaks.length)
        assertEquals("${made.peaks} is flat", 1, made.peaks.toSet().size)
        // What Barvis goes by: a level tone, no low end, nothing cut off.
        val f = org.json.JSONObject(made.facts!!)
        assertEquals(40.0, f.getDouble("seconds"), 0.2)
        assertTrue("$f", f.getDouble("spread") < 1 && f.getJSONArray("clipped").length() == 0 && f.getJSONArray("bands").length() == 7)
        // The mixdown itself is untouched.
        assertEquals(44L + 40 * 48_000 * 4, wav.length())
    }

    @Test
    fun a441kHz24BitMixIsResampled() {
        val dir = File(context.cacheDir, "opus-test-441").apply { deleteRecursively(); mkdirs() }
        val wav = File(dir, "mix.wav")
        sineWav(wav, 5, 44_100, bits = 24)
        val made = OpusExport.make(wav, File(dir, "work"))
        assertTrue(OpusExport.looksLikeOggOpus(made.song))
        assertTrue(abs(made.durationMs - 5_000) <= 1)
    }

    /** Every kind of file the picker lets through, a scratched one and one that stops half way: each gets its sound map, and in good time. */
    @Test
    fun everyKindOfFileGetsItsSoundMap() {
        val own = InstrumentationRegistry.getInstrumentation().context.assets
        val dir = File(context.cacheDir, "opus-test-kinds").apply { deleteRecursively(); mkdirs() }
        for (name in own.list("sounds")!!.sorted()) {
            val file = File(dir, name).apply { outputStream().use { o -> own.open("sounds/$name").use { it.copyTo(o) } } }
            val from = System.nanoTime()
            val made = OpusExport.make(file, File(dir, "work"))
            // A phone may get less than five seconds out of a damaged one. There is nothing to map then, and that is what is said.
            val damaged = name == "cut.mp3" || name == "scratched.mp3"
            if (damaged && made.durationMs < 5000) { assertEquals(name, "short", made.mapless); continue }
            assertEquals("$name: ${made.mapless}", null, made.mapless)
            assertEquals(name, 1, made.measured)
            val rows = org.json.JSONObject(made.facts!!).getJSONObject("map").getJSONArray("rows")
            assertTrue("$name: ${rows.length()} rows for ${made.durationMs} ms", abs(rows.length() - made.durationMs / 1000) <= 1 && rows.length() >= 5)
            // It gets 12 dB quieter after four seconds: 24 halves.
            val drop = rows.getJSONArray(1).getInt(0) - rows.getJSONArray(rows.length() - 1).getInt(0)
            if (!damaged) assertTrue("$name drops by $drop", drop in 21..27)
            assertTrue("$name took too long", System.nanoTime() - from < 60_000_000_000L)
        }
    }
}
