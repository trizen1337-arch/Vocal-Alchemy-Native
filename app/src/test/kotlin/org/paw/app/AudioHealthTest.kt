package org.paw.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioHealthTest {
    @Test fun dropoutSummaryDistinguishesMissingFromMeasuredInput() {
        assertEquals("Input dropouts not counted", AudioHealth().dropoutSummary)
        assertEquals("Input dropouts not counted · 3 other dropouts since connected", AudioHealth(dropouts = 3).dropoutSummary)
        assertEquals("0 since connected", AudioHealth(inputDropoutsCounted = true).dropoutSummary)
    }
}
