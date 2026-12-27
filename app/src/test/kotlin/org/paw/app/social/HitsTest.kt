package org.paw.app.social

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a song hits. web/test/same.test.js holds the website to the same. */
class HitsTest {
    private fun pcm(seconds: Double, sound: (Int) -> Double): File = File.createTempFile("hits", ".pcm").apply {
        deleteOnExit()
        val n = (seconds * 48_000).toInt()
        val b = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) { val v = (sound(i).coerceIn(-1.0, 1.0) * 32767).roundToInt().toShort(); b.putShort(v); b.putShort(v) }
        writeBytes(b.array())
    }

    @Test fun itMovesOnTheKicksAndNotOnTheVoice() {
        val beat = 60.0 / 90
        val kicks = (0 until 4).flatMap { bar -> listOf(0.0, 1.75, 2.5).map { (bar * 4 + it) * beat } }
        val f = pcm(16 * beat) { i ->
            val t = i / 48_000.0
            val on = kicks.lastOrNull { it <= t }
            val kick = if (on != null && t - on < 0.25) 0.7 * sin(2 * PI * (50 * (t - on) + 4 * (1 - exp(-(t - on) * 40)))) * exp(-(t - on) * 14) else 0.0
            kick + 0.05 * sin(2 * PI * 220 * t) + if (sin(2 * PI * 1.7 * t) > 0) 0.12 * sin(2 * PI * 330 * t) else 0.0
        }
        val hits = Hits.read(Hits.of(f))
        for (k in kicks) assertTrue("the kick at $k is missing: $hits", hits.any { abs(it.ms - k * 1000) <= 30 && it.hard > 0.4f })
        assertTrue("${hits.size} hits for ${kicks.size} kicks", hits.size <= kicks.size + 1)
    }

    @Test fun silenceHasNoneAndAnythingWrittenIsReadAgain() {
        assertEquals("", Hits.of(pcm(2.0) { 0.0 }))
        val far = listOf(Hit(120, 0.5f), Hit(90_000, 1f))
        val back = Hits.read(Hits.write(far))
        assertEquals(far.map { it.ms }, back.map { it.ms })
        assertEquals(0.5f, back[0].hard, 0.02f)
        assertEquals(6000, Hits.write(List(5000) { Hit(it * 300, 1f) }).length)
        assertEquals("What isn't one is left alone", emptyList<Hit>(), Hits.read("<b>"))
    }

    @Test fun itLeansOnAHitAndSettles() {
        assertEquals(0f to 1, Hits.swayAt(emptyList(), 500f))
        val one = listOf(Hit(1000, 1f))
        assertEquals(0f, Hits.swayAt(one, 900f).first, 0f)
        assertTrue(Hits.swayAt(one, 1040f).first > 0.7f)
        assertTrue(Hits.swayAt(one, 1600f).first < 0.05f)
    }
}
