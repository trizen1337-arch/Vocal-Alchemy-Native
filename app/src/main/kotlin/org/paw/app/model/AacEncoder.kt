package org.paw.app.model

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val WAV_HEADER = 44L

/**
 * Encodes one of our own 16-bit stereo mixdowns ([wav]) to AAC in [out].
 * Blocking. The result is opened again and its length compared before this
 * returns; anything wrong throws and leaves no file. [progress] gets 0..1 and
 * returns false to cancel, which also throws.
 */
fun encodeM4a(wav: File, out: File, sampleRate: Int, bitrate: Int = 256_000, progress: (Float) -> Boolean) {
    val part = File(out.path + ".part")
    val total = wav.length() - WAV_HEADER
    if (total <= 0) throw IOException("Nothing to encode")
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
    }
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    var muxer: MediaMuxer? = null
    var muxing = false
    try {
        RandomAccessFile(wav, "r").use { input ->
            input.seek(WAV_HEADER)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val mux = MediaMuxer(part.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val info = MediaCodec.BufferInfo()
            val buf = ByteArray(1 shl 14)
            var fed = 0L
            var track = -1
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val target = codec.getInputBuffer(i)!!
                        target.clear()
                        val at = fed / 4 * 1_000_000 / sampleRate
                        // Whole stereo frames only.
                        val want = minOf(buf.size.toLong(), target.remaining().toLong() / 4 * 4, total - fed).toInt()
                        val n = if (want > 0) input.read(buf, 0, want) else -1
                        if (n <= 0) {
                            codec.queueInputBuffer(i, 0, 0, at, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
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
                    if (info.size > 0 && muxing && !config) {
                        mux.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
        muxer?.stop()
        muxing = false
        muxer?.release()
        muxer = null
        val made = durationUs(part)
        val expected = total / 4 * 1_000_000 / sampleRate
        if (abs(made - expected) > TimeUnit.MILLISECONDS.toMicros(250)) throw IOException("The M4A didn't verify")
        if (!part.renameTo(out)) throw IOException("Can't create ${out.name}")
    } finally {
        runCatching { if (muxing) muxer?.stop() }
        runCatching { muxer?.release() }
        runCatching { codec.stop() }
        codec.release()
        part.delete()
    }
}

/** Length of the first audio track of [file]. */
private fun durationUs(file: File): Long {
    val ex = MediaExtractor()
    try {
        ex.setDataSource(file.path)
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) return f.getLong(MediaFormat.KEY_DURATION)
        }
        return 0
    } finally {
        ex.release()
    }
}
