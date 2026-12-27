package org.paw.app.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Bringing songs in from a folder, with plain files standing in for the
 *  system's picker. The real picker is in the emulator's SongsBackTest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SongRescueTest {
    private lateinit var base: File
    private lateinit var root: File
    private lateinit var store: ProjectStore
    private val take = ByteArray(5_000) { (it * 7).toByte() }

    /** Reads what the app itself may not, the way the picker's grant does. */
    private inner class FileDoc(private val f: File, override val parent: Doc?) : Doc {
        override val name = f.name
        override val folder = f.isDirectory
        override val bytes get() = f.length()
        override val modified get() = f.lastModified()
        override val path: File = f
        override fun list(): List<Doc> = f.listFiles()!!.sorted().map { FileDoc(it, this) }
        override fun open(): InputStream {
            if (f.name == broken) throw IOException("gone")
            val was = f.canRead()
            f.setReadable(true)
            return f.inputStream().also { if (!was) f.setReadable(false) }
        }
        override fun setAside(child: Doc, folder: String): Boolean {
            if (!movable) return false
            val into = generateSequence(1) { it + 1 }.map { File(f, if (it == 1) folder else "$folder $it") }.first { !File(it, child.name).exists() }
            into.mkdirs()
            return child.path!!.renameTo(File(into, child.name))
        }
    }

    private var movable = true
    private var broken: String? = null

    @Before
    fun setUp() {
        base = File.createTempFile("rescue", "").apply { delete(); mkdirs() }
        root = File(base, "DeivoxPreview")
        store = ProjectStore(ApplicationProvider.getApplicationContext<Context>(), root)
    }

    @After
    fun tearDown() {
        base.walkTopDown().forEach { it.setReadable(true) }
        base.deleteRecursively()
    }

    private fun song(at: ProjectStore, name: String, bpm: Float = 90f) {
        at.create(name, InputDevice.Mic)
        at.save(at.dirFor(name), at.load(at.dirFor(name))!!.copy(tempoBpm = bpm))
        File(at.dirFor(name), "audio/take 1.wav").writeBytes(take)
        File(at.dirFor(name), "project.json").setLastModified(1_700_000_000_000L)
    }

    /** As after a reinstall: there, and not ours to open. */
    private fun lock() {
        root.walkTopDown().filter { it.isFile }.forEach { assertTrue(it.setReadable(false)) }
        store = ProjectStore(ApplicationProvider.getApplicationContext<Context>(), root)
    }

    @Test fun lockedSongsAreNoticedAndNotListed() {
        song(store, "South Wicked")
        assertEquals(emptyList<String>(), store.leftBehind())
        lock()
        assertEquals(emptyList<ProjectStore.Entry>(), store.list())
        assertEquals(listOf("South Wicked"), store.leftBehind())
    }

    @Test fun songsComeBackUnderTheirNamesAndNothingIsDeleted() {
        song(store, "South Wicked", 93f)
        song(store, "Night Shift")
        store.saveRacks(listOf(Rack("My lead", emptyList())))
        File(root, "sounds").mkdirs()
        File(root, "sounds/Rhodes__a1b2c3.sf2").writeBytes(take)
        lock()
        val seen = mutableListOf<String>()
        val r = SongRescue(store).bring(FileDoc(root, null)) { _, _, name -> seen += name }
        assertEquals(setOf("South Wicked", "Night Shift"), r.songs.toSet())
        assertEquals(emptyList<String>(), r.failed)
        assertEquals(2, r.extras)
        assertTrue(r.asideBytes > 2 * take.size)
        assertEquals(listOf("Night Shift", "South Wicked", ""), seen)
        assertEquals(setOf("South Wicked", "Night Shift"), store.list().map { it.name }.toSet())
        assertEquals(emptyList<String>(), store.leftBehind())
        val dir = store.dirFor("South Wicked")
        assertEquals(93f, store.load(dir)!!.tempoBpm)
        assertArrayEquals(take, File(dir, "audio/take 1.wav").readBytes())
        assertEquals("Its place in the list is by when it was last worked on", 1_700_000_000_000L, File(dir, "project.json").lastModified())
        assertEquals(listOf("My lead"), store.loadRacks()!!.map { it.name })
        assertArrayEquals(take, File(root, "sounds/Rhodes__a1b2c3.sf2").readBytes())
        assertTrue(File(root, "${SongRescue.ASIDE}/South Wicked/audio/take 1.wav").exists())
        assertFalse(File(root, ".bringing back").exists())
        // Doing it twice changes nothing.
        val again = SongRescue(store).bring(FileDoc(root, null))
        assertEquals(emptyList<String>(), again.songs)
        assertEquals(2, again.here)
        assertEquals(2, store.list().size)
    }

    @Test fun aSecondReinstallKeepsBothOldCopies() {
        song(store, "South Wicked")
        repeat(2) {
            lock()
            SongRescue(store).bring(FileDoc(root, null))
        }
        assertEquals(listOf("South Wicked"), store.list().map { it.name })
        assertTrue(File(root, "${SongRescue.ASIDE}/South Wicked").exists())
        assertTrue(File(root, "${SongRescue.ASIDE} 2/South Wicked").exists())
    }

    @Test fun whenTheOldFolderCantBeMovedTheSongGetsAFreeName() {
        movable = false
        song(store, "South Wicked", 93f)
        lock()
        val r = SongRescue(store).bring(FileDoc(root, null))
        assertEquals(listOf("South Wicked 2"), r.songs)
        assertEquals(0L, r.asideBytes)
        val back = store.load(store.dirFor("South Wicked 2"))!!
        assertEquals("South Wicked 2", back.name)
        assertEquals(93f, back.tempoBpm)
    }

    @Test fun aSongThatCantBeReadWholeIsLeftAsItWas() {
        song(store, "South Wicked")
        song(store, "Night Shift")
        File(store.dirFor("Night Shift"), "audio/lost.wav").writeBytes(take)
        lock()
        broken = "lost.wav"
        val r = SongRescue(store).bring(FileDoc(root, null))
        assertEquals(listOf("South Wicked"), r.songs)
        assertEquals(listOf("Night Shift"), r.failed)
        assertEquals(listOf("Night Shift"), store.leftBehind())
        assertTrue(File(root, "Night Shift/audio/lost.wav").exists())
    }

    @Test fun whatAnEarlierInstallLeftHalfDoneIsNotInTheWay() {
        val old = ProjectStore(ApplicationProvider.getApplicationContext<Context>(), File(base, ProjectStore.OLD_FOLDER))
        song(old, "South Wicked")
        val stuck = File(root, ".bringing back").apply { mkdirs() }
        File(stuck, "project.json").writeText("half")
        org.junit.Assume.assumeTrue(stuck.setWritable(false) && !File(stuck, "x").let { runCatching { it.createNewFile() }.getOrDefault(false) })
        try {
            assertEquals(listOf("South Wicked"), SongRescue(store).bring(FileDoc(old.root, null)).songs)
            assertTrue("It isn't ours to delete", stuck.exists())
        } finally { stuck.setWritable(true) }
    }

    @Test fun songsComeOverFromTheAppFromBefore() {
        val old = ProjectStore(ApplicationProvider.getApplicationContext<Context>(), File(base, ProjectStore.OLD_FOLDER))
        song(old, "South Wicked", 93f)
        song(old, "Night Shift")
        old.saveRacks(listOf(Rack("My lead", emptyList())))
        assertEquals("They aren't mistaken for an earlier install's", emptyList<String>(), store.leftBehind())
        assertEquals(listOf("Night Shift", "South Wicked"), store.inOldApp())
        assertEquals("The one that owns them has nothing to bring", emptyList<String>(), old.inOldApp())
        val r = SongRescue(store).bring(FileDoc(old.root, null))
        assertEquals(setOf("South Wicked", "Night Shift"), r.songs.toSet())
        assertEquals(ProjectStore.OLD_FOLDER, r.from)
        assertEquals(0L, r.asideBytes)
        assertEquals(emptyList<String>(), store.inOldApp())
        assertEquals(93f, store.load(store.dirFor("South Wicked"))!!.tempoBpm)
        assertArrayEquals(take, File(store.dirFor("South Wicked"), "audio/take 1.wav").readBytes())
        assertEquals(listOf("My lead"), store.loadRacks()!!.map { it.name })
        assertEquals("The old app has all of its own still", setOf("South Wicked", "Night Shift"), old.list().map { it.name }.toSet())
        // One made there since is offered alone.
        song(old, "Later")
        assertEquals(listOf("Later"), store.inOldApp())
    }

    @Test fun aBackupFromSomewhereElseIsCopiedAndNotTouched() {
        val other = ProjectStore(ApplicationProvider.getApplicationContext<Context>(), File(base, "backup"))
        song(other, "South Wicked", 100f)
        song(other, "Night Shift", 101f)
        song(store, "South Wicked", 90f)
        // One level too high still finds them.
        val top = File(base, "stick").apply { mkdirs() }
        assertTrue(other.root.renameTo(File(top, "backup")))
        val r = SongRescue(store).bring(FileDoc(top, null))
        assertEquals(setOf("South Wicked 2", "Night Shift"), r.songs.toSet())
        assertEquals(90f, store.load(store.dirFor("South Wicked"))!!.tempoBpm)
        assertEquals(100f, store.load(store.dirFor("South Wicked 2"))!!.tempoBpm)
        assertTrue(File(top, "backup/South Wicked/project.json").exists())
        assertEquals(1, SongRescue(store).bring(FileDoc(File(top, "backup/Night Shift"), null)).here)
    }

    @Test fun aFolderWithoutSongsSaysSo() {
        File(base, "Holiday").mkdirs()
        val e = runCatching { SongRescue(store).bring(FileDoc(File(base, "Holiday"), null)) }.exceptionOrNull()
        assertEquals("No Deivox songs in that folder", e!!.message)
    }
}
