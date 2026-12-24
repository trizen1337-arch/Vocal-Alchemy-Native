package org.paw.app.snap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.MainScope
import org.junit.Test
import org.paw.app.model.ProjectStore
import org.paw.app.social.Person
import org.paw.app.social.SocialSession
import org.paw.app.social.SocialShell
import org.paw.app.social.Tab
import org.paw.app.social.Track
import org.paw.app.social.TrackCard
import org.paw.app.ui.ProjectListScreen

// The social frame: the tab bar around the song list, joining, and songs in a feed.

class SocialSnapshots : SnapshotBase() {

    private fun session(tab: Tab): SocialSession {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences(SocialSession.FILE, android.content.Context.MODE_PRIVATE).edit().clear().commit()
        return SocialSession(ctx, MainScope()).also { it.tab = tab }
    }

    @Test
    fun frame_studio_tab() {
        val s = session(Tab.Studio)
        content {
            SocialShell(s, mixdowns = { emptyList() }) {
                ProjectListScreen(
                    entries = listOf(
                        ProjectStore.Entry("South Wicked", File("/x/South Wicked"), 1786043160000L),
                        ProjectStore.Entry("Verse ideas", File("/x/Verse ideas"), 1785743160000L),
                    ),
                    onOpen = {}, onCreate = {}, onRename = { _, _ -> true }, onDelete = { _, _ -> }, onOpenSettings = {},
                )
            }
        }
        snap("social-frame-studio")
    }

    @Test
    fun frame_join() {
        val s = session(Tab.Feed)
        content { SocialShell(s, mixdowns = { emptyList() }) {} }
        snap("social-join")
    }

    @Test
    fun feed_cards() {
        val s = session(Tab.Feed)
        fun t(id: String, title: String, who: String, slot: String?) = Track(
            id, title, "", 183_000, Person(who, who.uppercase()), "live", 12, 3, 140,
            "/v1/media/$id/audio", null, false, slot, null, null,
        )
        content {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TrackCard(t("t1", "South Wicked", "sots", "organic"), s, onOpen = {}, onArtist = {})
                TrackCard(t("t2", "Night Shift", "verse", "push"), s, onOpen = {}, onArtist = {})
                TrackCard(t("t3", "Gold Teeth", "kay", "crew"), s, onOpen = {}, onArtist = {})
                TrackCard(t("t4", "Paid Placement", "label", "boost"), s, onOpen = {}, onArtist = {})
            }
        }
        snap("social-feed-cards")
    }
}
