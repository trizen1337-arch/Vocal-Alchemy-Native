package org.paw.app.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.Clip
import org.paw.app.model.InputDevice
import org.paw.app.model.ProjectStore
import org.paw.app.model.ProjectStore.LibraryAction
import org.paw.app.model.SharedLink
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryStorageTest {
    private lateinit var root: File
    private lateinit var store: ProjectStore
    private val take = "audio/take_1_t1.wav"
    private val bytes = byteArrayOf(3, 1, 4, 1, 5)

    @Before fun prepare() {
        root = File.createTempFile("library", ".tmp").apply { delete(); mkdirs() }
        store = ProjectStore(ApplicationProvider.getApplicationContext<Context>(), root)
        val song = store.create("Original", InputDevice.Mic)
        val dir = store.dirFor("Original")
        File(dir, take).writeBytes(bytes)
        store.save(dir, song.copy(tracks = listOf(song.tracks.first().copy(
            clips = listOf(Clip(1, take, 0, 1L, 0)))), nextClipId = 2, lyrics = "test"))
    }

    @After fun clean() { root.deleteRecursively() }

    @Test fun independentCopyIncludesUsedAudioAndNoMembership() {
        val source = store.list().single()
        SharedLink("test", "Original").write(source.dir)
        store.libraryAction(source, LibraryAction.Duplicate)
        val copy = store.list().single { it.dir != source.dir }
        assertNull(SharedLink.of(copy.dir))
        assertEquals("test", store.load(copy.dir)!!.lyrics)
        assertArrayEquals(bytes, File(copy.dir, take).readBytes())
        File(copy.dir, take).delete()
        assertArrayEquals(bytes, File(source.dir, take).readBytes())
        assertEquals("test", SharedLink.of(source.dir)!!.id)
    }

    @Test fun missingTakeLeavesNoPartialCopy() {
        val source = store.list().single()
        File(source.dir, take).delete()
        assertTrue(runCatching { store.libraryAction(source, LibraryAction.Duplicate) }.isFailure)
        assertEquals(source, store.list().single())
        assertFalse(root.listFiles()!!.any { it.name.startsWith(".copy-") })
    }

    @Test fun restoreRefusesCollisionAndKeepsFavoriteAndAudio() {
        val source = store.list().single()
        store.libraryAction(source, LibraryAction.Favorite)
        store.libraryAction(source, LibraryAction.Remove)
        assertTrue(store.list().isEmpty())
        val removed = store.removed().single()
        store.create(source.name, InputDevice.Mic)
        assertTrue(runCatching { store.libraryAction(removed, LibraryAction.Restore) }.isFailure)
        assertTrue(store.rename(source.dir, "Another"))
        store.libraryAction(removed, LibraryAction.Restore)
        assertTrue(store.list().single { it.name == source.name }.favorite)
        assertArrayEquals(bytes, File(source.dir, take).readBytes())
        assertTrue(store.removed().isEmpty())
        assertTrue(runCatching { store.libraryAction(source, LibraryAction.Erase) }.isFailure)
        store.libraryAction(source, LibraryAction.Remove)
        store.libraryAction(store.removed().single(), LibraryAction.Erase)
        assertTrue(store.removed().isEmpty())
        assertEquals("Another", store.list().single().name)
    }
}
