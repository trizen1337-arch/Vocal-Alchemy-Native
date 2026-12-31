package org.paw.app.social

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.min
import kotlin.math.roundToInt
import org.paw.app.listener.SongMeasure
import org.paw.app.model.Resampler
import org.paw.app.model.pump

/**
 * Turns a mixdown into what the social side uploads: Ogg Opus at 128 kbps for
 * the song and a 30-second preview at 96 kbps. The master the studio exported
 * stays on the phone untouched; this only reads it.
 *
 * One thread reads the song into raw stereo 16-bit at 48 kHz (Opus only runs
 * at 48 kHz) and then makes the preview; another encodes the song right
 * behind it. So the whole takes no longer than the slower of the two.
 */
object OpusExport {
    const val RATE = 48_000
    const val SONG_BITRATE = 128_000
    const val PREVIEW_BITRATE = 96_000
    const val PREVIEW_MS = 30_000L
    private const val FRAME_BYTES = 4 // stereo, 16-bit
    private const val OPUS_FRAME = 960 // 20 ms at 48 kHz

    /** [peaks] is the song's shape: [BARS] letters or digits, 0 silent to z loudest. [facts] is what was measured of the sound, for Barvis. */
    data class Made(val song: File, val preview: File, val durationMs: Long, val peaks: String, val facts: String? = null, /** When it hits, for its cover to move with. */ val hits: String = "", /** Why the sound map isn't in [facts], in a word (SongMeasure), or null. */ val mapless: String? = null, /** How often it was measured. */ val measured: Int = 0)
    const val BARS = 120

    private class Stopped : IOException("Cancelled")

    /** The whole job for one mixdown. [progress] runs 0..1 and returns false to cancel. */
    fun make(input: File, workDir: File, withPreview: Boolean = true, progress: (Float) -> Boolean = { true }): Made {
        workDir.mkdirs()
        val pcm = Growing(File(workDir, "upload.pcm"))
        val song = File(workDir, "song.opus")
        val preview = File(workDir, "preview.opus")
        val stop = AtomicBoolean()
        val over = AtomicLong() // when the song itself was done
        val beside = Executors.newSingleThreadExecutor()
        try {
            val reading = beside.submit(Callable {
                // Measured while it is read, before anything is made of it. A beat has no use for it.
                val facts = if (withPreview) measure() else null
                val frames = pcm.use { sink -> decode(input, sink, facts) { p -> pcm.share = p; !stop.get() } }
                if (frames < RATE) throw IOException("it is shorter than a second")
                val shape = peaks(pcm.file)
                if (withPreview) {
                    val window = PREVIEW_MS * RATE / 1000
                    // From about a third of the way in, where a hook usually is.
                    val start = if (frames <= window) 0L else min((frames * 0.3).toLong(), frames - window)
                    encode(pcm.file, preview, PREVIEW_BITRATE, startFrame = start, frames = min(window, frames), fadeFrames = RATE / 2) { !stop.get() }
                }
                val hits = if (withPreview) runCatching { Hits.of(pcm.file) }.getOrDefault("") else ""
                Read(frames, shape, hits, facts?.let { ears(it, pcm.file) { !stop.get() && over.get().let { t -> t == 0L || System.nanoTime() - t < WAIT_NS } } })
            })
            val writing = runCatching { encode(pcm.file, song, SONG_BITRATE, behind = pcm) { p -> progress(p * 0.98f) } }
            if (writing.isFailure) stop.set(true)
            over.set(System.nanoTime())
            val (frames, shape, hits, heard) = try {
                reading.get()
            } catch (e: ExecutionException) {
                // What was wrong with the file says more than what came of it.
                throw e.cause?.takeIf { it !is Stopped } ?: writing.exceptionOrNull() ?: e
            }
            writing.getOrThrow()
            if (!looksLikeOggOpus(song) || (withPreview && !looksLikeOggOpus(preview))) throw IOException("the Opus file didn't come out right")
            progress(1f)
            return Made(song, preview, frames * 1000 / RATE, shape, heard?.facts, hits, heard?.why, heard?.tries ?: 0)
        } finally {
            beside.shutdown()
            pcm.file.delete()
        }
    }

    private data class Read(val frames: Long, val shape: String, val hits: String, val heard: Heard?)
    /** What came of the measuring: the numbers, why the map isn't among them, and how often it was tried. */
    internal class Heard(val facts: String?, val why: String?, val tries: Int)
    /** So long the second try may keep a song waiting that is ready to go. */
    private const val WAIT_NS = 5_000_000_000L
    internal var measure: () -> SongMeasure = { SongMeasure { System.nanoTime() / 1e6 } }

