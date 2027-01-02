package org.paw.app.snap

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.paw.app.social.Features
import org.paw.app.social.features
import org.paw.app.social.quiet
import org.paw.app.social.report
import org.paw.app.social.askBarvis
import org.paw.app.social.congratulate
import org.json.JSONObject
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.paw.app.model.realMillis
import org.paw.app.model.ProjectStore
import org.paw.app.Fault
import org.paw.app.model.Rescued
import org.paw.app.social.addToPlaylist
import org.paw.app.social.giftTo
import org.paw.app.social.Beat
import org.paw.app.social.BeatTag
import org.paw.app.social.Goal
import org.paw.app.social.Mixdown
import org.paw.app.social.OpusExport
import org.paw.app.social.Person
import org.paw.app.social.Posting
import org.paw.app.social.ProblemPage
import org.paw.app.social.Profile
import org.paw.app.social.Release
import org.paw.app.social.Route
import org.paw.app.social.SocialSession
import org.paw.app.social.SocialShell
import org.paw.app.social.SongDraft
import org.paw.app.social.StudioDoor
import org.paw.app.social.Tab
import org.paw.app.ui.ExportChoiceCard
import org.paw.app.ui.ProjectListScreen
import org.paw.app.ui.RescueState
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowMediaPlayer

/** Every social screen, signed in to the real server with the demo town in it, and what tapping around does. */
class SocialScreens : SnapshotBase() {
    private val now = System.currentTimeMillis()

