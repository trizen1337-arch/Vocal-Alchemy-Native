package org.paw.app.social

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.Executors
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.snap.DemoTown
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Posts and listens on a bad line: the real server code, with someone in between who cuts connections and swallows answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UploadsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var between: HttpServer
    /** Every request that came through, in short: "PUT audio". */
    private val seen = java.util.Collections.synchronizedList(mutableListOf<String>())
    /** What goes wrong with the next request like this: "cut" halfway up, or "mute", done but never answered. */
    private val trouble = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var down = false
    private var converted = 0

    @Before
    fun up() {
        // Java's own client would send a POST again by itself; a phone's doesn't.
        System.setProperty("sun.net.http.retryPost", "false")
        File(context.filesDir, "outbox").deleteRecursively()
        between = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        between.executor = Executors.newCachedThreadPool()
        between.createContext("/") { ex ->
            val what = "${ex.requestMethod} ${ex.requestURI.path.trimEnd('/').substringAfterLast('/')}"
            val wrong = trouble.remove(what)
            if (down || wrong == "cut") {
                if (!down) seen += "$what cut"
                ex.requestBody.readNBytes(1_000)
                ex.close()
                return@createContext
            }
            val sent = ex.requestBody.readBytes()
            val on = URL(DemoTown.url + ex.requestURI).openConnection() as HttpURLConnection
            on.requestMethod = ex.requestMethod
            for (h in listOf("Authorization", "Content-Type", "X-HTTP-Method-Override")) ex.requestHeaders.getFirst(h)?.let { on.setRequestProperty(h, it) }
            if (sent.isNotEmpty()) { on.doOutput = true; on.outputStream.use { it.write(sent) } }
            val status = on.responseCode
            val back = (if (status >= 400) on.errorStream else on.inputStream)?.readBytes() ?: ByteArray(0)
            seen += if (wrong == "mute") "$what unheard" else what
            if (wrong == "mute") { ex.close(); return@createContext }
            ex.sendResponseHeaders(status, back.size.toLong().let { if (it == 0L) -1 else it })
            ex.responseBody.use { it.write(back) }
        }
        between.start()
    }

    @After
    fun down() = between.stop(0)

    private fun opus(size: Int) = ByteArray(size) { (it * 31).toByte() }.also { "OggS".toByteArray().copyInto(it); "OpusHead".toByteArray().copyInto(it, 28) }

    private fun session(who: String = "sots"): SocialSession {
        val prefs = context.getSharedPreferences("uploads-$who", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("token", DemoTown.token(who)).commit()
        return SocialSession(context, MainScope(), prefs, "http://127.0.0.1:${between.address.port}").also { s ->
            s.uploads.firstWait = 40
            s.uploads.patience = 1_500
            s.uploads.work = { _, dir, preview, progress ->
                converted++
                dir.mkdirs()
                for (i in 1..5) { if (!progress(i / 5f)) throw IOException("Cancelled"); Thread.sleep(5) }
                val song = File(dir, "song.opus").apply { writeBytes(opus(400_000)) }
                val short = File(dir, "preview.opus").apply { if (preview) writeBytes(opus(90_000)) }
                OpusExport.Made(song, short, 95_000, "a".repeat(120))
            }
        }
    }

    private fun idle(ms: Long = 20) { shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms)); Thread.sleep(3) }
    /** Long enough for an answer that is on its way. */
    private fun rest() = repeat(80) { idle(5) }
    private fun wait(what: String, s: SocialSession, until: () -> Boolean) {
        var turns = 0
        while (!until()) {
            if (turns++ > 5_000) throw AssertionError("Never came: $what. ${s.uploads.all.map { "${it.title} ${it.step} ${it.progress} ${it.failed}" }}, said ${s.message}, seen $seen")
            idle()
        }
    }
    private fun song(title: String, goal: Goal? = null, feats: List<String> = emptyList()) =
        NewSong(File.createTempFile("mix", ".wav").apply { writeText("mix") }, title, "About #$title", feats = feats, cover = byteArrayOf(-1, -40, -1, -32) + ByteArray(3_000), goal = goal)
    private fun mine(title: String, who: String = "sots") = runBlocking { SocialApi({ DemoTown.url }, { DemoTown.token(who) }).userTracks(who) }.filter { it.title == title }

    @Test
    fun aCutLineIsPickedUpWhereItWas() {
        val s = session()
        trouble["PUT piece"] = "cut"
        s.post(song("cutline"))
        wait("the song", s) { s.uploads.all.isEmpty() }
        assertEquals("Posted, and up for judging", s.message)
        assertEquals("One song, not two", 1, mine("cutline").size)
        assertEquals("Made once", 1, seen.count { it == "POST tracks" })
        assertEquals("What was there is not sent again", listOf(0, 1, 1), listOf("PUT audio", "PUT preview", "PUT cover").map { k -> seen.count { it == k } })
        assertTrue("The song came in pieces: $seen", seen.contains("PUT piece cut") && seen.count { it == "PUT piece" } in 2..4)
        assertTrue("Nothing left behind", File(context.filesDir, "outbox").list().isNullOrEmpty())
    }

    /** The answer to a piece got lost: it is there, and only the rest is sent. */
    @Test
    fun aPieceWhoseAnswerGotLostIsNotSentAgain() {
        val s = session()
        trouble["PUT piece"] = "mute"
        s.post(song("mutepiece"))
        wait("the song", s) { s.uploads.all.isEmpty() }
        assertEquals("Posted, and up for judging", s.message)
        assertEquals("$seen", 2, seen.count { it == "GET piece" })
        assertEquals("$seen", 1, seen.count { it == "PUT piece unheard" })
        runBlocking { SocialApi({ DemoTown.url }, { DemoTown.token("sots") }).delete("/v1/tracks/${mine("mutepiece").single().id}") }
    }

    @Test
    fun howItIsMeantGoesAlong() {
        val s = session()
        val work = s.uploads.work
        s.uploads.work = { a, b, c, d -> work(a, b, c, d).copy(facts = "{\"v\":1,\"seconds\":95,\"lufs\":-12}") }
        val p = s.post(song("meantit").copy(kind = SongKind(listOf("velvet drill"), listOf("lyrical"), " Loud on purpose ", barvis = false)))
        val body = p.parcel!!.body
        wait("the song", s) { s.uploads.all.isEmpty() }
        assertEquals(-12, body.getJSONObject("facts").getInt("lufs"))
        val t = runBlocking { SocialApi({ DemoTown.url }, { DemoTown.token("sots") }).track(mine("meantit").single().id) }
        assertEquals(listOf(listOf("velvet drill"), listOf("lyrical"), "Loud on purpose", true), listOf(t.sound, t.writing, t.goingFor, t.barvisOff))
        runBlocking { SocialApi({ DemoTown.url }, { DemoTown.token("sots") }).delete("/v1/tracks/${t.id}") }
    }

    @Test
    fun anAnswerThatGotLostDoesNotPostItTwice() {
        val s = session()
        trouble["POST publish"] = "mute"
        trouble["POST battles"] = "mute"
        s.post(song("lostword", Goal.CallOut(null)))
        wait("the battle", s) { s.uploads.all.isEmpty() }
        assertEquals("Your battle is open", s.message)
        val open = runBlocking { SocialApi({ DemoTown.url }, { DemoTown.token("sots") }).battles("mine") }.first.filter { it.by?.title == "lostword" }
        assertEquals("One battle, not two", 1, open.size)
        assertEquals("open", open.single().status)
        assertTrue("Blind unless it was asked for", open.single().blind)
        runBlocking { SocialApi({ DemoTown.url }, { DemoTown.token("sots") }).delete("/v1/tracks/${open.single().by!!.id}") }
    }

    /** What the beat maker wrote down goes along with its beat. One that can't be read keeps no beat from going up. */
    @Test
    fun aMadeBeatBringsItsNote() {
        val s = session()
        val note = File("../social/worker/test/made-notes.txt").readLines().first { "style=Country" in it }
        val wav = File.createTempFile("beat", ".wav").apply { writeText("beat") }
        val api = SocialApi({ DemoTown.url }, { DemoTown.token("sots") })
        for ((title, n) in listOf("With its note" to note, "With a wrong one" to "{\"v\":9}")) {
            s.uploads.post(NewBeat(wav, title, genre = "other", bpm = 96.0, note = n))
            wait(title, s) { s.uploads.all.isEmpty() }
            assertEquals("Your beat is up. You'll hear when someone gets on it", s.message)
            val beat = runBlocking { api.beats("sort=new&by=sots") }.first.single { it.title == title }
            val made = runBlocking { api.get("/v1/beats/${beat.id}/music") }.getJSONObject("music").optJSONObject("made")
            if (n == note) assertEquals(org.json.JSONObject(note).getString("recipe"), made!!.getString("recipe")) else assertNull(made)
            runBlocking { api.delete("/v1/beats/${beat.id}") }
        }
    }

    @Test
    fun withNoLineAtAllItWaitsForTheNextVisit() {
        val s = session()
        down = true
        val p = s.post(song("nextvisit"))
        wait("giving up", s) { p.failed != null }
        assertEquals("The connection was lost", p.failed)
        assertFalse("Not turned down", p.refused)
        assertNull("The bar says it", s.message)
        assertEquals(1, converted)

        // The app is closed, and opened again with a connection.
        down = false
        val later = session()
        later.uploads.restore()
        wait("it to be found", later) { later.uploads.all.isNotEmpty() || mine("nextvisit").isNotEmpty() }
        wait("the song", later) { later.uploads.all.isEmpty() }
        assertEquals("Posted, and up for judging", later.message)
        val t = mine("nextvisit").single()
        assertEquals(95_000L, t.durationMs)
        assertTrue("With its picture", t.cover != null)
        assertEquals("Converted once and kept", 1, converted)
    }

    @Test
    fun comingBackToTheAppTriesAgain() {
        val s = session()
        down = true
        val p = s.post(song("comeback"))
        wait("giving up", s) { p.failed != null }
        down = false
        s.uploads.resume()
        wait("the song", s) { s.uploads.all.isEmpty() }
        assertEquals(1, mine("comeback").size)
    }

    @Test
    fun whatIsTurnedDownGoesBackOnItsForm() {
        val s = session()
        val p = s.post(song("turndown", feats = listOf("nobody_here")))
        wait("the no", s) { p.failed != null }
        assertEquals("Nobody is called @nobody_here", p.failed)
        assertTrue(p.refused)
        // Coming back doesn't send the same again.
        s.uploads.resume()
        idle(500)
        assertTrue(p.refused && p.failed != null)

        s.reopen(p)
        val route = s.stack.last() as Route.Post
        val d = s.draft(route) { SongDraft() }
        assertEquals("turndown", d.title)
        assertEquals("About #turndown", d.about)
        assertEquals(listOf("nobody_here"), d.feats)
        assertEquals(3_004, d.cover!!.size)
        assertEquals(route.mix!!.file, d.mix!!.file)
        assertTrue("Off the list", s.uploads.all.isEmpty())
    }

    @Test
    fun withItsFormStillOpenTheReasonIsSaidThere() {
        val s = session()
        s.open(Route.Post())
        val d = s.draft(Route.Post()) { SongDraft() }.apply { title = "stillopen" }
        d.posting = s.post(song("stillopen", feats = listOf("nobody_here")))
        wait("the no", s) { s.message != null }
        assertEquals("Nobody is called @nobody_here", s.message)
        assertTrue(s.uploads.all.isEmpty())
        assertEquals("stillopen", s.draft(Route.Post()) { SongDraft() }.title)
    }

    @Test
    fun aVerseForABattleThatIsOverIsNotLeftOnTheServer() {
        val s = session()
        val p = s.post(song("toolate", Goal.Answer(DemoTown.song("wicked"), "kaylo")))
        wait("the no", s) { p.failed != null }
        assertTrue(p.refused)
        assertFalse("Nothing was sent", seen.any { it.startsWith("PUT") })
    }

    @Test
    fun oneAfterTheOther() {
        val s = session()
        val a = s.post(song("firstup"))
        val b = s.post(song("secondup"))
        assertEquals(listOf(a, b), s.uploads.all.toList())
        wait("both", s) { s.uploads.all.isEmpty() }
        assertEquals("In their order", listOf("PUT cover", "POST publish", "PUT cover", "POST publish"), seen.filter { it == "PUT cover" || it == "POST publish" })
        assertEquals(2, s.posted.size)
    }

    @Test
    fun theXTakesItOffTheServerToo() {
        val s = session()
        trouble["PUT piece"] = "cut"
        val p = s.post(song("tookback"))
        wait("the first part", s) { seen.contains("PUT piece cut") }
        s.cancel(p)
        assertTrue(s.uploads.all.isEmpty())
        wait("the server to hear of it", s) { seen.any { it.startsWith("DELETE t_") } }
        idle(300)
        assertTrue(mine("tookback").isEmpty())
        assertTrue("Nothing left behind", File(context.filesDir, "outbox").list().isNullOrEmpty())
    }

    @Test
    fun aSongThatIsReadyIsNotConvertedAgain() {
        val s = session()
        val x = song("prepared")
        s.uploads.prepare(x.file, true)
        wait("getting ready", s) { s.uploads.shrink?.size != null }
        assertEquals(490_000L, s.uploads.shrink!!.size)
        s.uploads.prepare(x.file, true)
        s.post(x)
        wait("the song", s) { s.uploads.all.isEmpty() }
        assertEquals(1, converted)
        assertNull(s.uploads.shrink)
    }

    @Test
    fun signingOutLeavesNothingOnItsWay() {
        val s = session("kaylo")
        down = true
        val p = s.post(song("signedout"))
        wait("giving up", s) { p.failed != null }
        s.uploads.clear()
        assertTrue(s.uploads.all.isEmpty())
        assertTrue(File(context.filesDir, "outbox").list().isNullOrEmpty())
    }

    @Test
    fun aListenWithoutALineCountsOnceThereIsOne() {
        val s = session("quietstorm")
        val id = DemoTown.song("wicked")
        val t = runBlocking { s.api.track(id) }
        down = true
        s.listens.add(t)
        rest()
        assertEquals("Nobody has heard of it", t.plays, runBlocking { SocialApi({ DemoTown.url }, { DemoTown.token("kaylo") }).track(id) }.plays)
        down = false
        trouble["POST play"] = "mute" // counted, and the answer lost
        s.cameBack()
        wait("the first try", s) { seen.contains("POST play unheard") }
        rest()
        s.cameBack()
        wait("the listen", s) { seen.contains("POST play") }
        wait("the number on the screen", s) { s.now(t).plays == t.plays + 1 }
        assertEquals("Once, however often it was told", t.plays + 1, runBlocking { s.api.track(id) }.plays)
        rest()
        seen.clear()
        s.cameBack()
        rest()
        assertFalse("It is off the phone", seen.contains("POST play"))
    }

    @Test
    fun theLatestNumbersAreShown() {
        val s = session("minaray")
        val id = DemoTown.song("gold")
        val before = runBlocking { s.api.track(id) }
        val liked = before.youLiked
        s.like(before)
        assertEquals("At once", before.likes + (if (liked) -1 else 1), s.now(before).likes)
        wait("the server", s) { seen.any { it.endsWith(" like") } }
        rest()
        assertEquals("An older list shows it as well", before.likes + (if (liked) -1 else 1), s.now(before).likes)
        // Someone else likes it, and a list fetched later knows.
        val other = SocialApi({ DemoTown.url }, { DemoTown.token("quietstorm") })
        val theirs = runBlocking { other.track(id) }.youLiked
        runBlocking { other.set("/v1/tracks/$id/like", !theirs) }
        rest()
        Thread.sleep(3_200)
        val after = runBlocking { s.api.track(id) }
        assertEquals("What the server says now, not what was tapped before", after.likes, s.now(after).likes)
        assertEquals(before.likes + (if (liked) -1 else 1) + (if (theirs) -1 else 1), s.now(after).likes)
        // Opened, a song's own page is the newest word for every older list, and not for a newer one.
        s.fresh(after)
        assertEquals(after.likes, s.now(before).likes)
        // As it was, for the tests that share this town.
        runBlocking { other.set("/v1/tracks/$id/like", theirs); s.api.set("/v1/tracks/$id/like", liked) }
        val last = runBlocking { s.api.track(id) }
        assertEquals(before.likes, s.now(last).likes)
    }

    @Test
    fun anotherSongUnderTheSamePostKeepsWhatWasWritten() {
        val a = Mixdown("South Wicked 24 Dec, 20.28", File("/x/a.wav"), 0, lyrics = "Dust")
        val b = Mixdown("Night Shift", File("/x/b.wav"), 0, lyrics = "Neon")
        val picture = ByteArray(9)
        val d = SongDraft(a).apply { about = "New one"; cover = picture; kind = SongKind(listOf("trap", "velvet drill"), listOf("lyrical"), "Loud", barvis = false); feats = listOf("kaylo") }
        assertEquals("South Wicked", d.title)
        d.use(b)
        assertArrayEquals(picture, d.cover)
        assertEquals(listOf("New one", SongKind(listOf("trap", "velvet drill"), listOf("lyrical"), "Loud", barvis = false), "Night Shift", "Neon"), listOf(d.about, d.kind, d.title, d.lyrics))
        assertEquals(listOf("kaylo"), d.feats)
        // A name and words of one's own stay as well.
        d.title = "My name"
        d.lyrics = "My words"
        d.use(a)
        assertEquals("My name" to "My words", d.title to d.lyrics)

        val beat = BeatDraft().apply { use(PickedSound(File("/x/1"), "Porch_Light 92bpm.wav")); cover = picture }
        assertEquals("Porch Light 92bpm" to "92", beat.title to beat.bpm)
        beat.use(PickedSound(File("/x/2"), "Moon.wav"))
        assertEquals("Moon" to "", beat.title to beat.bpm)
        assertArrayEquals(picture, beat.cover)
    }
}
