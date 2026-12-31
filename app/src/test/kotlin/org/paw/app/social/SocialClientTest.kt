package org.paw.app.social

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app's side of the social API against a stand-in server on localhost. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SocialClientTest {
    @Test fun chatKeepsLegacyHeartsAndGroupedEmoji() {
        val lines = Talk.from(JSONObject("""{"messages":[
            {"mine":false,"liked":true},
            {"mine":true,"liked":true},
            {"likes":3,"youLiked":true,"reactions":[{"emoji":"👏🏽","count":2,"mine":true}]}
        ]}""")).lines
        assertTrue(lines[0].youLiked)
        assertTrue(lines[0].reactions.isEmpty())
        assertFalse(lines[1].youLiked)
        assertEquals(1, lines[1].likes)
        assertEquals(3, lines[2].likes)
        assertEquals(ChatEmoji("👏🏽", 2, true), lines[2].reactions.single())
    }

    @Test fun discoveryAcceptsOlderAndNewerServers() {
        assertTrue(Discover.from(JSONObject()).spotlights.isEmpty())
        assertFalse(Track.from(JSONObject()).canFinish)
        val d = Discover.from(JSONObject("""{"spotlights":[{"track":{"id":"pick"},"note":"New voice","endsAt":100}],
            "firstListen":[{"id":"debut","canFinish":true}],"emerging":[{"id":"climb"}]}"""))
        assertEquals("New voice", d.spotlights.single().note)
        assertTrue(d.firstListen.single().canFinish)
        assertEquals("climb", d.emerging.single().id)
        assertFalse(TeamCard.from(JSONObject()).canSpotlight)
        val card = TeamCard.from(JSONObject("""{"item":{"canSpotlight":true,"spotlight":{"note":"Debut"}}}"""))
        assertTrue(card.canSpotlight)
        assertEquals("Debut", card.spotlightNote)
    }

    @Test fun theTeamsWordsAboutAPicture() {
        assertTrue(TeamCard.from(JSONObject()).pictures.isEmpty())
        val card = TeamCard.from(JSONObject("""{"can":["picture_off"],"pictures":[{"which":"avatar","path":"/v1/team/user/u_1/picture/avatar","off":false}]}"""))
        assertEquals(TeamPicture("avatar", "/v1/team/user/u_1/picture/avatar", false), card.pictures.single())
        assertEquals("The team took down your profile picture: Sexual content. Not here", teamWords("picture_off|user|sexual|avatar|poster|Not here"))
        assertEquals("The cover of your song *Low* is back up", teamWords("picture_on|track||cover|Low|"))
        val deed = Deed(0, "Mo", "picture_off", "avatar: sexual: Not here", "user", "u_1", "poster")
        assertEquals("took a picture off poster", deed.words())
        assertEquals("Profile picture: Sexual content: Not here", deed.why())
    }

    private lateinit var server: HttpServer
    private val seen = mutableListOf<String>()
    private var token: String? = "tok123"
    private lateinit var api: SocialApi

    private fun route(path: String, status: Int = 200, reply: (String) -> String) {
        server.createContext(path) { ex ->
            val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            seen += "${ex.requestMethod} ${ex.requestURI} auth=${ex.requestHeaders.getFirst("Authorization")} type=${ex.requestHeaders.getFirst("Content-Type")} body=$body"
            val out = reply(body).toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(status, out.size.toLong())
            ex.responseBody.use { it.write(out) }
        }
    }

    @Before
    fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        api = SocialApi({ "http://127.0.0.1:${server.address.port}/" }, { token })
    }

    @After
    fun down() = server.stop(0)

    @Test
    fun signsEachCallAndReadsTheFeed() = runBlocking {
        route("/v1/feed/hot") {
            """{"tracks":[{"id":"t_1","title":"South Wicked","durationMs":181000,"artist":{"handle":"sots","displayName":"SotS"},
               "likes":2,"plays":9,"comments":1,"audio":"/v1/media/t_1/audio","preview":null,"slot":"boost","youLiked":true,"rank":null,"reactions":{"fire":3},"yourReactions":["fire"]}],
               "battles":[{"id":"w_1","status":"voting","byShare":null,"yourVote":null,"heard":{"by":0,"to":0},"need":{"by":40000,"to":40000}}],"next":null}"""
        }
        val f = api.feed("hot")
        val t = f.tracks.single()
        assertEquals("South Wicked", t.title)
        assertEquals("sots", t.artist.handle)
        assertTrue(t.boosted)
        assertNull(t.preview)
        assertNull(t.rank)
        assertEquals(3, t.reactions["fire"])
        assertTrue("fire" in t.yourReactions)
        // Nobody sees how a battle stands before they voted.
        assertNull(f.battles.single().byShare)
        assertNull(f.next)
        assertTrue(seen.single().contains("auth=Bearer tok123"))
    }

    @Test
    fun refusalsCarryTheServerCodeAndWords() = runBlocking {
        route("/v1/tracks/t_1/push", status = 409) { """{"error":"push_used","message":"Your free push for this week is used"}""" }
        val e = runCatching { api.post("/v1/tracks/t_1/push") }.exceptionOrNull() as ApiException
        assertEquals(409, e.status)
        assertEquals("push_used", e.code)
        assertEquals("Your free push for this week is used", e.message)
    }

    @Test
    fun judgingStaysBlindUntilTheReveal() = runBlocking {
        route("/v1/judge/next") { """{"assignment":{"id":"a_1","durationMs":120000,"needMs":72000,"heardMs":0,"audio":"/v1/judge/a_1/audio","skipsLeft":3}}""" }
        route("/v1/judge/a_1/rate") { b ->
            val sent = JSONObject(b)
            assertEquals(listOf(8, 7, 9), listOf(sent.getInt("bars"), sent.getInt("delivery"), sent.getInt("impression")))
            assertFalse("Nothing written means nothing sent", sent.has("comment"))
            """{"revealed":{"trackId":"t_9","title":"Secret","artist":{"handle":"artist","displayName":"A"}},"creditsEarned":1,"credits":4,"capReached":false}"""
        }
        val a = api.judgeNext()!!
        assertEquals(72_000L, a.needMs)
        assertEquals(3, a.skipsLeft)
        val r = api.judgeRate(a.id, 8, 7, 9, "")
        assertEquals("Secret", r.track.title)
        assertEquals("artist", r.track.artist.handle)
        assertEquals(4, r.credits)
    }

    @Test
    fun uploadsSendTheFileAsOgg() = runBlocking {
        route("/v1/tracks/t_1/audio") { """{"ok":true}""" }
        val f = File.createTempFile("song", ".opus").apply { writeBytes(ByteArray(100) { it.toByte() }) }
        var told = 0f
        api.upload("/v1/tracks/t_1/audio", f, "audio/ogg") { told = it }
        assertTrue(seen.single().startsWith("PUT /v1/tracks/t_1/audio auth=Bearer tok123 type=audio/ogg"))
        assertEquals(1f, told)
    }

    @Test
    fun changesGoOutInAFormEveryPhoneCanSend() = runBlocking {
        server.createContext("/v1/me") { ex ->
            seen += "${ex.requestMethod} ${ex.requestHeaders.getFirst("X-HTTP-Method-Override")} ${ex.requestBody.readBytes().toString(Charsets.UTF_8)}"
            ex.sendResponseHeaders(200, 2)
            ex.responseBody.use { it.write("{}".toByteArray()) }
        }
        api.patch("/v1/me", "city" to "Bay City", "bio" to null, "pinnedTrackId" to JSONObject.NULL)
        assertEquals("""POST PATCH {"city":"Bay City","pinnedTrackId":null}""", seen.single())
    }

    @Test
    fun noServerMeansNoCall() = runBlocking {
        val off = SocialApi({ "" }, { null })
        val e = runCatching { off.me() }.exceptionOrNull() as ApiException
        assertEquals("no_server", e.code)
    }

    @Test
    fun interruptedSignupDoesNotReturnAPartialSession() = runBlocking {
        route("/v1/signup", status = 201) { """{"token":"new"}""" }
        val error = runCatching { api.signup("sots", "", "", "1990-01-01", "key", "test") }.exceptionOrNull()
        assertEquals("incomplete", (error as ApiException).code)
    }

    @Test
    fun joiningSendsAKeyAndNeverThePassword() = runBlocking {
        token = null
        route("/v1/signup", status = 201) { """{"token":"new","recoveryCode":"rc","user":{"id":"u_1","handle":"sots"}}""" }
        val key = PasswordKey.of("@SotS ", "three words here")
        // The same as any other PBKDF2 makes of it.
        assertEquals("Dhzc7xmfvWRGDffug6hR-zizNWKLHS8q7-Kwrgisc4I", key)
        val r = api.signup("sots", "", "CODE1234", "1990-01-01", key, "Pixel 9a")
        assertEquals("new", r.getString("token"))
        val sent = seen.single()
        assertTrue(sent.contains("auth=null"))
        assertFalse(sent.contains("three words"))
        val body = JSONObject(sent.substringAfter("body="))
        assertEquals("1990-01-01", body.getString("dateOfBirth"))
        assertEquals("CODE1234", body.getString("inviteCode"))
        assertEquals(key, body.getString("key"))
        assertFalse(body.has("displayName"))
    }

    /** The same numbers stand in the website's test (password.test.js), so one account opens in both. */
    @Test
    fun anEmailTypedAnotherWayMakesTheSameKey() = runBlocking {
        assertEquals("nBPgFry_fKmK9DnzVv9n3mefmPFYRSpi2H6a7bxNFlM", PasswordKey.forEmail("artist@gmail.com", "caf\u00e9 on 5th"))
        assertEquals("nBPgFry_fKmK9DnzVv9n3mefmPFYRSpi2H6a7bxNFlM", PasswordKey.forEmail(" Artist@GMAIL.com ", "cafe\u0301 on 5th"))
    }

    @Test
    fun incompleteAccountRefreshIsRecoverableAndCanRetry() = runBlocking {
        var body = "{}"
        route("/v1/me") { body }
        for (reply in listOf("Hello World!", "", "{}", """{"user":null}""", """{"user":"oops"}""", """{"user":{}}""", """{"user":{"id":""}}""")) {
            body = reply
            val error = runCatching { api.me() }.exceptionOrNull() as ApiException
            assertEquals("incomplete", error.code)
            assertEquals(502, error.status)
        }
        body = """{"user":{"id":"u_1","handle":"sots"}}"""
        assertEquals("u_1", api.me().getJSONObject("user").getString("id"))
        assertTrue(seen.all { it.contains("auth=Bearer tok123") })
    }

    @Test
    fun aRefusalWithoutWordsIsSaidInTheAppsOwn() = runBlocking {
        route("/v1/me", status = 401) { """{"error":"signed_out"}""" }
        val e = runCatching { api.me() }.exceptionOrNull() as ApiException
        assertEquals("Signed out. Sign in again", e.message)
        assertEquals(setOf("google_cancelled", "google_expired"), GOOGLE_OVER)
    }

    @Test
    fun everyNoticeHasItsOwnWordsAndLeadsSomewhere() {
        val kinds = listOf(
            "like", "react", "comment", "reply", "comment_like", "mention", "feat", "follow", "judged", "helpful", "milestone", "featured", "verified", "signed_in", "friend_joined", "friend_posted",
            "beat_used", "beat_saved", "beatday_won", "chart_won", "clash_won", "contest_won", "called_out", "battle_on", "battle_declined", "battle_expired", "battle_won", "battle_lost", "battle_draw",
            "collab_new", "collab_ask", "collab_yes", "collab_turn", "collab_done", "crew_ask", "crew_in", "crew_joined", "crew_owner", "crew_push", "review",
        )
        val lines = kinds.map { k ->
            val n = Notice("n", k, 1, true, Person("kaylo", "Kay Lo"), 0, "t_1", "Gold Teeth", null, "ref", if (k == "contest_won") "1|Flip it" else "1")
            assertTrue("$k leads nowhere", n.target().isNotEmpty() && !n.target().endsWith("null"))
            n.line()
        }
        assertFalse(lines.any { it.contains("something new") })
        assertEquals("Two kinds say the same", kinds.size, lines.toSet().size)
        assertEquals("*Kay Lo* and 2 others liked *Gold Teeth*", Notice("n", "like", 1, true, Person("kaylo", "Kay Lo"), 2, "t_1", "Gold Teeth", null, null, "").line())
    }

    @Test
    fun aSongRemembersWhatItIsForUntilItGotThere() {
        val song = java.nio.file.Files.createTempDirectory("song").toFile()
        val beat = BeatTag("e_1", "Porch Light", Person("doc", "Beat Doctor"))
        for (goal in listOf(Goal.Answer("w_1", "nova"), Goal.CallOut("kay"), Goal.CallOut(null), Goal.CallOut("kay", visible = true), Goal.Enter("x_1", "Flip it"))) {
            SongNote.write(song, beat, goal)
            assertEquals(beat to goal, SongNote.read(song))
        }
        val mix = File(song, "mixdowns/mix.wav").apply { parentFile!!.mkdirs(); writeText("x") }
        SongNote.reached(mix)
        assertEquals("The beat stays, the goal is behind it", beat to null, SongNote.read(song))
        SongNote.write(song, null, null)
        assertEquals(null to null, SongNote.read(song))
    }

    @Test
    fun aSongsShapeFollowsItsLoudness() {
        // Quiet for the first half, loud for the second.
        val pcm = File.createTempFile("shape", ".pcm")
        val data = ByteBuffer.allocate(48_000 * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 48_000) repeat(2) { data.putShort(((if (i < 24_000) 0.1 else 0.8) * 32767 * sin(2 * PI * 440 * i / 48_000)).toInt().toShort()) }
        pcm.writeBytes(data.array())
        val peaks = OpusExport.peaks(pcm)
        assertEquals(OpusExport.BARS, peaks.length)
        val loud = peaks.map { it.digitToInt(36) }
        assertTrue(loud.take(55).all { it in 3..6 })
        assertTrue(loud.takeLast(55).all { it >= 33 })
    }

    // ------------------------------------------------------------ encoder parts --

    private fun wav(seconds: Double, rate: Int, bits: Int, channels: Int = 2, float: Boolean = false): File {
        val frames = (seconds * rate).toInt()
        val bytesPer = bits / 8
        val data = ByteBuffer.allocate(frames * channels * bytesPer).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val v = 0.5 * sin(2 * PI * 1000.0 * i / rate)
            repeat(channels) {
                when {
                    float -> data.putFloat(v.toFloat())
                    bits == 16 -> data.putShort((v * 32767).toInt().toShort())
                    else -> { val s = (v * 8388607).toInt(); data.put(s.toByte()); data.put((s shr 8).toByte()); data.put((s shr 16).toByte()) }
                }
            }
        }
        val f = File.createTempFile("mix", ".wav")
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.capacity()); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(if (float) 3 else 1); putShort(channels.toShort()); putInt(rate)
            putInt(rate * channels * bytesPer); putShort((channels * bytesPer).toShort()); putShort(bits.toShort())
            put("data".toByteArray()); putInt(data.capacity())
        }
        f.outputStream().use { it.write(h.array()); it.write(data.array()) }
        return f
    }

    private fun pcmOf(f: File): Pair<Long, ShortArray> {
        val out = ByteArrayOutputStream()
        val w = OpusExport.PcmWriter(out)
        OpusExport.WavReader.read(f, w) { true }
        w.finish()
        val sb = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return w.frames to ShortArray(sb.remaining()).also { sb.get(it) }
    }

    @Test
    fun aSongGoesUpUnderItsNameWithoutTheDate() {
        assertEquals("Hard Booming", nameFor("Hard Booming 24 Dec, 20.28"))
        assertEquals("Hard Booming", nameFor("Hard Booming 24 Dec, 20.28 3"))
        assertEquals("Hard Booming", nameFor("Hard Booming 24 déc., 20.28"))
        assertEquals("", nameFor("Vocal Session 1 Jan, 09.05"))
        assertEquals("", nameFor("Idea 1 Jan, 09.05"))
        assertEquals("South Wicked", nameFor("South Wicked"))
        assertEquals("24 Dec", nameFor("24 Dec"))
    }

    @Test
    fun wavAt48kPassesStraightThrough() {
        val (frames, pcm) = pcmOf(wav(1.0, 48_000, 16))
        assertEquals(48_000L, frames)
        // Sample 12 of a 1 kHz sine at 48 kHz is at 90 degrees: the peak.
        assertTrue(abs(pcm[12 * 2] - 16383) <= 2)
        assertEquals(pcm[12 * 2], pcm[12 * 2 + 1])
    }

    @Test
    fun wav441And24BitAndMonoAndFloatAllLandAt48k() {
        for (f in listOf(wav(2.0, 44_100, 24), wav(2.0, 44_100, 16, channels = 1), wav(2.0, 48_000, 32, float = true))) {
            val (frames, pcm) = pcmOf(f)
            assertTrue("frames $frames", abs(frames - 96_000) <= 2)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("peak $peak", peak in 16_000..16_500)
        }
    }

    @Test
    fun aSongAt441kKeepsItsTopAndItsTiming() {
        // 15 kHz came out a third quieter while the samples were joined by straight lines.
        for (hz in listOf(1_000.0, 15_000.0)) {
            val out = ByteArrayOutputStream()
            val w = OpusExport.PcmWriter(out)
            val whole = FloatArray(44_100 * 2) { i -> (0.5 * sin(2 * PI * hz * (i / 2) / 44_100)).toFloat() }
            // Odd block sizes, so frame boundaries fall everywhere.
            var at = 0
            for (n in generateSequence(1) { (it * 7) % 1013 + 1 }) {
                if (at >= 44_100) break
                val m = minOf(n, 44_100 - at)
                w.write(whole.copyOfRange(at * 2, (at + m) * 2), m, 2, 44_100)
                at += m
            }
            w.finish()
            assertEquals(48_000L, w.frames)
            val pcm = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            var worst = 0.0
            for (i in 2_000 until 46_000) worst = maxOf(worst, abs(pcm.get(i * 2) / 32767.0 - 0.5 * sin(2 * PI * hz * i / 48_000)))
            assertTrue("$hz Hz is off by $worst", worst < 0.002)
        }
    }
}
