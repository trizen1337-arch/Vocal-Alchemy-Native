package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.paw.app.SongController

// The one panel open over the song, whichever it is.

@Composable
internal fun PanelHost(
    controller: SongController,
    ui: SongUi,
    compact: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.background(Colors.panel)) {
        val fill = Modifier.fillMaxSize()
        when (val p = ui.panel) {
            is SongPanel.Inspector -> InspectorPanel(controller, ui, p, compact, fill)
            SongPanel.Takes -> TakesPanel(controller, ui, fill)
            SongPanel.Lyrics -> LyricsPanel(controller, ui, fill)
            SongPanel.Setup -> SetupPanel(controller, ui, compact, onOpenSettings, fill)
            SongPanel.Tempo -> TempoPanel(controller, ui, compact, fill)
            SongPanel.Io -> IoPanel(controller, ui, fill)
            is SongPanel.SampleToKit -> SampleToKitPanel(controller, ui, p, fill)
            is SongPanel.Sounds -> SoundsPanel(controller, ui, p.trackId, fill)
            is SongPanel.Kits -> KitsPanel(controller, ui, p.trackId, fill)
            is SongPanel.PadSounds -> PadSoundsPanel(controller, ui, p.trackId, p.padId, fill)
            is SongPanel.Meter -> MeterPanel(controller, ui, p.patternId, fill)
            null -> {}
        }
    }
}
