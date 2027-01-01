package org.paw.app

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.ui.BigDial
import org.paw.app.ui.TypedPercent

/** A tap on a knob's number, a value typed in the window that opens, and that window at rest meanwhile. */
@RunWith(AndroidJUnit4::class)
class TypingOnPhoneTest {
    private val phone = InstrumentationRegistry.getInstrumentation()
    private fun <T> ui(block: () -> T): T {
        var out: Result<T>? = null
        phone.runOnMainSync { out = runCatching(block) }
        return out!!.getOrThrow()
    }

    private fun tap(x: Float, y: Float) {
        val at = SystemClock.uptimeMillis()
        for (what in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(at, SystemClock.uptimeMillis(), what, x, y, 0)
            phone.sendPointerSync(e); e.recycle()
        }
    }

    @Test fun aKnobsNumberIsTyped() {
        ActivityScenario.launch(MainActivity::class.java).use { window ->
            var value by mutableStateOf(0.5f)
            var steps = 0
            var main: android.app.Activity? = null
            window.onActivity { a ->
                main = a
                a.setContentView(ComposeView(a).apply {
                    setContent {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            BigDial(value, "Amount", "%.0f".format(value * 100), Color.Magenta, typed = TypedPercent, onChange = { value = it }, onCommit = { steps++ }, onReset = { value = 0f })
                        }
                    }
                }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
            fun until(what: String, yes: () -> Boolean) {
                val end = SystemClock.uptimeMillis() + 15_000
                while (!ui(yes)) { assertTrue(what, SystemClock.uptimeMillis() < end); SystemClock.sleep(100) }
                Log.i("TypingOnPhone", "DID $what")
            }
            until("the window is in front") { main!!.hasWindowFocus() }
            SystemClock.sleep(1500)
            val where = ui { val at = IntArray(2); val r = Rect(); val v = main!!.findViewById<ViewGroup>(android.R.id.content); v.getLocationOnScreen(at); v.getDrawingRect(r); r.offset(at[0], at[1]); r }
            tap(where.exactCenterX(), where.exactCenterY())
            until("the card opens") { !main!!.hasWindowFocus() }
            SystemClock.sleep(2000)
            // At rest but for the cursor: a window that kept measuring itself would take all of the main thread.
            val before = ui { SystemClock.currentThreadTimeMillis() }
            SystemClock.sleep(3000)
            val busy = ui { SystemClock.currentThreadTimeMillis() } - before
            Log.i("TypingOnPhone", "busy $busy of 3000 ms")
            assertTrue("busy $busy of 3000 ms", busy < 1500)
            // The number is marked as it opens, so that typing takes its place.
            phone.sendStringSync("72")
            SystemClock.sleep(300)
            phone.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            until("the card closes") { main!!.hasWindowFocus() }
            assertEquals(0.72f, ui { value }, 1e-4f)
            assertEquals(1, steps)
        }
    }
}
