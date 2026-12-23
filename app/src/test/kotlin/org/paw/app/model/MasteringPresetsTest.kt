package org.paw.app.model

import org.junit.Assert.*
import org.junit.Test

class MasteringPresetsTest {
    @Test fun allProfilesHaveDistinctStrengthsAndAnExplicitFinalLimiter() {
        val profiles = MasteringPreset.entries.flatMap { p ->
            MasteringStrength.entries.map { s -> p.effects(s) }
        }
        assertEquals(15, profiles.distinct().size)
        profiles.forEach { chain ->
            assertEquals("builtin:paw_eq3", chain.first().pluginId)
            assertEquals("builtin:paw_limiter", chain.last().pluginId)
            assertEquals(-1.5f, chain.last().values[1])
            assertEquals(1f, chain.last().mix)
            assertTrue(chain.all { e -> e.values.all { it.isFinite() } && e.mix in 0f..1f && !e.bypass })
            assertEquals(chain.size, chain.map { it.pluginId }.distinct().size)
        }
    }
}
