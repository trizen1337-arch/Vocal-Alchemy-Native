package org.paw.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.MasteringPreset
import org.paw.app.model.MasteringStrength

/** Audition the actual stereo master bus without writing project settings.
 * The detailed master FX chain is restored on dismiss, or replaced as one
 * undoable edit on Apply. Original/preview is not loudness matched yet. */
@Composable
internal fun MasteringDialog(controller: SongController, onClose: () -> Unit) {
    var preset by remember { mutableStateOf(MasteringPreset.Balanced) }
    var strength by remember { mutableStateOf(MasteringStrength.Normal) }
    var audition by remember { mutableStateOf(false) }
    DisposableEffect(controller) {
        onDispose { controller.clearMasteringPreview() }
    }
    fun preview(p: MasteringPreset, s: MasteringStrength) {
        if (controller.previewMastering(p, s)) {
            preset = p
            strength = s
            audition = true
        }
    }
    fun close() {
        controller.clearMasteringPreview()
        onClose()
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text("Mastering", style = TitleStyle) },
        containerColor = Colors.panel,
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Choose a sound. Listen before applying.", style = BodyStyle)
                MasteringPreset.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { p ->
                            AppButton(p.title, onClick = { preview(p, strength) },
                                filled = preset == p && audition, modifier = Modifier.weight(1f),
                                accent = Colors.accent, padding = 0.dp)
                        }
                    }
                }
                Text(preset.description, style = DimStyle)
                SectionLabel("Intensity")
                Segmented(MasteringStrength.entries.map { it.title },
                    selected = strength.ordinal, onSelect = { preview(preset, MasteringStrength.entries[it]) },
                    modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppButton(if (controller.status.transport == TRANSPORT_STOPPED) "Play" else "Stop",
                        onClick = { controller.playPause() }, modifier = Modifier.weight(1f))
                    AppButton(if (audition) "Original" else "Preview", onClick = {
                        if (audition) {
                            controller.clearMasteringPreview()
                            audition = false
                        } else preview(preset, strength)
                    }, modifier = Modifier.weight(1f), accent = Colors.accent)
                }
                Text(if (audition) "Listening to ${preset.title}" else "Listening to original master", style = DimStyle)
                MeterBar(controller.masterPeak, Modifier.fillMaxWidth(), hold = controller.meterHold, thickness = 6.dp)
                Text("Apply replaces master FX only. Undo restores the original chain. " +
                    "Positive master fader gain is reset to unity for peak protection. " +
                    "Compare by ear; loudness matching and true-peak analysis are not yet available.", style = DimStyle)
            }
        },
        confirmButton = {
            AppButton("Apply", filled = true, accent = Colors.accent, onClick = {
                if (controller.applyMastering(preset, strength)) onClose()
            })
        },
        dismissButton = { AppButton("Cancel", onClick = ::close, accent = Colors.dim) }
    )
}
