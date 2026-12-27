package org.paw.app.snap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Test
import org.paw.app.ui.Colors
import org.paw.app.ui.QuietAskCard
import org.paw.app.ui.QuietRemindCard
import org.paw.app.ui.QuietSettings

/** Quiet while recording: the question, the reminder, a take that was cut off, the settings. */
class TracksQuietSnapshots : SnapshotBase() {
    private fun card(body: @androidx.compose.runtime.Composable () -> Unit) = content { Box(Modifier.fillMaxSize().background(Colors.bg).padding(20.dp), contentAlignment = Alignment.Center) { body() } }

    @Test fun ask() { card { QuietAskCard({}, {}) }; snap("quiet-ask") }
    @Test fun remind() { card { QuietRemindCard({}, {}) }; snap("quiet-remind") }
    @Test fun settings() {
        val prefs = org.paw.app.AppPrefs.of(app)
        card { Column { QuietSettings(prefs, allowed = true) {}; QuietSettings(prefs, allowed = false) {} } }
        snap("quiet-settings")
    }
    @Test fun lyric_timing() { card { org.paw.app.ui.TimingCard(listOf("completely new words here", "and not the same at all", "x"), 2, {}, {}, {}) }; snap("quiet-timing") }
    @Test fun found_take() { card { org.paw.app.ui.FoundTakesCard("0:23 on Lead", {}, {}) }; snap("quiet-found") }
    @Test fun cut_off() {
        val c = controller()
        val track = c.song.tracks.first { t -> t.clips.any { !it.isPattern } }
        val clip = track.clips.first { !it.isPattern }
        File(c.projectDir, "cut.json").writeText("""{"track":${track.id},"clip":${clip.id},"at":${clip.end},"why":"Call"}""")
        c.start()
        songWith(c)
        snap("quiet-cut-off")
        c.stop()
    }
}
