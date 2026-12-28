package org.paw.app.model

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What goes from one studio to the next in a song made together. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class SharedSongTest {
    private fun words(who: String, heading: String, body: String) = SharedWords("w", who, heading, body)

    @Test
    fun collaborationUsesADistinctFolderWithOnlyReferencedAudio() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ProjectStore(context, File(context.cacheDir, "collab-test"))
        val clip = Clip(id = 1, take = "audio/lead.wav", srcStart = 0, length = 48000, start = 0)
        val track = Track(id = 1, name = "Lead", inputDevice = InputDevice.None, inputMode = INPUT_NONE, clips = listOf(clip))
        val source = store.createFrom(Song(name = "Six bars", tracks = listOf(track), nextTrackId = 2, nextClipId = 2))
        wav(File(source, clip.take), 1, 48000, 0.5f)
        wav(File(source, "audio/spare.wav"), 1, 800, 0.5f)
        val copy = store.copyForCollab(source, "Six bars")
        assertTrue(copy != source)
        assertTrue(store.load(copy)!!.uid != store.load(source)!!.uid)
        assertEquals(listOf("lead.wav"), store.audioDir(copy).list()!!.toList())
        File(copy, clip.take).writeText("changed")
        assertTrue(File(source, clip.take).length() > 48000)
        assertTrue(SharedLink.of(source) == null)
    }

    @Test
    fun aNewPartGoesToTheEnd() {
        assertEquals("[Verse: Ann]\none\ntwo", mergedWords("", listOf(words("Ann", "Verse", "one\ntwo\n"))))
        assertEquals("mine\n\n[Hook: Ann]\none\n\n[Verse: Bob]\ntwo", mergedWords("mine\n\n", listOf(words("Ann", "Hook", "one"), words("Bob", "Verse", "two"))))
    }

    @Test
    fun thePartOfTheSamePersonIsReplacedWhereItStands() {
        val was = "intro\n\n[Hook: Ann]\none\ntwo\n\n[Verse: Bob]\nthree"
        assertEquals("intro\n\n[Hook: Ann]\nbetter\n\n[Verse: Bob]\nthree", mergedWords(was, listOf(words("Ann", "hook", "better"))))
        assertEquals("intro\n\n[Hook: Ann]\none\ntwo\n\n[Verse: Bob]\nfour\nfive", mergedWords(was, listOf(words("Bob", "Verse", "four\nfive"))))
        // Somebody else's hook isn't hers.
        assertTrue(mergedWords(was, listOf(words("Cat", "Hook", "x"))).endsWith("three\n\n[Hook: Cat]\nx"))
    }

    @Test
    fun linesThatAreTimedKeepTheirTimes() {
        val song = Song(name = "x", lyrics = "[Hook: Ann]\none\n\n[Verse: Bob]\nthree", lyricCues = listOf(LyricCue(1, 0, 48_000), LyricCue(4, 96_000, 0)))
        val text = mergedWords(song.lyrics, listOf(words("Cat", "Bridge", "new")))
        assertEquals(song.lyricCues, song.cuesFor(text))
        // A part grows in the middle: what comes after it moves along.
        assertEquals(listOf(LyricCue(1, 0, 48_000), LyricCue(5, 96_000, 0)), song.cuesFor(mergedWords(song.lyrics, listOf(words("Ann", "Hook", "one\ntwo")))))
    }

    private fun wav(f: File, channels: Int, frames: Int, loud: Float) {
        val b = java.nio.ByteBuffer.allocate(44 + frames * channels * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + frames * channels * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(3).putShort(channels.toShort()).putInt(48_000).putInt(48_000 * channels * 4).putShort((channels * 4).toShort()).putShort(32)
        b.put("data".toByteArray()).putInt(frames * channels * 4)
        for (i in 0 until frames) for (c in 0 until channels) b.putFloat(loud * kotlin.math.sin(i * (0.03 + c * 0.01)).toFloat())
        f.writeBytes(b.array())
    }

    @Test
    fun aRecordingComesBackAsLongAndAsLoud() {
        val dir = File.createTempFile("shared", "").let { it.delete(); it.mkdirs(); it }
        // A voice as quiet as a phone records it, and a beat over the top.
        for ((channels, loud) in listOf(1 to 0.0005f, 2 to 1.4f, 1 to 0f)) {
            val a = File(dir, "a.wav"); val sent = File(dir, "b.wav"); val back = File(dir, "c.wav")
            wav(a, channels, 70_001, loud)
            val p = packTake(a, sent)
            assertEquals(70_001L, p.frames); assertEquals(channels, p.channels)
            assertEquals(70_001L, wavLength(sent))
            unpackTake(sent, back, p)
            assertEquals(70_001L, wavLength(back))
            assertTrue("$loud came back ${farthest(a, back)} off", farthest(a, back) <= maxOf(loud, 1e-6f) * 1e-5f)
        }
        // A clap is shorter than a codec likes.
        val clap = File(dir, "clap.wav"); wav(clap, 1, 900, 0.3f)
        val padded = File(dir, "padded.wav"); val whole = File(dir, "whole.wav"); val was = packTake(clap, padded)
        assertEquals(48_000L, wavLength(padded)); unpackTake(padded, whole, was); assertEquals(900L, wavLength(whole))
        // A codec gave less than it got, and in two channels.
        val short = File(dir, "short.wav"); wav(short, 2, 60_000, 0.5f)
        val out = File(dir, "d.wav"); unpackTake(short, out, Packed(70_001, 1, 2f))
        assertEquals(70_001L, wavLength(out))
        dir.deleteRecursively()
    }

    @Test
    fun theSongIsForEverybodyAndTheMicrophoneIsOnesOwn() {
        val mic = InputDevice.Usb("Scarlett")
        val mine = Song(
            name = "Late train 2", micBoostDb = 40f, clickEnabled = true, loopEnabled = true, lyrics = "x",
            tracks = listOf(
                Track(id = 1, name = "Beat", inputDevice = InputDevice.None, inputMode = INPUT_NONE, backing = true, uid = "t1", clips = listOf(Clip(id = 1, take = "audio/beat.wav", srcStart = 0, length = 96_000, start = 0, uid = "c1"))),
                Track(id = 2, name = "Voice", inputDevice = mic, inputMode = INPUT_CH1, armed = true, solo = true, uid = "t2", clips = listOf(Clip(id = 2, take = "audio/v.wav", srcStart = 0, length = 48_000, start = 0, uid = "c2"))),
            ),
            nextTrackId = 3, nextClipId = 3, takeOrigins = mapOf("audio/v.wav" to 0L, "audio/old.wav" to 9L),
        )
        val text = mine.sharedText("Late train")
        assertEquals(setOf("beat.wav", "v.wav"), mine.sharedTakes().toSet())
        for (word in listOf("Scarlett", "old.wav", "micBoost", "clickEnabled")) assertTrue(word, word !in text)
        assertEquals(printOf(text), printOf(mine.copy(name = "Another", micBoostDb = 3f, loopEnabled = false).sharedText("Late train")))
        // Back on the same phone, and on somebody else's.
        val here = sharedSong(text, setOf("audio/beat.wav", "audio/v.wav"), mine, InputDevice.Mic, 16f)
        assertEquals(mic, here.track(2)!!.inputDevice); assertTrue(here.track(2)!!.armed); assertEquals(40f, here.micBoostDb)
        val there = sharedSong(text, setOf("audio/beat.wav"), null, InputDevice.Mic, 16f)
        assertEquals(InputDevice.Mic, there.track(2)!!.inputDevice); assertEquals(16f, there.micBoostDb); assertEquals("Late train", there.name)
        assertEquals(printOf(text), printOf(here.sharedText("Late train")))
        assertTrue(runCatching { sharedSong("{\"tracks\":1}", emptySet(), null, InputDevice.Mic, 0f) }.exceptionOrNull() is java.io.IOException)
    }
}