    @Before
    fun up() = ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(183_000, 0) }

    private class Door(private val mixes: List<Mixdown>) : StudioDoor {
        var asked = ""
        override fun record(name: String, beat: Beat?, sound: File?, goal: Goal?) { asked = "record $name ${beat?.title} ${sound?.name} $goal" }
        override fun write() { asked = "write" }
        override fun mixes() = mixes
        override fun settings() { asked = "settings" }
    }
    private val mixes = listOf(
        Mixdown("South Wicked", File("/x/South Wicked 24 Dec.wav"), now - 20 * 60_000L, lyrics = "Dust on the dash", beat = BeatTag("e_1", "Porch Light", Person("beatdoctor", "Beat Doctor"))),
        Mixdown("Answer to Nova", File("/x/Answer.wav"), now - 50 * 60_000L, goal = Goal.Answer("w_1", "nova_slate")),
        Mixdown("Night Shift", File("/x/Night Shift.m4a"), now - 3000 * 60_000L),
    )

    private fun there(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() ||
        compose.onAllNodesWithContentDescription(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Lets the network and the screen take turns until [until], and says what was on the screen if it never comes. */
    private fun wait(what: String, until: () -> Boolean) {
        val end = realMillis() + 15_000
        while (!until()) {
            if (realMillis() > end) {
                snap("social-stuck")
                val busy = Thread.getAllStackTraces().values.filter { t -> t.any { it.className.startsWith("org.paw.app.social") } }.map { t -> t.take(14).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } }
                throw AssertionError("Never came: $what. Last asked: ${DemoTown.log().trim().takeLast(400).replace('\n', ',')}. Still at it: ${busy.toString().take(500)}. On the screen: ${words()}")
            }
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(30))
            // Screens that look again every few seconds do so in the test's own time.
            compose.mainClock.advanceTimeBy(60)
            compose.waitForIdle()
            Thread.sleep(5)
        }
    }
    private fun words() = compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes()
        .mapNotNull { n -> n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString() }.take(60).joinToString(" | ")
    private fun waitFor(text: String) = wait(text) { there(text) }
    private fun pictures(s: SocialSession) = wait("pictures") { s.pictures.waiting == 0 }

    private fun open(s: SocialSession, door: Door = Door(mixes)): Door {
        s.studio = door
        content { SocialShell(s) { songs() } }
        return door
    }

    private fun shot(name: String, shows: String, s: SocialSession, scrollTo: String? = null) {
        open(s)
        waitFor(shows)
        // The list can still be on its way when its page is there.
        if (scrollTo != null) { wait("“$scrollTo”") { runCatching { scroll(scrollTo) }.isSuccess }; pictures(s) }
        look(name, s)
    }
    private fun look(name: String, s: SocialSession) {
        settle()
        pictures(s)
        snap(name)
        pictures(s)
        snap(name)
        assertEquals("Nothing went wrong on the way", null, s.message)
    }
    private fun scroll(to: String) = compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(to, substring = true))
    private fun text(t: String): SemanticsNodeInteraction = compose.onAllNodesWithText(t).onFirst()
    private fun icon(t: String): SemanticsNodeInteraction = compose.onAllNodesWithContentDescription(t).onFirst()

    @androidx.compose.runtime.Composable
    private fun songs(left: List<String> = emptyList(), rescue: RescueState? = null, oldApp: Boolean = false) = ProjectListScreen(
        entries = if (left.isNotEmpty() && rescue == null) emptyList() else listOf(
            ProjectStore.Entry("South Wicked", File("/x/South Wicked"), 1786043160000L),
            ProjectStore.Entry("Night Shift", File("/x/Night Shift"), 1785743160000L),
            ProjectStore.Entry("Verse ideas", File("/x/Verse ideas"), 1785443160000L),
        ),
        onOpen = {}, onCreate = {}, onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {}, onMakeBeat = {},
        leftBehind = left, rescue = rescue, oldApp = oldApp,
    )

    // The feed ------------------------------------------------------------------

    @Test fun home() = shot("social-home", "Judge now", DemoTown.session())
    @Test fun an_account_without_a_password_is_told() {
        val s = DemoTown.session()
        open(s)
        waitFor("Judge now")
        wait("the account") { s.me != null }
        s.me = s.me!!.copy(hasPassword = false)
        waitFor("Set a password so you can't get locked out")
        look("social-home-nopassword", s)
        text("Set a password so you can't get locked out").performClick()
        waitFor("Once more")
    }
    @Test fun home_battle() = shot("social-home-battle", "Judge now", DemoTown.session(), scrollTo = "Loud against smooth")
    @Test fun home_recent() {
        val s = DemoTown.session()
        open(s)
        waitFor("Recent")
        text("Recent").performClick()
        waitFor("Comment")
        scroll("Friday at the Lenox")
        look("social-home-photo", s)
    }
    @Test fun news() {
        val s = DemoTown.session()
        open(s)
        waitFor("News")
        text("News").performClick()
        waitFor("Battles are here")
        look("social-news", s)
    }

    @Test fun rotating_artist_features() {
        val s = DemoTown.session(Tab.Discover)
        open(s)
        waitFor("Featured artists")
        waitFor("First listens")
        waitFor("Emerging artists")
        look("social-artists", s)
        text("Get recognized").performScrollTo()
        look("social-emerging", s)
    }

    @Test fun playing_goes_on() {
        val s = DemoTown.session()
        open(s)
        waitFor("Comment")
        icon("Play").performClick()
        wait("the player") { s.player.playing }
        text("Discover").performClick()
        waitFor("Get recognized")
        // Still there over the tabs, with the way to the next one.
        assertTrue(there("Pause") && there("Next"))
        look("social-discover", s)
        val first = s.nowPlaying?.id
        icon("Next").performClick()
        wait("the next song") { s.nowPlaying?.id != first && s.player.playing }
        scroll2()
        waitFor("Artists to hear")
        look("social-discover-more", s)
        s.stopPlaying()
    }
    private fun scroll2() { compose.onAllNodesWithText("Artists to hear").onFirst().performScrollTo() }

    // This checks navigation and permissions without capturing a native screenshot.
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.LEGACY)
    @Test fun postedSongOpensInvitationOnlyProjectSetup() {
        val id = DemoTown.song("wicked")
        val s = DemoTown.session(Tab.Me, Route.TrackPage(id))
        open(s)
        waitFor("Send to Hot")
        pictures(s)
        settle()
        wait("link control") { runCatching { scroll("Link a Studio project") }.isSuccess }
        text("Link a Studio project").performClick()
        waitFor("Choose a Studio song")
        text("Choose a Studio song").performClick()
        waitFor("Pick one of your songs")
        val route = s.stack.last() as Route.NewCollab
        assertEquals(id, route.sourceId)
        val draft = s.draft<org.paw.app.social.SharedDraft>(route) { error("Missing project settings") }
        assertEquals(1, draft.from)
        assertEquals(false, draft.anyone)
        assertEquals(null, draft.song)
        pictures(s)
        settle()
    }

    @Test fun my_song() = shot("social-my-song", "Send to Hot", DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("wicked"))))
    @Test fun my_song_talk() = shot("social-comments", "Send to Hot", DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("wicked"))), scrollTo = "you wrong for that one")
    // Barvis listens -------------------------------------------------------------------

    @Test fun barvis_listened() = shot("social-listened-card", "Porch Light", DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("wicked"))), scrollTo = "Barvis listened")
    @Test fun what_barvis_says() {
        val s = DemoTown.session(Tab.Feed, Route.Listened(DemoTown.song("wicked")))
        open(s)
        waitFor("What works")
        look("social-listened", s)
        text("Show me how").performScrollTo().performClick()
        waitFor("Master your song")
        settle()
        look("social-listened-how", s)
        compose.runOnIdle { s.hideSheet() }
        wait("the sheet to go") { s.sheet == null }
        text("That's on purpose").performScrollTo().performClick()
        waitFor("You said that's on purpose")
        text("Yes").performScrollTo().performClick()
        waitFor("Good, that helps")
        settle()
        look("social-listened-said", s)
        text("Undo").performScrollTo().performClick()
        wait("it taken back") { !there("You said that's on purpose") }
        text("In numbers").performScrollTo()
        settle()
        look("social-listened-full", s)
    }
    @Test fun barvis_and_a_song_without_lyrics() = shot("social-listened-offer", "Add lyrics for a full review. If there are none, start your song’s goal with “Instrumental”.", DemoTown.session(Tab.Feed, Route.Listened(DemoTown.song("moving"))))
    @Test fun how_barvis_hears_styles() {
        val s = DemoTown.session(Tab.Me, Route.Styles)
        open(s)
        waitFor("Southern")
        look("social-styles", s)
        text("Southern").performClick()
        waitFor("People come for")
        look("social-style", s)
    }
    /** Tags from the long list, by typing or by looking, and one of one's own. */
    @Test fun what_kind_of_song() {
        val id = DemoTown.song("moving")
        val s = DemoTown.session(Tab.Me, Route.EditTrack(id))
        open(s)
        waitFor("How does it sound?")
        waitFor("Hip hop")
        text("All 233").performScrollTo().performClick()
        waitFor("Barvis goes by the first two")
        settle()
        look("social-tags-all", s)
        icon("Type to find one").performTextInput("Porch Soul")
        waitFor("Add “porch soul”")
        settle()
        look("social-kinds-own", s)
        text("Add “porch soul”").performClick()
        wait("it picked") { !there("Add “porch soul”") && there("Porch soul") }
        text("Done").performClick()
        settle()
        look("social-kinds", s)
        text("Save").performScrollTo().performClick()
        wait("saved") { s.message == "Saved" }
        s.message = null
        val t = runBlocking { s.api.track(id) }
        assertEquals(listOf("lo-fi", "boom bap", "porch soul") to listOf("conscious"), t.sound to t.writing)
    }

    @Test fun reactions() {
        // Held down, the like opens all of them, and a tap on it still only likes.
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("storm")), handle = "nova_slate")
        open(s)
        waitFor("Barometer")
        val was = runBlocking { s.api.track(DemoTown.song("storm")) }
        icon(if (was.youLiked) "Liked" else "Like").performTouchInput { longClick() }
        for ((_, name) in org.paw.app.social.REACTIONS) icon(name.substringAfter(' ')).assertExists()
        icon("Smooth").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithContentDescription("GOAT").fetchSemanticsNodes().size)
        wait("the server has it") { runBlocking { ("smooth" in s.api.track(DemoTown.song("storm")).yourReactions) != ("smooth" in was.yourReactions) } }
        assertEquals(was.youLiked, runBlocking { s.api.track(DemoTown.song("storm")) }.youLiked)
        // Taken back where it was given.
        icon("React").performClick()
        icon("Smooth").performClick()
        wait("the server took it back") { runBlocking { s.api.track(DemoTown.song("storm")).yourReactions == was.yourReactions } }
    }

    @Test fun feat_song() = shot("social-feat-song", "Three pens", DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("mecca"))))
    @Test fun numbers() = shot("social-stats", "Plays by day", DemoTown.session(Tab.Feed, Route.StatsPage(DemoTown.song("wicked"))))

    @Test fun liking_and_talking() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("storm")), handle = "nova_slate")
        open(s)
        waitFor("Barometer")
        val was = runBlocking { s.api.track(DemoTown.song("storm")) }
        icon(if (was.youLiked) "Liked" else "Like").performClick()
        icon("React").performClick()
        icon("GOAT").performClick()
        icon("Write to Quiet Storm").performTextInput("The pen on this")
        icon("Send").performClick()
        // It is below what the song is like, which is a tap to open and no more than a line until then.
        wait("The pen on this") { runCatching { scroll("The pen on this") }.isSuccess }
        val now = runBlocking { s.api.track(DemoTown.song("storm")) }
        assertEquals(!was.youLiked, now.youLiked)
        assertEquals("goat" !in was.yourReactions, "goat" in now.yourReactions)
        assertEquals(was.comments + 1, now.comments)
        assertEquals(null, s.message)
    }

    // Battles, beats, contests, charts ---------------------------------------------

    @Test fun battle() = shot("social-battle", "Hear both verses", DemoTown.session(Tab.Feed, Route.BattlePage(DemoTown.id("live"))))
    @Test fun called_out() = shot("social-battle-called", "Answer it", DemoTown.session(Tab.Feed, Route.BattlePage(DemoTown.id("called"))))
    @Test fun battle_over() = shot("social-battle-over", "You took it", DemoTown.session(Tab.Feed, Route.BattlePage(DemoTown.id("over"))))
    @Test fun collabs() = shot("social-collabs", "Porch cypher", DemoTown.session(Tab.Feed, Route.Collabs()))
    @Test fun song_together() = shot("social-together", "Hear it so far", DemoTown.session(Tab.Feed, Route.CollabPage(DemoTown.id("night"))))
    @Test fun song_together_asked() = shot("social-together-asked", "I'm in", DemoTown.session(Tab.Feed, Route.CollabPage(DemoTown.id("rivers"))))
    @Test fun song_together_open() = shot("social-together-open", "Ask to join", DemoTown.session(Tab.Feed, Route.CollabPage(DemoTown.id("looking"))))
    @Test fun new_song_together() = shot("social-together-new", "Start it", DemoTown.session(Tab.Feed, Route.NewCollab()))
    @Test fun the_two_ways_to_start_one() {
        val s = DemoTown.session(Tab.Feed, Route.NewCollab("kaylo"))
        open(s)
        waitFor("@kaylo")
        text("A cypher").performClick()
        waitFor("Bars each")
        assertEquals(Route.NewCypher(with = "kaylo"), s.stack.last())
    }
    @Test fun lyrics_wait_for_the_next_save() {
        val id = DemoTown.id("night")
        val s = DemoTown.session(Tab.Feed, Route.CollabPage(id), handle = "versace_v")
        open(s)
        waitFor("Listen in the studio")
        text("Write lyrics").performClick()
        waitFor("Write your part")
        look("social-together-words", s)
    }
    @Test fun cypher_of_yours() = shot("social-cypher", "Put it together", DemoTown.session(Tab.Feed, Route.CypherPage(DemoTown.id("cypher"))))
    @Test fun cypher_wanted() = shot("social-cypher-asked", "I'm in", DemoTown.session(Tab.Feed, Route.CypherPage(DemoTown.id("loud"))))
    @Test fun new_cypher() = shot("social-cypher-new", "Start it", DemoTown.session(Tab.Feed, Route.NewCypher()))
    @Test fun battles() = shot("social-battles", "Start a battle", DemoTown.session(Tab.Feed, Route.Battles(1)))
    @Test fun an_open_battle_is_answered_from_its_card() {
        val s = DemoTown.session(Tab.Feed, Route.Battles(1), handle = "rookiemarz")
        open(s)
        waitFor("Respond")
        // Blind, so there is a lock where the play button would be.
        waitFor("Opens when answered")
        waitFor("Blind: both verses open once it's answered.")
        waitFor("Check it out")
        look("social-battle-blind", s)
        text("Respond").performClick()
        wait("a verse to get") { ((s.stack.lastOrNull() as? Route.GetVerse)?.goal as? Goal.Answer)?.against == "quietstorm" }
        waitFor("The verse you're answering. Blind until you do")
    }
    @Test fun a_call_to_battle_is_blind_unless_it_is_switched() {
        val s = DemoTown.session(Tab.Feed, Route.Post(mixes[2], Goal.CallOut(null)))
        open(s)
        waitFor("Let people hear it first")
        waitFor("Whoever answers first is in. They hear yours once theirs is in.")
        look("social-battle-send", s)
        text("Let people hear it first").performScrollTo().performClick()
        waitFor("People can play your verse right away")
        waitFor("Whoever answers first is in. Voting opens after that.")
    }

    @Test fun a_vote_counts_after_both_were_heard() {
        val id = DemoTown.id("live")
        val s = DemoTown.session(Tab.Feed, Route.BattlePage(id), handle = "rookiemarz")
        open(s)
        waitFor("Hear both verses")
        icon("Vote for Kay Lo").performClick()
        assertEquals("Hear both verses first", s.message)
        s.message = null
        // Both verses, with the server's clock doing the waiting.
        runBlocking {
            for (side in listOf("by", "to")) {
                s.api.post("/v1/battles/$id/heard", "side" to side, "ms" to 0)
                DemoTown.later(60_000)
                s.api.post("/v1/battles/$id/heard", "side" to side, "ms" to 60_000)
            }
        }
        // The screen hears of it as soon as it plays.
        compose.onAllNodesWithContentDescription("Play").onFirst().performClick()
        wait("hearing") { s.now(runBlocking { s.api.battle(id) }).let { it.heardBy >= it.needBy && it.heardTo >= it.needTo && it.needBy > 0 } }
        compose.runOnUiThread { s.stopPlaying(); s.vote(runBlocking { s.api.battle(id) }, "by") }
        waitFor("%")
        assertEquals("by", runBlocking { s.api.battle(id) }.yourVote)
        look("social-battle-voted", s)
    }

    @Test fun answering() {
        val s = DemoTown.session(Tab.Feed, Route.GetVerse(Goal.Answer(DemoTown.id("called"), "nova_slate")))
        val door = open(s)
        waitFor("Record on Hard Booming")
        waitFor("Answer to Nova")
        look("social-get-verse", s)
        // The beat is fetched and the studio opens on it, knowing what it's for.
        text("Record on Hard Booming").performClick()
        wait("the studio") { door.asked.isNotEmpty() }
        assertEquals("record Hard Booming Hard Booming Hard Booming 142bpm.opus ${Goal.Answer(DemoTown.id("called"), "nova_slate")}", door.asked)
    }
    @Test fun starting_a_battle() = shot("social-battle-start", "Who are you calling out?", DemoTown.session(Tab.Feed, Route.GetVerse(Goal.CallOut(null))))

    @Test fun beats() = shot("social-beats", "Cold Block", DemoTown.session(Tab.Feed, Route.Beats(Goal.CallOut("kaylo"))))
    @Test fun beat() = shot("social-beat", "Record on it", DemoTown.session(Tab.Feed, Route.BeatPage(DemoTown.beat("porch"))))
    @Test fun beat_of_the_day() = shot("social-beatday", "Today's songs", DemoTown.session(Tab.Feed, Route.BeatDayPage))
    @Test fun charts() {
        val s = DemoTown.session(Tab.Feed, Route.Charts())
        // The demo's older plays drop out at the start of a new UTC week.
        val first = runBlocking { s.api.top("songs", "now") }.places.first()
        assertEquals(1, first.rank)
        shot("social-charts", requireNotNull(first.track).title, s)
    }
    @Test fun charts_battles() = shot("social-charts-battles", "Kay Lo vs", DemoTown.session(Tab.Feed, Route.Charts("battles")))
    @Test fun charts_crews() = shot("social-charts-crews", "Start a crew", DemoTown.session(Tab.Feed, Route.Charts("crews")))
    @Test fun contests() = shot("social-contests", "Flip the Porch Light", DemoTown.session(Tab.Feed, Route.Contests))
    @Test fun contest() = shot("social-contest", "Record on it", DemoTown.session(Tab.Feed, Route.ContestPage(DemoTown.id("contest"))))

    // Judging ----------------------------------------------------------------------

    @Test fun judging() {
        val s = DemoTown.session(Tab.Feed, Route.Judge, handle = "rookiemarz")
        open(s)
        waitFor("judged today")
        look("social-judge", s)
        icon("Go").performClick()
        waitFor("Impression")
        // Judging stays blind: nothing on the way to the rating names a song or an artist.
        val town = listOf("Kay Lo", "SotS the Artist", "Verse", "Mina Ray", "Oldtown Jay", "Big Lenox", "Quiet Storm", "South Wicked", "Gold Teeth", "Night Shift", "Barometer")
        for (t in town) assertTrue("$t shows", compose.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isEmpty())
        for ((mark, n) in listOf("Bars" to 9f, "Delivery" to 7f, "Impression" to 8f)) icon(mark).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(n) }
        compose.waitForIdle()
        look("social-judge-song", s)
        icon("What works, and what would make it better?").performScrollTo().performTextInput("The hook comes in late, bring it up to the first 20 seconds")
        val a = runBlocking { s.api.judgeNext()!! }
        DemoTown.later(200_000)
        runBlocking { s.api.post("/v1/judge/${a.id}/ping", "positionMs" to a.needMs + 1000) }
        wait("enough heard") { compose.onAllNodesWithText("Rate it").fetchSemanticsNodes().isNotEmpty() }
        text("Rate it").performClick()
        waitFor("You've earned")
        waitFor("something they can work with")
        look("social-judge-done", s)
        // Words that say nothing earn nothing, and it says what would.
        text("Judge again").performClick()
        waitFor("Impression")
        for (mark in listOf("Bars", "Delivery", "Impression")) icon(mark).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(7f) }
        icon("What works, and what would make it better?").performScrollTo().performTextInput("fire bro")
        val b = runBlocking { s.api.judgeNext()!! }
        DemoTown.later(200_000)
        runBlocking { s.api.post("/v1/judge/${b.id}/ping", "positionMs" to b.needMs + 1000) }
        wait("enough heard") { compose.onAllNodesWithText("Rate it").fetchSemanticsNodes().isNotEmpty() }
        text("Rate it").performClick()
        waitFor("No credit this time")
        look("social-judge-nothing", s)
    }
    @Test fun what_judges_said() = shot("social-feedback", "Helpful", DemoTown.session(Tab.Feed, Route.FeedbackPage()))

    // Finding ----------------------------------------------------------------------

    @Test fun search() {
        val s = DemoTown.session(Tab.Discover, Route.Search("night"))
        open(s)
        waitFor("Night School")
        look("social-search", s)
    }
    @Test fun playlist() = shot("social-playlist", "Writers first", DemoTown.session(Tab.Discover, Route.PlaylistPage(DemoTown.list("pens"))))
    @Test fun career() = shot("social-career", "Show up every day", DemoTown.session(Tab.Discover, Route.CareerPage))

    // People -----------------------------------------------------------------------

    @Test fun me() = shot("social-me", "Keep Moving On", DemoTown.session(Tab.Me))
    @Test fun not_posted() {
        val s = DemoTown.session(Tab.Me)
        open(s)
        waitFor("Not posted")
        text("Not posted").performScrollTo().performClick()
        waitFor("Answers @nova_slate")
        look("social-me-mixes", s)
    }
    @Test fun someone() = shot("social-someone", "Gold Teeth", DemoTown.session(Tab.Feed, Route.ProfilePage("kaylo")))
    @Test fun a_members_page() = shot("social-member-page", "Boom Goes", DemoTown.session(Tab.Feed, Route.ProfilePage("versace_v")))
    @Test fun someone_menu() {
        val s = DemoTown.session(Tab.Feed, Route.ProfilePage("nova_slate"))
        open(s)
        waitFor("Night writer")
        icon("More").performClick()
        waitFor("Invite to collab")
        text("Invite to collab").performClick()
        waitFor("Everyone adds what they want: verses, hooks, instruments, ad-libs")
        assertEquals(Route.NewCollab("nova_slate"), s.stack.last())
    }
    @Test fun following_someone_new() {
        val s = DemoTown.session(Tab.Feed, Route.ProfilePage("quietstorm"))
        open(s)
        waitFor("Soft voice")
        text("Follow").performClick()
        wait("the server") { runBlocking { s.api.profile("quietstorm") }.youFollow }
        waitFor("Following")
    }
    @Test fun edit_page() = shot("social-edit", "Artist name", DemoTown.session(Tab.Me, Route.EditProfile))
    @Test fun crew() = shot("social-crew", "Crew chat", DemoTown.session(Tab.Me, Route.CrewPage("unity")))
    @Test fun crew_members() = shot("social-crew-members", "Crew chat", DemoTown.session(Tab.Me, Route.CrewPage("unity")), scrollTo = "Beat Doctor")
    @Test fun crews() = shot("social-crews", "Night School", DemoTown.session(Tab.Me, Route.Crews))

    // Talking ----------------------------------------------------------------------

    @Test fun chats() = shot("social-chats", "Mina Ray", DemoTown.session(Tab.Me, Route.Chats))
    @Test fun dm() = shot("social-dm", "leave the last eight", DemoTown.session(Tab.Me, Route.Chat("minaray")))
    @Test fun public_chat() = shot("social-public", "Who wants to collab", DemoTown.session(Tab.Me, Route.RoomPage(DemoTown.id("plaza"))))
    @Test fun crew_chat() {
        val s = DemoTown.session(Tab.Me, Route.RoomPage(DemoTown.id("unity")))
        open(s)
        waitFor("harmony")
        look("social-crew-chat", s)
        icon("Message").performTextInput("On it right now")
        icon("Send").performClick()
        waitFor("On it right now")
        assertEquals(null, s.message)
    }
    @Test fun activity() = shot("social-activity", "wants you on the song", DemoTown.session(Tab.Feed, Route.Activity))
    @Test fun invites() {
        val s = DemoTown.session(Tab.Feed, Route.Activity)
        open(s)
        waitFor("Invites (")
        compose.onAllNodesWithText("Invites (", substring = true).onFirst().performClick()
        waitFor("Still Raining remix")
        look("social-invites", s)
    }
    /** On somebody's song, asked first: a yes puts it on your page. */
    @Test fun asked_onto_a_song() {
        val s = DemoTown.session(Tab.Feed, Route.Activity)
        open(s)
        waitFor("Invites (")
        compose.onAllNodesWithText("Invites (", substring = true).onFirst().performClick()
        waitFor("Kay Lo says you're on Gold Teeth")
        look("social-asked", s)
        text("Put me on it").performClick()
        wait("the yes") { s.message == "You're on it. It's on your page now" }
        s.message = null
        assertTrue(runBlocking { s.api.userTracks("sots") }.any { it.title == "Gold Teeth" && it.feats.any { f -> f.handle == "sots" } })
    }

    /** Collaborators of a song that is long up: picked while typing, a name for whoever isn't here, and taken off again. */
    @Test fun collaborators() {
        val id = DemoTown.song("wicked")
        val s = DemoTown.session(Tab.Me, Route.EditTrack(id))
        open(s)
        waitFor("Collaborators")
        icon("A name or a @handle").performScrollTo().performTextInput("mina")
        waitFor("@minaray")
        look("social-collaborators-pick", s)
        text("@minaray").performScrollTo().performClick()
        wait("her on it") { compose.onAllNodesWithContentDescription("Take Mina Ray off").fetchSemanticsNodes().isNotEmpty() }
        icon("A name or a @handle").performScrollTo().performTextInput("Big Unc")
        waitFor("Add “Big Unc” as a name")
        text("Add “Big Unc” as a name").performScrollTo().performClick()
        settle()
        look("social-collaborators", s)
        text("Save").performScrollTo().performClick()
        wait("saved") { s.message == "Saved" }
        s.message = null
        val t = runBlocking { s.api.track(id) }
        assertEquals(listOf("minaray") to listOf("Big Unc"), t.asked.map { it.handle } to t.guests)
        assertTrue("not on it before the yes", t.feats.isEmpty())
        assertTrue(runBlocking { DemoTown.session(handle = "minaray").api.tags() }.any { it.id == id })
    }
    @Test fun collab() = shot("social-collab", "mina hook take 3", DemoTown.session(Tab.Me, Route.CollabPage(DemoTown.id("remix"))))

    // Making, sharing, settings -------------------------------------------------------

    /** Last in the + menu. He opens a place, finds people by name, and never follows or writes by himself. */
    @Test fun barvis() {
        val s = DemoTown.session()
        org.paw.app.BarvisHome.context = androidx.test.core.app.ApplicationProvider.getApplicationContext()
        org.paw.app.BarvisHome.last = null
        val ears = FakeEars()
        val door = object : StudioDoor {
            var asked = ""
            override fun record(name: String, beat: Beat?, sound: File?, goal: Goal?) { asked += "record " }
            override fun write() {}
            override fun mixes() = mixes
            override fun settings() {}
            override fun openSong(name: String): Boolean { asked += "open $name "; return name.isEmpty() }
            override fun later(steps: List<org.paw.app.barvis.Step>) { asked += "then " + steps.joinToString { it.act.id } }
            override fun whatNext() = org.paw.app.barvis.nextOutside("South Wicked")
            override val ears get() = ears
        }
        s.studio = door
        content { SocialShell(s) { songs() } }
        waitFor("Judge now")
        icon("Make something").performClick()
        text("Ask Barvis").performScrollTo()
        look("social-plus-barvis", s)
        text("Ask Barvis").performClick()
        wait("him") { org.paw.app.BarvisHome.barvis != null }
        fun ask(line: String) { compose.onNodeWithTag("barvis-words").performTextReplacement(line); compose.onNodeWithTag("barvis-words").performImeAction(); settle() }
        fun again() { if (s.sheet == null) { compose.runOnIdle { s.askBarvis() }; settle() } }
        look("social-barvis", s)
        ask("what do i do next"); look("social-barvis-next", s)
        ask("follow kaylo")
        waitFor("yours to tap")
        assertTrue(s.stack.isEmpty())
        ask("open the charts")
        assertEquals(Route.Charts(), s.stack.last())
        again(); ask("pull up kay lo")
        wait("his page") { s.stack.lastOrNull() == Route.ProfilePage("kaylo") }
        again(); ask("new song, 92 bpm, then record")
        assertEquals("record then set_tempo, record", door.asked)
        again(); ask("turn the voice up")
        waitFor("Open a song first")
        // Held down, the + listens at once.
        compose.runOnIdle { s.hideSheet(); s.stack.toList().forEach { _ -> s.back() } }; settle()
        icon("Make something").performTouchInput { longClick() }
        wait("the microphone") { ears.open }
        compose.runOnIdle { ears.done("show me the battles") }
        // What was heard is shown first, and nothing happens before the tap.
        waitFor("Is this what you meant?")
        assertTrue("Nothing moved before the tap", s.stack.none { it is Route.Battles })
        text("Open the battles").performScrollTo().performClick()
        wait("the battles") { s.stack.lastOrNull() is Route.Battles }
    }

    /** Somebody who only listens: four tabs without the studio, and there and back in Settings and behind the +. */
    @Test fun listener_mode() {
        fun gone(t: String) = assertEquals("No “$t”", 0, compose.onAllNodesWithText(t).fetchSemanticsNodes().size)
        fun icons(t: String) = compose.onAllNodesWithContentDescription(t).fetchSemanticsNodes().size
        val s = DemoTown.session(Tab.Me, Route.Settings, handle = "rookiemarz")
        val door = open(s)
        waitFor("Listener mode")
        assertTrue("Whoever was here before is an artist", !s.listener)
        text("Studio settings")
        text("Listener mode").performClick()
        wait("a listener") { s.listener }
        gone("Studio settings"); gone("Barvis can suggest me")
        look("social-listener-settings", s)
        compose.runOnIdle { s.back() }
        waitFor("@rookiemarz")
        assertEquals(1, icons("Radio")); assertEquals(0, icons("Studio")); gone("Not posted")
        icon("Radio").performClick()
        waitFor("Your station")
        assertEquals("A tab has nothing to go back to", 0, icons("Back"))
        look("social-listener-listen", s)
        compose.runOnIdle { s.open(Route.ProfilePage("kaylo")); s.open(Route.Radio) }
        assertTrue("From anywhere, Radio is the tab", s.tab == Tab.Radio && s.stack.isEmpty())
        icon("Discover").performClick()
        waitFor("Judge new music")
        gone("Collabs"); gone("Get recognized")
        look("social-listener-discover", s)
        icon("More to do").performClick()
        waitFor("Make music too")
        gone("Make a beat")
        look("social-listener-plus", s)
        text("Make music too").performClick()
        wait("the studio") { s.tab == Tab.Studio && !s.listener }
        assertEquals(1, icons("Studio")); assertEquals("For artists, Radio is in the feed", 0, icons("Radio")); assertEquals("", door.asked)
    }

    @Test fun plus() {
        val s = DemoTown.session()
        val door = open(s)
        waitFor("Judge now")
        icon("Make something").performClick()
        waitFor("Start a battle")
        settle()
        look("social-plus", s)
        text("Write").performClick()
        compose.waitForIdle()
        assertEquals("write", door.asked)
    }
    @Test fun send_to_hot() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("wicked")))
        open(s)
        waitFor("Send to Hot")
        text("Send to Hot").performScrollTo().performClick()
        waitFor("free send")
        settle()
        look("social-hot", s)
    }
    @Test fun membership() = shot("social-membership", "What members get", DemoTown.session(Tab.Discover, Route.MembershipPage))
    @Test fun membership_earning() = shot("social-membership-earn", "What members get", DemoTown.session(Tab.Discover, Route.MembershipPage), scrollTo = "Check in seven days in a row")
    /** The town is one for all the tests, so nobody stays a member. */
    private fun asMember(s: SocialSession, then: () -> Unit) {
        fun give(days: Int) = kotlinx.coroutines.runBlocking { s.api.post("/demo/member", "handle" to "sots", "days" to days) }
        give(14)
        try { then() } finally { give(0) }
    }
    @Test fun a_member() {
        val s = DemoTown.session(Tab.Discover, Route.MembershipPage)
        asMember(s) { open(s); waitFor("You're a member"); settle(); look("social-member", s) }
    }
    @Test fun a_member_sends_to_hot() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("wicked")))
        asMember(s) {
            open(s)
            waitFor("Send to Hot")
            text("Send to Hot").performScrollTo().performClick()
            waitFor("left this week")
            settle()
            look("social-hot-member", s)
        }
    }
    // The shop, reviews by the team and presents ----------------------------------------------

    private fun demo(path: String, vararg f: Pair<String, Any?>) = kotlinx.coroutines.runBlocking { DemoTown.session().api.post("/demo/$path", *f) }
    /** With things for sale, paid for on a page that isn't really Stripe's. */
    private fun selling(then: () -> Unit) { demo("shop", "site" to DemoTown.url); try { then() } finally { demo("shop", "site" to "") } }

    @Test fun the_shop() = selling { shot("social-shop", "Credits", DemoTown.session(Tab.Me, Route.ShopPage)) }
    @Test fun the_shop_is_closed() = shot("social-shop-closed", "Nothing for sale yet", DemoTown.session(Tab.Me, Route.ShopPage))
    @Test fun getting_feedback() = shot("social-get-feedback", "Team review", DemoTown.session(Tab.Feed, Route.GetFeedback(DemoTown.song("wicked"))))
    @Test fun buying_credits_for_a_review() = selling {
        val s = DemoTown.session(Tab.Feed, Route.GetFeedback(DemoTown.song("wicked")))
        val had = kotlinx.coroutines.runBlocking { s.api.get("/v1/me").getJSONObject("user").getInt("credits") }
        demo("credits", "handle" to "sots", "credits" to 20)
        try {
            open(s)
            waitFor("credits for \$1.99")
            compose.onAllNodesWithText("credits for \$1.99", substring = true).onFirst().performScrollTo().performClick()
            waitFor("go to pay")
            settle()
            look("social-buy", s)
            compose.onAllNodesWithText("go to pay", substring = true).onFirst().performClick()
            // The demo's payment company says it was paid a second later; the app asks until it hears it.
            wait("the credits") { s.payment != null }
            wait("the page to pay on") { shadowOf(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()).peekNextStartedActivity() != null || s.payment?.order != null }
            kotlinx.coroutines.runBlocking { Thread.sleep(1500); s.till.settle(s) }
            assertEquals("Thank you. 200 credits are yours", s.payment?.done)
            s.message = null
        } finally { demo("credits", "handle" to "sots", "credits" to had) }
    }
    @Test fun a_review_by_the_team() = shot("social-team-review", "Fix this first", DemoTown.session(Tab.Feed, Route.GetFeedback(DemoTown.song("moving"))))
    @Test fun team_reviews_to_write() = shot("social-review-queue", "Waiting, the oldest first", DemoTown.session(Tab.Me, Route.ReviewQueue, handle = "quietstorm"))
    @Test fun writing_a_team_review() = shot("social-review-write", "Moments", DemoTown.session(Tab.Me, Route.WriteReview("tr_demo3"), handle = "quietstorm"), scrollTo = null)
    @Test fun giving_membership_to_somebody() = selling {
        val s = DemoTown.session(Tab.Feed, Route.ProfilePage("kaylo"))
        open(s)
        waitFor("Kay Lo")
        s.giftTo(Person("kaylo", "Kay Lo"))
        waitFor("A month for")
        settle()
        look("social-gift", s)
    }
    @Test fun people_barvis_would_ask() {
        val s = DemoTown.session(Tab.Discover, Route.NewCollab())
        open(s)
        waitFor("Barvis thinks they could fit")
        compose.onAllNodesWithText("Add").onLast().performScrollTo()
        look("social-fits", s)
        compose.onAllNodesWithText("Add").onFirst().performScrollTo().performClick()
        wait("the one who was added") { compose.onAllNodesWithContentDescription("Take @", substring = true).fetchSemanticsNodes().size == 1 }
    }
    @Test fun sending_somebody_elses_song() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("gold")))
        open(s)
        waitFor("Send it to Hot")
        icon("Send it to Hot").performScrollTo().performClick()
        waitFor("It counts as your send")
        settle()
        look("social-hot-theirs", s)
    }

    // Deivox Radio, judge sessions and the team ----------------------------------------------

    @Test fun radio() = shot("social-radio", "Coming up", DemoTown.session(Tab.Radio))
    @Test fun radio_further() = shot("social-radio-2", "Coming up", DemoTown.session(Tab.Radio), scrollTo = "Look around")
    /** The dial: only looking while it is quiet, and heard at once while the radio is on. */
    @Test fun turning_the_dial() {
        val s = DemoTown.session(Tab.Radio)
        open(s)
        waitFor("Your station")
        text("Your station").performClick()
        waitFor("More about this station")
        assertEquals("Nothing plays by looking", null, s.nowPlaying)
        icon("Play the radio").performClick()
        wait("it is on") { s.onAir && s.station?.key == "you" && s.nowPlaying != null }
        look("social-radio-on", s)
        text("First listeners").performScrollTo().performClick()
        wait("the next station") { s.onAir && s.station?.key == "new" }
        text("Deivox Radio").performScrollTo().performClick()
        wait("the line for everybody") { s.onAir && s.station == null && s.nowPlaying != null }
        s.stopPlaying()
    }

    // Listening ---------------------------------------------------------------------------------

    @Test fun radio_yours() = shot("social-radio-3", "Coming up", DemoTown.session(Tab.Radio), scrollTo = "Open the studio")
    @Test fun station() = shot("social-station", "It starts with", DemoTown.session(Tab.Discover, Route.StationPage("you")))
    @Test fun station_of_a_feel() = shot("social-station-word", "More of this", DemoTown.session(Tab.Discover, Route.StationPage("mood:dark")))
    @Test fun explore() = shot("social-explore", "Trap", DemoTown.session(Tab.Discover, Route.Explore()))
    @Test fun a_word() = shot("social-word", "Next to it", DemoTown.session(Tab.Discover, Route.WordPage("sound", "trap")))
    @Test fun liked() = shot("social-liked", "Gold Teeth", DemoTown.session(Tab.Discover, Route.Liked))
    @Test fun played() = shot("social-history", "Only you can see this", DemoTown.session(Tab.Discover, Route.History))
    @Test fun listening() = shot("social-listening", "What it goes by", DemoTown.session(Tab.Discover, Route.Listening))
    @Test fun beats_like() = shot("social-beats-like", "Beats that go with it", DemoTown.session(Tab.Discover, Route.BeatsLike(DemoTown.beat("porch"))))
    @Test fun what_it_is_like() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("wicked")))
        open(s)
        waitFor("Send to Hot")
        wait("the card") { runCatching { scroll("What it's like") }.isSuccess }
        text("What it's like").performClick()
        waitFor("Said by the artist")
        look("social-music", s)
    }
    /** A station plays, is skipped without end, and the queue of a list can be changed. */
    @Test fun playing_on() {
        val s = DemoTown.session(Tab.Discover, Route.StationPage("you"))
        open(s)
        waitFor("It starts with")
        icon("Play the station").performClick()
        wait("it is on") { s.onAir && s.nowPlaying != null && s.station?.key == "you" }
        s.open(Route.Playing)
        waitFor("Up next")
        look("social-playing", s)
        repeat(12) { val was = s.nowPlaying?.id; s.skip(1); wait("the next one, $it") { s.nowPlaying?.id != was } }
        assertTrue("The station is still on", s.onAir && s.station?.key == "you")
        val list = runBlocking { s.api.radio().line }.take(4)
        s.play(list[0], list)
        assertEquals("A song somebody picks is no station", null, s.station)
        s.queue.move(list[3].id, -999, list[0].id)
        assertEquals(listOf(list[0], list[3], list[1], list[2]).map { it.id }, s.queue.songs.map { it.id })
        s.skip(1)
        assertEquals(list[3].id, s.nowPlaying?.id)
        s.stopPlaying()
        assertEquals(null, s.nowPlaying)
    }

    @Test fun radio_picks() = shot("social-radio-picks", "First week here, and already this", DemoTown.session(Tab.Discover, Route.RadioPicks))
    private fun judges(song: String, shows: String, name: String) {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song(song)))
        open(s)
        waitFor("Send to Hot")
        compose.onAllNodesWithContentDescription("More").onFirst().performScrollTo().performClick()
        waitFor("Get more judges")
        text("Get more judges").performClick()
        waitFor(shows)
        settle()
        look(name, s)
    }
    @Test fun a_judge_session_running() = judges("wicked", "of 25 judges heard it", "social-judges-on") // nine, or more when another test here judged it first
    @Test fun asking_for_judges() = judges("moving", "Extra listens", "social-judges")

    /** Opens the sheet of the page that is open. */
    private fun tools(shows: String) {
        wait("the shield") { compose.onAllNodesWithContentDescription("Team tools").fetchSemanticsNodes().isNotEmpty() }
        icon("Team tools").performClick()
        waitFor(shows)
        settle()
    }
    @Test fun the_team() = shot("social-team", "Look after it", DemoTown.session(Tab.Me, Route.Team))
    @Test fun the_team_below() {
        val s = DemoTown.session(Tab.Me, Route.Team)
        open(s)
        waitFor("Look after it")
        waitFor("Joining")
        compose.onAllNodesWithText("Joining", substring = true).onFirst().performScrollTo()
        look("social-team-more", s)
    }
    @Test fun the_team_as_a_mod() {
        val s = DemoTown.session(Tab.Me, Route.Team, handle = "quietstorm")
        open(s)
        waitFor("You're a mod")
        look("social-team-mod", s)
        assertTrue("Money is the owner's", !there("Money"))
        assertTrue("Contests are for admins", !there("New contest"))
    }
    @Test fun tools_for_a_song() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("gold")))
        open(s)
        tools("Take it down for good")
        look("social-tools-song", s)
        text("Hide it").performScrollTo().performClick()
        waitFor("Why hide it?")
        settle()
        look("social-tools-why", s)
    }
    @Test fun tools_for_a_song_as_a_mod() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("porch")), handle = "quietstorm")
        open(s)
        tools("Hide it")
        assertTrue("A mod can't delete for good", !there("Take it down for good"))
        look("social-tools-mod", s)
        text("Send a warning").performScrollTo()
        settle()
        look("social-tools-mod-more", s)
    }
    @Test fun tools_for_a_person() {
        val s = DemoTown.session(Tab.Discover, Route.ProfilePage("big_lenox"))
        open(s)
        tools("Give membership")
        look("social-tools-person", s)
        text("What they can do here").performScrollTo().performClick()
        waitFor("Their roles in the music")
        settle()
        look("social-tools-role", s)
    }
    @Test fun giving_membership() {
        val s = DemoTown.session(Tab.Discover, Route.ProfilePage("oldtown_jay"))
        open(s)
        tools("Give membership")
        text("Give membership").performScrollTo().performClick()
        waitFor("They get a note about it")
        settle()
        look("social-give-membership", s)
    }
    @Test fun picking_with_the_shield() {
        val id = DemoTown.song("storm")
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(id))
        open(s)
        tools("Plays for everyone who tunes in")
        text("Deivox Radio").performScrollTo().performClick()
        waitFor("Say why you picked it")
        assertTrue("It's on the radio", kotlinx.coroutines.runBlocking { s.api.radioPicks().any { it.track?.id == id } })
        text("Deivox Radio").performScrollTo().performClick()
        waitFor("Plays for everyone who tunes in")
        assertTrue("It's off again", kotlinx.coroutines.runBlocking { s.api.radioPicks().none { it.track?.id == id } })
    }
    @Test fun a_playlist_of_ours() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("storm")), handle = "quietstorm")
        open(s)
        waitFor("Barometer")
        s.addToPlaylist(kotlinx.coroutines.runBlocking { s.api.track(DemoTown.song("storm")) })
        waitFor("New Deivox playlist")
        waitFor("Serious Pens")
        settle()
        look("social-team-playlists", s)
    }
    // Quiet pages and the safety desk, in a town where they are switched on ------------------

    @Test fun quiet_pages() {
        val s = QuietTown.session(Tab.Me, Route.QuietPages)
        open(s)
        waitFor("No quiet page yet")
        look("social-quiet-none", s)
        text("Make one").performClick()
        waitFor("Stage name")
        look("social-quiet-new", s)
        s.hideSheet()
        val id = kotlinx.coroutines.runBlocking {
            val page = s.api.post("/v1/quiet/pages", "name" to "Little Comet", "look" to 2).getJSONObject("page").getString("id")
            val song = s.api.post("/v1/quiet/pages/$page/songs", "title" to "Moon Boots", "look" to 1, "durationMs" to 8000, "agreed" to true)
            s.api.upload(song.getString("audioUpload"), File("../social/worker/test/listener/songs/short.opus"), "audio/ogg")
            page
        }
        s.open(Route.QuietPageRoute(id))
        waitFor("Moon Boots")
        waitFor("Copy it")
        look("social-quiet-page", s)
        s.open(Route.QuietSongRoute(id))
        waitFor("South Wicked")
        text("South Wicked").performClick()
        waitFor("I may share this song")
        look("social-quiet-song", s)
        assertEquals("one page, and one song on it", 1, kotlinx.coroutines.runBlocking { s.api.quiet() }.pages.single().songs.size)
    }
    @Test fun who_may_have_quiet_pages() = shot("social-quiet-people", "@sots", QuietTown.session(Tab.Me, Route.QuietPeople))
    @Test fun the_reason_that_comes_first() {
        val s = QuietTown.session(Tab.Feed, handle = "kaylo")
        open(s)
        s.report("user", "u_x")
        waitFor("Sexual, and about someone under 18")
        look("social-report-safety", s)
    }
    @Test fun neither_is_there_while_it_is_off() {
        val s = DemoTown.session(Tab.Me, Route.Settings)
        open(s)
        waitFor("Blocked people")
        assertEquals(false, there("Quiet pages"))
        assertEquals(Features(blindBattles = true), kotlinx.coroutines.runBlocking { s.api.features() })
        s.report("user", "u_x")
        waitFor("Harassment or bullying")
        assertEquals(false, there("Sexual, and about someone under 18"))
    }

    @Test fun reports() = shot("social-reports", "That hook is off an old record", DemoTown.session(Tab.Me, Route.Reports))
    @Test fun team_log() = shot("social-team-log", "Quiet Storm", DemoTown.session(Tab.Me, Route.TeamLog))
    @Test fun helpers() = shot("social-helpers", "Quiet Storm", DemoTown.session(Tab.Me, Route.Helpers))
    @Test fun one_helper() = shot("social-helper", "Their roles in the music", DemoTown.session(Tab.Me, Route.HelperPage("kaylo")), scrollTo = null)
    /** The town's accounts have a stand-in for a password. This gives the owner one that can be typed, and types it. */
    private fun typed(s: SocialSession) = kotlinx.coroutines.runBlocking {
        s.me = Profile.from(s.api.me().getJSONObject("user"))
        if (runCatching { s.confirm("test-pass-123") }.isFailure) {
            val stand = java.security.MessageDigest.getInstance("SHA-256").digest("app:test-pass-123".toByteArray())
            s.api.post("/v1/me/confirm", "key" to java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(stand))
            s.api.post("/v1/me/password", "key" to org.paw.app.social.PasswordKey.of("sots", "test-pass-123"))
        }
    }
    /** Giving, stacking and taking off, against the real server, with the password first. */
    @Test fun roles_given_and_taken_off() {
        val s = DemoTown.session(Tab.Me, Route.HelperPage("beatdoctor"))
        typed(s)
        DemoTown.later(11 * 60_000L)  // what was typed counts for ten
        fun now() = kotlinx.coroutines.runBlocking { s.api.get("/v1/admin/editorial/beatdoctor").getJSONObject("person") }
        fun can() = now().getJSONArray("can").let { a -> List(a.length()) { a.getString(it) } }.sorted()
        fun press(t: String) { text(t).performScrollTo().performClick() }
        open(s)
        waitFor("Their roles in the music")
        press("Music Curator")
        waitFor("To make sure it's you.")
        assertEquals("Nothing before the password", emptyList<String>(), can())
        compose.onAllNodes(androidx.compose.ui.test.hasSetTextAction()).onFirst().performTextInput("test-pass-123")
        text("Go on").performClick()
        wait("a curator") { "curator" in can() }
        wait("the sheet to close") { !there("To make sure it's you.") }
        press("Official Judge")
        wait("a judge as well") { can() == listOf("curator", "judge") }
        press("Mod")
        wait("a mod, with both roles kept") { now().getString("role") == "mod" && can() == listOf("curator", "judge", "reviewer") }
        waitFor("Comes with being a mod")
        s.message = null
        look("social-helper-stacked", s)
        press("Official Judge")
        wait("one off, the others stay") { can() == listOf("curator", "reviewer") }
        press("Take everything off")
        waitFor("Take it all off")
        text("Take it all off").performClick()
        wait("all of it off") { now().getString("role") == "user" && can().isEmpty() }
    }
    @Test fun who_picks_featured_songs() {
        val s = DemoTown.session(Tab.Me, Route.Helpers)
        typed(s)
        kotlinx.coroutines.runBlocking { s.api.post("/v1/admin/roles", "handle" to "minaray", "role" to "admin") }
        try {
            open(s)
            waitFor("Who picks Featured songs?")
            waitFor("Make curator")
            look("social-helpers-curators", s)
            val a = DemoTown.session(Tab.Me, Route.Helpers, handle = "minaray")
            val list = runCatching { kotlinx.coroutines.runBlocking { a.api.get("/v1/admin/editorial/kaylo") } }
            assertTrue("Roles are the owner's", list.isFailure)
        } finally {
            kotlinx.coroutines.runBlocking { s.api.post("/v1/admin/roles", "handle" to "minaray", "role" to "user") }
        }
    }
    @Test fun money() = shot("social-money", "Before the shop can open", DemoTown.session(Tab.Me, Route.Money))
    @Test fun told_by_the_team() {
        val s = DemoTown.session(Tab.Feed, Route.Activity, handle = "big_lenox")
        open(s)
        waitFor("The team hid your comment")
        look("social-told", s)
    }
    @Test fun share_a_song() {
        val s = DemoTown.session(Tab.Feed, Route.TrackPage(DemoTown.song("wicked")))
        open(s)
        waitFor("Send to Hot")
        icon("Share").performClick()
        waitFor("Send a link")
        text("Send in a chat").performClick()
        waitFor("Say something with it")
        waitFor("Mina Ray")
        settle()
        look("social-share", s)
    }
    @Test fun post() {
        val s = DemoTown.session(Tab.Me, Route.Post())
        s.uploads.work = { _, dir, _, progress -> dir.mkdirs(); progress(0.6f); OpusExport.Made(File(dir, "a").apply { writeBytes(ByteArray(3_100_000)) }, File(dir, "b"), 183_000, "a".repeat(120)) }
        open(s)
        waitFor("Answers @nova_slate")
        look("social-post-pick", s)
        text("South Wicked").performClick()
        waitFor("Post it")
        look("social-post", s)
    }
    /** The first thing he ran into: another track, and the picture was gone. */
    @Test fun another_track_keeps_the_post() {
        val s = DemoTown.session(Tab.Me, Route.Post())
        s.uploads.work = { _, dir, _, _ -> dir.mkdirs(); OpusExport.Made(File(dir, "a").apply { writeBytes(ByteArray(3_100_000)) }, File(dir, "b"), 183_000, "a".repeat(120)) }
        open(s)
        waitFor("Answers @nova_slate")
        text("South Wicked").performClick()
        waitFor("Ready, 3.1 MB to send")
        val d = s.draft<SongDraft>(Route.Post()) { error("The form has one") }
        val b = android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFE0A040.toInt()) }
        d.cover = java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        d.about = "Made last night"
        text("Change").performClick()
        waitFor("Pick another song")
        settle()
        look("social-post-change", s)
        compose.onAllNodesWithText("Night Shift")[0].performClick()
        wait("the other song") { d.mix?.song == "Night Shift" && s.sheet == null }
        waitFor("Night Shift.m4a")
        assertEquals("Night Shift", d.title)
        assertTrue("The picture stays", d.cover != null)
        assertTrue(there("Made last night"))
        // And when something else was opened over it.
        s.open(Route.TrackPage(DemoTown.song("wicked")))
        waitFor("Send to Hot")
        s.back()
        waitFor("Made last night")
        assertTrue(s.draft<SongDraft>(Route.Post()) { error("Gone") } === d)
        settle()
        look("social-post-changed", s)
        // Closed, it is over.
        s.back()
        wait("the form to close") { runCatching { s.draft<SongDraft>(Route.Post()) { error("Gone") } }.isFailure }
    }
    /** Worn in the feed, on a page and on one's own, and picked there. */
    @Test fun titles() {
        val s = TitledTown.session(Tab.Feed, Route.ProfilePage("kaylo"))
        open(s)
        waitFor("Heavy Hitter"); waitFor("Stepped Up")
        look("social-titles-page", s)
    }
    @Test fun titles_in_the_feed() {
        val s = TitledTown.session(Tab.Feed)
        open(s)
        waitFor("Judge now")
        scroll("Vocal of the Week")
        look("social-titles-feed", s)
    }
    @Test fun titles_of_the_year() {
        val s = TitledTown.session(Tab.Feed, Route.ProfilePage("sots"))
        open(s)
        waitFor("Song of the Year 2026"); waitFor("Admin")
        look("social-titles-year", s)
    }
    @Test fun titles_are_picked_and_taken_off() {
        val s = TitledTown.session(Tab.Me, Route.Titles, handle = "minaray")
        open(s)
        waitFor("Tap up to three")
        look("social-titles", s)
        text("Wear none").performClick()
        waitFor("You wear none right now.")
        compose.onAllNodesWithText("Locked In", substring = true).onFirst().performClick()
        wait("it to be kept") { JSONObject(TitledTown.get("/v1/me/titles", "minaray")).getJSONArray("worn").toString() == "[\"locked_in\"]" }
        scroll("Nobody says how.")
        look("social-titles-2", s)
    }
    /** Told once, over the feed and never over the studio. */
    @Test fun a_new_title_is_celebrated_once() {
        val s = TitledTown.session(Tab.Studio, handle = "nova_slate")
        open(s)
        runBlocking { s.congratulate() }
        assertEquals("Not over the studio", null, s.sheet)
        s.select(Tab.Discover)
        settle()
        if (s.sheet == null) runBlocking { s.congratulate() }
        waitFor("titles are yours"); waitFor("Pick what you wear")
        look("social-titles-new", s)
        text("Later").performClick()
        wait("it to close") { s.sheet == null }
        assertEquals(0, JSONObject(TitledTown.get("/v1/me/titles/new", "nova_slate")).getJSONArray("titles").length())
    }
    @Test fun uploads_that_need_a_word() {
        val s = DemoTown.session(Tab.Feed)
        open(s)
        waitFor("Judge now")
        s.uploads.all += Posting("Night Shift").apply { failed = "The connection was lost" }
        s.uploads.all += Posting("Gold Teeth").apply { refused = true; failed = "You can add @kaylo once you follow each other or share a crew" }
        s.uploads.all += Posting("Porch Light").apply { step = "Sending"; progress = 0.42f }
        waitFor("Try again")
        settle()
        look("social-uploads", s)
    }
    @Test fun my_statistics() {
        val s = DemoTown.session(Tab.Me)
        open(s)
        waitFor("followers")
        icon("Statistics").performClick()
        waitFor("Total plays")
        waitFor("Where your listeners are")
        look("social-mystats", s)
        text("Visited your page").performScrollTo()
        look("social-mystats-2", s)
        text("Where your listeners are").performScrollTo()
        compose.onAllNodesWithText("Charts count each listener", substring = true).onFirst().performScrollTo()
        look("social-mystats-3", s)
        // The month before, with its own songs and places.
        val before = java.time.YearMonth.now().minusMonths(1).let { m -> m.format(java.time.format.DateTimeFormatter.ofPattern(if (m.year == java.time.YearMonth.now().year) "LLLL" else "LLLL yyyy")) }
        text("Month by month").performScrollTo() // the months themselves only scroll sideways
        settle()
        text(before).performClick()
        waitFor("Hottest songs in $before")
        look("social-mystats-4", s)
    }
    @Test fun settings() = shot("social-settings", "Sign-in and safety", DemoTown.session(Tab.Me, Route.Settings))
    @Test fun safety() = shot("social-security", "This phone", DemoTown.session(Tab.Me, Route.Security))

    /** The agreement to the house rules is taken back in Settings, posting stops, and agreeing again brings it back. */
    @Test fun the_house_rules_can_be_taken_back() {
        val s = DemoTown.session(Tab.Me, Route.Settings)
        fun bio() = runCatching { kotlinx.coroutines.runBlocking { s.api.patch("/v1/me", "bio" to s.me!!.bio) } }.exceptionOrNull()
        // Everybody else in the demo town goes on with this account, whatever happens here.
        fun agreed(what: () -> Unit) = try { what() } finally {
            kotlinx.coroutines.runBlocking { s.api.post("/v1/me/rules", "version" to s.api.get("/v1/community-rules").getString("version"), "accepted" to true) }
        }
        open(s)
        waitFor("Take back my agreement")
        agreed {
            assertEquals(null, bio())
            text("Take back my agreement").performScrollTo().performClick()
            waitFor("Take back your agreement?")
            look("social-rules-withdraw", s)
            text("Cancel").performClick()
            wait("the question to go") { !there("Take back your agreement?") }
            assertEquals(true, s.me!!.rulesAccepted)
            text("Take back my agreement").performScrollTo().performClick()
            waitFor("Take it back")
            text("Take it back").performClick()
            waitFor("Agree to the house rules")
            assertEquals("rules_required", (bio() as org.paw.app.social.ApiException).code)
            waitFor("Accept house rules") // what's refused asks right there
            text("Not now").performClick()
            wait("the rules to go") { !there("Accept house rules") }
            text("Agree to the house rules").performScrollTo().performClick()
            waitFor("Accept house rules")
            text("Accept house rules").performClick()
            waitFor("Take back my agreement")
            assertEquals(null, bio())
        }
    }

    // Help, credits and newer versions ---------------------------------------------------

    /** The app asks for the newest version when it opens; what a test puts there has to come after the answer. */
    private fun newer(s: SocialSession) {
        val prefs = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getSharedPreferences(SocialSession.FILE, 0)
        wait("the answer about versions") { prefs.getLong("newest_at", 0L) > 0L }
        s.newer = Release(99, "0.1.0-alpha.99", "Louder drums and a swing knob", "https://example.com/24")
    }

    @Test fun a_newer_version_is_told_over_the_feed() {
        val s = DemoTown.session()
        open(s)
        waitFor("Judge now")
        newer(s)
        waitFor("0.1.0-alpha.99 is out")
        look("social-newer", s)
        icon("Not now").performClick()
        wait("it to go") { !there("is out") }
        s.select(Tab.Discover); settle(); s.select(Tab.Feed)
        waitFor("Judge now")
        assertTrue("It stays away", !there("is out"))
    }

    @Test fun reporting_a_problem() {
        val s = DemoTown.session(Tab.Me, Route.Settings)
        open(s)
        waitFor("Sign-in and safety")
        newer(s)
        applyPhoneInsets()
        text("Delete my account").performScrollTo()
        look("social-settings-help", s)
        text("Report a problem").performScrollTo().performClick()
        waitFor("What went wrong?")
        icon("What you did, what you expected, and what happened").performTextInput("The beat went silent when I opened the mixer")
        text("See what goes along").performClick()
        look("social-problem", s)
        text("Send").performClick()
        waitFor("Thank you")
        look("social-problem-sent", s)
        text("Done").performClick()
        waitFor("Sign-in and safety")
        s.open(Route.Problems)
        waitFor("when I opened the mixer")
        look("social-problems", s)
    }

    @Test fun a_problem_without_an_account() = shot("social-problem-out", "say how to reach you", DemoTown.session(Tab.Feed, Route.Problem, handle = null))

    @Test fun not_being_able_to_join_can_be_reported() {
        val s = DemoTown.session(Tab.Feed, handle = null)
        open(s)
        waitFor("Create a username-based account")
        look("social-join-ways", s)
        text("Create a username-based account").performClick()
        waitFor("Date of birth")
        // With the phone's bars there before the end is looked for, and by the whole screen: the boxes to type in scroll too.
        applyPhoneInsets()
        repeat(3) { compose.onRoot().performTouchInput { swipe(Offset(centerX, height * 0.7f), Offset(centerX, height * 0.15f), 300) }; settle() }
        look("social-join-links", s)
        text("Something isn't working").performClick()
        waitFor("say how to reach you")
        s.back()
        waitFor("Something isn't working")
    }

    @Test fun a_problem_after_a_crash() {
        val s = DemoTown.session()
        val f = Fault(now - 60_000L, Fault.Kind.Engine, "SIGSEGV SEGV_MAPERR in AudioTrack\n  libpaw-engine.so 1a2b4 AudioEngine::render(float*, int)+120\n  libaudioclient.so 99")
        content { ProblemPage(s, {}, f, "In: mic, 1 channels\nOut: phone") }
        waitFor("What were you doing?")
        text("See what goes along").performClick()
        settle()
        snap("social-problem-crash")
        text("Send what Deivox noted").performClick()
        settle()
        assertTrue("What isn't sent isn't shown", !there("SIGSEGV"))
    }

    @Test fun credits() {
        val s = DemoTown.session(Tab.Me, Route.Credits)
        open(s)
        waitFor("Built on PAW")
        look("social-credits", s)
        text("FluidSynth").performScrollTo().performClick()
        waitFor("GNU LESSER GENERAL PUBLIC LICENSE")
        look("social-license", s)
        icon("Back").performClick()
        waitFor("Built on PAW")
        // Every license named is really in the app.
        for (name in listOf("TAP-plugins", "GCE-Math", "Signalsmith Stretch and Linear", "libebur128", "LADSPA", "Oboe", "Lucide", "Onest")) {
            text(name).performScrollTo().performClick()
            waitFor(if (name in setOf("Signalsmith Stretch and Linear", "libebur128", "Lucide")) "Permission" else if (name == "Onest") "SIL OPEN FONT LICENSE" else if (name in setOf("GCE-Math", "Oboe")) "Apache License" else "GNU")
            icon("Back").performClick()
            waitFor("Built on PAW")
        }
    }

    @Test fun telling_people_of_a_version() = shot("social-release", "Tell everyone", DemoTown.session(Tab.Me, Route.NewRelease))

    // The studio's side ----------------------------------------------------------------

    @Test fun songs_left_behind() {
        val s = DemoTown.session(Tab.Studio)
        content { SocialShell(s) { songs(listOf("Night Shift", "South Wicked", "Verse ideas")) } }
        snap("rescue-offer")
    }

    @Test fun songs_in_the_old_app() {
        val s = DemoTown.session(Tab.Studio)
        content { SocialShell(s) { songs(listOf("Night Shift", "South Wicked", "Verse ideas"), oldApp = true) } }
        snap("rescue-old-app")
    }

    @Test fun songs_that_came_over() {
        val s = DemoTown.session(Tab.Studio)
        content { SocialShell(s) { songs(emptyList(), RescueState.Done(Rescued(listOf("Night Shift", "South Wicked", "Verse ideas"), from = "VocalAlchemyAlpha"))) } }
        snap("rescue-old-done")
    }

    @Test fun songs_being_copied() {
        val s = DemoTown.session(Tab.Studio)
        content { SocialShell(s) { songs(listOf("x"), RescueState.Working(1, 3, "South Wicked")) } }
        snap("rescue-working")
    }

    @Test fun songs_are_back() {
        val s = DemoTown.session(Tab.Studio)
        content { SocialShell(s) { songs(emptyList(), RescueState.Done(Rescued(listOf("Night Shift", "South Wicked", "Verse ideas"), asideBytes = 341_000_000L))) } }
        snap("rescue-done")
    }

    @Test fun a_finished_mix() {
        content { Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { ExportChoiceCard("South Wicked 24 Dec 16.20.wav", {}, {}, {}) } }
        snap("export-choice")
    }
    @Test fun a_finished_beat() {
        var shared = 0
        content { Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { ExportChoiceCard("Drill 48213.wav", {}, {}, {}, onBeat = { shared++ }) } }
        waitFor("Post as a song"); text("Share as a beat").performClick()
        assertEquals(1, shared)
        snap("export-choice-beat")
    }
    @Test fun a_beat_from_the_maker_fills_the_form() {
        val s = DemoTown.session(Tab.Feed)
        val file = java.io.File(app.cacheDir, "Drill 48213.wav").apply { writeBytes(ByteArray(64)) }
        s.shareBeat(org.paw.app.BeatToShare(file, "Drill 48213", 142, "F minor", "drill"))
        open(s)
        waitFor("Share a beat"); waitFor("Drill 48213"); waitFor("142"); waitFor("F minor")
        assertEquals(Route.PostBeat, s.stack.last())
    }
}
