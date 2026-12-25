package org.paw.app.social

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.paw.app.Fault
import org.paw.app.Faults
import org.paw.app.Tombstone
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder

/** Noticing that the app went down, and getting a report of it to the server, now or later. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProblemsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var server: HttpServer
    private val got = mutableListOf<JSONObject>()
    private var status = 201
    private var newest = "null"
    private var asked = 0

    @Before
    fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/problems") { ex ->
            val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            if (status < 300) got += JSONObject(body)
            val out = "{}".toByteArray()
            ex.sendResponseHeaders(status, out.size.toLong())
            ex.responseBody.use { it.write(out) }
        }
        server.createContext("/v1/app") { ex ->
            asked++
            val out = """{"newest":$newest}""".toByteArray()
            ex.sendResponseHeaders(200, out.size.toLong())
            ex.responseBody.use { it.write(out) }
        }
        server.start()
    }

    @After
    fun down() = server.stop(0)

    private fun problems(port: Int = server.address.port) = Problems(context, SocialApi({ "http://127.0.0.1:$port" }, { null }))
    private fun waiting() = File(context.filesDir, "problems").listFiles()?.size ?: 0

    @Test
    fun aReportArrives() = runBlocking {
        val p = problems()
        val f = Fault(1_798_000_000_000, Fault.Kind.App, "In main\njava.lang.IllegalStateException: no")
        assertTrue(p.send("  Tapped record  ", f, p.details(f, "In: mic")))
        val r = got.single()
        assertEquals("crash", r.getString("kind"))
        assertEquals("Tapped record", r.getString("what"))
        assertTrue(r.getString("details").contains("IllegalStateException") && r.getString("details").endsWith("In: mic"))
        assertTrue(r.getString("id").matches(Regex("p_[a-z0-9]{12,40}")))
        assertTrue(r.getString("phone").contains("Android"))
        assertEquals(0, waiting())
    }

    @Test
    fun withoutAConnectionItIsKeptAndGoesLater() = runBlocking {
        val closed = java.net.ServerSocket(0).use { it.localPort }
        assertFalse(problems(closed).send("No sound", null, ""))
        assertFalse(problems(closed).send("Still no sound", null, ""))
        assertEquals(2, waiting())
        // A server that is too busy, or doesn't know reports yet, is asked again another time.
        for (s in listOf(429, 500, 404)) { status = s; problems().sendAll(); assertEquals(2, waiting()) }
        status = 201
        problems().sendAll()
        assertEquals(listOf("No sound", "Still no sound"), got.map { it.getString("what") }.sorted())
        assertEquals(0, waiting())
        problems().sendAll()
        assertEquals(2, got.size)
    }

    @Test
    fun whatTheServerWillNeverTakeIsDropped() = runBlocking {
        status = 400
        problems().send("x", null, "")
        assertEquals(0, waiting())
        File(context.filesDir, "problems/p_half.json").apply { parentFile!!.mkdirs(); writeText("{\"id\":") }
        problems().sendAll()
        assertEquals(0, waiting())
    }

    @Test
    fun itAsksOnceAboutTheLastTimeItWentWrong() {
        val am = shadowOf(context.getSystemService(ActivityManager::class.java))
        fun end(reason: Int, at: Long, why: String) = am.addApplicationExitInfo(
            ApplicationExitInfoBuilder.newBuilder().setProcessName(context.packageName).setReason(reason).setTimestamp(at).setDescription(why).build(),
        )
        val now = System.currentTimeMillis()
        end(ApplicationExitInfo.REASON_CRASH, now - 60_000, "from the version before")
        assertNull("The first look only starts the count", Faults.last(context))
        end(ApplicationExitInfo.REASON_USER_REQUESTED, now + 4_000, "swiped away")
        assertNull(Faults.last(context))
        end(ApplicationExitInfo.REASON_CRASH, now + 5_000, "crash")
        val f = Faults.last(context)
        assertEquals(Fault.Kind.App, f?.kind)
        assertEquals("crash", f?.details)
        assertNotNull("Until it is answered", Faults.last(context))
        context.getSharedPreferences("faults", Context.MODE_PRIVATE).edit().putLong("seen", now + 6_000).commit()
        assertNull(Faults.last(context))
    }

    @Test
    fun anExceptionIsToldWithItsCauseAndWithoutSongNames() {
        val e = IllegalStateException("Can't save", java.io.IOException("/storage/emulated/0/Documents/VocalAlchemyPreview/My Secret Song (2)/project.json: open failed: ENOENT"))
        val said = Faults.clean(Faults.say("main", e))
        assertTrue(said, said.startsWith("In main\njava.lang.IllegalStateException: Can't save\n  org.paw.app.social.ProblemsTest"))
        assertTrue(said, said.contains("Caused by java.io.IOException: (a file): open failed: ENOENT"))
        assertFalse(said, said.contains("Secret"))
        assertEquals(Faults.MOST, Faults.clean("x".repeat(50_000)).length)
    }

    @Test
    fun aFrozenAppIsToldByItsMainThread() {
        val said = Faults.frozen(
            "Subject: Input dispatching timed out\n\n----- pid 1 -----\nCmd line: x\n\n\"Signal Catcher\" daemon\n  at a.b(C.java:1)\n\n\"main\" prio=5 tid=1 Blocked\n  | group=\"main\"\n  at org.paw.app.SongController.save(SongController.kt:10)\n  - waiting to lock <0x1>\n  native: #00 pc 1 /system/lib64/libc.so\n\n\"other\" prio=5\n  at d.e(F.java:2)\n",
        )
        assertEquals("Subject: Input dispatching timed out\n  at org.paw.app.SongController.save(SongController.kt:10)\n  - waiting to lock <0x1>\n  native: #00 pc 1 /system/lib64/libc.so", said)
    }

    // A crash in C++, written the way Android's tombstone.proto lays it out.
    private class Proto {
        val out = ByteArrayOutputStream()
        private fun varint(v: Long) { var x = v; while (x and 127L.inv() != 0L) { out.write((x and 127 or 128).toInt()); x = x ushr 7 }; out.write(x.toInt()) }
        fun num(field: Int, v: Long) = apply { varint((field shl 3).toLong()); varint(v) }
        fun fixed(field: Int) = apply { varint((field shl 3 or 1).toLong()); repeat(8) { out.write(7) } }
        fun bytes(field: Int, b: ByteArray) = apply { varint((field shl 3 or 2).toLong()); varint(b.size.toLong()); out.write(b) }
        fun text(field: Int, s: String) = bytes(field, s.toByteArray())
        fun sub(field: Int, p: Proto) = bytes(field, p.out.toByteArray())
    }

    @Test
    fun aCrashInTheEngineIsToldByTheThreadThatCausedIt() {
        fun frame(pc: Long, function: String, file: String, build: String) = Proto().num(1, pc).num(2, -1L).num(3, 9).text(4, function).num(5, 120).text(6, file).text(8, build)
        val other = Proto().num(1, 11).text(2, "main").sub(4, frame(1, "epoll_wait", "/apex/libc.so", "aa"))
        val audio = Proto().num(1, 12).text(2, "AudioTrack").sub(3, Proto().text(1, "x0").num(2, 5))
            .sub(4, frame(0x1a2b4, "AudioEngine::render(float*, int)", "/data/app/~~x==/com.x-y==/lib/arm64/libpaw-engine.so", "0f3c"))
            .sub(4, frame(0x99, "", "/apex/libaudioclient.so", "bb"))
        val stone = Proto().num(1, 1).text(2, "samsung/x").num(5, 11).num(6, 12).fixed(99)
            .sub(10, Proto().num(1, 11).text(2, "SIGSEGV").num(3, 1).text(4, "SEGV_MAPERR"))
            .text(14, "").sub(16, Proto().num(1, 11).sub(2, other)).sub(16, Proto().num(1, 12).sub(2, audio)).text(18, "log lines")
        val said = Tombstone.read(stone.out.toByteArray())
        assertEquals("SIGSEGV SEGV_MAPERR in AudioTrack\n  libpaw-engine.so 1a2b4 AudioEngine::render(float*, int)+120 (build 0f3c)\n  libaudioclient.so 99\n", said)
        // Cut off or not a record at all: nothing, and no crash about the crash.
        val whole = stone.out.toByteArray()
        for (n in whole.indices) Tombstone.read(whole.copyOf(n))
        assertNull(Tombstone.read(ByteArray(0)))
        Tombstone.read(ByteArray(400) { (it * 31).toByte() })
    }

    @Test
    fun aNewerVersionIsNoticedAndAskedForTwiceADayAtMost() = runBlocking {
        val prefs = context.getSharedPreferences("newer-${System.nanoTime()}", Context.MODE_PRIVATE)
        fun session() = SocialSession(context, MainScope(), prefs, "http://127.0.0.1:${server.address.port}")
        val mine = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        val s = session()
        s.lookForNewer()
        assertNull(s.newer)
        newest = """{"code":${mine + 1},"name":"0.1.0-alpha.99","notes":"Louder","url":"https://example.com/99"}"""
        s.lookForNewer()
        assertEquals("Asked a moment ago", 1, asked)
        s.lookForNewer(now = true)
        assertEquals("0.1.0-alpha.99", s.newer?.name)
        assertEquals("Remembered without asking", mine + 1, session().newer?.code)
        for (other in listOf("""{"code":$mine,"name":"this","url":"https://example.com"}""", """{"code":${mine + 5},"name":"bad","url":"http://example.com"}""", """{"code":${mine + 5},"name":"bad","url":"intent://x"}""")) {
            newest = other
            s.lookForNewer(now = true)
            assertNull(other, s.newer)
        }
    }
}
