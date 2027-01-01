package org.paw.app.snap

import androidx.compose.material3.Text
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.*
import org.junit.Test
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.paw.app.social.AgeConfirmation
import org.paw.app.social.SocialApi
import org.paw.app.social.SocialSession
import org.paw.app.social.PlayAge
import org.paw.app.social.throughTheDoor

class PlayAgeTest : SnapshotBase() {
    @Test fun existingAccountStillNeedsConfirmation() {
        app.getSharedPreferences("play_eligibility", 0).edit().clear().commit()
        val accounts = app.getSharedPreferences(org.paw.app.social.SocialSession.FILE, 0)
        accounts.edit().putString(org.paw.app.social.SocialSession.KEY_TOKEN, "test-session").commit()
        assertFalse(PlayAge.allowed(app, play = true))
        assertTrue(PlayAge.allowed(app, play = false))
        var left = false
        content { AgeConfirmation({ PlayAge.confirm(app) }, { left = true }) }
        compose.onNodeWithText("Exit Deivox").performClick()
        assertTrue(left)
        assertFalse(PlayAge.allowed(app, play = true))
        compose.onNodeWithText("I'm 18 or older").performClick()
        assertTrue(PlayAge.allowed(app, play = true))
    }

    /** Where the server lets younger people have an account, the door is open. Without an answer it is as it was. */
    @Test fun theDoorFollowsTheServer() {
        app.getSharedPreferences("play_eligibility", 0).edit().clear().commit()
        app.getSharedPreferences(SocialSession.FILE, 0).edit().clear().commit()
        var groups = "[]"
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/features") { ex ->
            val out = "{\"ages\":{\"ask\":false,\"groups\":$groups,\"shelf\":false}}".toByteArray()
            ex.sendResponseHeaders(200, out.size.toLong())
            ex.responseBody.use { it.write(out) }
        }
        server.start()
        val api = SocialApi({ "http://127.0.0.1:${server.address.port}" }, { null })
        fun open(): Boolean { runBlocking { PlayAge.look(app, api) }; return PlayAge.allowed(app, play = true) }
        assertFalse("grown-ups alone", open())
        groups = "[\"16_17\"]"
        assertTrue(open())
        assertFalse("nobody said they are 18", PlayAge.confirmed(app))
        server.stop(0)
        assertTrue("without a line as it was last time", open())
    }

    @Test fun theDoorClosesAgainButNotOnSomebodyYoungWhoIsIn() {
        app.getSharedPreferences("play_eligibility", 0).edit().clear().commit()
        val accounts = app.getSharedPreferences(SocialSession.FILE, 0)
        accounts.edit().clear().commit()
        assertFalse(PlayAge.allowed(app, play = true))
        accounts.edit().putBoolean("flag_young", true).commit()
        assertTrue(PlayAge.allowed(app, play = true))
    }

    // The start itself, with the line and the server as they can be ---------------

    private val question = "Are you 18 or older?"
    private val none = "{\"ages\":{\"ask\":false,\"groups\":[],\"shelf\":false}}"
    private val some = "{\"ages\":{\"ask\":false,\"groups\":[\"16_17\"],\"shelf\":false}}"

    private fun fresh(younger: Boolean = false) {
        app.getSharedPreferences("play_eligibility", 0).edit().clear().putBoolean("younger_may_join", younger).commit()
        app.getSharedPreferences(SocialSession.FILE, 0).edit().clear().commit()
    }
    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = compose.waitUntil(20_000) { shown(text) }
    private fun start(port: Int) = content {
        if (throughTheDoor(SocialApi({ "http://127.0.0.1:$port" }, { null }), play = true, exit = {})) Text("inside")
    }
    private fun serving(status: Int, answer: String, hold: CountDownLatch? = null, run: (Int) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/features") { ex ->
            hold?.await(30, TimeUnit.SECONDS)
            val out = answer.toByteArray()
            ex.sendResponseHeaders(status, out.size.toLong())
            ex.responseBody.use { it.write(out) }
        }
        server.start()
        try { run(server.address.port) } finally { hold?.countDown(); server.stop(0) }
    }
    /** A port nobody listens on. */
    private fun nobody() = ServerSocket(0).use { it.localPort }

    @Test fun startWithoutALineAsksAndThenOpens() {
        fresh()
        start(nobody())
        waitFor(question)
        assertFalse(shown("inside"))
        compose.onNodeWithText("I'm 18 or older").performClick()
        waitFor("inside")
        assertTrue(PlayAge.confirmed(app))
    }

    @Test fun startWithALineAsksWhereGrownUpsAreAlone() = serving(200, none) { port ->
        fresh()
        start(port)
        waitFor(question)
        assertFalse(shown("inside"))
    }

    @Test fun startWithALineDoesntAskWhereYoungerPeopleMayJoin() = serving(200, some) { port ->
        fresh()
        start(port)
        waitFor("inside")
        assertFalse(PlayAge.confirmed(app))
    }

    @Test fun aSlowServerHoldsNobodyUpAndItsLateYesStillCounts() {
        val hold = CountDownLatch(1)
        serving(200, some, hold) { port ->
            fresh()
            start(port)
            compose.waitForIdle()
            assertFalse("asked before the server had its time", shown(question))
            waitFor(question)
            assertFalse(shown("inside"))
            hold.countDown()
            waitFor("inside")
        }
    }

    @Test fun aServerInTroubleAsks() = serving(503, "{\"error\":\"busy\"}") { port ->
        fresh()
        start(port)
        waitFor(question)
        assertFalse(shown("inside"))
    }

    @Test fun aServerInTroubleChangesNothingForThoseWhoWereIn() = serving(500, "<html>error</html>") { port ->
        fresh(younger = true)
        runBlocking { PlayAge.look(app, SocialApi({ "http://127.0.0.1:$port" }, { null })) }
        assertTrue(PlayAge.allowed(app, play = true))
        start(port)
        waitFor("inside")
        assertFalse(shown(question))
    }

    /** What a hotel's network answers for everybody until they signed in there. */
    @Test fun aPageThatIsntTheServerIsNoAnswer() = serving(200, "<html>Sign in to our Wi-Fi</html>") { port ->
        fresh(younger = true)
        runBlocking { PlayAge.look(app, SocialApi({ "http://127.0.0.1:$port" }, { null })) }
        assertTrue("it stays as the server last said", PlayAge.allowed(app, play = true))
        fresh()
        start(port)
        waitFor(question)
    }

    @Test fun whoSaidItIsntAskedAgainWithoutALine() {
        fresh()
        PlayAge.confirm(app)
        start(nobody())
        waitFor("inside")
        assertFalse(shown(question))
    }

    @Test fun theOtherCopiesNeverAsk() {
        fresh()
        content { if (throughTheDoor(SocialApi({ "http://127.0.0.1:${nobody()}" }, { null }), play = false, exit = {})) Text("inside") }
        waitFor("inside")
    }
}
