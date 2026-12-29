package org.paw.app.social

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A picture the team takes down goes from the phone as well; without a connection nothing goes. */
class PictureFilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var server: HttpServer
    private val asked = mutableListOf<String>()
    private var status = 200
    private var time = 1_700_000_000_000L
    private val picture = ByteArray(5_000) { it.toByte() }
    private lateinit var files: PictureFiles

    @Before
    fun up() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val had = ex.requestHeaders.getFirst("If-None-Match")
            asked += "${ex.requestURI} ${had ?: "-"} ${ex.requestHeaders.getFirst("Authorization") ?: "-"}"
            val say = if (status == 200 && had != null) 304 else status
            ex.sendResponseHeaders(say, if (say == 200) picture.size.toLong() else -1)
            if (say == 200) ex.responseBody.use { it.write(picture) } else ex.close()
        }
        server.start()
        val port = server.address.port
        files = PictureFiles(tmp.newFolder("pictures"), { "http://127.0.0.1:$port$it" }, { mapOf("Authorization" to "Bearer me") }, askAfterMs = 1_000, now = { time })
    }

    @After fun down() = server.stop(0)

    @Test
    fun isFetchedOnceAndAskedAboutAgainAfterAWhile() {
        assertNull(files.kept("/i/abc"))
        assertArrayEquals(picture, files.fetch("/i/abc")!!.readBytes())
        assertFalse(files.stale("/i/abc"))
        time += 1_000
        assertTrue(files.stale("/i/abc"))
        assertArrayEquals(picture, files.fetch("/i/abc")!!.readBytes())
        assertFalse("asked just now", files.stale("/i/abc"))
        assertEquals(listOf("/i/abc - -", "/i/abc \"abc\" -"), asked)
    }

    @Test
    fun whatWasTakenDownGoesFromThePhone() {
        files.fetch("/i/abc")
        status = 404
        assertNull(files.fetch("/i/abc"))
        assertNull(files.kept("/i/abc"))
    }

    @Test
    fun aServerInTroubleOrNoConnectionTakesNothingAway() {
        files.fetch("/i/abc")
        status = 500
        assertNotNull(files.fetch("/i/abc"))
        server.stop(0)
        assertThrowsIo { files.fetch("/i/abc") }
        assertArrayEquals(picture, files.kept("/i/abc")!!.readBytes())
    }

    @Test
    fun whatOnlyTheTeamSeesIsKeptNowhere() {
        assertArrayEquals(picture, files.look("/v1/team/user/u_1/picture/avatar") { it.readBytes() })
        assertNull(files.kept("/v1/team/user/u_1/picture/avatar"))
        assertEquals(0, tmp.root.walk().count { it.isFile })
        assertEquals("/v1/team/user/u_1/picture/avatar - Bearer me", asked.single())
    }

    private fun assertThrowsIo(what: () -> Unit) {
        try { what() } catch (e: IOException) { return }
        throw AssertionError("It should have said that there is no connection")
    }
}
