package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.TRANSPORT_RECORDING
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.INPUT_NONE
import org.paw.app.model.InputDevice
import org.paw.app.model.MASTER_TRACK_ID
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.Track
import org.paw.app.model.barBeatAt
import org.paw.app.model.fxOn
import org.paw.app.model.hasFx

// Under the thumb: the chosen track's own controls, and below them the
// transport with Record in the middle.

@Composable
internal fun TransportBar(
    controller: SongController,
    ui: SongUi,
    motion: TimelineMotion,
    short: Boolean,
) {
    val transport: @Composable RowScope.() -> Unit = {
        val mixing = ui.mode == SongMode.Mix && ui.panel == null
        Control("Mixer", FadersGlyph, tint = if (mixing) Colors.accent else Colors.text, tag = "workspace-Mix") {
            ui.close()
            ui.mode = if (mixing) SongMode.Tracks else SongMode.Mix
        }
        Control("Undo", UndoGlyph, enabled = controller.canUndo) { controller.undo() }
        Control("Back to the start", ToStartGlyph) { motion.jumpTo(0) }
        RecordButton(controller, ui, if (short) 48.dp else 60.dp)
        val rolling = controller.status.transport != TRANSPORT_STOPPED
        Control(if (rolling) "Pause" else "Play", if (rolling) PauseGlyph else PlayGlyph, tag = "play") {
            motion.halt()
            controller.playPause()
        }
        Control("Redo", RedoGlyph, enabled = controller.canRedo) { controller.redo() }
        val click = controller.clickEnabled
        Control(if (click) "Click, on" else "Click, off", ClickGlyph, tint = if (click) Colors.green else Colors.text) {
            controller.setClick(!click)
        }
    }

    Column(Modifier.fillMaxWidth().background(Colors.panel)) {
        // Master level along the top edge: always visible, never in the way.
        LiveMeter(controller, MASTER_TRACK_ID, Modifier.fillMaxWidth(), thickness = 3.dp)
        if (short) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackTools(controller, ui, Modifier.weight(1f))
                Row(Modifier.width(380.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, content = transport)
            }
        } else {
            TrackTools(controller, ui, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp))
            Row(
                Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                content = transport,
            )
        }
    }
}

@Composable
private fun Control(
    name: String,
    glyph: Glyph,
    enabled: Boolean = true,
    tint: Color = Colors.text,
    tag: String = name,
    onClick: () -> Unit,
) = IconButton(
    glyph, onClick = onClick, enabled = enabled, tint = tint, size = 48.dp, glyphSize = 26.dp,
    modifier = Modifier.testTag(tag).semantics { contentDescription = name },
)

/** The round red one. A square while it runs, the beats left while it counts. */
@Composable
private fun RecordButton(controller: SongController, ui: SongUi, size: Dp) {
    val st = controller.status
    val active = st.recording || st.recPending || controller.startingRecord || controller.recordingNotes != null
    val name = when {
        st.recording || controller.recordingNotes != null -> "Stop recording"
        st.recPending -> "Counting in"
        controller.startingRecord -> "Starting"
        else -> "Record"
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (active) Colors.red.copy(alpha = 0.25f) else Colors.red)
            .then(if (active) Modifier.border(3.dp, Colors.red, CircleShape) else Modifier)
            .clickable {
                // An instrument is recorded by playing it: bring the keys.
                val track = controller.song.track(controller.selectedTrack ?: 0)
                if (!active && track?.kind == TRACK_INSTRUMENT && (ui.mode != SongMode.Beats || ui.panel != null)) ui.openBeats(track.id)
                controller.toggleRecord()
            }
            .testTag("record")
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        val beats = countInBeats(controller)
        if (beats != null) Text("$beats", style = ClockStyle.copy(fontSize = 24.sp))
        else if (active) Canvas(Modifier.size(size * 0.36f)) {
            drawRoundRect(Colors.red, Offset.Zero, Size(this.size.width, this.size.height), CornerRadius(4.dp.toPx()))
        }
    }
}

/** Beats left of the count-in, or null when none is running. */
private fun countInBeats(controller: SongController): Int? {
    val st = controller.status
    if (st.countdown <= 0 || st.transport != TRANSPORT_RECORDING && controller.recordingNotes == null) return null
    val fpb = controller.framesPerBeat
    return ((st.countdown + fpb - 1) / fpb).toInt()
}

// ----------------------------------------------------------- the chosen track --

/** The track the tools and Record are about: the chosen one, else the armed
 *  one, else the first. */
internal fun currentTrack(controller: SongController): Track? {
    val tracks = controller.song.tracks
    return tracks.find { it.id == controller.selectedTrack } ?: tracks.find { it.armed } ?: tracks.firstOrNull()
}

/**
 * Input, effects, mute and solo of the chosen track in one pill, with Retake
 * and the headphones beside it.
 */
