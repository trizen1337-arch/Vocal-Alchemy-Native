package org.paw.app.snap

import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.paw.app.model.realMillis
import org.paw.app.social.SocialSession
import org.paw.app.social.SocialShell
import org.paw.app.social.Tab
import org.robolectric.Shadows.shadowOf

/** What somebody of 14 sees, against the real server: as Deivox looks for everybody, with staying safe and reporting within reach. */
class SocialYoungSnapshots : SnapshotBase() {
    private fun there(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() || compose.onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String, here: Boolean = true) {
        val end = realMillis() + 20_000
        while (there(text) != here) {
            if (realMillis() > end) { snap("social-young-stuck"); throw AssertionError("Never ${if (here) "came" else "went"}: $text. Last asked: ${YoungTown.log().trim().takeLast(400).replace('\n', ',')}") }
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(30))
            compose.mainClock.advanceTimeBy(60); compose.waitForIdle(); Thread.sleep(5)
        }
    }
    private fun press(text: String) { (if (compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()) compose.onAllNodesWithText(text) else compose.onAllNodesWithContentDescription(text)).onFirst().performClick(); compose.waitForIdle() }
    private fun shot(name: String) { settle(); snap("social-young-$name") }

    @Test fun anEvening() {
        val s: SocialSession = YoungTown.session()
        content { SocialShell(s) {} }
        waitFor("Paper Planes at Noon")
        assertTrue("their own age first", there("Under 18 too"))
        for (t in listOf("Judge now", "Discover", "Following", "Comment")) assertTrue(t, !there(t))
        shot("feed")
        press("Keep Paper Planes at Noon"); waitFor("Don't keep Paper Planes at Noon")
        press("Make something"); waitFor("A new song in the studio"); shot("plus")
        assertTrue(!there("Ask Barvis") && !there("Find a beat"))
        s.hideSheet(); compose.waitForIdle()
        press("Stay safe"); waitFor("tell a grown-up you trust"); shot("safe"); s.hideSheet(); compose.waitForIdle()

        press("Me"); waitFor("posting"); shot("me")
        press("Account"); waitFor("Stay safe and report"); shot("account")

        // What keeps them safe comes before the first look at the chat.
        press("Chat"); waitFor("Before you chat"); assertTrue(!there("Filtered chat")); shot("before")
        press("Got it, open the chat"); waitFor("Filtered chat"); waitFor("Who wants to collab"); shot("chat")
        press("Who wants to collab"); waitFor("Report it"); press("Report it")
        waitFor("It asks who I am or where I live"); shot("report"); press("It asks who I am or where I live")
        waitFor("Thank you. We got it"); assertTrue(there("Call 911")); shot("reported")
        press("Hide everything from nova_slate"); waitFor("Who wants to collab", here = false)
        assertEquals(Tab.Chat, s.tab)
    }
}
