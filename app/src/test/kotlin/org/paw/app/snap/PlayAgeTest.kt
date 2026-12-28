package org.paw.app.snap

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.*
import org.junit.Test
import org.paw.app.social.AgeConfirmation
import org.paw.app.social.PlayAge

class PlayAgeTest : SnapshotBase() {
    @Test fun existingAccountStillNeedsConfirmation() {
        app.getSharedPreferences("play_eligibility", 0).edit().clear().commit()
        val accounts = app.getSharedPreferences(org.paw.app.social.SocialSession.FILE, 0)
        accounts.edit().putString(org.paw.app.social.SocialSession.KEY_TOKEN, "test-session").commit()
        assertFalse(PlayAge.allowed(app, play = true))
        assertTrue(PlayAge.allowed(app, play = false))
        var left = false
        content { AgeConfirmation({ PlayAge.confirm(app) }, { left = true }) }
        compose.onNodeWithText("Exit Deivox").performClick()
        assertTrue(left)
        assertFalse(PlayAge.allowed(app, play = true))
        compose.onNodeWithText("I'm 18 or older").performClick()
        assertTrue(PlayAge.allowed(app, play = true))
    }
}
