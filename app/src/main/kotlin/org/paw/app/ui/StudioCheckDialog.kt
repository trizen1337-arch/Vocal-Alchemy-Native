package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.paw.app.SongController
import org.paw.app.model.Song
import org.paw.app.model.StudioEvidence
import org.paw.app.model.StudioFinding
import org.paw.app.model.StudioFindingKind
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.studioSuggestion

@Composable
internal fun StudioCheckDialog(controller: SongController, onJump: (Long) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(emptySet<Int>()) }
    var seen by remember { mutableStateOf<Song?>(null) }
    var evidence by remember { mutableStateOf<StudioEvidence?>(null) }
    var working by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<StudioFinding?>(null) }
    var applied by remember { mutableStateOf<Pair<StudioFinding, Song>?>(null) }
    val cancel = remember { AtomicBoolean(false) }
    fun stopPreview() {
        if (preview != null) controller.endStudioCheckPreview()
        preview = null
    }
    DisposableEffect(controller) {
        onDispose {
            cancel.set(true)
            if (preview != null) controller.endStudioCheckPreview()
        }
    }
    LaunchedEffect(preview) {
        if (preview != null) {
            snapshotFlow { controller.tryingOut }.first { !it }
            stopPreview()
        }
    }
    Dialog(onDismissRequest = { if (!working) { stopPreview(); onClose() } },
        properties = DialogProperties(dismissOnBackPress = !working, dismissOnClickOutside = !working)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).background(Colors.panel)
            .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("BARVIS Studio check", style = TitleStyle)
            Text("Private · on device. Pick the vocals you want compared with the rest of the project.", style = BodyStyle)
            for (track in controller.song.tracks.filter { it.kind == TRACK_AUDIO && !it.mute }) {
                AppButton((if (track.id in chosen) "✓ " else "＋ ") + track.name, onClick = {
                    stopPreview()
                    chosen = if (track.id in chosen) chosen - track.id else chosen + track.id
                    evidence = null
                    seen = null
                }, enabled = !working && applied == null, filled = track.id in chosen, modifier = Modifier.fillMaxWidth())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(if (working) "Checking…" else "Check", enabled = !working && preview == null && chosen.isNotEmpty() && controller.studioCheckReady(), onClick = {
                    val snapshot = controller.song
                    val selected = chosen.toSet()
                    seen = null; evidence = null; error = null; applied = null
                    cancel.set(false); working = true; stopping = false
                    scope.launch {
                        try {
                            val found = controller.studioCheck(snapshot, selected, cancel)
                            if (!cancel.get()) { seen = snapshot; evidence = found }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = if (cancel.get()) "Check stopped" else e.message ?: "Check failed" }
                        finally { working = false; stopping = false }
                    }
                })
                if (working) AppButton(if (stopping) "Stopping…" else "Stop", enabled = !stopping, onClick = { cancel.set(true); stopping = true })
                else AppButton("Close", onClick = { stopPreview(); onClose() })
            }
            if (working) Text("Rendering and measuring locally. Stop ends after the current render or measurement block.", style = BodyStyle)
            error?.let { Text(it, style = BodyStyle.copy(color = Colors.warn)) }
            val result = evidence
            val snapshot = seen
            if (result != null && snapshot != null) {
                val fresh = controller.song === snapshot
                if (!fresh) Text("Mix changed. Check again before applying another suggestion.", style = BodyStyle.copy(color = Colors.warn))
                if (result.findings.isEmpty()) Text("No selected checks flagged a region. This is not a guarantee that the mix is free of issues.", style = BodyStyle)
                for (finding in result.findings) {
                    val clipped = finding.kind == StudioFindingKind.FullScaleRisk
                    val proposal = studioSuggestion(snapshot, result.vocals, finding)
                    val ready = fresh && (controller.studioCheckReady() || preview != null)
                    val thisApplied = applied?.first == finding && controller.song === applied?.second
                    Column(Modifier.fillMaxWidth().background(Colors.raised).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(if (clipped) "Master reaches full scale" else "Vocals sit lower here", style = NameStyle)
                        Text("${studioTime(finding.from, result.sampleRate)} – ${studioTime(finding.to, result.sampleRate)}", style = BodyStyle)
                        Text(if (clipped) "Float sample peak %+.1f dBFS; clipping risk at output. Try lowering the master by %.1f dB (whole song).".format(finding.measuredDb, -finding.changeDb)
                            else "Vocal/rest ratio %+.1f dB vs %+.1f dB typical. Try +2 dB vocal fader automation here; this may be intentional. Recheck for clipping after applying.".format(finding.measuredDb, finding.referenceDb ?: 0f), style = BodyStyle)
                        if (proposal == null) Text("Existing automation or gain limits prevent a safe automatic edit.", style = BodyStyle)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            AppButton("Jump to", enabled = !working && fresh, onClick = { stopPreview(); onJump(finding.from) }, modifier = Modifier.weight(1f), padding = 4.dp)
                            AppButton(if (preview == finding) "Stop" else "Preview", enabled = ready && proposal != null, onClick = {
                                val was = preview
                                stopPreview()
                                if (was != finding && proposal != null) {
                                    if (controller.previewStudioCheck(snapshot, proposal, result.vocals, finding)) preview = finding
                                    else error = "Could not start preview. Stop playback and try again."
                                }
                            }, modifier = Modifier.weight(1f), padding = 4.dp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            AppButton("Apply", enabled = ready && preview == null && proposal != null, onClick = {
                                if (proposal != null && controller.applyStudioCheck(snapshot, proposal)) applied = finding to controller.song
                                else error = "The mix changed or is busy. Check again."
                            }, modifier = Modifier.weight(1f), padding = 4.dp)
                            AppButton("Undo", enabled = thisApplied && controller.studioCheckReady(), onClick = {
                                val revision = applied?.second
                                if (revision != null && controller.undoStudioCheck(revision)) applied = null
                            }, modifier = Modifier.weight(1f), padding = 4.dp)
                        }
                    }
                }
            }
        }
    }
}

private fun studioTime(frame: Long, rate: Int): String {
    val sec = frame / rate
    return "%d:%02d".format(sec / 60, sec % 60)
}
