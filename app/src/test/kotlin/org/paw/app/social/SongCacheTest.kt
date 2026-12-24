package org.paw.app.social

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A song plays from what is here so far, picks up after a lost connection, and is fetched once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SongCacheTest {
    private val song = ByteArray(200_000) { (it * 31 + it / 251).toByte() }
    private val asked = mutableListOf<String>()
    private lateinit var server: HttpServer
    private val cache = SongCache(RuntimeEnvironment.getApplication())

    @Before
    fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.start()
    }

    @After
    fun down() { server.stop(0) }

    private fun serve(reply: (HttpExchange, Int) -> Unit) = server.createContext("/v1/media/t_1/audio") { ex ->
        val n = synchronized(asked) { asked += "${ex.requestHeaders.getFirst("Authorization")} ${ex.requestHeaders.getFirst("Range")}"; asked.size }
        reply(ex, n)
    }
    private fun open() = cache.open("http://127.0.0.1:${server.address.port}/v1/media/t_1/audio", mapOf("Authorization" to "Bearer me"))

    @Test
    fun playsWhatIsHereAndWaitsForTheRest() {
        val rest = CountDownLatch(1)
        serve { ex, _ ->
            ex.sendResponseHeaders(200, song.size.toLong())
            ex.responseBody.use { it.write(song, 0, 50_000); it.flush(); rest.await(10, TimeUnit.SECONDS); it.write(song, 50_000, 150_000) }
        }
        val s = open()
        val stream = s.stream()
        assertEquals("Unknown, so the player starts right away", -1L, stream.size)
        val b = ByteArray(1000)
        assertEquals(1000, stream.readAt(20_000, b, 0, 1000))
        assertArrayEquals(song.copyOfRange(20_000, 21_000), b)
        assertNull(s.whole)

        // Ahead of the download it waits, and gets all it asked for.
        val got = ByteArray(4000)
        var n = 0
        val ahead = thread { n = stream.readAt(120_000, got, 0, 4000) }
        ahead.join(300)
        assertTrue("Still waiting", ahead.isAlive)
        rest.countDown()
        ahead.join(5_000)
        assertEquals(4000, n)
        assertArrayEquals(song.copyOfRange(120_000, 124_000), got)

        assertEquals("Only the end is short", 500, stream.readAt(199_500, got, 0, 4000))
        assertEquals(-1, stream.readAt(1_300_000_000, got, 0, 4000))
        assertArrayEquals(song, runBlocking { s.rest() }!!.readBytes())
        assertFalse(s.broken)
        // What was open while it came in goes on to the end.
        assertEquals(1000, stream.readAt(0, b, 0, 1000))
        stream.close()
        assertEquals(-1, stream.readAt(0, b, 0, 1000))

        // Again, without asking the server.
        assertArrayEquals(song, open().whole!!.readBytes())
        assertEquals(listOf("Bearer me null"), asked)
    }

    @Test
    fun picksUpAfterALostConnection() {
        serve { ex, n ->
            val from = ex.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            ex.sendResponseHeaders(if (from > 0) 206 else 200, (song.size - from).toLong())
            if (n < 3) { ex.responseBody.write(song, from, 60_000); ex.responseBody.flush(); ex.close() } else ex.responseBody.use { it.write(song, from, song.size - from) }
        }
        val s = open()
        assertArrayEquals(song, runBlocking { s.rest() }!!.readBytes())
        assertEquals(3, asked.size)
        assertEquals("Bearer me null", asked[0])
        assertTrue("$asked", asked[1].startsWith("Bearer me bytes=") && asked[2].startsWith("Bearer me bytes="))
    }

    @Test
    fun aNoStands() {
        serve { ex, _ -> ex.sendResponseHeaders(404, -1); ex.close() }
        val s = open()
        val stream = s.stream()
        assertEquals("Whoever waits is told", -1, stream.readAt(0, ByteArray(10), 0, 10))
        assertNull(runBlocking { s.rest() })
        assertTrue(s.broken)
        assertEquals(1, asked.size)
    }

    @Test
    fun closingLetsGoOfWhoeverWaits() {
        val never = CountDownLatch(1)
        serve { ex, _ -> ex.sendResponseHeaders(200, song.size.toLong()); never.await(10, TimeUnit.SECONDS); ex.close() }
        val s = open()
        val stream = s.stream()
        var n = 0
        val waiting = thread { n = stream.readAt(0, ByteArray(10), 0, 10) }
        waiting.join(200)
        assertTrue(waiting.isAlive)
        stream.close()
        waiting.join(500)
        assertEquals(-1, n)
        s.drop()
        never.countDown()
    }
}
