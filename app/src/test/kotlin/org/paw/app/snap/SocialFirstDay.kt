package org.paw.app.snap

import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runners.MethodSorters
import org.paw.app.model.realMillis
import org.paw.app.social.Mixdown
import org.paw.app.social.Route
import org.paw.app.social.SocialSession
import org.paw.app.social.SocialShell
import org.paw.app.social.StudioDoor
import org.paw.app.social.Tab
import org.robolectric.Shadows.shadowOf

/**
 * Deivox with nobody in it but its owner, whose account is from before
 * passwords: every screen has to make sense empty, since this is the first
 * thing anyone sees of it.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class SocialFirstDay : SnapshotBase() {
    private object NoMixes : StudioDoor {
        override fun record(name: String, beat: org.paw.app.social.Beat?, sound: java.io.File?, goal: org.paw.app.social.Goal?) {}
        override fun write() {}
        override fun mixes() = emptyList<Mixdown>()
        override fun settings() {}
    }

    private fun there(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = wait(text) { there(text) }
    private fun wait(what: String, until: () -> Boolean) {
        val end = realMillis() + 15_000
        while (!until()) {
            if (realMillis() > end) { snap("social-stuck"); throw AssertionError("Never came: $what. Asked: ${FirstDay.log().replace('\n', ',')}") }
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(30))
            compose.mainClock.advanceTimeBy(60)
            compose.waitForIdle()
            Thread.sleep(5)
        }
    }
    private fun open(tab: Tab, vararg routes: Route): SocialSession = FirstDay.session(tab, *routes).also { s ->
        s.studio = NoMixes
        content { SocialShell(s) {} }
    }
    private fun shot(name: String, shows: String, tab: Tab, vararg routes: Route, tap: String? = null) {
        val s = open(tab, *routes)
        if (tap != null) { waitFor(tap); compose.onAllNodesWithText(tap).onFirst().performClick() }
        waitFor(shows)
        settle()
        snap("first-$name")
        assertEquals("Nothing went wrong on the way", null, s.message)
    }

    @Test fun a_home() = shot("home", "It's quiet in here", Tab.Feed)
    @Test fun a_news() = shot("news", "No news yet", Tab.Feed, tap = "News")
    @Test fun a_discover() = shot("discover", "Get recognized", Tab.Discover)
    @Test fun a_me() = shot("me", "Nothing posted yet", Tab.Me)
    @Test fun a_judge() = shot("judge", "Hear one, get heard", Tab.Feed, Route.Judge)
    @Test fun a_judge_nothing() {
        val s = open(Tab.Feed, Route.Judge)
        waitFor("credits")
        compose.onAllNodesWithContentDescription("Go").onFirst().performClick()
        waitFor("You've heard everything")
        settle()
        snap("first-judge-nothing")
        assertEquals(null, s.message)
    }
    @Test fun a_charts() = shot("charts", "Nobody on it yet", Tab.Discover, Route.Charts())
    @Test fun a_battles() = shot("battles", "Nothing to vote on right now", Tab.Discover, Route.Battles())
    @Test fun a_beats() = shot("beats", "Share a beat", Tab.Discover, Route.Beats())
    @Test fun a_beatday() = shot("beatday", "No beat today", Tab.Discover, Route.BeatDayPage)
    @Test fun a_contests() = shot("contests", "No contest right now", Tab.Discover, Route.Contests)
    @Test fun a_chats() = shot("chats", "No chats yet", Tab.Feed, Route.Chats)
    @Test fun a_room() = shot("room", "Public chat", Tab.Feed, Route.RoomPage("m_public"))
    @Test fun a_activity() = shot("activity", "Nothing yet", Tab.Feed, Route.Activity)
    @Test fun a_crews() = shot("crews", "No crews yet", Tab.Me, Route.Crews)
    @Test fun a_career() = shot("career", "Show up every day", Tab.Me, Route.CareerPage)
    @Test fun my_statistics() = shot("mystats", "Total plays", Tab.Me, Route.MyStats)
    @Test fun a_post() = shot("post", "From the studio", Tab.Me, Route.Post())
    @Test fun a_team() = shot("team", "Before anyone can join freely", Tab.Me, Route.Team)

    /** What the owner does first: a password, and the code that comes with it. Runs last, since then there is one. */
    @Test fun z_the_first_password() {
        val s = open(Tab.Feed)
        waitFor("Set a password so you can't get locked out")
        compose.onAllNodesWithText("Set a password so you can't get locked out").onFirst().performClick()
        waitFor("Once more")
        val fields = compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction())
        fields[0].performTextInput("three words here")
        fields[1].performTextInput("three words here")
        compose.onAllNodesWithText("Set it").onFirst().performClick()
        waitFor("Write this down")
        settle()
        snap("first-code")
        compose.onAllNodesWithText("I have it somewhere safe").onFirst().performClick()
        waitFor("Judge now")
        wait("the bar to go") { !there("Set a password so you can't get locked out") }
        assertEquals(true, s.me?.hasPassword)
    }
}
