package org.paw.app.social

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
            val y = YoungAccess(group, "open", true, null)
            assertFalse(y.open)
            assertFalse(y.canPost)
        }
        for (state in listOf("closed", "parent", "check", "")) {
            assertFalse(YoungAccess("16_17", state, true, null).canPost)
        }
        assertFalse(YoungAccess("13_15", "open", true, null).canPost)
        assertFalse(YoungAccess("16_17", "open", false, null).canPost)
        assertTrue(YoungAccess("16_17", "open", true, "parent").canPost)
    }

    @Test fun restrictedRoutesAreExplicitlyAllowlisted() {
        val waiting = YoungAccess("16_17", "parent", false, null)
        val open = waiting.copy(state = "open", mayPost = true)
        for (route in listOf(Route.Radio, Route.Parent, Route.YoungPeople, Route.TrackPage("t_test"), Route.PostBeat)) {
            assertFalse(youngAllows(waiting, route))
            assertFalse(youngAllows(open, route))
        }
        for (route in listOf(Route.Shelf, Route.Problem, Route.Security, Route.Credits))
            assertTrue(youngAllows(waiting, route))
        assertFalse(youngAllows(waiting, Route.YoungPost))
        assertTrue(youngAllows(open, Route.YoungPost))
        assertFalse(youngAllows(null, Route.YoungPost))
        assertTrue(youngAllows(null, Route.Radio))
    }

    @Test fun parseServerAccess() {
        val y = YoungAccess.from(JSONObject("""{"group":"16_17","state":"open","mayPost":true,"parent":"guardian"}"""))
        assertEquals("guardian", y.parent)
        assertTrue(y.canPost)
        assertFalse(YoungAccess.from(JSONObject()).open)
    }
}
