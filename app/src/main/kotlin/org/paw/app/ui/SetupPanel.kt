package org.paw.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.paw.app.SongController

/** The song's settings on one page, under their own tab: tempo and click, then
 *  what it records from, where it plays and how takes are lined up. */
@Composable
internal fun SetupPanel(controller: SongController, ui: SongUi, compact: Boolean, onOpenSettings: () -> Unit, modifier: Modifier) {
    Column(modifier) {
        PanelHeader("Song settings", onClose = ui::close)
        PanelBody(Modifier.weight(1f)) {
            TempoSettings(controller, compact)
            VSpace(10.dp)
            IoSettings(controller)
            VSpace(10.dp)
            PanelGroup { PanelLinkRow("App settings", "", onClick = onOpenSettings) }
        }
    }
}
