package org.paw.app.social

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.paw.app.listener.SongMeasure
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The sound map on its way from a file to the post: every kind of WAV, broken ones, and a measuring that fails. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SoundMapTest {
    @get:Rule val folder = TemporaryFolder()
    private val seconds = 8

    private fun wav(rate: Int, channels: Int, bits: Int, float: Boolean = false, cut: Int = 0, said: Int? = null): File {
        val n = rate * seconds; val each = bits / 8; val data = ByteBuffer.allocate(n * channels * each).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) { val v = 0.4 * sin(2 * PI * 200 * i / rate); repeat(channels) { when { float -> data.putFloat(v.toFloat()); bits == 16 -> data.putShort((v * 32767).toInt().toShort()); bits == 24 -> { val s = (v * 8388607).toInt(); data.put(s.toByte()).put((s shr 8).toByte()).put((s shr 16).toByte()) }; else -> data.putInt((v * Int.MAX_VALUE).toInt()) } } }
        val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        head.put("RIFF".toByteArray()).putInt(36 + data.capacity()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(if (float) 3 else 1).putShort(channels.toShort()).putInt(rate).putInt(rate * channels * each).putShort((channels * each).toShort()).putShort(bits.toShort())
        head.put("data".toByteArray()).putInt(said ?: data.capacity())
        return folder.newFile().apply { writeBytes(head.array() + data.array().copyOf(data.capacity() - cut)) }
    }
    private fun read(f: File, m: SongMeasure = SongMeasure { 0.0 }): Pair<Long, OpusExport.Heard> {
        val raw = folder.newFile(); val frames = raw.outputStream().use { OpusExport.decode(f, it, m) }
        return frames to OpusExport.ears(m, raw) { true }
    }
    private fun rows(h: OpusExport.Heard) = h.facts?.let { JSONObject(it).optJSONObject("map")?.getJSONArray("rows")?.length() } ?: 0

    @Test fun everyRateAndEveryKindOfWav() {
        for (rate in listOf(8_000, 11_025, 16_000, 22_050, 32_000, 44_100, 48_000, 88_200, 96_000, 192_000)) for (ch in listOf(1, 2)) read(wav(rate, ch, 16)).let { (n, h) ->
            assertNull("$rate Hz, $ch", h.why); assertEquals(1, h.tries); assertTrue("$rate Hz, $ch: ${rows(h)} of $n", rows(h) in 7..8)
        }
        for ((bits, float) in listOf(16 to false, 24 to false, 32 to false, 32 to true)) for (ch in listOf(1, 2, 6)) read(wav(44_100, ch, bits, float)).let { (_, h) -> assertNull("$bits $float $ch", h.why); assertTrue(rows(h) in 7..8) }
    }

    @Test fun aFileThatStopsHalfWay() {
        // What is there is a song, and the map is as long as that.
        val (n, h) = read(wav(48_000, 2, 16, cut = 48_000 * 4 * 2 + 3))
        assertNull(h.why); assertEquals((n / 48_000).toInt(), rows(h)); assertTrue("$n", rows(h) in 5..6)
        // A length that was never filled in, as a recorder leaves it that was switched off.
        assertNull(read(wav(48_000, 2, 16, said = -1)).second.why)
    }

    @Test fun whatIsNoSongIsSaidBeforeAnythingIsMeasured() {
        for (bytes in listOf("RIFF....WAVE".toByteArray() + ByteArray(60), "RIFF....WAVEfmt ".toByteArray() + ByteArray(80) { 1 })) {
            val f = folder.newFile().apply { writeBytes(bytes) }
            try { OpusExport.decode(f, ByteArrayOutputStream(), SongMeasure { 0.0 }); fail("no song") } catch (e: Exception) { assertTrue("$e", e is IOException || e is RuntimeException) }
        }
    }

    @Test fun itIsTriedOnceMoreFromTheRawSong() {
        var n = 0
        val (frames, h) = read(wav(48_000, 2, 16), SongMeasure { if (++n == 5) throw IllegalStateException("once"); 0.0 })
        assertEquals(384_000L, frames); assertNull(h.why); assertEquals(2, h.tries); assertEquals(8, rows(h))
    }

    @Test fun aSecondFailureLeavesTheSongAlone() {
        val was = OpusExport.measure
        try {
            OpusExport.measure = { SongMeasure { throw OutOfMemoryError("Failed to allocate") } }
            val (frames, h) = read(wav(48_000, 2, 16), SongMeasure { throw IllegalStateException("broken") })
            assertEquals(384_000L, frames); assertNull(h.facts); assertEquals(SongMeasure.MEMORY, h.why); assertEquals(2, h.tries)
        } finally { OpusExport.measure = was }
    }

    @Test fun theSecondTryEndsWhenTheSongIsReadyToGo() {
        val raw = folder.newFile().apply { writeBytes(ByteArray(48_000 * 4 * 60)) }; var asked = 0
        val h = OpusExport.ears(SongMeasure { throw IllegalStateException() }.also { it.add(FloatArray(2), 1) }, raw) { ++asked < 5 }
        assertEquals(SongMeasure.TIME, h.why); assertEquals(5, asked)
    }

    @Test fun nothingToHearIsNotTriedAgain() {
        val raw = folder.newFile(); val m = SongMeasure { 0.0 }.also { it.add(FloatArray(96_000), 48_000) }
        OpusExport.ears(m, raw) { true }.let { assertEquals(SongMeasure.SHORT, it.why); assertEquals(1, it.tries) }
    }

    /** Every reason there is, all the way from the measuring to what the phone sends. */
    @Test fun eachReasonIsSentAsWhatItWas() {
        val was = OpusExport.measure
        val quiet = File(folder.root, "quiet").apply { writeBytes(wav(48_000, 2, 16).readBytes().let { it.copyOf(44) + ByteArray(it.size - 44) }) }
        val ways = listOf<Triple<String, File, () -> SongMeasure>>(
            Triple(SongMeasure.TIME, wav(48_000, 2, 16)) { SongMeasure(0.0) { System.nanoTime() / 1e6 } },
            Triple(SongMeasure.MEMORY, wav(48_000, 2, 16)) { SongMeasure { throw OutOfMemoryError("Failed to allocate 32 bytes") } },
            Triple(SongMeasure.CODE, wav(48_000, 2, 16)) { SongMeasure { throw IllegalStateException("x") } },
            Triple(SongMeasure.DAMAGED, wav(48_000, 2, 32, float = true).apply { writeBytes(readBytes().also { b -> for (i in 44 until b.size - 4 step 8) if (i / 40_000 % 3 == 0) { b[i] = 0; b[i + 1] = 0; b[i + 2] = 0xC0.toByte(); b[i + 3] = 0x7F } }) }) { SongMeasure { 0.0 } },
            Triple(SongMeasure.SILENT, quiet) { SongMeasure { 0.0 } },
        )
        try {
            for ((why, f, make) in ways) {
                OpusExport.measure = make
                val (_, h) = read(f, make())
                assertEquals(why, h.why); assertNull(why, h.facts)
                val q = Parcel.create(folder.newFolder(), "song", "Two", JSONObject(), null, null, null)
                q.take(OpusExport.Made(folder.newFile(), folder.newFile(), 8_000, "", h.facts, "", h.why, h.tries), "0.1.0")
                assertEquals(why, q.body.getJSONObject("mapped").getString("why")); assertEquals("android", q.body.getJSONObject("mapped").getString("on"))
            }
        } finally { OpusExport.measure = was }
    }

    /** What is written on the phone's disk before anything is sent, and read again after the app was closed. */
    @Test fun itOutlivesTheApp() {
        val box = folder.newFolder(); fun file(s: String) = folder.newFile().apply { writeText(s) }
        val p = Parcel.create(box, "song", "One", JSONObject(), null, null, null)
        p.take(OpusExport.Made(file("a"), file("b"), 8_000, "", "{\"v\":1,\"map\":{\"v\":1,\"rows\":[[1,2,3,4,5]]}}", "", null, 1), "0.1.0")
        val body = Parcel.all(box).single().body
        assertNotNull(body.getJSONObject("facts").getJSONObject("map")); assertEquals("{\"why\":\"\",\"tries\":1,\"app\":\"0.1.0\",\"on\":\"android\"}", body.getJSONObject("mapped").toString())
        val q = Parcel.create(folder.newFolder().also { }, "song", "Two", JSONObject(), null, null, null)
        q.take(OpusExport.Made(file("a"), file("b"), 8_000, "", null, "", SongMeasure.CODE, 2), "")
        assertTrue(!q.body.has("facts")); assertEquals("code", q.body.getJSONObject("mapped").getString("why"))
    }
}
