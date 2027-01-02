package org.paw.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.regex.Pattern
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.model.importTake
import org.paw.app.social.ApiException
import org.paw.app.social.Beat
import org.paw.app.social.Frame
import org.paw.app.social.Goal
import org.paw.app.social.Mixdown
import org.paw.app.social.NewBeat
import org.paw.app.social.NewSong
import org.paw.app.social.PulseJob
import org.paw.app.social.Route
import org.paw.app.social.SocialSession
import org.paw.app.social.StudioDoor
import org.paw.app.social.Tab
import org.paw.app.social.cutPicture

/**
 * The social side on a real Android against the real server code, run on the
 * machine next to it (tools/emulator_test.sh): encoding, sending, streaming
 * back, the notification, pictures, a beat into the studio, and the app's own
 * screens. Skipped where there is no such server.
 */
@RunWith(AndroidJUnit4::class)
class SocialOnPhoneTest {
    private val args = InstrumentationRegistry.getArguments()
    private val server: String? = args.getString("demo")
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val phone = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val notes = context.getSystemService(NotificationManager::class.java)

    @Before
    fun there() {
        assumeTrue("Needs the demo server", server != null)
        for (p in listOf("POST_NOTIFICATIONS", "RECORD_AUDIO")) phone.executeShellCommand("pm grant ${context.packageName} android.permission.$p")
    }

    private fun <T> main(block: suspend () -> T): T = runBlocking { withContext(Dispatchers.Main) { block() } }

    private fun session(token: String?): SocialSession {
        val prefs = context.getSharedPreferences("social-${System.nanoTime()}", Context.MODE_PRIVATE)
        if (token != null) prefs.edit().putString("token", token).commit()
        return main { SocialSession(context, MainScope(), prefs, server!!).also { SocialSession.use(it) } }
    }

