package org.paw.app.snap

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.paw.app.model.ProjectStore
import org.paw.app.model.Rescued
import org.paw.app.social.Mixdown
import org.paw.app.social.Route
import org.paw.app.social.SocialSession
import org.paw.app.social.SocialShell
import org.paw.app.social.Tab
import org.paw.app.ui.ExportChoiceCard
import org.paw.app.ui.ProjectListScreen
import org.paw.app.ui.RescueState
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowMediaPlayer

/** The social side signed in, against a stand-in server with a week of life in it. */
class SocialScreens : SnapshotBase() {
    private lateinit var server: HttpServer
    private val now = System.currentTimeMillis()
    private fun ago(minutes: Int) = now - minutes * 60_000L

    private fun track(id: String, title: String, who: String, name: String, slot: String? = null, extra: String = "") =
        """{"id":"$id","title":"$title","description":"","durationMs":183000,"artist":{"handle":"$who","displayName":"$name"},
            "likes":124,"plays":2310,"comments":9,"audio":"/v1/media/$id/audio","preview":null,"status":"live"${if (slot != null) ""","slot":"$slot"""" else ""}$extra}"""

    private val answers: Map<String, String> by lazy {
        val mine = track("t1", "South Wicked", "sots", "SotS the Artist", extra = ""","judged":{"count":7,"rating":8.1,"guaranteed":10,"bonusLeft":0}""")
        val hot = listOf(mine, track("t2", "Night Shift", "verse", "Verse"), track("t3", "Gold Teeth", "kay", "Kay Lo", "crew"),
            track("t4", "Paid Placement", "label", "Loud Label", "boost"), track("t5", "Porch Light", "mina", "Mina Ray", "push"))
        val crew = """{"id":"c1","name":"Unity Among Humans","slug":"unity","members":[{"handle":"sots","displayName":"SotS the Artist","role":"owner"},
            {"handle":"kay","displayName":"Kay Lo","role":"member"},{"handle":"verse","displayName":"Verse","role":"member"}],
            "youAreMember":true,"youOwn":true,"inviteCode":"UNITY-42","pushAvailable":true}"""
        val room = """{"id":"r1","kind":"crew","name":"Unity Among Humans","topic":"","members":3,"joined":true,"role":"owner","canManage":true,
            "lastAt":${ago(4)},"last":{"handle":"kay","body":"hook is crazy, leave the ad-libs"},"unread":2}"""
        val open = """{"id":"r2","kind":"public","name":"Detroit cyphers","topic":"Beats and bars, every Friday","members":48,"joined":true,"role":"member","canManage":false,
            "lastAt":${ago(80)},"last":{"handle":"mina","body":"who's on tonight?"},"unread":0}"""
        val collab = """{"id":"k1","title":"Porch Light remix","owner":{"handle":"sots","displayName":"SotS the Artist"},"partner":{"handle":"mina","displayName":"Mina Ray"},
            "yourTurn":true,"status":"open","files":[{"id":"f1","kind":"beat","name":"porch light 88.wav","bytes":31400000,"turn":1,"from":{"handle":"mina","displayName":"Mina Ray"},"download":"/v1/x"}]}"""
        val contest = """{"id":"w1","title":"Flip the porch beat","rules":"One verse, one hook, made this week.","prize":"A pro review","startsAt":${ago(3000)},"endsAt":${now + 86_400_000L * 3},"open":true,"beat":"/v1/b"}"""
        val people = """[{"handle":"kay","displayName":"Kay Lo"},{"handle":"kaya","displayName":"Kaya B"}]"""
        mapOf(
            "/v1/me" to """{"user":{"id":"u1","handle":"sots","displayName":"SotS the Artist","bio":"Independent. Theatrum Mundi.","followers":2510,"following":88,"tracks":12,"role":"admin","credits":14,"storageUsed":212000000}}""",
            "/v1/feed/hot" to """{"tracks":[${hot.joinToString(",")}]}""", "/v1/feed/foryou" to """{"tracks":[${hot.joinToString(",")}]}""",
            "/v1/feed/new" to """{"tracks":[${hot.joinToString(",")}]}""", "/v1/feed/following" to """{"tracks":[]}""",
            "/v1/contests" to """{"contests":[$contest]}""", "/v1/contests/w1" to """{"contest":$contest,"entries":[{"rank":1,"rating":8.7,"track":${hot[4]}}]}""",
            "/v1/tracks/t1" to """{"track":$mine}""", "/v1/tracks/t3" to """{"track":${hot[2]}}""",
            "/v1/tracks/t1/comments" to """{"comments":[{"id":"m1","body":"The switch at the second verse is the whole song","at":${ago(50)},"judge":true},{"id":"m2","body":"Play this in the car","at":${ago(200)},"judge":false,"author":{"handle":"kay","displayName":"Kay Lo"}}]}""",
            "/v1/tracks/t3/comments" to """{"comments":[]}""", "/v1/push" to """{"available":true}""",
            "/v1/users/kay" to """{"user":{"id":"u2","handle":"kay","displayName":"Kay Lo","bio":"Hooks for hire","followers":310,"following":120,"tracks":4,"youFollow":false,"followsYou":true}}""",
            "/v1/users/sots/tracks" to """{"tracks":[$mine]}""", "/v1/users/kay/tracks" to """{"tracks":[${hot[2]}]}""",
            "/v1/judge/stats" to """{"credits":14,"creditsToday":6,"dailyCap":30}""",
            "/v1/judge/next" to """{"assignment":{"id":"a1","durationMs":183000,"needMs":110000,"heardMs":0,"audio":"/v1/judge/a1/audio","skipsLeft":3}}""",
            "/v1/chats" to """{"chats":[${room.replaceFirst("{", """{"type":"room","room":{""")}},{"type":"dm","at":${ago(30)},"dm":{"handle":"mina","displayName":"Mina Ray","unread":1,"last":{"mine":false,"body":"Sent the beat back, your turn"}}},${open.replaceFirst("{", """{"type":"room","room":{""")}}]}""",
            "/v1/rooms/r1" to """{"room":$room,"people":[{"handle":"sots","displayName":"SotS the Artist","role":"owner"},{"handle":"kay","displayName":"Kay Lo","role":"member"}]}""",
            "/v1/rooms/r1/messages" to """{"canPost":true,"messages":[{"id":"l1","body":"new mix is up","at":${ago(9)},"mine":true,"canRemove":true,"from":{"handle":"sots","displayName":"SotS the Artist"}},
                {"id":"l2","body":"hook is crazy, leave the ad-libs","at":${ago(4)},"mine":false,"canRemove":true,"from":{"handle":"kay","displayName":"Kay Lo"}},
                {"id":"l3","body":"second verse a little louder maybe","at":${ago(3)},"mine":false,"canRemove":true,"from":{"handle":"kay","displayName":"Kay Lo"}}]}""",
            "/v1/crews" to """{"crews":[{"name":"Unity Among Humans","slug":"unity","role":"owner","members":3}]}""",
            "/v1/crews/unity" to """{"crew":$crew,"tracks":[${hot[2]}]}""",
            "/v1/collabs" to """{"collabs":[$collab]}""", "/v1/collabs/k1" to """{"collab":$collab}""",
            "/v1/store" to """{"enabled":false,"products":[{"id":"premium_monthly","kind":"subscription","suggestedPrice":"${'$'}4.99"},{"id":"boost_24h","kind":"boost","suggestedPrice":"${'$'}2.99"}]}""",
            "/v1/users" to """{"users":$people}""",
        )
    }
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()

    @Before
    fun up() {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(183_000, 0) }
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { ex ->
            ex.requestBody.readBytes()
            val path = ex.requestURI.path
            asked += "${ex.requestMethod} $path"
            val body = (answers[path] ?: """{"ok":true}""").toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
    }

    @After
    fun down() = server.stop(0)

    private fun session(tab: Tab, vararg routes: Route): SocialSession {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = ctx.getSharedPreferences(SocialSession.FILE, android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().putString("token", "tok").commit()
        return SocialSession(ctx, MainScope(), prefs, "http://127.0.0.1:${server.address.port}").also { s ->
            s.tab = tab
            s.studioSettings = {}
            routes.forEach(s::open)
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun shot(name: String, shows: String, s: SocialSession, mixes: List<Mixdown> = emptyList()) {
        content { SocialShell(s, mixdowns = { mixes }) { songs() } }
        waitFor(shows)
        snap(name)
        assertEquals("Nothing went wrong on the way", null, s.message)
    }

    @androidx.compose.runtime.Composable
    private fun songs(left: List<String> = emptyList(), rescue: RescueState? = null) = ProjectListScreen(
        entries = if (left.isNotEmpty() && rescue == null) emptyList() else listOf(
            ProjectStore.Entry("South Wicked", File("/x/South Wicked"), 1786043160000L),
            ProjectStore.Entry("Night Shift", File("/x/Night Shift"), 1785743160000L),
            ProjectStore.Entry("Verse ideas", File("/x/Verse ideas"), 1785443160000L),
        ),
        onOpen = {}, onCreate = {}, onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {},
        leftBehind = left, rescue = rescue,
    )

    @Test fun home() {
        val s = session(Tab.Feed)
        content { SocialShell(s, mixdowns = { emptyList() }) { songs() } }
        waitFor("Night Shift")
        // One song playing, so the bar over the tabs shows as well.
        compose.runOnUiThread { s.playTrack(org.paw.app.social.Track.from(org.json.JSONObject(track("t2", "Night Shift", "verse", "Verse")))) }
        val end = System.currentTimeMillis() + 10_000
        while (!s.player.playing && System.currentTimeMillis() < end) {
            shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            Thread.sleep(10)
        }
        assertTrue("plays: ${s.player.error}", s.player.playing)
        snap("social-home")
        s.stopPlaying()
    }

    @Test fun my_song() = shot("social-my-song", "Push this song", session(Tab.Feed, Route.TrackPage("t1")))
    @Test fun their_song() = shot("social-song", "Follow", session(Tab.Feed, Route.TrackPage("t3")))
    @Test fun me() = shot("social-me", "South Wicked", session(Tab.Me))
    @Test fun someone() = shot("social-someone", "Gold Teeth", session(Tab.Feed, Route.ProfilePage("kay")))
    @Test fun chats() = shot("social-chats", "Detroit cyphers", session(Tab.Chat))
    @Test fun room() = shot("social-room", "second verse", session(Tab.Chat, Route.RoomPage("r1")))
    @Test fun crew() = shot("social-crew", "UNITY-42", session(Tab.Me, Route.CrewPage("unity")))
    @Test fun crews() = shot("social-crews", "Flip the porch beat", session(Tab.Me, Route.Crews))
    @Test fun contest() = shot("social-contest", "Standings", session(Tab.Feed, Route.ContestPage("w1")))
    @Test fun collab() = shot("social-collab", "porch light 88", session(Tab.Me, Route.CollabPage("k1")))
    @Test fun settings() = shot("social-settings", "Studio settings", session(Tab.Me, Route.Settings))
    @Test fun store() = shot("social-store", "Not open yet", session(Tab.Me, Route.StorePage))
    @Test fun post() = shot("social-post", "From the studio", session(Tab.Me, Route.Post(null, "")),
        listOf(Mixdown("South Wicked", File("/x/South Wicked.wav"), ago(20)), Mixdown("Night Shift", File("/x/Night Shift.m4a"), ago(3000))))

    @Test fun judging() {
        val s = session(Tab.Judge)
        content { SocialShell(s, mixdowns = { emptyList() }) { songs() } }
        waitFor("14 credits")
        snap("social-judge")
        compose.onNodeWithText("Start judging").performClick()
        waitFor("Lock in rating")
        compose.onNodeWithText("8").performClick()
        snap("social-judge-song")
        // Judging stays blind: nothing on the way to the rating names the song.
        assertTrue(compose.onAllNodesWithText("South Wicked").fetchSemanticsNodes().isEmpty())
        s.player.release()
    }

    @Test fun nothing_exported_leads_to_the_studio() {
        val s = session(Tab.Me, Route.Post(null, ""))
        content { SocialShell(s, mixdowns = { emptyList() }) { songs() } }
        waitFor("Nothing exported yet")
        compose.onNodeWithText("From the studio").performClick()
        compose.waitForIdle()
        assertEquals(Tab.Studio, s.tab)
        assertTrue(s.stack.isEmpty())
        waitFor("Verse ideas")
    }

    @Test fun songs_left_behind() {
        val s = session(Tab.Studio)
        content { SocialShell(s, mixdowns = { emptyList() }) { songs(listOf("Night Shift", "South Wicked", "Verse ideas")) } }
        snap("rescue-offer")
    }

    @Test fun songs_being_copied() {
        val s = session(Tab.Studio)
        content { SocialShell(s, mixdowns = { emptyList() }) { songs(listOf("x"), RescueState.Working(1, 3, "South Wicked")) } }
        snap("rescue-working")
    }

    @Test fun songs_are_back() {
        val s = session(Tab.Studio)
        content {
            SocialShell(s, mixdowns = { emptyList() }) {
                songs(emptyList(), RescueState.Done(Rescued(listOf("Night Shift", "South Wicked", "Verse ideas"), asideBytes = 341_000_000L)))
            }
        }
        snap("rescue-done")
    }

    @Test fun a_finished_mix() {
        content {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { ExportChoiceCard("South Wicked 24 Dec 16.20.wav", {}, {}, {}) }
        }
        snap("export-choice")
    }
}
