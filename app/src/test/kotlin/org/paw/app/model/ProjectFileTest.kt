package org.paw.app.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.snap.ShadowEngine
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A song into a file on one phone and out of it on another, and everything
 *  that can be wrong with a file from elsewhere. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [ShadowEngine::class])
class ProjectFileTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var base: File
    private lateinit var here: ProjectStore
    private lateinit var there: ProjectStore

    @Before
    fun setUp() {
        base = File.createTempFile("projects", "").apply { delete(); mkdirs() }
        here = ProjectStore(context, File(base, "here"))
        there = ProjectStore(context, File(base, "there"))
    }

    @After
    fun tearDown() { base.deleteRecursively() }

    private fun wav(seconds: Double, seed: Int = 1, channels: Int = 1): ByteArray {
        val frames = (seconds * 48_000).toInt()
        val data = ByteArray(frames * channels * 2) { ((it * 31 * seed) xor (it ushr 3)).toByte() }
        fun n(v: Int, k: Int) = ByteArray(k) { (v ushr (8 * it)).toByte() }
        return "RIFF".toByteArray() + n(36 + data.size, 4) + "WAVEfmt ".toByteArray() + n(16, 4) + n(1, 2) + n(channels, 2) + n(48_000, 4) +
            n(96_000 * channels, 4) + n(2 * channels, 2) + n(16, 2) + "data".toByteArray() + n(data.size, 4) + data
    }

    private fun sounds(at: ProjectStore) = SoundStore(context, at.root)
    private fun opener(at: ProjectStore) = ProjectOpener(at, sounds(at), KitStore(context))

    /** A song with something of everything in it. */
    private fun song(name: String = "South Wicked"): File {
        here.create(name, InputDevice.Mic)
        val dir = here.dirFor(name)
        File(dir, "audio/take_1_t1.wav").writeBytes(wav(2.0))
        File(dir, "audio/edit-20261225-101010-a.wav").writeBytes(wav(1.0, 3))
        File(dir, "audio/import_beat.wav").writeBytes(wav(3.0, 5, 2))
        File(dir, "audio/unused.wav").writeBytes(wav(0.5, 7))
        File(dir, "deivox.json").writeText("""{"beat":{"id":"b1","title":"Night","by":"prod","name":"Prod"},"goal":"answer","battle":"x"}""")
        val font = sounds(here).import(ByteArrayInputStream(ByteArray(9000) { it.toByte() }), "My Rhodes.sf2")
        val vocal = Track(
            id = 1, name = "Lead", inputDevice = InputDevice.Usb("Scarlett 2i2"), inputMode = INPUT_CH2, armed = true, monitor = true, gain = 0.8f, pan = -0.25f,
            clips = listOf(
                Clip(1, "audio/take_1_t1.wav", 480, 48_000, 0, fadeIn = 480, gain = 2.5f),
                Clip(2, "audio/edit-20261225-101010-a.wav", 0, 24_000, 96_000),
            ),
            effects = listOf(Effect("builtin:paw_comp", listOf(-24.5f, 3f, 10f, 120f, 5.1f), mix = 0.7f)),
        )
        val beat = Track(id = 2, name = "Beat", kind = TRACK_BEAT, inputDevice = InputDevice.None, inputMode = INPUT_NONE,
            samples = listOf(Sample(1, "Kick", "kit/trap-1/00.wav", 0, 12_000), Sample(2, "Chop", "audio/import_beat.wav", 100, 5_000, pitch = -3f)),
            clips = listOf(Clip(3, "", 0, 192_000, 0, pattern = 1)))
        val keys = Track(id = 3, name = "Keys", kind = TRACK_INSTRUMENT, inputDevice = InputDevice.None, inputMode = INPUT_NONE,
            sound = Sound(font.id, 0, 4, "Rhodes"), clips = listOf(Clip(4, "", 0, 96_000, 0, pattern = 2)))
        here.save(dir, Song(
            name = name, tracks = listOf(vocal, beat, keys), nextTrackId = 4, nextClipId = 5, nextPatternId = 3, nextSampleId = 3,
            patterns = listOf(Pattern(1, "Groove", 2, hits = listOf(Hit(1, 0), Hit(2, 960, 0.5f))), Pattern(2, "Chords", 3, notes = listOf(Note(0, 960, 60), Note(960, 480, 64, 90)))),
            tempoBpm = 93.7f, micBoostDb = 24f, clickEnabled = true, countInBars = 2, lyrics = "line one\n“two” — ünï",
            takeOrigins = mapOf("audio/take_1_t1.wav" to 5L, "audio/unused.wav" to 9L), takeGains = mapOf("audio/take_1_t1.wav" to 2.5f),
            renders = mapOf("audio/edit-20261225-101010-a.wav" to Render("audio/take_1_t1.wav", 0, 48_000, 2f, 0.5f)),
            master = Track(id = MASTER_TRACK_ID, name = "Master", inputDevice = InputDevice.None, inputMode = INPUT_NONE, gain = 0.9f),
        ))
        return dir
    }

    private fun pack(dir: File, fonts: Boolean = true, spare: Boolean = false, from: ProjectStore = here): ByteArray {
        val packer = ProjectPacker(from, sounds(from))
        val out = ByteArrayOutputStream()
        packer.pack(dir, packer.look(dir)!!, fonts, spare, "test", out)
        return out.toByteArray()
    }

    private fun feed(b: ByteArray, some: Int = 7_001) = ByteArrayInputStream(b).let { s -> Feed { to, at, n -> s.read(to, at, minOf(n, some)) } }
    private fun open(b: ByteArray, at: ProjectStore = there, input: InputDevice = InputDevice.Mic) = opener(at).open(feed(b), input)

    private fun refused(b: ByteArray, why: String) {
        val before = there.root.walkTopDown().map { it.path }.filter { !it.endsWith("there") }.toSet()
        try {
            open(b)
            fail("It was let in: $why")
        } catch (e: IOException) {
            assertTrue("“${e.message}” isn't about $why", why.lowercase() in e.message!!.lowercase())
        }
        assertEquals("Nothing is left behind", before, there.root.walkTopDown().map { it.path }.filter { !it.endsWith("there") }.toSet())
    }

    /** The files of [b] in order. */
    private fun files(b: ByteArray): LinkedHashMap<String, ByteArray> = LinkedHashMap<String, ByteArray>().also { all ->
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) { val e = z.nextEntry ?: break; all[e.name] = z.readBytes() } }
    }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** [all] as a project file, whatever the manifest says about them unless [honest]. */
    private fun again(all: Map<String, ByteArray>, honest: Boolean = true, change: (JSONObject) -> Unit = {}): ByteArray {
        val m = JSONObject(all.getValue("manifest.json").decodeToString())
        if (honest) m.put("files", JSONArray(all.filterKeys { it != "manifest.json" }.map { (k, v) -> JSONObject().put("path", k).put("bytes", v.size).put("sha256", sha(v)).put("name", "x") }))
        change(m)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.setMethod(ZipOutputStream.STORED)
            for ((k, v) in mapOf("manifest.json" to m.toString().toByteArray()) + all.filterKeys { it != "manifest.json" }) {
                z.putNextEntry(ZipEntry(k).apply { size = v.size.toLong(); compressedSize = size; crc = java.util.zip.CRC32().also { it.update(v) }.value })
                z.write(v)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun withSong(b: ByteArray, change: (JSONObject) -> Unit): ByteArray {
        val all = files(b)
        all["project.json"] = JSONObject(all.getValue("project.json").decodeToString()).also(change).toString().toByteArray()
        return again(all)
    }

    @Test fun aSongComesOutOnAnotherPhoneAsItWentIn() {
        val dir = song()
        val b = pack(dir)
        val card = opener(there).peek(feed(b))
        assertEquals(listOf("South Wicked", 3, 93.7f), listOf(card.name, card.tracks, card.bpm))
        val r = open(b, input = InputDevice.Usb("Their box"))
        assertEquals("South Wicked", r.name)
        assertFalse(r.already)
        assertEquals(emptyList<String>(), r.notes)
        val was = here.load(dir)!!
        val now = there.load(r.dir)!!
        // All of the music, to the last bit and with the same identities.
        assertEquals(was.portable().copy(takeOrigins = mapOf("audio/take_1_t1.wav" to 5L)), now.portable())
        assertEquals(was.tracks.map { it.uid }, now.tracks.map { it.uid })
        assertTrue(now.patterns.all { it.uid.isNotEmpty() } && now.tracks[1].samples.all { it.uid.isNotEmpty() })
        assertEquals(was.lyrics, now.lyrics)
        for (t in listOf("take_1_t1", "edit-20261225-101010-a", "import_beat")) assertArrayEquals(File(dir, "audio/$t.wav").readBytes(), File(r.dir, "audio/$t.wav").readBytes())
        assertFalse("What the song doesn't use stays behind", File(r.dir, "audio/unused.wav").exists())
        assertArrayEquals(ByteArray(9000) { it.toByte() }, sounds(there).file(now.tracks[2].sound!!.font)!!.readBytes())
        assertEquals(listOf("My Rhodes"), sounds(there).fonts().filter { !it.builtIn }.map { it.name })
        // The device's own things don't come along.
        assertEquals(listOf(InputDevice.Usb("Their box"), INPUT_CH1, false, false), now.tracks[0].let { listOf(it.inputDevice, it.inputMode, it.armed, it.monitor) })
        assertEquals(InputDevice.None, now.tracks[1].inputDevice)
        assertEquals(listOf(there.usualBoost, false, 0), listOf(now.micBoostDb, now.clickEnabled, now.countInBars))
        // Whose beat it is stays known; whose battle it was for is theirs alone.
        assertEquals("""{"beat":{"id":"b1","title":"Night","by":"prod","name":"Prod"}}""", File(r.dir, "deivox.json").readText())
        assertEquals("Nothing half done is left", listOf(".nomedia", "South Wicked", "sounds"), there.root.list()!!.sorted())
    }

    @Test fun portableMixRetainsItsBusesCurvesAndTimedLines() {
        val dir = song()
        fun needs(bytes: ByteArray) = JSONObject(files(bytes).getValue("manifest.json").decodeToString()).getInt("needs")
        assertEquals(1, needs(pack(dir)))
        val s = here.load(dir)!!
        val bus = Track(4, "Space", TRACK_BUS, inputDevice = InputDevice.None, inputMode = INPUT_NONE,
            panAutomation = listOf(MixPoint(0, -1f), MixPoint(48_000, .5f)))
        val send = Send(4, .25f, pre = true, automation = listOf(MixPoint(0, .1f), MixPoint(20_000, .6f)))
        val vocal = s.tracks.first().copy(sends = listOf(send), gainAutomation = listOf(MixPoint(0, 1f)))
        val cues = listOf(LyricCue(0, 0), LyricCue(1, 24_000, 48_000))
        here.save(dir, s.copy(nextTrackId = 5, tracks = listOf(vocal) + s.tracks.drop(1) + bus, lyricCues = cues))
        val bytes = pack(dir)
        assertEquals(2, needs(bytes))
        val read = there.load(open(bytes).dir)!!
        assertEquals(cues, read.lyricCues)
        assertTrue(vocal.sameRouting(read.tracks.first()))
        assertTrue(bus.sameRouting(read.tracks.last()))
        assertTrue(read.validMixRouting())
    }

    /** A comp: three takes of one verse, cut together from two of them, and all that was done to it since. On to a second phone, on to a third. */
    @Test fun aCompStaysACompHoweverOftenItMoves() {
        val dir = song()
        for ((n, seed) in listOf("take_a_t1" to 11, "take_b_t1" to 12, "take_c_t1" to 13)) File(dir, "audio/$n.wav").writeBytes(wav(2.0, seed))
        val s = here.load(dir)!!
        val bus = Track(4, "Space", TRACK_BUS, inputDevice = InputDevice.None, inputMode = INPUT_NONE, effects = listOf(Effect("builtin:paw_comp", listOf(-20f, 2f, 5f, 80f, 0f))))
        val lead = s.tracks.first().copy(
            clips = listOf(
                Clip(10, "audio/take_a_t1.wav", 0, 96_000, 192_000, gain = 1.5f),                       // lies underneath
                Clip(11, "audio/take_b_t1.wav", 24_000, 30_000, 216_000, fadeIn = 240, fadeOut = 240),   // the line that was picked
            ),
            sends = listOf(Send(4, .3f, automation = listOf(MixPoint(0, 0f), MixPoint(96_000, .8f)))),
            gainAutomation = listOf(MixPoint(192_000, 1f), MixPoint(210_000, .4f), MixPoint(240_000, 1.2f)), panAutomation = listOf(MixPoint(200_000, -.5f)),
        )
        val was = s.copy(
            tracks = listOf(lead) + s.tracks.drop(1) + bus, nextTrackId = 5, nextClipId = 12, lyrics = "one\ntwo\nthree", lyricCues = listOf(LyricCue(0, 192_000), LyricCue(1, 216_000, 246_000), LyricCue(2, 250_000)),
            // The third was sung and not picked. It is in the list of takes all the same, with its place and its level.
            takeOrigins = mapOf("audio/take_a_t1.wav" to 192_000L, "audio/take_b_t1.wav" to 192_000L, "audio/take_c_t1.wav" to 192_000L), takeGains = mapOf("audio/take_a_t1.wav" to 1.5f, "audio/take_c_t1.wav" to 3f),
        )
        here.save(dir, was)
        val all = ProjectPacker(here, sounds(here)).look(dir)!!
        assertTrue("It is known that there is another take", all.spare.any { it.name == "take_c_t1.wav" })
        val second = there.load(open(pack(dir, spare = true)).dir)!!
        val third = ProjectStore(context, File(base, "third").apply { mkdirs() })
        val last = opener(third).open(feed(pack(there.dirFor(second.name), spare = true, from = there)), InputDevice.Mic)
        for (now in listOf(second, third.load(last.dir)!!)) {
            assertEquals(here.load(dir)!!.portable(), now.portable())
            assertEquals(was.takeOrigins, now.takeOrigins)
            assertEquals(was.takeGains, now.takeGains)
            assertEquals(was.lyricCues, now.lyricCues)
            assertEquals(listOf(lead.gainAutomation, lead.panAutomation), listOf(now.tracks[0].gainAutomation, now.tracks[0].panAutomation))
            assertEquals(lead.sends, now.tracks[0].sends)
        }
        for (n in listOf("a", "b", "c")) assertArrayEquals("take $n", File(dir, "audio/take_${n}_t1.wav").readBytes(), File(last.dir, "audio/take_${n}_t1.wav").readBytes())
    }

    /** Written by Deivox 0.1.0-alpha.24, before buses, before very loud clips: it opens for good. */
    @Test fun aFileFromAnOlderDeivoxOpens() {
        val r = open(javaClass.getResourceAsStream("/from-alpha-24.deivox")!!.use { it.readBytes() })
        val now = there.load(r.dir)!!
        assertEquals(listOf("Lead", "Beat", "Keys"), now.tracks.map { it.name })
        assertEquals(listOf(Effect("builtin:paw_comp", listOf(-24.5f, 3f, 10f, 120f, 5.1f), mix = 0.7f)), now.tracks[0].effects)
        assertEquals(2, now.tracks[0].clips.size)
    }

    @Test fun itIsAPlainZipThatAnyProgramOpens() {
        val dir = song()
        val all = files(pack(dir, spare = true))
        assertEquals("manifest.json", all.keys.first())
        assertEquals("project.json", all.keys.elementAt(1))
        assertTrue("audio/unused.wav" in all)
        val zip = File(base, "x.deivox").apply { writeBytes(pack(dir)) }
        java.util.zip.ZipFile(zip).use { z -> assertEquals(6, z.size()); assertArrayEquals(File(dir, "audio/import_beat.wav").readBytes(), z.getInputStream(z.getEntry("audio/import_beat.wav")).readBytes()) }
        val said = JSONObject(all.getValue("manifest.json").decodeToString()).getJSONArray("files")
        for (i in 0 until said.length()) said.getJSONObject(i).let { f -> assertEquals(sha(all.getValue(f.getString("path"))), f.getString("sha256")) }
        for (k in listOf("Scarlett", "micBoostDb", "clickEnabled", "countInBars")) assertFalse(k, k in all.getValue("project.json").decodeToString())
    }

    @Test fun theSameSongTwiceStaysOneAndAnotherVersionComesBeside() {
        val dir = song()
        val first = open(pack(dir))
        assertTrue(open(pack(dir)).already)
        assertTrue("Also with more recordings than before", open(pack(dir)).already)
        there.rename(first.dir, "My name for it")
        val named = open(pack(dir))
        assertEquals(listOf(true, "My name for it"), listOf(named.already, named.name))
        assertEquals(1, there.list().size)
        // Back where it came from it isn't new either.
        assertTrue(open(pack(there.dirFor("My name for it"), from = there), at = here).already)

        here.save(dir, here.load(dir)!!.copy(tempoBpm = 100f))
        val next = open(pack(dir))
        assertEquals(listOf(false, "My name for it", "South Wicked"), listOf(next.already, next.besides, next.name))
        there.rename(there.dirFor("My name for it"), "South Wicked 5")
        here.save(dir, here.load(dir)!!.copy(tempoBpm = 101f))
        assertEquals("A name that is taken gets a number", "South Wicked 2", open(pack(dir)).name)
        assertEquals(listOf(93.7f, 100f, 101f), there.list().map { there.load(it.dir)!!.tempoBpm }.sorted())
    }

    @Test fun whatIsMissingIsSaid() {
        val dir = song()
        File(dir, "audio/take_1_t1.wav").delete()
        assertEquals(listOf("audio/take_1_t1.wav"), ProjectPacker(here, sounds(here)).look(dir)!!.lost)
        val r = open(pack(dir, fonts = false))
        assertEquals(2, r.notes.size)
        assertTrue(r.notes[0], "Keys plays the SoundFont My Rhodes" in r.notes[0])
        assertTrue(r.notes[1], "One recording was missing" in r.notes[1])
        assertEquals("The clip is kept for when the recording turns up", 2, there.load(r.dir)!!.tracks[0].clips.size)
        // Somebody who has the font already hears it.
        sounds(there).import(ByteArrayInputStream(ByteArray(9000) { it.toByte() }), "Other name.sf2")
        here.save(dir, here.load(dir)!!.copy(tempoBpm = 100f))
        assertEquals(1, open(pack(dir, fonts = false)).notes.size)
        // Another effect, another kit.
        here.save(dir, here.load(dir)!!.let { s -> s.copy(tempoBpm = 99f, tracks = s.tracks.map { t -> t.copy(samples = t.samples.map { if (it.id == 1) it.copy(take = "kit/new-9/00.wav") else it }) }) })
        val strange = opener(there).open(feed(pack(dir)), InputDevice.Mic, knows = { false })
        assertTrue("${strange.notes}", strange.notes.any { "newer Deivox" in it } && strange.notes.any { "One effect isn't in this Deivox" in it })
    }

    @Test fun aRecordingThatChangesWhileItIsPackedStopsIt() {
        val dir = song()
        val packer = ProjectPacker(here, sounds(here))
        val what = packer.look(dir)!!
        var seen = 0
        try {
            packer.pack(dir, what, true, false, "test", ByteArrayOutputStream()) { if (it > 0.55f && seen++ == 0) File(dir, "audio/import_beat.wav").writeBytes(wav(3.0, 9, 2)) }
            fail()
        } catch (e: IOException) { assertTrue(e.message!!, "changed while" in e.message!!) }
    }

    @Test fun stoppingLeavesNothing() {
        val b = pack(song())
        var n = 0
        try { opener(there).open(feed(b), InputDevice.Mic, cancelled = { n++ > 20 }); fail() } catch (e: Stopped) { }
        assertEquals(emptyList<String>(), there.root.list()!!.toList())
        assertEquals(emptyList<ProjectStore.Entry>(), there.list())
    }

    @Test fun filesThatArentWhatTheySayAreRefused() {
        val b = pack(song())
        refused(ByteArray(0), "isn't a Deivox project")
        refused(ByteArray(5000) { it.toByte() }, "isn't a Deivox project")
        refused(wav(1.0), "isn't a Deivox project")
        for (cut in listOf(100, 5_000, b.size / 2, b.size - 700)) refused(b.copyOf(cut), "")
        refused(b.copyOf(b.size / 2), "incomplete")
        // One bit, anywhere in what matters.
        for (at in listOf(b.size / 3, b.size / 2, b.size * 3 / 4)) refused(b.copyOf().also { it[at] = (it[at].toInt() xor 4).toByte() }, "damaged")
        val all = files(b)
        refused(again(all, honest = true) { it.put("needs", 4).put("version", 4) }, "newer Deivox")
        refused(again(all, honest = true) { it.put("format", "else") }, "isn't a Deivox project")
        // Packed again, squeezed, by some other program.
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((k, v) in all) { z.putNextEntry(ZipEntry(k)); z.write(v); z.closeEntry() } }
        refused(out.toByteArray(), "isn't a Deivox project")
        // Something that isn't in the list, at the end.
        refused(again(all + ("audio/extra.wav" to wav(0.1))) { m -> m.put("files", JSONArray((0 until m.getJSONArray("files").length() - 1).map { m.getJSONArray("files").get(it) })) }, "changed by another program")
    }

    @Test fun nothingIsWrittenOutsideTheSong() {
        val all = files(pack(song()))
        for (evil in listOf("../evil.wav", "audio/../../evil.wav", "/etc/evil.wav", "audio/.hidden.wav", "audio/a/b.wav", "audio\\evil.wav", "deivox.json", "project.json.bak", "sounds/x.sf2")) {
            // Named in the manifest as well, it is something a newer app may have added: checked, and thrown away.
            val r = open(again(all + (evil to wav(0.1)))) 
            assertEquals(evil, listOf("deivox.json", "project.json"), r.dir.list()!!.filter { it != "audio" }.sorted())
            assertEquals(evil, 3, File(r.dir, "audio").list()!!.size)
            r.dir.deleteRecursively()
        }
        assertEquals(listOf("here", "there"), base.list()!!.sorted())
        refused(again(all + ("AUDIO/import_beat.wav" to wav(0.1))), "isn't a Deivox project")
        refused(again(all + ("sounds/${"a".repeat(64)}.sf2" to ByteArray(10))), "isn't a Deivox project")
        refused(again(all.mapValues { (k, v) -> if (k == "audio/import_beat.wav") ByteArray(500) else v }), "isn't a recording")
    }

    @Test fun aSongThatCouldHurtTheEngineIsRefused() {
        val b = pack(song())
        fun track(o: JSONObject, i: Int = 0) = o.getJSONArray("tracks").getJSONObject(i)
        fun clip(o: JSONObject) = track(o).getJSONArray("clips").getJSONObject(0)
        val bad: List<(JSONObject) -> Unit> = listOf(
            { it.put("sampleRate", 0) }, { it.put("tempoBpm", 0) }, { it.put("tempoBpm", "NaN") }, { it.put("beatsPerBar", 0) },
            { clip(it).put("length", -5) }, { clip(it).put("start", -1) }, { clip(it).put("srcStart", Long.MAX_VALUE) }, { clip(it).put("take", "/data/x.wav") },
            { clip(it).put("take", "audio/not there.wav") }, { clip(it).put("gain", "Infinity") }, { clip(it).put("id", 2) }, { clip(it).put("pattern", 77) },
            { track(it).put("gain", "NaN") }, { track(it).put("id", 2) }, { track(it).put("kind", 9) }, { track(it).getJSONArray("effects").getJSONObject(0).put("values", JSONArray(listOf("NaN"))) },
            { track(it, 1).getJSONArray("samples").getJSONObject(0).put("take", "kit/../../x.wav") }, { track(it, 1).getJSONArray("samples").getJSONObject(1).put("length", 0) },
            { it.getJSONArray("patterns").getJSONObject(0).put("stepsPerBeat", 0) }, { it.getJSONArray("patterns").getJSONObject(0).put("unit", 0) }, { it.getJSONArray("patterns").getJSONObject(0).put("bars", 100_000) },
            // A hundred thousand hits a bar, for twelve hours.
            { o -> o.put("tempoBpm", 900); track(o, 1).getJSONArray("clips").getJSONObject(0).put("length", 2_000_000_000L)
                o.getJSONArray("patterns").getJSONObject(0).put("hits", JSONArray(List(1_000) { JSONObject().put("sample", 1).put("tick", it) })) },
            { it.put("tracks", "none") }, { it.remove("master") },
        )
        for ((i, change) in bad.withIndex()) try { refused(withSong(b, change), "the song in the file") } catch (e: AssertionError) { throw AssertionError("Case $i: ${e.message}", e) }
        // Nested until whoever reads it falls over.
        val all = files(b)
        refused(again(all + ("project.json" to ("[".repeat(200_000)).toByteArray())), "can't be read")
        // And one that is fine still is.
        assertFalse(open(withSong(b) { it.put("tempoBpm", 120) }).already)
    }

    @Test fun aNameFromElsewhereIsOnlyAName() {
        val b = pack(song())
        for ((name, dir) in listOf("../../x" to "_. _ x", "a/b\\c" to "a b c", "" to "Song", "   " to "Song", "x".repeat(300) to "x".repeat(80))) {
            val r = open(withSong(b) { it.put("name", name) })
            assertEquals(there.root.path, r.dir.parentFile!!.path)
            assertFalse(r.dir.name.startsWith("."))
            if (dir.first() != '_') assertEquals(dir, r.name)
            r.dir.deleteRecursively()
        }
    }

    @Test fun songsFromBeforeKeepOneIdentity() {
        val dir = song()
        // As alpha 23 leaves it: patterns and pads without a uid.
        val f = File(dir, "project.json")
        val o = JSONObject(f.readText())
        o.getJSONArray("patterns").let { a -> for (i in 0 until a.length()) a.getJSONObject(i).remove("uid") }
        f.writeText(o.toString())
        f.setLastModified(1_700_000_000_000L)
        open(pack(dir))
        assertTrue("Packed again it is the same song", open(pack(dir)).already)
        assertEquals("And it didn't jump up in the list", 1_700_000_000_000L, f.lastModified())
    }

    @Test fun copiesGetTheirOwnIdentityAndTheRestKeepTheirs() {
        val s = here.load(song())!!.withUids()
        assertTrue(s === s.withUids())
        val copied = s.copy(patterns = s.patterns + s.patterns[0].copy(id = 9), tracks = s.tracks.map { t -> if (t.id == 2) t.copy(samples = t.samples + t.samples[0].copy(id = 9)) else t }).withUids()
        assertEquals(s.patterns, copied.patterns.take(2))
        assertNotEquals(s.patterns[0].uid, copied.patterns[2].uid)
        assertEquals(s.tracks[1].samples, copied.tracks[1].samples.take(2))
        assertEquals(3, copied.tracks[1].samples.map { it.uid }.toSet().size)
        assertEquals(copied, songFromJson(copied.toJson()))
    }

    /** Whatever the editor lets somebody do can be sent and opened again, and sounds the same there. */
    @Test fun everyLimitOfTheEditorTravels() {
        val dir = song(); val s = here.load(dir)!!
        fun needs(b: ByteArray) = JSONObject(files(b).getValue("manifest.json").decodeToString()).getInt("needs")
        val lead = s.tracks[0]; val fader = Math.pow(10.0, MAX_FADER_DB / 20.0).toFloat()
        for ((gain, want) in listOf(0f to 1, 1f to 1, 64f to 1, 65f to 3, 89.125f to 3, MAX_CLIP_GAIN to 3)) {
            val loud = s.copy(
                tempoBpm = 300f, beatsPerBar = 12, takeGains = mapOf(lead.clips[0].take to gain),
                tracks = s.tracks.map { t -> if (t.id != lead.id) t.copy(gain = fader, pan = 1f) else t.copy(gain = 0f, pan = -1f, clips = t.clips.map { it.copy(gain = gain, fadeIn = it.length, fadeOut = it.length) }) },
            ).withUids()
            here.save(dir, loud)
            val b = pack(dir); assertEquals("$gain", want, needs(b))
            val r = open(b); val back = there.load(r.dir)!!
            assertEquals("$gain", loud.tracks.map { t -> t.gain to t.clips.map { listOf(it.gain, it.fadeIn, it.fadeOut) } }, back.tracks.map { t -> t.gain to t.clips.map { listOf(it.gain, it.fadeIn, it.fadeOut) } })
            assertEquals(loud.takeGains, back.takeGains); assertEquals(listOf(300f, 12), listOf(back.tempoBpm, back.beatsPerBar))
            r.dir.deleteRecursively()
        }
        // What can't be a level is still refused, and noticed before anything is sent.
        for (bad in listOf(MAX_CLIP_GAIN + 1, -1f)) {
            refused(withSong(pack(song())) { it.getJSONArray("tracks").getJSONObject(0).getJSONArray("clips").getJSONObject(0).put("gain", bad.toDouble()) }, "the song in the file")
            here.save(dir, s.copy(tracks = s.tracks.map { t -> if (t.id == lead.id) t.copy(clips = t.clips.map { it.copy(gain = bad) }) else t }))
            try { pack(dir); throw AssertionError("packed with a gain of $bad") } catch (e: java.io.IOException) { assertTrue(e.message!!, e.message!!.contains("no file was made")) }
        }
    }

    /** What the site's test opens, web/test/from-the-app.deivox: made here and printed, to be put there. */
    @Test fun aFileForTheSite() {
        val dir = song("Made in the app — ünï")
        for ((n, s) in listOf("take_1_t1" to 0.05, "edit-20261225-101010-a" to 0.03, "import_beat" to 0.06)) File(dir, "audio/$n.wav").writeBytes(wav(s, 3))
        // As loud as clips get, for both sides to agree on.
        here.load(dir)!!.let { s -> here.save(dir, s.copy(takeGains = s.takeGains + (s.tracks[0].clips[0].take to MAX_CLIP_GAIN), tracks = s.tracks.map { t -> if (t.id == 1) t.copy(clips = t.clips.mapIndexed { i, c -> c.copy(gain = if (i == 0) MAX_CLIP_GAIN else 89.125f) }) else t })) }
        val b = pack(dir)
        assertEquals(1, open(b).name.length.coerceAtMost(1))
        java.util.Base64.getEncoder().encodeToString(b).chunked(4000).forEach { println("FILE $it") }
    }

    /** Made by the site, in a browser, of a song that came from here (web/test/project.js). */
    @Test fun aFileFromTheSiteOpensAndIsTheSameSong() {
        val b = javaClass.getResourceAsStream("/from-the-site.deivox")!!.use { it.readBytes() }
        val r = open(b, input = InputDevice.Usb("Their box"))
        val now = there.load(r.dir)!!
        assertEquals(listOf("Lead", "Beat", "Keys"), now.tracks.map { it.name })
        assertEquals("line one\n“two” — ünï", now.lyrics)
        assertEquals(listOf(93.7f, 0.8f, -0.25f, MAX_CLIP_GAIN, 89.125f), listOf(now.tempoBpm, now.tracks[0].gain, now.tracks[0].pan, now.tracks[0].clips[0].gain, now.tracks[0].clips[1].gain))
        assertEquals(listOf(Effect("builtin:paw_comp", listOf(-24.5f, 3f, 10f, 120f, 5.1f), mix = 0.7f)), now.tracks[0].effects)
        assertEquals(listOf(Note(0, 960, 60), Note(960, 480, 64, 90)), now.patterns[1].notes)
        assertEquals(InputDevice.Usb("Their box"), now.tracks[0].inputDevice)
        assertEquals("The site left the SoundFont out: it had none to give", 1, r.notes.size)
        // Out of the app and in again, it is still that song.
        assertTrue(open(pack(r.dir, from = there)).already)
    }

    @Test fun songsThatPlayASoundFontAreKnown() {
        val dir = song()
        val font = here.load(dir)!!.tracks[2].sound!!.font
        assertEquals(listOf("South Wicked"), here.playing(font))
        assertEquals(emptyList<String>(), here.playing("0123456789ab"))
    }
}
