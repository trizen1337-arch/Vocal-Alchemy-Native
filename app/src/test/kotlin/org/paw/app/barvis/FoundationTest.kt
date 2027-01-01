package org.paw.app.barvis

import org.junit.Assert.*
import org.junit.Test

class FoundationTest {
    @Test fun pluginsFollowTheHostAndNeverLaunch() {
        var windows = false
        val b = Barvis { windows }
        for (enabled in listOf(false, true, false)) {
            windows = enabled
            for (where in Where.entries) {
                val r = b.reply("can I use vst3", where)
                assertEquals("cant:Plugins", r.took)
                assertEquals(enabled, "Keys → VST3" in r.text)
                assertTrue(r.go.isEmpty() && r.buttons.isEmpty())
            }
        }
    }
}
