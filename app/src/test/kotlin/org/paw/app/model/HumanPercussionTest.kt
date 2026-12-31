package org.paw.app.model

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HumanPercussionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val kits = KitStore(context)
    @Test fun kitHasSixteenMatchingPcmFiles() {
        for (id in listOf(HUMAN_BODY_KIT, BEATBOX_KIT)) {
            val kit = requireNotNull(kits.kit(id))
            assertEquals(16, kit.sounds.size)
            assertEquals(16, kit.frames.size)
            for (i in 0 until 16) {
                val asset = kit.take(i).removePrefix(KIT_PREFIX)
                val b = context.assets.open("kits/$asset").use { it.readBytes() }
                val h = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                assertEquals("RIFF", b.copyOfRange(0, 4).decodeToString())
                assertEquals("WAVE", b.copyOfRange(8, 12).decodeToString())
                assertEquals(1, h.getShort(20).toInt())
                assertEquals(1, h.getShort(22).toInt())
                assertEquals(48000, h.getInt(24))
                assertEquals(16, h.getShort(34).toInt())
                assertEquals(kit.frames[i] * 2, h.getInt(40).toLong())
                assertEquals(b.size, 44 + h.getInt(40))
            }
        }
    }
    @Test fun explicitPaletteRoundTripsAndHasKnownOrigin() {
        val plain = BeatRecipe(BeatStyle.BoomBap, 313, engine = 2)
        val human = plain.copy(drumKit = HUMAN_BODY_KIT)
        assertFalse(plain.toText().contains(";kit="))
        assertEquals(human, beatRecipeOf(human.toText()))
        assertNull(beatRecipeOf(human.toText().replace(HUMAN_BODY_KIT, "unknown")))
        assertNull(beatRecipeOf(human.toText().replace("deivox-beat 2", "deivox-beat 1")))
        val made = makeBeat(human, kits::kit)
        assertTrue(made.song.tracks.first().samples.all { it.take.startsWith("kit/$HUMAN_BODY_KIT/") })
        assertTrue(BeatEngine.origins(made).any { it.sound == HUMAN_BODY_KIT && it.licence == "CC0 1.0" })
        val vocal = plain.copy(drumKit = BEATBOX_KIT)
        assertEquals(vocal, beatRecipeOf(vocal.toText()))
        val vocalBeat = makeBeat(vocal, kits::kit)
        assertTrue(vocalBeat.song.tracks.first().samples.all { it.take.startsWith("kit/$BEATBOX_KIT/") })
        assertTrue(BeatEngine.origins(vocalBeat).any { it.sound == BEATBOX_KIT && it.licence == "CC BY 4.0" })
        val standard = makeBeat(plain, kits::kit)
        assertEquals(standard.song.tempoBpm, made.song.tempoBpm)
    }
}
