package org.paw.app.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The note about a made beat (docs/listener-radio/CONTRACTS.md). The lines it prints are what social/worker/test/made-notes.txt holds, which the server's tests read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BeatNoteTest {
    @Test fun aNoteSaysWhatTheBeatIs() {
        val kits = KitStore(ApplicationProvider.getApplicationContext<Context>())
        for (s in BeatStyle.entries) for (seed in listOf(1013, 2026)) {
            val made = makeBeat(BeatRecipe(s, seed, length = BeatLength.Full, engine = 2, shape = Shape()), kits::kit); val n = BeatEngine.note(made)
            assertEquals(1, n.getInt("v")); assertEquals(made.recipe, beatRecipeOf(n.getString("recipe"))); assertEquals(made.sections.size, n.getJSONArray("sections").length())
            assertTrue("$s", n.getJSONArray("sounds").length() >= 1 && n.getJSONObject("prints").length() >= 2 && n.getDouble("bpm") in 40.0..240.0)
            val drums = n.getJSONObject("drums"); for (k in drums.keys()) { val l = drums.getJSONArray(k); assertTrue("$s $k", l.length() in 1..4 && (0 until l.length()).all { l.getString(it).matches(Regex("[x.]{16}")) }) }
            println("FILE " + java.util.Base64.getEncoder().encodeToString(n.toString().toByteArray()))
        }
    }
}
