package org.paw.app.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PublicSongLinkTest {
    @Test fun publishesWebsiteLinksFromNewAndOldServers() {
        assertEquals("https://music.example/s/t_123", publicSongLink("t_123", "https://music.example/s/t_123", "/s/t_123"))
        assertEquals("https://deivox.risingsunresell.workers.dev/s/t_123", publicSongLink("t_123", null, "/s/t_123"))
        assertEquals("https://deivox.risingsunresell.workers.dev/s/t_123", publicSongLink("t_123", "deivox://track/t_123", "/s/t_123"))
    }

    @Test fun doesNotConstructLinksForPrivateOrMismatchedSongs() {
        assertNull(publicSongLink("t_123", null, null))
        assertNull(publicSongLink("t_123", "https://music.example/s/t_other", null))
        assertNull(publicSongLink("../settings", null, "/s/../settings"))
    }
}
