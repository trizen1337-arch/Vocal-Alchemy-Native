package org.paw.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.barvis.FirstRecordingFacts
import org.paw.app.barvis.FirstRecordingGuideState
import org.paw.app.barvis.FirstRecordingStep
import org.paw.app.barvis.help
import org.paw.app.barvis.title

/** The interactive first-recording guide, over whatever is on screen. Every action is a tap here. */
@Composable
fun FirstRecordingGuideOverlay(
    state: FirstRecordingGuideState,
    facts: FirstRecordingFacts,
    onState: (FirstRecordingGuideState) -> Unit,
    onNewSong: () -> Unit,
    onAddVoiceTrack: () -> Unit,
    onRequestMicrophone: () -> Unit,
    onMonitorOn: () -> Unit,
    onRecord: () -> Unit,
    onPlay: () -> Unit,
    onOpenLessons: (() -> Unit)? = null,
    onExit: () -> Unit,
) {
    val now = state.observe(facts)
    LaunchedEffect(now) { if (now != state) onState(now) }
    if (!now.active || now.minimized) return
    BackHandler { onState(now.minimize()) }

    Box(
        Modifier.fillMaxSize().background(Colors.bg.copy(alpha = 0.94f)).safeDrawingPadding().testTag("tutorial-guide"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(20.dp).clip(RoundedCornerShape(Dimens.card)).background(Colors.panel).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Your first recording", style = TitleStyle)
            Text("Step ${now.number} of ${now.total}", style = DimStyle)
            Text(now.title(), style = NameStyle.copy(fontSize = 18.sp), modifier = Modifier.testTag("tutorial-guide-step"))
            Text(now.help(), style = BodyStyle)

            when (now.step) {
                FirstRecordingStep.Project -> AppButton("New vocal song", onNewSong, Modifier.fillMaxWidth(), filled = true)
                FirstRecordingStep.VoiceTrack -> AppButton("Add a voice track", onAddVoiceTrack, Modifier.fillMaxWidth(), filled = true)
                FirstRecordingStep.Microphone -> {
                    if (!facts.microphonePermission) AppButton("Allow microphone", onRequestMicrophone, Modifier.fillMaxWidth(), filled = true)
                    else Text("Choose the phone mic or a connected input in the song's input settings.", style = DimStyle)
                }
                FirstRecordingStep.Monitor -> {
                    AppButton("Turn on Hear me", onMonitorOn, Modifier.fillMaxWidth(), filled = true)
                    AppButton("Skip for now", { onState(now.skipMonitor()) }, Modifier.fillMaxWidth())
                }
                FirstRecordingStep.Record -> AppButton("Start recording", onRecord, Modifier.fillMaxWidth(), filled = true, accent = Colors.red)
                FirstRecordingStep.Stop -> AppButton("Stop recording", onRecord, Modifier.fillMaxWidth(), filled = true, accent = Colors.red)
                FirstRecordingStep.Playback -> AppButton("Play my take", onPlay, Modifier.fillMaxWidth(), filled = true)
                FirstRecordingStep.Save -> {
                    AppButton("Finish guide", { onState(now.finish()); onExit() }, Modifier.fillMaxWidth(), filled = true)
                    if (onOpenLessons != null) AppButton("More lessons", onOpenLessons, Modifier.fillMaxWidth())
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton("Minimize", { onState(now.minimize()) }, Modifier.weight(1f))
                AppButton("Exit guide", { onState(now.cancel()); onExit() }, Modifier.weight(1f))
            }
        }
    }
}

/** Shown when the guide is minimized, so it can be resumed without trapping or losing the place. */
@Composable
fun FirstRecordingGuidePill(
    state: FirstRecordingGuideState,
    onResume: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.active || !state.minimized) return
    Row(
        modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("First recording · step ${state.number} of ${state.total}", style = DimStyle, modifier = Modifier.weight(1f))
        AppButton("Resume", onResume, filled = true)
        AppButton("Exit", onExit)
    }
}
