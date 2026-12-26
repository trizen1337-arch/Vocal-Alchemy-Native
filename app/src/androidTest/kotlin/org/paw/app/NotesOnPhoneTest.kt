package org.paw.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.InputDevice
import org.paw.app.model.Note
import org.paw.app.model.NoteGrid
import org.paw.app.model.ProjectStore
import org.paw.app.ui.NoteEditor
import org.paw.app.ui.RollState

/**
 * The note editor in a window that really draws. In December 2026 "Draw notes"
 * stopped the app for good: the first frame came before the editor knew its
 * size, with rows of no height, and it set out to draw two billion of them.
 * Tests on a JVM never saw it, because nothing is drawn there until asked for.
 */
@RunWith(AndroidJUnit4::class)
class NotesOnPhoneTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun <T> ui(block: () -> T): T {
        var out: Result<T>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    /** Nothing can be tested any more once the main thread is gone, so that ends it. */
    private fun answers(what: String) {
        val said = CountDownLatch(1)
        Handler(Looper.getMainLooper()).postDelayed({ said.countDown() }, 700)
        if (said.await(12, TimeUnit.SECONDS)) { Log.i("NotesOnPhone", "DID $what"); return }
        Log.e("NotesOnPhone", "STUCK $what: " + Looper.getMainLooper().thread.stackTrace.filter { "paw" in it.className }.take(4).joinToString(" < "))
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    @Test fun openingTheNotesNeverStopsTheApp() {
        ActivityScenario.launch(MainActivity::class.java).use { window ->
            val store = ProjectStore(context)
            val song = store.createVocalSession(InputDevice.Mic)
            val c = ui { SongController(context, store, store.dirFor(song.name), song).also { it.start() } }
            try {
                val track = ui { c.addInstrumentTrack() }
                var part by mutableStateOf<Int?>(null)
                val roll = ui { RollState() }
                window.onActivity { a ->
                    a.setContentView(ComposeView(a).apply {
                        setContent {
                            Column(Modifier.fillMaxSize()) {
                                val p = part?.let { c.song.pattern(it) }
                                if (p != null) NoteEditor(c, track, p, roll, NoteGrid.Sixteenth, Color.Magenta, { true }, home = 72, playTick = { -1 }, modifier = Modifier.weight(1f))
                            }
                        }
                    }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
                answers("an empty window")
                // "Draw notes": a part appears, and the editor with it.
                val first = ui { c.newPart(track).also { part = it } }
                answers("drawing notes in a new part")
                assertTrue(ui { roll.pxPerTick > 0f && roll.rowPx > 0f })
                // One that has notes already, opened the first time.
                ui { c.editNotes(first) { List(16) { i -> Note(i * 480, 420, 48 + i, 100) } } }
                answers("notes in it")
                val second = ui { c.newPart(track, 2).also { part = it } }
                answers("another part")
                assertEquals(second, part)
            } finally {
                ui { c.stop() }
                c.projectDir.deleteRecursively()
            }
        }
    }
}
