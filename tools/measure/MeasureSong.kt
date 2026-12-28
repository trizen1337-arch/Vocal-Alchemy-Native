package org.paw.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.*

/**
 * The song that tools/measure/measure.py times the app with: twenty voices in
 * racks over a beat, eighty clips, a minute and a half. Not part of the
 * ordinary run; the workflow puts it beside the other phone tests.
 */
@RunWith(AndroidJUnit4::class)
class MeasureSong {
    private fun wav(file: File, seconds: Int, hz: Double) {
        val n = seconds * 48_000
        val b = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(48_000).putInt(96_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) {
            val t = i / 48_000.0
            val s = (t % 0.25) / 0.25
            val on = if (t % 2.0 < 1.7) minOf(1.0, s / 0.06) * exp(-2.0 * s) else 0.0
            b.putShort((6_000 * on * (sin(2 * PI * hz * t) + 0.5 * sin(4 * PI * hz * t) + 0.25 * sin(10 * PI * hz * t))).toInt().toShort())
        }
        file.writeBytes(b.array())
    }

    @Test
    fun makesTheSongs() {
        val store = ProjectStore(InstrumentationRegistry.getInstrumentation().targetContext)
        val racks = VocalRack.entries
        for (i in 1..12) store.createVocalSession(InputDevice.Mic, "Small song $i")
        store.create("Big song", InputDevice.Mic)
        val dir = store.dirFor("Big song")
        val audio = store.audioDir(dir)
        for (k in 0 until 6) wav(File(audio, "take_$k.wav"), 90, 110.0 * (k + 2) / 2)
        val plain = store.load(dir)!!
        var id = 1
        val piece = 90L * 48_000 / 4
        val tracks = (1..21).map { t ->
            val clips = (0 until 4).map { Clip(id++, "audio/take_${t % 6}.wav", it * piece, piece - 2_400, it * piece, fadeIn = 480, fadeOut = 480) }
            val track = Track(t, if (t == 1) "Beat" else "Voice ${t - 1}", inputDevice = if (t == 1) InputDevice.None else InputDevice.Mic, gain = 0.2f, clips = clips, backing = t == 1)
            if (t == 1) track else track.withRack(racks[t % racks.size].rack())
        }
        store.save(dir, plain.copy(tracks = tracks, nextTrackId = 22, nextClipId = id, master = vocalSession("x", InputDevice.Mic).master).withUids())
        check(store.load(dir)!!.tracks.size == 21)
    }
}
