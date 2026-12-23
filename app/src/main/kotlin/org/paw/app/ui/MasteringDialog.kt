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
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.MasteringPreset
import org.paw.app.model.MasteringStrength
import org.paw.app.model.MixMeasurement

/** Audition the actual stereo master bus without writing project settings.
 * The detailed master FX chain is restored on dismiss, or replaced as one
 * undoable edit on Apply. Original/preview is not loudness matched yet. */
@Composable
internal fun MasteringDialog(controller: SongController, onClose: () -> Unit) {
    var preset by remember { mutableStateOf(MasteringPreset.Balanced) }
    var strength by remember { mutableStateOf(MasteringStrength.Normal) }
    var audition by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var originalMeasurement by remember { mutableStateOf<MixMeasurement?>(null) }
    var previewMeasurement by remember { mutableStateOf<MixMeasurement?>(null) }
    var analysisError by remember { mutableStateOf<String?>(null) }
    DisposableEffect(controller) {
        onDispose { controller.cancelMasteringMeasurement(); controller.clearMasteringPreview() }
    }
    fun preview(p: MasteringPreset, s: MasteringStrength) {
        if (controller.measuring) return
        if (controller.previewMastering(p, s)) {
            if (preset != p || strength != s) previewMeasurement = null
            analysisError = null
            preset = p
            strength = s
            audition = true
        }
    }
    fun close() {
        controller.cancelMasteringMeasurement()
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
                                filled = preset == p && audition, enabled = !controller.measuring, modifier = Modifier.weight(1f),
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
                    AppButton(if (audition) "Original" else "Preview", enabled = !controller.measuring, onClick = {
                        if (audition) {
                            controller.clearMasteringPreview()
                            audition = false
                        } else preview(preset, strength)
                    }, modifier = Modifier.weight(1f), accent = Colors.accent)
                }
                Text(if (audition) "Listening to ${preset.title}" else "Listening to original master", style = DimStyle)
                MeterBar(controller.masterPeak, Modifier.fillMaxWidth(), hold = controller.meterHold, thickness = 6.dp)
                AppButton(if (controller.measuring) "Measuring whole mix…" else "Measure ${if (audition) "preview" else "original"}",
                    enabled = !controller.measuring, accent = Colors.accent, modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val isPreview = audition
                        analysisError = null
                        scope.launch {
                            val result = controller.measureMastering(isPreview)
                            result.onSuccess {
                                if (isPreview) previewMeasurement = it else originalMeasurement = it
                            }.onFailure {
                                analysisError = it.message ?: "Measurement unavailable"
                            }
                        }
                    })
                val measured = if (audition) previewMeasurement else originalMeasurement
                measured?.let { m ->
                    Column(Modifier.fillMaxWidth().panel().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SectionLabel(if (audition) "${preset.title} · ${strength.title}" else "Original mix")
                        Text("Integrated: ${m.level(m.lufs, "LUFS")}", style = BodyStyle)
                        Text("Sample peak: ${m.level(m.samplePeakDbfs, "dBFS")}", style = BodyStyle)
                        Text("True peak: ${m.level(m.truePeakDbtp, "dBTP")}", style = BodyStyle)
                        if (m.truePeakDbtp != null && m.truePeakDbtp > -1.0)
                            Text("True peak above −1 dBTP; consider leaving more delivery headroom.", style = DimStyle)
                        if (m.clippedSamples > 0) Text("${m.clippedSamples} samples exceed full scale before export", style = BodyStyle.copy(color = Colors.red))
                        if (m.silent) Text("Silent mix", style = DimStyle)
                        else if (m.lufs == null) Text("No audio above the loudness gate", style = DimStyle)
                    }
                }
                analysisError?.let { Text(it, style = BodyStyle.copy(color = Colors.red)) }
                Text("Measurements include the full mix and effect tail before clipping to WAV.", style = DimStyle)
                Text("Apply replaces master FX only. Undo restores the original chain. " +
                    "Positive master fader gain is reset to unity for peak protection. " +
                    "Compare by ear; auto gain and level-matched audition come next.", style = DimStyle)
            }
        },
        confirmButton = {
            AppButton("Apply", filled = true, enabled = !controller.measuring, accent = Colors.accent, onClick = {
                if (controller.applyMastering(preset, strength)) onClose()
            })
        },
        dismissButton = { AppButton("Cancel", onClick = ::close, accent = Colors.dim) }
    )
}
