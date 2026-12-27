package org.paw.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.*

/**
 * The older half of tools/move_check.sh, compiled into the version people have
 * (alpha 26), with that version's own code: it makes a song, takes in another
 * one, and says afterwards whether both are still its own.
 */
@RunWith(AndroidJUnit4::class)
class OldSongs {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = ProjectStore(context)

    private fun wav(seconds: Double, seed: Int, channels: Int = 1): ByteArray {
        val data = ByteArray((seconds * 48_000).toInt() * channels * 2) { ((it * 31 * seed) xor (it ushr 3)).toByte() }
        fun n(v: Int, k: Int) = ByteArray(k) { (v ushr (8 * it)).toByte() }
        return "RIFF".toByteArray() + n(36 + data.size, 4) + "WAVEfmt ".toByteArray() + n(16, 4) + n(1, 2) + n(channels, 2) + n(48_000, 4) +
            n(96_000 * channels, 4) + n(2 * channels, 2) + n(16, 2) + "data".toByteArray() + n(data.size, 4) + data
    }

    @Test fun makesSongs() {
        assertEquals("com.vocalalchemy.nativealpha", context.packageName)
        store.create("South Wicked", InputDevice.Mic)
        val dir = store.dirFor("South Wicked")
        for (k in 1..3) File(dir, "audio/take_${k}_t1.wav").writeBytes(wav(2.0, 10 + k))
        File(dir, "audio/edit-20261225-101010-a.wav").writeBytes(wav(1.0, 3))
        File(dir, "audio/import_beat.wav").writeBytes(wav(3.0, 5, 2))
        File(dir, "mixdowns").mkdirs(); File(dir, "mixdowns/South Wicked 25 Dec 10.10.wav").writeBytes(wav(1.5, 9, 2))
        File(dir, "deivox.json").writeText("""{"beat":{"id":"b1","title":"Night","by":"prod","name":"Prod"}}""")
        val font = SoundStore(context, store.root).import(ByteArrayInputStream(context.assets.open("starter.sf2").use { a -> ByteArray(400_000).also { var n = 0; while (n < it.size) { val r = a.read(it, n, it.size - n); if (r < 0) break; n += r } } }), "My Rhodes.sf2")
        store.save(dir, Song(
            name = "South Wicked", nextTrackId = 4, nextClipId = 6, nextPatternId = 3, nextSampleId = 3, tempoBpm = 93.7f, countInBars = 2, lyrics = "line one\nline two",
            tracks = listOf(
                Track(id = 1, name = "Lead", inputDevice = InputDevice.Mic, gain = 0.8f, pan = -0.25f, effects = listOf(Effect("builtin:paw_comp", listOf(-24.5f, 3f, 10f, 120f, 5.1f), mix = 0.7f)),
                    clips = listOf(Clip(1, "audio/take_3_t1.wav", 480, 48_000, 0, fadeIn = 480, gain = 2.5f), Clip(2, "audio/edit-20261225-101010-a.wav", 0, 24_000, 96_000))),
                Track(id = 2, name = "Beat", kind = TRACK_BEAT, inputDevice = InputDevice.None, inputMode = INPUT_NONE,
                    samples = listOf(Sample(1, "Kick", "kit/trap-1/00.wav", 0, 12_000), Sample(2, "Chop", "audio/import_beat.wav", 100, 5_000, pitch = -3f)), clips = listOf(Clip(3, "", 0, 192_000, 0, pattern = 1))),
                Track(id = 3, name = "Keys", kind = TRACK_INSTRUMENT, inputDevice = InputDevice.None, inputMode = INPUT_NONE, sound = Sound(font.id, 0, 4, "Rhodes"), clips = listOf(Clip(4, "", 0, 96_000, 0, pattern = 2))),
            ),
            patterns = listOf(Pattern(1, "Groove", 2, hits = listOf(Hit(1, 0), Hit(2, 960, 0.5f))), Pattern(2, "Chords", 3, notes = listOf(Note(0, 960, 60), Note(960, 480, 64, 90)))),
            takeOrigins = (1..3).associate { "audio/take_${it}_t1.wav" to 0L }, takeGains = mapOf("audio/take_3_t1.wav" to 2.5f),
            renders = mapOf("audio/edit-20261225-101010-a.wav" to Render("audio/take_1_t1.wav", 0, 48_000, 2f, 0.5f)),
        ))
        store.saveRacks(listOf(Rack("My lead", listOf(Effect("builtin:paw_comp", listOf(-20f, 2f, 5f, 80f, 0f))))))
        // Songs with everything there is today, brought here by the script: in this app's folder, and this app's files.
        for (d in File("/data/local/tmp/moving").listFiles { f -> f.isDirectory }.orEmpty()) d.copyRecursively(store.dirFor(d.name), overwrite = true)
        assertEquals(setOf("South Wicked", "Everything in it"), store.list().map { it.name }.toSet())
    }

    @Test fun stillHasThem() {
        assertEquals(setOf("South Wicked", "Everything in it"), store.list().map { it.name }.toSet())
        for (n in listOf("South Wicked", "Everything in it")) assertTrue(n, store.opens(store.dirFor(n)) && store.load(store.dirFor(n)) != null)
        assertEquals(3, store.load(store.dirFor("South Wicked"))!!.takeOrigins.size)
    }
}