@Composable
private fun TrackTools(controller: SongController, ui: SongUi, modifier: Modifier) {
    val track = currentTrack(controller) ?: return
    val beat = track.kind == TRACK_BEAT
    val keys = track.kind == TRACK_INSTRUMENT
    val color = trackColor(track.id)
    Row(modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(Colors.raised),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (beat) {
                PillPart("Open the pads", { ui.openBeats(track.id) }) { Canvas(Modifier.size(20.dp)) { PadsGlyph(color) } }
            } else if (keys) {
                PillPart("Open the keys", { ui.openBeats(track.id) }) { Canvas(Modifier.size(20.dp)) { KeysGlyph(color) } }
            } else {
                val lost = controller.status.deviceLost
                val off = track.inputDevice == InputDevice.None || track.inputMode == INPUT_NONE
                val tint = when {
                    lost -> Colors.red
                    off -> Colors.dim
                    track.armed -> Colors.red
                    else -> color
                }
                PillPart("Input", {
                    selectTrack(controller, ui, track.id)
                    ui.open(SongPanel.Inspector(track.id, focusInput = true))
                }) {
                    Canvas(Modifier.size(20.dp)) { MicGlyph(tint) }
                    HSpace(5.dp)
                    Text(if (lost) "LOST" else inputBadge(track), style = LabelStyle.copy(color = tint, letterSpacing = 0.sp), maxLines = 1)
                }
            }
            val fx = track.fxOn
            PillPart("Effects", {
                selectTrack(controller, ui, track.id)
                ui.open(SongPanel.Inspector(track.id, InspectorTab.Fx))
            }) {
                Text(
                    if (!track.hasFx) "+FX" else "FX $fx",
                    style = ButtonStyle.copy(color = if (fx > 0) color else Colors.text, fontSize = 14.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
            PillSwitch("Mute", "M", track.mute, Colors.warn) { controller.updateTrack(track.id) { it.copy(mute = !it.mute) } }
            PillSwitch("Solo", "S", track.solo, Colors.green) { controller.updateTrack(track.id) { it.copy(solo = !it.solo) } }
        }
        Spacer(Modifier.weight(1f))
        // There as soon as there is a take to do over, also while it runs.
        if (controller.canRetake) Box(
            Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(Colors.red.copy(alpha = 0.2f))
                .clickable { controller.retake() }.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Retake", style = ButtonStyle.copy(color = Colors.red, letterSpacing = 0.sp), maxLines = 1) }
        if (!beat && !keys) Box(
            Modifier.size(44.dp).clip(CircleShape)
                .background(if (track.monitor) Colors.green.copy(alpha = 0.25f) else Colors.raised)
                .clickable { controller.setMonitor(track.id, !track.monitor) }
                .semantics { contentDescription = if (track.monitor) "Hear yourself, on" else "Hear yourself, off" },
            contentAlignment = Alignment.Center,
        ) { Canvas(Modifier.size(22.dp)) { HeadphonesGlyph(if (track.monitor) Colors.green else Colors.text) } }
    }
}

@Composable
private fun PillPart(name: String, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxHeight().clickable(onClick = onClick).padding(horizontal = 13.dp).semantics { contentDescription = name },
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun PillSwitch(name: String, letter: String, on: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.width(42.dp).fillMaxHeight().background(if (on) color.copy(alpha = 0.28f) else Color.Transparent)
            .clickable(onClick = onClick).semantics { contentDescription = if (on) "$name, on" else "$name, off" },
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, style = ButtonStyle.copy(color = if (on) color else Colors.dim, fontSize = 14.sp, fontWeight = FontWeight.Bold))
    }
}

// ------------------------------------------------------------ clock and loop --

/**
 * Loop with no region marked yet makes one instead of doing nothing: around
 * the selected clip if there is one, else around the whole song.
 */
internal fun toggleLoop(controller: SongController) {
    val song = controller.song
    if (song.loopEnd > song.loopStart) {
        controller.setLoopEnabled(!song.loopEnabled)
        return
    }
    val sel = controller.selectedClip?.let { (t, c) -> song.track(t)?.clips?.find { it.id == c } }
    when {
        sel != null -> controller.setLoopRegion(sel.start, sel.end)
        song.endFrame > 0 -> controller.setLoopRegion(0L, song.endFrame)
        else -> controller.message = "Nothing to loop yet"
    }
}

/**
 * Where the line is, in bars and beats or in time; a tap switches it, and the
 * ruler with it. It composes only when its text changes, not on every frame
 * the song moves.
 */
@Composable
internal fun Clock(controller: SongController, ui: SongUi, tl: TimelineState, modifier: Modifier) {
    val text by remember(controller, ui, tl) {
        derivedStateOf {
            val song = controller.song
            if (ui.clockAsTime) formatShortTime(tl.lineFrame, song.sampleRate) + "." + (tl.lineFrame * 10 / song.sampleRate % 10)
            else song.barBeatAt(tl.lineFrame).let { "${it.bar}.${it.beat}.%02d".format(it.sub) }
        }
    }
    Box(
        modifier.clickable { ui.clockAsTime = !ui.clockAsTime }.padding(start = 10.dp).testTag("clock"),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text,
            style = MonoStyle.copy(fontSize = 15.sp, color = if (controller.status.recording) Colors.red else Colors.text),
            maxLines = 1, overflow = TextOverflow.Clip, softWrap = false,
        )
    }
}