    private fun wait(what: String, seconds: Int = 40, say: () -> String? = { null }, until: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!until()) {
            if (System.currentTimeMillis() > end) throw AssertionError("Never came: $what ${say() ?: ""}")
            Thread.sleep(100)
        }
    }

    /** Someone new, in with an invite from the owner, and by default through with the house rules. */
    private fun join(handle: String, rules: Boolean = true, hereFor: String = "make"): SocialSession {
        val owner = session(args.getString("token"))
        val invite = runBlocking { owner.api.post("/v1/invites").getString("code") }
        val s = session(null)
        val from = System.currentTimeMillis()
        main { s.signup(handle, "Phone $handle", invite, "1990-01-01", "three words here", hereFor = hereFor) }
        Log.i("SocialOnPhone", "joining took ${System.currentTimeMillis() - from} ms, most of it making the key")
        assertNotNull("A code to write down", s.freshRecoveryCode)
        main { s.recoveryWritten() }
        if (rules) runBlocking { s.api.post("/v1/me/rules", "version" to s.api.get("/v1/community-rules").getString("version"), "accepted" to true) }
        return s
    }

    /** Before the house rules are accepted nothing goes up, and the app asks right there. */
    @Test
    fun theHouseRulesComeFirst() {
        val s = join("phone_nine", rules = false)
        val jpeg = runBlocking { cutPicture(Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 20, 90)) }, 0f, 0f, 400f, Frame.Face) }
        val e = runCatching { runBlocking { s.api.picture("/v1/me/avatar", jpeg) } }.exceptionOrNull() as ApiException
        assertEquals("rules_required", e.code)
        launch()
        tap("Accept house rules")
        wait("the rules to be accepted", 20, { "said ${s.message}" }) { !s.rulesNeeded }
        runBlocking { s.api.picture("/v1/me/avatar", jpeg) }
        assertNotNull(runBlocking { org.paw.app.social.Profile.from(s.api.me().getJSONObject("user")) }.person.avatar)
    }

    private fun wav(seconds: Int, name: String): File {
        val rate = 48_000
        val data = ByteBuffer.allocate(seconds * rate * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until seconds * rate) {
            val loud = if ((i / rate) % 2 == 0) 0.6 else 0.15
            repeat(2) { data.putShort((loud * 32767 * sin(2 * PI * 330.0 * i / rate)).toInt().toShort()) }
        }
        val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.capacity()); put("WAVE".toByteArray()); put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(2); putInt(rate)
            putInt(rate * 4); putShort(4); putShort(16); put("data".toByteArray()); putInt(data.capacity())
        }
        return File(context.cacheDir, name).apply { outputStream().use { it.write(head.array()); it.write(data.array()) } }
    }

    /** Three minutes of busy music at [rate], in [bits]. */
    private fun longWav(name: String, rate: Int, bits: Int, seconds: Int = 180): File {
        val per = bits / 8
        val second = ByteBuffer.allocate(rate * 2 * per).order(ByteOrder.LITTLE_ENDIAN)
        val r = java.util.Random(7)
        for (i in 0 until rate) {
            val beat = Math.exp(-(i % (rate / 4)) / (rate / 30.0))
            repeat(2) { ch ->
                val v = 0.35 * sin(2 * PI * (110 + 55 * ch) * i / rate) + 0.2 * sin(2 * PI * 1760.0 * i / rate) + 0.3 * beat * r.nextGaussian().coerceIn(-1.0, 1.0)
                if (bits == 16) second.putShort((v * 32767).toInt().toShort()) else { val x = (v * 8388607).toInt(); second.put(x.toByte()); second.put((x shr 8).toByte()); second.put((x shr 16).toByte()) }
            }
        }
        val size = second.capacity() * seconds
        val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + size); put("WAVE".toByteArray()); put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(2); putInt(rate)
            putInt(rate * 2 * per); putShort((2 * per).toShort()); putShort(bits.toShort()); put("data".toByteArray()); putInt(size)
        }
        return File(context.cacheDir, name).apply { outputStream().buffered(1 shl 20).use { o -> o.write(head.array()); repeat(seconds) { o.write(second.array()) } } }
    }

    /** What someone says went wrong gets to the owner. */
    @Test
    fun aProblemGetsThere() {
        val s = join("stuck_one")
        assertTrue(main { s.problems.send("It hums when I plug in", null, "In: mic") })
        val owner = session(args.getString("token"))
        val said = runBlocking { owner.api.get("/v1/admin/problems") }.toString()
        assertTrue(said, said.contains("It hums when I plug in") && said.contains("stuck_one") && said.contains("Android"))
    }

    /** How long a phone is busy with a song of three minutes before it can be sent. */
    @Test
    fun howLongASongTakes() {
        val work = File(context.cacheDir, "long").apply { deleteRecursively(); mkdirs() }
        var made: File? = null
        fun time(what: String, limit: Long, job: () -> Unit) {
            val t = System.nanoTime()
            job()
            val ms = (System.nanoTime() - t) / 1_000_000
            Log.i("SocialOnPhone", "time: $what took $ms ms")
            // Most of a minute before alpha 22. An emulator is no phone, but it isn't that slow either.
            assertTrue("$what took $ms ms", ms < limit)
        }
        for ((rate, bits) in listOf(48_000 to 16, 48_000 to 24, 44_100 to 16)) {
            val f = longWav("long-$rate-$bits.wav", rate, bits)
            time("a WAV at $rate in $bits bits", 25_000) {
                val m = org.paw.app.social.OpusExport.make(f, File(work, "$rate-$bits"))
                assertTrue("${m.durationMs}", abs(m.durationMs - 180_000) < 50)
                assertEquals(120, m.peaks.length)
                made = m.song
            }
            if (rate == 48_000 && bits == 16) {
                val m4a = File(work, "mix.m4a")
                time("exporting an M4A", 25_000) { org.paw.app.model.encodeM4a(f, m4a, 48_000) { true } }
                time("an M4A", 25_000) { assertTrue(abs(org.paw.app.social.OpusExport.make(m4a, File(work, "m4a")).durationMs - 180_000) < 200) }
                time("bringing an M4A into the studio", 25_000) { importTake(context, Uri.fromFile(m4a), File(work, "in")) }
            }
            f.delete()
        }
        time("an Opus file", 25_000) { assertTrue(abs(org.paw.app.social.OpusExport.make(made!!, File(work, "opus")).durationMs - 180_000) < 200) }
        work.deleteRecursively()
    }

    /** Passes everything on to the server, until it is told to cut a connection after so many bytes on their way up. */
    private inner class Line {
        val socket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        @Volatile var cutAfter = Long.MAX_VALUE
        val cuts = java.util.concurrent.atomic.AtomicInteger()
        val url get() = "http://localhost:${socket.localPort}"
        init {
            val to = Uri.parse(server)
            kotlin.concurrent.thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val a = runCatching { socket.accept() }.getOrNull() ?: break
                    val b = java.net.Socket(to.host, to.port)
                    fun pass(from: java.net.Socket, on: java.net.Socket, up: Boolean) = kotlin.concurrent.thread(isDaemon = true) {
                        var n = 0L
                        runCatching {
                            val buf = ByteArray(8_192)
                            while (true) {
                                val got = from.getInputStream().read(buf)
                                if (got < 0) break
                                n += got
                                if (up && n > cutAfter) { cutAfter = Long.MAX_VALUE; cuts.incrementAndGet(); break }
                                on.getOutputStream().write(buf, 0, got)
                            }
                        }
                        runCatching { from.close() }
                        runCatching { on.close() }
                    }
                    pass(a, b, true)
                    pass(b, a, false)
                }
            }
        }
    }

    /** Post it, put the app away at once, lose the line halfway: the song is up all the same, and the phone says so. */
    @Test
    fun anUploadGoesOnInTheBackground() {
        val token = args.getString("kaylo")
        val line = Line()
        val prefs = context.getSharedPreferences("social-${System.nanoTime()}", Context.MODE_PRIVATE)
        prefs.edit().putString("token", token).commit()
        val s = main { SocialSession(context, MainScope(), prefs, line.url).also { SocialSession.use(it) } }
        val f = longWav("Away.wav", 48_000, 16)
        main { s.open(Route.Post(Mixdown("Away", f, f.lastModified()))) }
        launch()
        see("Post it", 60)
        line.cutAfter = 600_000
        val from = System.currentTimeMillis()
        phone.findObject(By.text("Post it")).click()
        phone.pressHome()
        fun notes(channel: String) = notes.activeNotifications.filter { it.notification.channelId == channel }
        val said = mutableSetOf<String>()
        var held = false
        wait("the upload", 120, { "${s.uploads.all.map { "${it.step} ${it.progress} ${it.failed}" }} said ${s.message}, showed $said" }) {
            for (n in notes("sending")) {
                if (n.notification.flags and android.app.Notification.FLAG_FOREGROUND_SERVICE != 0) held = true
                said += "${n.notification.extras.getCharSequence("android.title")}: ${n.notification.extras.getCharSequence("android.text")}"
            }
            s.uploads.all.isEmpty()
        }
        Log.i("SocialOnPhone", "time: from Post it to up, with the app away and the line cut ${line.cuts.get()} times, took ${System.currentTimeMillis() - from} ms; the phone showed $said")
        assertEquals("Posted, and up for judging", s.message)
        assertEquals("The line was cut", 1, line.cuts.get())
        assertTrue("Android was asked to keep it going: $said", held)
        wait("the word that it's up", 20, { "${notes("sending").map { it.notification.extras.getCharSequence("android.title") }}" }) { notes("sending").any { it.notification.extras.getCharSequence("android.title").toString() == "Away is up" } }
        wait("the progress to go", 20) { notes("sending").none { it.notification.flags and android.app.Notification.FLAG_FOREGROUND_SERVICE != 0 } }
        val t = runBlocking { s.api.track(s.posted.single()) }
        assertEquals("Away" to "live", t.title to t.status)
        assertTrue("${t.durationMs}", abs(t.durationMs - 180_000) < 50)
        phone.executeShellCommand("cmd statusbar expand-notifications")
        shot(10)
        phone.executeShellCommand("cmd statusbar collapse")
        notes.cancelAll()
        runBlocking { s.api.delete("/v1/tracks/${t.id}") }
        line.socket.close()
        f.delete()
    }

    @Test
    fun aSongGoesUpAndPlaysBack() {
        val s = join("phone_one")
        main { s.post(NewSong(wav(14, "phone song.wav"), "Phone Song", "Made on an emulator #phone", lyrics = "One\nTwo", kind = org.paw.app.social.SongKind(listOf("trap"), listOf("lyrical")))) }
        wait("the upload", 90, { "step ${s.posting?.step} ${s.posting?.progress} said ${s.message}" }) { s.posting == null }
        assertEquals("Posted, and up for judging", s.message)
        val t = runBlocking { s.api.track(s.posted.single()) }
        assertEquals("Phone Song", t.title)
        assertTrue("It is ${t.durationMs} ms", abs(t.durationMs - 14_000) < 200)
        assertEquals(120, t.peaks.length)
        assertTrue("Loud and quiet seconds show: ${t.peaks}", t.peaks.toSet().size > 2)

        // Streamed from the server with the account's token, the way the feed does it.
        // Keep playing is off: with it on the next song can start before anyone sees that this one is over.
        main { s.goOn(false); s.play(t) }
        wait("sound", 40, { "said ${s.message} loading ${s.player.loading}" }) { s.player.playing && s.player.positionMs > 1500 }
        wait("the playing notification", 20) { notes.activeNotifications.any { it.notification.channelId == "playing" } }
        fun how() = "at ${s.player.positionMs} of ${s.player.durationMs}, playing ${s.player.playing}, loaded ${s.player.current}, said ${s.message}"
        main { s.player.seekTo(9_000) }
        wait("the jump", say = ::how) { s.player.positionMs in 9_300..13_500 }
        main { s.player.pause() }
        val at = s.player.positionMs
        Thread.sleep(1_500)
        assertTrue("Paused, it stays: ${how()}", !s.player.playing && s.player.positionMs == at)
        main { s.player.resume() }
        wait("the end", 30, ::how) { s.player.positionMs >= 13_000 && !s.player.playing }
        main { s.stopPlaying(); s.goOn(true) }
        wait("the notification to go", 20) { notes.activeNotifications.none { it.notification.channelId == "playing" } }
        // Listened to, so it counts, for its own artist as well.
        wait("the listen", 20) { runBlocking { s.api.track(t.id) }.plays == 1 }
    }

    /** Five seconds of sound make a listen, wherever it is played from; a tap and a pause don't. */
    @Test
    fun aListenCountsOnceItWasHeard() {
        val artist = join("phone_eight")
        main { artist.post(NewSong(wav(20, "heard.wav"), "Heard Song", beatCredit = "Me")) }
        wait("the song", 90, { "said ${artist.message}" }) { artist.posted.isNotEmpty() }
        val id = artist.posted.single()
        val s = join("phone_seven")
        val before = runBlocking { s.api.track(id) }
        fun plays() = runBlocking { s.api.track(id) }.plays
        main { s.play(before) }
        wait("sound", 40, { "said ${s.message}" }) { s.player.playing && s.player.positionMs > 800 }
        main { s.player.pause() }
        Thread.sleep(6_500)
        assertEquals("Paused after a second it was only a tap", before.plays, plays())
        // The same song, sent in a chat.
        main { s.stopPlaying(); s.play(org.paw.app.social.Attachment("track", id, before.title, before.cover, before.artist, before.durationMs, before.audio)) }
        wait("the listen", 40, { "heard ${s.player.heardMs}" }) { s.now(before).plays == before.plays + 1 }
        assertTrue("After ${s.player.heardMs} ms", s.player.heardMs in 4_800L..9_000L)
        assertEquals(before.plays + 1, plays())
        main { s.stopPlaying() }
    }

    /** With the app put away, one song follows the other and Android goes on seeing something that plays. */
    @Test
    fun theNextSongFollowsInTheBackground() {
        val s = join("phone_five")
        for (name in listOf("First Song", "Second Song")) {
            main { s.post(NewSong(wav(9, "$name.wav"), name, beatCredit = "Me")) }
            wait(name, 90, { "step ${s.posting?.step} said ${s.message}" }) { s.posting == null }
        }
        val songs = s.posted.map { runBlocking { s.api.track(it) } }
        launch()
        see("First Song|Second Song")
        main { s.play(songs[0], songs) }
        wait("the first song") { s.player.playing && s.player.positionMs > 500 }
        fun note() = notes.activeNotifications.firstOrNull { it.notification.channelId == "playing" }?.notification
        wait("its notification", 20) { note()?.extras?.getCharSequence("android.title")?.toString() == "First Song" }
        phone.pressHome()
        val gaps = mutableListOf<String>()
        wait("the second song", 40, { "at ${s.nowPlaying?.title} ${s.player.positionMs}, playing ${s.player.playing}" }) {
            val n = note()
            if (n == null || n.flags and android.app.Notification.FLAG_FOREGROUND_SERVICE == 0) gaps += "${s.nowPlaying?.title} at ${s.player.positionMs}: ${if (n == null) "no notification" else "not in the foreground"}"
            s.nowPlaying?.id == songs[1].id && s.player.playing && s.player.positionMs > 1_000
        }
        assertEquals("The notification stays from one song to the next", emptyList<String>(), gaps)
        assertEquals("Second Song", note()!!.extras.getCharSequence("android.title").toString())
        main { s.stopPlaying() }
        wait("the notification to go", 20) { note() == null }
    }

    @Test
    fun aWrongPasswordSaysSo() {
        join("phone_two")
        val s = session(null)
        val e = runCatching { main { s.login("phone_two", "three words they", null) } }.exceptionOrNull() as ApiException
        assertEquals("bad_login", e.code)
        assertEquals("That doesn't match an account. Check both boxes and try again", e.message)
        main { s.login("phone_two", "three words here", null) }
        assertEquals("phone_two", s.me?.handle)
    }

    @Test
    fun aBeatOpensInTheStudio() {
        val s = join("phone_three")
        main { s.postBeat(NewBeat(wav(12, "beat.wav"), "Phone Beat", bpm = 93.0, genre = "trap")) }
        wait("the beat", 90, { "step ${s.posting?.step} said ${s.message}" }) { s.posting == null }
        val beat = runBlocking { s.api.beats("sort=new&by=phone_three").first.single() }
        assertEquals(93.0, beat.bpm!!, 0.0)
        var got: File? = null
        var why: Goal? = null
        s.studio = object : StudioDoor {
            override fun record(name: String, beat: Beat?, sound: File?, goal: Goal?) { got = sound; why = goal }
            override fun write() {}
            override fun mixes() = emptyList<Mixdown>()
            override fun settings() {}
        }
        main { s.recordOn(beat, Goal.CallOut("kaylo")) }
        wait("the beat to arrive", 40, { "said ${s.message}" }) { got != null }
        assertEquals(Goal.CallOut("kaylo"), why)
        assertTrue("The studio reads the tempo from ${got!!.name}", got!!.name.contains("93bpm"))
        val take = importTake(context, Uri.fromFile(got), File(context.cacheDir, "studio-in").apply { deleteRecursively() })
        val frames = (take.length() - 44) / 4
        assertTrue("$frames frames", abs(frames - 12 * 48_000) < 4_800)
    }

    @Test
    fun picturesComeAndGo() {
        val s = join("phone_four")
        val b = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Color.rgb(40, 20, 90)); drawCircle(800f, 600f, 420f, Paint().apply { color = Color.rgb(240, 180, 80) }) }
        val jpeg = runBlocking { cutPicture(b, 200f, 0f, 1200f, Frame.Face) }
        assertTrue("${jpeg.size} bytes", jpeg.size in 2_000..600_000)
        runBlocking { s.api.picture("/v1/me/avatar", jpeg) }
        val path = runBlocking { org.paw.app.social.Profile.from(s.api.me().getJSONObject("user")) }.person.avatar!!
        val shown = runBlocking { s.pictures.load(path, 160) }
        assertNotNull(shown)
        assertEquals(shown!!.width, shown.height)
        // From the phone's own copy the second time, even without a server.
        assertNotNull(s.pictures.ready(path, 160))
    }

    @Test
    fun newsShowsAsNotifications() {
        val s = session(args.getString("token"))
        val prefs = context.getSharedPreferences("told-${System.nanoTime()}", Context.MODE_PRIVATE)
        val pulse = runBlocking { s.api.get("/v1/pulse?detail=1") }
        PulseJob.show(context, pulse, prefs)
        wait("both notifications", 10, { "has ${notes.activeNotifications.map { it.notification.channelId }}, pulse $pulse" }) {
            notes.activeNotifications.map { it.notification.channelId }.containsAll(listOf("news", "talk"))
        }
        val news = notes.activeNotifications.first { it.notification.channelId == "news" }.notification
        Log.i("SocialOnPhone", "news: ${news.extras.getCharSequence("android.title")} / ${news.extras.getCharSequence("android.text")}")
        notes.cancelAll()
        // Told once is told.
        PulseJob.show(context, pulse, prefs)
        Thread.sleep(500)
        assertTrue(notes.activeNotifications.none { it.notification.channelId == "news" || it.notification.channelId == "talk" })
    }

    private fun shot(n: Int) {
        phone.waitForIdle(3_000)
        Thread.sleep(1_500)
        phone.takeScreenshot(File(context.getExternalFilesDir(null), "phone-$n.png"))
    }
    private fun see(what: String, seconds: Int = 30): Boolean {
        val end = System.currentTimeMillis() + seconds * 1000
        while (System.currentTimeMillis() < end) {
            if (phone.wait(Until.hasObject(By.text(Pattern.compile(".*$what.*", Pattern.DOTALL))), 1_500) == true) return true
            phone.findObject(By.text("Wait"))?.click()
        }
        throw AssertionError("No “$what”: ${phone.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }}")
    }
    private fun tap(what: String) {
        see(what)
        phone.findObject(By.text(Pattern.compile(".*$what.*", Pattern.DOTALL))).click()
    }
    private fun press(what: String, seconds: Int = 30) {
        val on = phone.wait(Until.findObject(By.desc(what).enabled(true)), seconds * 1000L)
            ?: throw AssertionError("No button “$what”: ${phone.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { it.text }}")
        on.click()
    }
    private fun launch() = context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))

    /** The whole way: someone's page, call to battle, a beat, the studio, a take, the export, and it's their turn. */
    @Test
    fun fromTheirPageToABattle() {
        val s = join("phone_six")
        main { s.postBeat(NewBeat(wav(8, "mine.wav"), "Battle Beat", bpm = 93.0)) }
        wait("the beat", 90, { "step ${s.posting?.step} said ${s.message}" }) { s.posting == null }
        main { s.select(org.paw.app.social.Tab.Discover); s.open(Route.ProfilePage("kaylo")) }
        launch()
        see("Kay Lo")
        press("More")
        tap("Call to battle")
        see("Pick a beat")
        shot(5)
        tap("Pick a beat")
        tap("Yours")
        see("Battle Beat")
        tap("Use it")
        // In the studio, with the beat in place and the tempo read from its name.
        see("Ad-libs", 60)
        phone.wait(Until.hasObject(By.desc("Export").enabled(true)), 60_000)
        press("Record")
        // Before the first take ever, it asks about a quiet phone. Recording works without a yes.
        phone.wait(Until.findObject(By.text("Not now, just record")), 15_000)?.click()
        assertTrue("It records", phone.wait(Until.hasObject(By.desc("Stop recording")), 30_000) == true)
        Thread.sleep(2_500)
        press("Stop recording")
        phone.wait(Until.hasObject(By.desc("Record")), 30_000)
        shot(6)
        press("Export")
        tap("WAV, 16-bit")
        see("Your mix is ready", 60)
        shot(7)
        tap("Send it")
        see("Call out @kaylo")
        shot(8)
        phone.findObject(By.text("Call out @kaylo")).click()
        wait("the battle", 90, { "step ${s.posting?.step} said ${s.message} at ${s.stack}" }) { s.stack.lastOrNull() is Route.BattlePage }
        shot(9)
        val b = runBlocking { s.api.battle((s.stack.last() as Route.BattlePage).id) }
        assertEquals("open", b.status)
        assertEquals("kaylo", b.calledOut?.handle)
        assertEquals("Battle Beat", b.by?.beat?.title)
        assertTrue("As long as the beat: ${b.by?.durationMs}", b.by!!.durationMs in 7_500L..25_000L)
        val theirs = runBlocking { session(args.getString("kaylo")).api.get("/v1/pulse?detail=1") }
        assertTrue("$theirs", theirs.toString().contains("phone_six"))
    }

    @Test
    fun radioLivesInTheArtistFeedAndIsTheListenersHome() {
        val artist = join("phone_nav_artist")
        assertEquals(Tab.Feed, artist.tab)
        assertEquals(listOf(Tab.Feed, Tab.Studio, Tab.Discover, Tab.Me), Tab.forArtists)
        launch()
        see("Judge now")
        assertTrue(phone.wait(Until.hasObject(By.text("Radio")), 10_000))
        phone.findObject(By.text("Radio")).click()
        wait("artist Radio") { artist.tab == Tab.Radio }
        assertTrue(phone.wait(Until.hasObject(By.desc("Your listening")), 10_000))
        phone.findObject(By.text("Recent")).click()
        wait("Recent in Feed") { artist.tab == Tab.Feed && artist.feedSection == 1 }

        val listener = join("phone_nav_listener", hereFor = "listen")
        assertEquals(Tab.Radio, listener.tab)
        assertEquals(listOf(Tab.Radio, Tab.Feed, Tab.Discover, Tab.Me), Tab.forListeners)
        launch()
        assertTrue(phone.wait(Until.hasObject(By.desc("Your listening")), 10_000))
        assertTrue(!phone.hasObject(By.desc("Studio")))
        press("Feed")
        wait("listener Feed") { listener.tab == Tab.Feed }
        press("Radio")
        wait("listener Radio") { listener.tab == Tab.Radio }

        // A returning listener whose local role is not yet known lands on
        // Radio when the account comes back, without losing their session.
        val returning = session(listener.token)
        main { returning.refreshMe().join() }
        assertEquals(Tab.Radio, returning.tab)
    }

    @Test
    fun theAppShowsTheTown() {
        val s = session(args.getString("token"))
        main { s.tab = org.paw.app.social.Tab.Feed }
        launch()
        see("Judge now")
        // Pulse puts the reaction names in a focusable picker rather than on
        // the card. Its buttons expose their names as content descriptions.
        press("React")
        assertTrue("GOAT is available in the reaction picker",
            phone.wait(Until.hasObject(By.desc("GOAT").enabled(true)), 30_000) == true)
        shot(1)
        phone.pressBack()
        assertTrue("The reaction picker closed", phone.wait(Until.gone(By.desc("GOAT")), 10_000) == true)
        tap("Discover")
        see("Featured artists")
        shot(2)
        // A shared song's page opens the app on that song.
        val id = args.getString("song")!!
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("deivox://track/$id")).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        see("Wrote this one on the back porch")
        assertEquals(Route.TrackPage(id), s.stack.last())
        shot(3)
        phone.pressBack()
        see("Featured artists")
        main { s.open(Route.BattlePage(args.getString("called")!!)) }
        tap("Answer it")
        // Recording an answer: the studio opens a new song that knows what it's for.
        tap("Acapella")
        see("Ad-libs", 60)
        val made = org.paw.app.model.ProjectStore(context).list().map { File(it.dir, "deivox.json") }.filter { it.exists() }
        assertTrue("A song remembers the battle: ${made.map { it.readText() }}", made.any { it.readText().contains(args.getString("called")!!) })
        shot(4)
    }
}
