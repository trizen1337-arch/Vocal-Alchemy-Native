package org.paw.app.social

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Turns a mixdown into what the social side uploads: Ogg Opus at 128 kbps for
 * the song and a 30-second preview at 96 kbps. The master the studio exported
 * stays on the phone untouched; this only reads it.
 *
 * Two steps, so the slow decode happens once: [decodeToPcm] writes raw stereo
 * 16-bit at 48 kHz (Opus only runs at 48 kHz), then [encode] makes each file.
 */
object OpusExport {
    const val RATE = 48_000
    const val SONG_BITRATE = 128_000
    const val PREVIEW_BITRATE = 96_000
    const val PREVIEW_MS = 30_000L
    private const val FRAME_BYTES = 4 // stereo, 16-bit
    private const val OPUS_FRAME = 960 // 20 ms at 48 kHz

    /** [peaks] is the song's shape: [BARS] letters or digits, 0 silent to z loudest. */
    data class Made(val song: File, val preview: File, val durationMs: Long, val peaks: String)
    const val BARS = 120

    /** The whole job for one mixdown. [progress] runs 0..1 and returns false to cancel. */
    fun make(input: File, workDir: File, withPreview: Boolean = true, progress: (Float) -> Boolean = { true }): Made {
        workDir.mkdirs()
        val pcm = File(workDir, "upload.pcm")
        val song = File(workDir, "song.opus")
        val preview = File(workDir, "preview.opus")
        try {
            val frames = decodeToPcm(input, pcm) { p -> progress(p * 0.4f) }
            if (frames < RATE) throw IOException("That mixdown is shorter than a second")
            val peaks = peaks(pcm)
            encode(pcm, song, SONG_BITRATE) { p -> progress(0.4f + p * 0.5f) }
            if (!looksLikeOggOpus(song)) throw IOException("The Opus file didn't come out right")
            if (!withPreview) return Made(song, preview, frames * 1000 / RATE, peaks)
            val window = PREVIEW_MS * RATE / 1000
            // From about a third of the way in, where a hook usually is.
            val start = if (frames <= window) 0L else min((frames * 0.3).toLong(), frames - window)
            encode(pcm, preview, PREVIEW_BITRATE, startFrame = start, frames = min(window, frames), fadeFrames = RATE / 2) { p ->
                progress(0.9f + p * 0.1f)
            }
            if (!looksLikeOggOpus(preview)) throw IOException("The Opus file didn't come out right")
            return Made(song, preview, frames * 1000 / RATE, peaks)
        } finally {
            pcm.delete()
        }
    }

