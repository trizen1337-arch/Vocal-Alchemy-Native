package org.paw.app.social

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.MainScope
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class YoungAccessTest {
    @Test fun failClosedOnUnexpectedStateOrGroup() {
        for (group in listOf("under_13", "unknown", "")) {
            val y = YoungAccess(group, "open", true, true)
            assertFalse(y.open)
            assertFalse(y.canPost)
            assertFalse(y.canChat)
        }
        for (state in listOf("closed", "parent", "asked", "check", "")) {
            assertFalse(YoungAccess("16_17", state, true, true).run { canPost || canChat })
        }
        for (group in listOf("13_15", "16_17")) {
            assertFalse(YoungAccess(group, "open", false, false).run { canPost || canChat })
            assertTrue(YoungAccess(group, "open", true, false).run { canPost && !canChat })
            assertTrue(YoungAccess(group, "open", false, true).run { canChat && !canPost })
        }
    }

    @Test fun restrictedRoutesAreExplicitlyAllowlisted() {
        val waiting = YoungAccess("16_17", "parent", false, false)
        val open = waiting.copy(state = "open", mayPost = true, mayChat = true)
        for (route in listOf(Route.Radio, Route.YoungPeople, Route.TrackPage("t_test"), Route.PostBeat)) {
            assertFalse(youngAllows(waiting, route))
            assertFalse(youngAllows(open, route))
        }
        for (route in listOf(Route.Shelf, Route.Problem, Route.Security, Route.Credits, Route.Lessons(), Route.Lessons("report")))
            assertTrue(youngAllows(waiting, route))
        assertFalse(youngAllows(waiting, Route.YoungPost))
        assertTrue(youngAllows(open, Route.YoungPost))
        assertFalse(youngAllows(waiting, Route.YoungChat))
        assertTrue(youngAllows(open, Route.YoungChat))
        assertFalse(youngAllows(open.copy(mayChat = false), Route.YoungChat))
        assertFalse(youngAllows(null, Route.YoungChat))
        assertFalse(youngAllows(null, Route.YoungPost))
        assertTrue(youngAllows(null, Route.Radio))
    }

    @Test fun parseServerAccess() {
        val y = YoungAccess.from(JSONObject("""{"group":"16_17","state":"open","mayPost":true,"mayChat":true}"""))
        assertTrue(y.canChat)
        assertTrue(y.canPost)
        assertFalse(YoungAccess.from(JSONObject()).open)
    }

    /** Before the server has said who this is: right after the start, or without a line. */
    @Test fun onlyAPhoneThatKnewSomebodyYoungWaitsForTheServer() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val prefs = context.getSharedPreferences("young-${System.nanoTime()}", Context.MODE_PRIVATE)
        prefs.edit().putString("token", "t").commit()
        fun session() = SocialSession(context, MainScope(), prefs, "http://127.0.0.1:9")
        val grown = session()
        assertTrue(grown.signedIn)
        assertNull(grown.me)
        assertFalse(grown.unsure)
        grown.open(Route.TrackPage("t_1"))
        assertEquals(listOf<Route>(Route.TrackPage("t_1")), grown.stack)
        grown.select(Tab.Discover)
        assertEquals(Tab.Discover, grown.tab)

        prefs.edit().putBoolean("flag_young", true).commit()
        val young = session()
        assertTrue(young.unsure)
        young.open(Route.TrackPage("t_1"))
        assertEquals(emptyList<Route>(), young.stack)
        young.open(Route.Problem)
        assertEquals(listOf<Route>(Route.Problem), young.stack)
        young.select(Tab.Discover)
        assertEquals(Tab.Feed, young.tab)
    }
}