    /** The end of the [first] measuring. If it failed, once more from the raw song, as long as [on] says there is time. */
    internal fun ears(first: SongMeasure, raw: File, on: () -> Boolean): Heard {
        val facts = first.finish()
        val why = first.why ?: return Heard(facts, null, 1)
        // Nothing to hear is an answer, a broken file stays broken, and a phone that is too slow stays that too.
        if (why in listOf(SongMeasure.SHORT, SongMeasure.SILENT, SongMeasure.DAMAGED, SongMeasure.TIME)) return Heard(facts, why, 1)
        return try {
            val again = measure()
            val buf = ByteArray(FRAME_BYTES * 4096); val seen = FloatArray(2 * 4096)
            raw.inputStream().buffered(1 shl 16).use { s ->
                while (again.why == null) {
                    val n = s.readNBytes(buf, 0, buf.size)
                    if (n < FRAME_BYTES) break
                    val shorts = ByteBuffer.wrap(buf, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    for (i in 0 until n / 2) seen[i] = shorts.get(i) / 32768f
                    again.add(seen, n / FRAME_BYTES)
                    if (!on()) again.stop(SongMeasure.TIME)
                }
            }
            val second = again.finish()
            Heard(second ?: facts, again.why, 2)
        } catch (e: Throwable) { Heard(facts, why, 2) }
    }

    /** The raw song while it is still being read, so [encode] can follow behind. */
    internal class Growing(val file: File) : OutputStream() {
        private val out = file.outputStream()
        private val lock = ReentrantLock()
        private val more = lock.newCondition()
        private var bytes = 0L
        private var over = false
        /** How much of the song this is. */
        @Volatile var share = 0f

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            lock.withLock { bytes += len; more.signalAll() }
        }
        override fun close() {
            out.close()
            lock.withLock { over = true; more.signalAll() }
        }
        /** Waits until [upTo] bytes are there or no more will come, and says how many there are. */
        fun reach(upTo: Long): Long = lock.withLock { while (bytes < upTo && !over) more.await(); bytes }
        /** How many bytes it will be, as far as anyone can tell. */
        fun size(): Long = lock.withLock { if (over || share <= 0f) bytes else (bytes / share).toLong() }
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

    /** Writes [input] as raw stereo 16-bit 48 kHz to [sink]; returns the frame count. */
    internal fun decode(input: File, sink: OutputStream, facts: SongMeasure? = null, progress: (Float) -> Boolean = { true }): Long {
        val writer = PcmWriter(sink, facts)
        if (WavReader.isWav(input)) WavReader.read(input, writer, progress) else decodeWithCodec(input, writer, progress)
        writer.finish()
        return writer.frames
    }

    /** Collects sound at any rate and writes 48 kHz stereo shorts. [facts] gets to see all of it, louder than a short can hold where it is. */
    internal class PcmWriter(private val sink: OutputStream, private val facts: SongMeasure? = null) {
        private var seen = FloatArray(0)
        var frames = 0L
            private set
        private val bytes = ByteArray(FRAME_BYTES * 4096)
        private var fill = 0
        private var resampler: Resampler? = null
        private var from = 0 to 0
        private var pair = FloatArray(0)

        /** [n] bytes that are stereo shorts at 48 kHz already. */
        fun write(ready: ByteArray, n: Int) {
            flush()
            sink.write(ready, 0, n)
            frames += n / FRAME_BYTES
            if (facts != null) {
                val count = n / 2
                if (seen.size < count) seen = FloatArray(count)
                val shorts = ByteBuffer.wrap(ready, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                for (i in 0 until count) seen[i] = shorts.get(i) / 32768f
                facts.add(seen, count / 2)
            }
        }

        /** [count] frames of interleaved floats with [channels] channels at [rate]. Past the first two, channels are left out. */
        fun write(samples: FloatArray, count: Int, channels: Int, rate: Int) {
            if (count == 0) return
            val ch = min(channels, 2)
            var src = samples
            if (channels > 2) {
                if (pair.size < count * 2) pair = FloatArray(count * 2)
                for (i in 0 until count) { pair[i * 2] = samples[i * channels]; pair[i * 2 + 1] = samples[i * channels + 1] }
                src = pair
            }
            if (rate == RATE) return put(src, count, ch)
            if (from != rate to ch) {
                resampler?.finish()
                // Flat to 19 kHz, which is about where Opus stops too.
                resampler = Resampler(ch, rate, RATE, stopband = 75.0, passband = 0.86) { b, n -> put(b, n / ch, ch) }
                from = rate to ch
            }
            resampler!!.process(src, count)
        }

        private fun put(src: FloatArray, count: Int, ch: Int) {
            var o = fill
            for (i in 0 until count) {
                val l = short(src[i * ch])
                val r = if (ch == 2) short(src[i * 2 + 1]) else l
                bytes[o] = l.toByte()
                bytes[o + 1] = (l shr 8).toByte()
                bytes[o + 2] = r.toByte()
                bytes[o + 3] = (r shr 8).toByte()
                o += FRAME_BYTES
                if (o == bytes.size) { sink.write(bytes, 0, o); o = 0 }
            }
            fill = o
            frames += count
            if (facts == null) return
            if (ch == 2) return facts.add(src, count)
            if (seen.size < count * 2) seen = FloatArray(count * 2)
            for (i in 0 until count) { seen[i * 2] = src[i]; seen[i * 2 + 1] = src[i] }
            facts.add(seen, count)
        }

        private fun short(v: Float): Int {
            val x = v * 32767f
            return if (x >= 32767f) 32767 else if (x <= -32767f) -32767 else if (x >= 0f) (x + 0.5f).toInt() else (x - 0.5f).toInt()
        }

        private fun flush() {
            if (fill > 0) sink.write(bytes, 0, fill)
            fill = 0
        }

        fun finish() {
            resampler?.finish()
            resampler = null
            from = 0 to 0
            flush()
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
                            if (bytesPer == 2 && channels == 2 && rate == RATE) writer.write(buf, want)
                            else {
                                val n = want / bytesPer
                                for (i in 0 until n) samples[i] = sample(buf, i * bytesPer, bytesPer, floatData)
                                writer.write(samples, n / channels, channels, rate)
                            }
                            if (!progress((raf.filePointer - start).toFloat() / total)) throw Stopped()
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
            var samples = FloatArray(0)
            var shorts = ShortArray(0)
            c.pump(
                feed = { i ->
                    val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                    if (n < 0) c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else {
                        c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                        if (!progress(if (durationUs > 0) (ex.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f) else 0f)) throw Stopped()
                        ex.advance()
                    }
                    n >= 0
                },
                onFormat = {
                    val f = c.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                },
                take = { o, info ->
                    val buf = c.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val n = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) info.size / 4 else info.size / 2
                    if (samples.size < n) { samples = FloatArray(n); shorts = ShortArray(n) }
                    if (encoding == AudioFormat.ENCODING_PCM_FLOAT) buf.asFloatBuffer().get(samples, 0, n)
                    else {
                        buf.asShortBuffer().get(shorts, 0, n)
                        for (k in 0 until n) samples[k] = shorts[k] / 32768f
                    }
                    if (n > 0) writer.write(samples, n / channels, channels, rate)
                },
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    // ---------------------------------------------------------------- encode --

    /**
     * Ogg Opus from the raw PCM, [frames] frames from [startFrame], with a
     * fade of [fadeFrames] at each end (the preview starts mid-song). Given
     * [behind], it follows a file that is still being written, to its end.
     */
    private fun encode(
        pcm: File,
        out: File,
        bitrate: Int,
        startFrame: Long = 0,
        frames: Long = Long.MAX_VALUE / FRAME_BYTES,
        fadeFrames: Int = 0,
        behind: Growing? = null,
        progress: (Float) -> Boolean,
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
                val total = frames * FRAME_BYTES
                val buf = ByteArray(OPUS_FRAME * FRAME_BYTES * 8)
                var fed = 0L
                var track = -1
                codec.pump(
                    feed = { i ->
                        val target = codec.getInputBuffer(i)!!
                        target.clear()
                        val at = fed / FRAME_BYTES * 1_000_000 / RATE
                        // Whole 20 ms Opus frames, except the very last block.
                        val room = target.remaining().toLong() / (OPUS_FRAME * FRAME_BYTES) * (OPUS_FRAME * FRAME_BYTES)
                        var want = minOf(buf.size.toLong(), room, total - fed)
                        if (behind != null) want = min(want, behind.reach(fed + want) - fed)
                        val n = if (want > 0) input.read(buf, 0, want.toInt()) else -1
                        if (n <= 0) codec.queueInputBuffer(i, 0, 0, at, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else {
                            if (fadeFrames > 0) fade(buf, n, fed / FRAME_BYTES, frames, fadeFrames)
                            target.put(buf, 0, n)
                            codec.queueInputBuffer(i, 0, n, at, 0)
                            fed += n
                            if (!progress((fed.toFloat() / (behind?.size() ?: total).coerceAtLeast(1)).coerceAtMost(1f))) throw Stopped()
                        }
                        n > 0
                    },
                    onFormat = {
                        track = mux.addTrack(codec.outputFormat)
                        mux.start()
                        muxing = true
                    },
                    take = { o, info ->
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (info.size > 0 && muxing && !config) mux.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    },
                )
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