    /** How loud the song is in [BARS] equal stretches, against its loudest, for the waveform everyone sees. */
    fun peaks(pcm: File): String {
        val total = pcm.length() / 2
        if (total < BARS) return ""
        val loud = DoubleArray(BARS)
        val count = LongArray(BARS)
        val buf = ByteArray(1 shl 16)
        var i = 0L
        pcm.inputStream().use { s ->
            while (true) {
                val n = s.readNBytes(buf, 0, buf.size)
                if (n <= 0) break
                val shorts = ByteBuffer.wrap(buf, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                // Every eighth sample says enough about a stretch of seconds.
                var k = 0
                while (k < shorts.limit()) {
                    val v = shorts.get(k) / 32768.0
                    val bar = (((i + k) * BARS) / total).toInt().coerceAtMost(BARS - 1)
                    loud[bar] += v * v
                    count[bar]++
                    k += 8
                }
                i += n / 2
            }
        }
        val rms = DoubleArray(BARS) { if (count[it] > 0) kotlin.math.sqrt(loud[it] / count[it]) else 0.0 }
        val top = rms.max().coerceAtLeast(1e-6)
        return rms.joinToString("") { (it / top * 35).roundToInt().coerceIn(0, 35).toString(36) }
    }

    /** Ogg page with an Opus head: what the server checks before it stores a file. */
    fun looksLikeOggOpus(file: File): Boolean {
        if (file.length() < 47) return false
        val head = ByteArray(64)
        val n = file.inputStream().use { it.read(head) }
        if (n < 36) return false
        val text = String(head, Charsets.ISO_8859_1)
        return text.startsWith("OggS") && text.contains("OpusHead")
    }

    // ---------------------------------------------------------------- decode --

    /** Writes [input] as raw stereo 16-bit 48 kHz to [pcm]; returns the frame count. */
    fun decodeToPcm(input: File, pcm: File, progress: (Float) -> Boolean = { true }): Long {
        val out = BufferedOutputStream(pcm.outputStream(), 1 shl 16)
        out.use { sink ->
            val writer = PcmWriter(sink)
            if (WavReader.isWav(input)) {
                WavReader.read(input, writer, progress)
            } else {
                decodeWithCodec(input, writer, progress)
            }
            writer.finish()
            return writer.frames
        }
    }

    /** Collects float frames at any rate and writes 48 kHz stereo shorts. */
    internal class PcmWriter(private val sink: java.io.OutputStream) {
        var frames = 0L
            private set
        private var resampler: Resampler? = null
        private val bytes = ByteArray(FRAME_BYTES * 4096)
        private var fill = 0

        /** Interleaved floats with [channels] channels at [rate]. */
        fun write(samples: FloatArray, count: Int, channels: Int, rate: Int) {
            val r = resampler?.takeIf { it.inRate == rate } ?: Resampler(rate, RATE).also { resampler = it }
            r.process(samples, count, channels) { l, rr -> put(l, rr) }
        }

        private fun put(l: Float, r: Float) {
            fun s(v: Float) = (v.coerceIn(-1f, 1f) * 32767f).roundToInt()
            val a = s(l)
            val b = s(r)
            bytes[fill++] = a.toByte(); bytes[fill++] = (a shr 8).toByte()
            bytes[fill++] = b.toByte(); bytes[fill++] = (b shr 8).toByte()
            frames++
            if (fill == bytes.size) { sink.write(bytes, 0, fill); fill = 0 }
        }

        fun finish() {
            if (fill > 0) sink.write(bytes, 0, fill)
            fill = 0
        }
    }

    /**
     * Linear resampling, kept across blocks. A mixdown is already at 48 kHz
     * (the engine's rate), so this nearly always passes straight through; it
     * exists for imported files at 44.1 kHz.
     */
    internal class Resampler(val inRate: Int, private val outRate: Int) {
        private val step = inRate.toDouble() / outRate
        private var pos = 0.0
        private var lastL = 0f
        private var lastR = 0f
        private var primed = false

        fun process(src: FloatArray, count: Int, channels: Int, emit: (Float, Float) -> Unit) {
            fun l(i: Int) = src[i * channels]
            fun r(i: Int) = if (channels > 1) src[i * channels + 1] else src[i * channels]
            if (inRate == outRate) {
                for (i in 0 until count) emit(l(i), r(i))
                return
            }
            if (count == 0) return
            // Frame -1 is the last frame of the previous block.
            var p = if (primed) pos else 0.0
            val base = if (primed) -1 else 0
            fun at(i: Int, right: Boolean): Float = if (i < 0) (if (right) lastR else lastL) else if (right) r(i) else l(i)
            while (p + base < count - 1) {
                val i = kotlin.math.floor(p).toInt() + base
                val f = (p - kotlin.math.floor(p)).toFloat()
                emit(at(i, false) + (at(i + 1, false) - at(i, false)) * f, at(i, true) + (at(i + 1, true) - at(i, true)) * f)
                p += step
            }
            // Carry the position past the block's last frame into the next one.
            pos = p - (count - 1 - base)
            lastL = l(count - 1)
            lastR = r(count - 1)
            primed = true
        }
    }

    /** WAV straight from the file: 16, 24 or 32-bit integer, or 32-bit float. */
    internal object WavReader {
        fun isWav(f: File): Boolean = f.length() > 44 && f.inputStream().use {
            val h = ByteArray(12)
            it.read(h) == 12 && String(h, 0, 4, Charsets.US_ASCII) == "RIFF" && String(h, 8, 4, Charsets.US_ASCII) == "WAVE"
        }

        fun read(f: File, writer: PcmWriter, progress: (Float) -> Boolean) {
            RandomAccessFile(f, "r").use { raf ->
                raf.seek(12)
                var channels = 0
                var rate = 0
                var bits = 0
                var floatData = false
                val word = ByteArray(8)
                while (raf.filePointer + 8 <= raf.length()) {
                    raf.readFully(word)
                    val id = String(word, 0, 4, Charsets.US_ASCII)
                    val size = ByteBuffer.wrap(word, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    if (id == "fmt ") {
                        val fmt = ByteArray(size.toInt())
                        raf.readFully(fmt)
                        val b = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        var tag = b.getShort(0).toInt() and 0xFFFF
                        channels = b.getShort(2).toInt()
                        rate = b.getInt(4)
                        bits = b.getShort(14).toInt()
                        if (tag == 0xFFFE && size >= 26) tag = b.getShort(24).toInt() and 0xFFFF
                        floatData = tag == 3
                        if (size % 2 == 1L) raf.skipBytes(1)
                    } else if (id == "data") {
                        if (channels <= 0 || rate <= 0) throw IOException("The WAV has no format")
                        val bytesPer = bits / 8
                        if (bytesPer !in 2..4 || (floatData && bytesPer != 4)) throw IOException("Unsupported WAV ($bits-bit)")
                        val frameBytes = bytesPer * channels
                        val end = min(raf.filePointer + size, raf.length())
                        val total = (end - raf.filePointer).coerceAtLeast(1)
                        val start = raf.filePointer
                        val buf = ByteArray(frameBytes * 4096)
                        val samples = FloatArray(channels * 4096)
                        while (raf.filePointer < end) {
                            val want = min(buf.size.toLong(), (end - raf.filePointer) / frameBytes * frameBytes).toInt()
                            if (want <= 0) break
                            raf.readFully(buf, 0, want)
                            val n = want / bytesPer
                            for (i in 0 until n) samples[i] = sample(buf, i * bytesPer, bytesPer, floatData)
                            writer.write(samples, n / channels, channels, rate)
                            if (!progress((raf.filePointer - start).toFloat() / total)) throw IOException("Cancelled")
                        }
                        return
                    } else {
                        raf.seek(raf.filePointer + size + (size and 1))
                    }
                }
                throw IOException("The WAV has no audio")
            }
        }

        private fun sample(b: ByteArray, at: Int, bytes: Int, floatData: Boolean): Float = when {
            floatData -> java.lang.Float.intBitsToFloat(
                (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
                    ((b[at + 2].toInt() and 0xFF) shl 16) or (b[at + 3].toInt() shl 24),
            )
            bytes == 2 -> ((b[at].toInt() and 0xFF) or (b[at + 1].toInt() shl 8)) / 32768f
            bytes == 3 -> ((b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or (b[at + 2].toInt() shl 16)) / 8388608f
            else -> ((b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
                ((b[at + 2].toInt() and 0xFF) shl 16) or (b[at + 3].toInt() shl 24)) / 2147483648f
        }
    }

    /** M4A, MP3, FLAC and the rest, through Android's own decoders. */
    private fun decodeWithCodec(input: File, writer: PcmWriter, progress: (Float) -> Boolean) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(input.path)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("No audio in ${input.name}")
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0)
            c.start()
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val info = MediaCodec.BufferInfo()
            var samples = FloatArray(0)
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            if (durationUs > 0 && !progress(ex.sampleTime.toFloat() / durationUs)) throw IOException("Cancelled")
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else if (o >= 0) {
                    val buf = c.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val n = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) info.size / 4 else info.size / 2
                    if (samples.size < n) samples = FloatArray(n)
                    if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                        val fb = buf.asFloatBuffer()
                        for (k in 0 until n) samples[k] = fb.get(k)
                    } else {
                        val sb = buf.asShortBuffer()
                        for (k in 0 until n) samples[k] = sb.get(k) / 32768f
                    }
                    if (n > 0) writer.write(samples, n / channels, channels, rate)
                    c.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    // ---------------------------------------------------------------- encode --

    /**
     * Ogg Opus from the raw PCM, [frames] frames from [startFrame], with a
     * fade of [fadeFrames] at each end (the preview starts mid-song).
     */
    fun encode(
        pcm: File,
        out: File,
        bitrate: Int,
        startFrame: Long = 0,
        frames: Long = pcm.length() / FRAME_BYTES - startFrame,
        fadeFrames: Int = 0,
        progress: (Float) -> Boolean = { true },
    ) {
        val part = File(out.path + ".part")
        part.delete()
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, RATE, 2).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, OPUS_FRAME * FRAME_BYTES * 8)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        var muxer: MediaMuxer? = null
        var muxing = false
        try {
            RandomAccessFile(pcm, "r").use { input ->
                input.seek(startFrame * FRAME_BYTES)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                val mux = MediaMuxer(part.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG).also { muxer = it }
                val info = MediaCodec.BufferInfo()
                val total = frames * FRAME_BYTES
                val buf = ByteArray(OPUS_FRAME * FRAME_BYTES * 8)
                var fed = 0L
                var track = -1
                var inputDone = false
                while (true) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(5_000)
                        if (i >= 0) {
                            val target = codec.getInputBuffer(i)!!
                            target.clear()
                            val at = fed / FRAME_BYTES * 1_000_000 / RATE
                            // Whole 20 ms Opus frames, except the very last block.
                            val room = target.remaining().toLong() / (OPUS_FRAME * FRAME_BYTES) * (OPUS_FRAME * FRAME_BYTES)
                            val want = minOf(buf.size.toLong(), room, total - fed).toInt()
                            val n = if (want > 0) input.read(buf, 0, want) else -1
                            if (n <= 0) {
                                codec.queueInputBuffer(i, 0, 0, at, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                if (fadeFrames > 0) fade(buf, n, fed / FRAME_BYTES, frames, fadeFrames)
                                target.put(buf, 0, n)
                                codec.queueInputBuffer(i, 0, n, at, 0)
                                fed += n
                                if (!progress(fed.toFloat() / total)) throw IOException("Cancelled")
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 5_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.outputFormat)
                        mux.start()
                        muxing = true
                    } else if (o >= 0) {
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (info.size > 0 && muxing && !config) mux.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            muxer?.stop()
            muxing = false
            muxer?.release()
            muxer = null
            if (!part.renameTo(out)) throw IOException("Can't create ${out.name}")
        } finally {
            runCatching { if (muxing) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { codec.stop() }
            codec.release()
            part.delete()
        }
    }

    /** Linear fade in and out over [fade] frames at the ends of a [length]-frame window. */
    private fun fade(buf: ByteArray, n: Int, firstFrame: Long, length: Long, fade: Int) {
        for (k in 0 until n / FRAME_BYTES) {
            val f = firstFrame + k
            val gain = minOf(1.0, f.toDouble() / fade, (length - 1 - f).toDouble() / fade).coerceAtLeast(0.0)
            if (gain >= 1.0) continue
            for (ch in 0..1) {
                val at = k * FRAME_BYTES + ch * 2
                val s = ((buf[at].toInt() and 0xFF) or (buf[at + 1].toInt() shl 8))
                val v = (s * gain).roundToInt()
                buf[at] = v.toByte()
                buf[at + 1] = (v shr 8).toByte()
            }
        }
    }
}
