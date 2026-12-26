package org.paw.app.social

import org.junit.Assert.assertEquals
import org.junit.Test

class HaloTest {
    /** The same numbers as the website's halo() in look.js, so a member's wave is the same in both. */
    @Test
    fun theWaveIsTheWebsitesToo() {
        for ((handle, want) in listOf("sots" to listOf(0.39978944015436163, 0.44109713621147906, 0.9112564336230166, 0.12), "Big_Lenox" to listOf(0.5854172756012689, 0.6472181085265183, 0.9458049647288866, 0.7904164859525625))) {
            halo(handle).filterIndexed { i, _ -> i % 15 == 0 }.zip(want) { is_, should -> assertEquals(handle, should, is_, 1e-9) }
        }
    }
}
