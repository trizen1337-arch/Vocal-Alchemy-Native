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
    fun signsEachCallAndParsesTracks() = runBlocking {
        route("/v1/feed/hot") {
            """{"tracks":[{"id":"t_1","title":"South Wicked","durationMs":181000,"artist":{"handle":"sots","displayName":"SotS"},
               "likes":2,"plays":9,"comments":1,"audio":"/v1/media/t_1/audio","preview":null,"slot":"boost","youLiked":true}]}"""
        }
        val t = api.feed("hot").single()
        assertEquals("South Wicked", t.title)
        assertEquals("sots", t.artist.handle)
        assertTrue(t.boosted)
        assertNull(t.preview)
        assertTrue(seen.single().contains("auth=Bearer tok123"))
    }

    @Test
    fun refusalsCarryTheServerCodeAndWords() = runBlocking {
        route("/v1/tracks/t_1/push", status = 409) { """{"error":"push_used","message":"Your free push for this week is used"}""" }
        val e = runCatching { api.push("t_1") }.exceptionOrNull() as ApiException
        assertEquals(409, e.status)
        assertEquals("push_used", e.code)
        assertEquals("Your free push for this week is used", e.message)
    }

    @Test
    fun judgingStaysBlindUntilTheReveal() = runBlocking {
        route("/v1/judge/next") { """{"assignment":{"id":"a_1","durationMs":120000,"needMs":72000,"heardMs":0,"audio":"/v1/judge/a_1/audio","skipsLeft":3}}""" }
        route("/v1/judge/a_1/rate") { b ->
            val sent = JSONObject(b)
            assertEquals(8, sent.getInt("score"))
            assertTrue(sent.isNull("comment"))
            """{"revealed":{"trackId":"t_9","title":"Secret","artist":{"handle":"artist","displayName":"A"}},"creditsEarned":1,"credits":4,"capReached":false}"""
        }
        val a = api.judgeNext()!!
        assertEquals(72_000L, a.needMs)
        assertEquals(3, a.skipsLeft)
        val r = api.judgeRate(a.id, 8, "")
        assertEquals("Secret", r.title)
        assertEquals("artist", r.artist.handle)
        assertEquals(4, r.credits)
    }

    @Test
    fun uploadsSendTheFileAsOgg() = runBlocking {
        route("/v1/tracks/t_1/audio") { """{"ok":true}""" }
        val f = File.createTempFile("song", ".opus").apply { writeBytes(ByteArray(100) { it.toByte() }) }
        api.uploadAudio("t_1", f)
        assertTrue(seen.single().startsWith("PUT /v1/tracks/t_1/audio auth=Bearer tok123 type=audio/ogg"))
    }

    @Test
    fun noServerMeansNoCall() = runBlocking {
        val off = SocialApi({ "" }, { null })
        val e = runCatching { off.me() }.exceptionOrNull() as ApiException
        assertEquals("no_server", e.code)
    }

    @Test
    fun signedOutSendsNoToken() = runBlocking {
        token = null
        route("/v1/signup", status = 201) { """{"token":"new","recoveryCode":"rc","user":{"id":"u_1","handle":"sots"}}""" }
        val r = api.signup("sots", "", "CODE1234", true)
        assertEquals("new", r.getString("token"))
        val sent = seen.single()
        assertTrue(sent.contains("auth=null"))
        val body = JSONObject(sent.substringAfter("body="))
        assertTrue(body.getBoolean("ageOk"))
        assertEquals("CODE1234", body.getString("inviteCode"))
        assertTrue(body.isNull("displayName"))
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
    fun resamplerIsContinuousAcrossBlocks() {
        val r = OpusExport.Resampler(44_100, 48_000)
        val out = mutableListOf<Float>()
        val whole = FloatArray(44_100 * 2) { i -> (i / 2) / 44_100f }
        // Odd block sizes, so frame boundaries fall everywhere.
        var at = 0
        for (n in generateSequence(1) { (it * 7) % 1013 + 1 }) {
            if (at >= 44_100) break
            val m = minOf(n, 44_100 - at)
            r.process(whole.copyOfRange(at * 2, (at + m) * 2), m, 2) { l, _ -> out += l }
            at += m
        }
        assertTrue(abs(out.size - 48_000) <= 2)
        // A ramp in is a ramp out: every step the same size.
        val steps = out.zipWithNext { a, b -> b - a }
        assertFalse(steps.any { abs(it - 1f / 48_000) > 1e-5f })
    }
}
