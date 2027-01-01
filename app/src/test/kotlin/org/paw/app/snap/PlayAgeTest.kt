package org.paw.app.snap

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.*
import org.junit.Test
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.paw.app.social.AgeConfirmation
import org.paw.app.social.SocialApi
import org.paw.app.social.SocialSession
import org.paw.app.social.PlayAge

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
}
