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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.semantics.selected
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
import org.paw.app.model.TRACK_AUDIO
import org.paw.app.model.TRACK_BEAT
import org.paw.app.model.TRACK_INSTRUMENT
import org.paw.app.model.Track
import org.paw.app.model.barBeatAt
import org.paw.app.model.shownEffects
import org.paw.app.model.tune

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
        val beat = beatHere(controller, ui)
        if (beat != null) BeatButton(controller, ui, beat, if (short) 48.dp else 60.dp)
        else RecordButton(controller, ui, if (short) 48.dp else 60.dp)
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

/** The beat track the Beats screen shows, or null when Record has something to do there. */
private fun beatHere(controller: SongController, ui: SongUi): Track? {
    if (ui.mode != SongMode.Beats || controller.status.recording || controller.status.recPending || controller.recordingNotes != null) return null
    val played = controller.song.tracks.filter { it.kind != TRACK_AUDIO }
    val shown = played.find { it.id == ui.beatsTrack } ?: played.find { it.kind == TRACK_BEAT } ?: played.firstOrNull()
    return if (shown == null) NoBeat else shown.takeIf { it.kind == TRACK_BEAT }
}

private val NoBeat = Track(id = 0, name = "", kind = TRACK_BEAT)

/** Where beats are made it is no red one: it sets the beat going, and what is
 *  tapped joins it. Nothing here listens to the room. */
@Composable
private fun BeatButton(controller: SongController, ui: SongUi, track: Track, size: Dp) {
    val going = controller.previewing != null
    Box(
        Modifier
            .size(size)
            .border(2.5.dp, if (going) Colors.accent else RingAround, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(if (going) Colors.accent.copy(alpha = 0.25f) else Colors.accent)
            .clickable {
                if (track === NoBeat) { ui.beatsTrack = controller.addBeatTrack(); ui.beatsPattern = null }
                else controller.toggleBeat(track.id, (controller.patternsFor(track.id).let { all -> all.find { it.id == ui.beatsPattern } ?: all.firstOrNull() })?.id)
            }
            .testTag("beat-play")
            .semantics { contentDescription = if (track === NoBeat) "Add a beat track" else if (going) "Stop the beat" else "Play the beat" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.4f)) { (if (track === NoBeat) PlusGlyph else if (going) StopGlyph else PlayGlyph)(if (going) Colors.accent else Colors.ink) }
    }
}

/** The round red one. A square while it runs, the beats left while it counts. */
@Composable
private fun RecordButton(controller: SongController, ui: SongUi, size: Dp) {
    val st = controller.status
    val active = st.recording || st.recPending || controller.startingRecord || controller.recordWhenOpen || controller.recordingNotes != null
    val name = when {
        st.recording || controller.recordingNotes != null -> "Stop recording"
        st.recPending -> "Counting in"
        controller.startingRecord -> "Starting"
        else -> "Record"
    }
    Box(
        Modifier
            .size(size)
            .border(2.5.dp, if (active) Colors.red else RingAround, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(if (active) Colors.red.copy(alpha = 0.25f) else Colors.red)
            .clickable {
                // An instrument is recorded by playing it: bring the keys.
                val track = controller.song.track(controller.selectedTrack ?: 0)
                if (!active && track?.kind == TRACK_INSTRUMENT && (ui.mode != SongMode.Beats || ui.panel != null)) ui.openBeats(track.id)
                // A beat is made on its pads: bring those, and record nothing.
                val pads = !active && track?.kind == TRACK_BEAT
                if (pads) { ui.openBeats(track!!.id); ui.beatsTab = BeatsTab.Pads }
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

private val RingAround = Color(0xFF3B4665)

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
 * The chosen track's pages, which open over the song and close again with a
 * second tap, and its mute, solo and headphones. While the master's page is
 * open the row is about the master.
 */
@Composable
private fun TrackTools(controller: SongController, ui: SongUi, modifier: Modifier) {
    val panel = ui.panel as? SongPanel.Inspector
    val track = panel?.let { controller.song.track(it.trackId) } ?: currentTrack(controller) ?: return
    val master = track.id == MASTER_TRACK_ID
    val beat = track.kind == TRACK_BEAT
    val keys = track.kind == TRACK_INSTRUMENT
    val voice = !master && track.kind == TRACK_AUDIO
    val color = trackColor(track.id)
    fun toggle(tab: InspectorTab, focusInput: Boolean = false) {
        if (panel?.trackId == track.id && panel.tab == tab) return ui.close()
        if (!master) selectTrack(controller, ui, track.id)
        ui.open(SongPanel.Inspector(track.id, tab, focusInput))
    }
    fun open(tab: InspectorTab) = panel?.trackId == track.id && panel.tab == tab
    Row(modifier.height(54.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (voice) {
            val lost = controller.status.deviceLost
            val off = track.inputDevice == InputDevice.None || track.inputMode == INPUT_NONE
            ToolTab(
                if (lost) "Lost" else "Track", if (off && track.backing) WaveGlyph else MicGlyph, open(InspectorTab.Track), color,
                tint = if (lost || track.armed && !off) Colors.red else null,
            ) { toggle(InspectorTab.Track) }
            ToolTab("Tune", TuneGlyph, open(InspectorTab.Tune), color, lit = track.tune?.on == true) { toggle(InspectorTab.Tune) }
        } else {
            ToolTab(if (master) "Level" else if (track.isBus) "Bus" else "Track", FadersGlyph, open(InspectorTab.Track), color) { toggle(InspectorTab.Track) }
            if (track.isBus) ToolTab("Inputs", LinesGlyph, open(InspectorTab.Routing), color) { toggle(InspectorTab.Routing) }
            if (beat) ToolTab("Pads", PadsGlyph, ui.panel == null && ui.mode == SongMode.Beats, color) { ui.openBeats(track.id) }
            if (keys) ToolTab("Keys", KeysGlyph, ui.panel == null && ui.mode == SongMode.Beats, color) { ui.openBeats(track.id) }
        }
        val fx = track.shownEffects.count { !it.bypass }
        ToolTab("Effects", RackGlyph, open(InspectorTab.Fx), color, badge = fx.takeIf { it > 0 }?.toString(), lit = fx > 0) { toggle(InspectorTab.Fx) }
        // There as soon as there is a take to do over, also while it runs.
        if (controller.canRetake) ToolTab("Retake", RetakeGlyph, false, Colors.red, tint = Colors.red) { controller.retake() }
        ToolSwitch("Mute", "M", track.mute, Colors.warn) { controller.updateTrack(track.id) { it.copy(mute = !it.mute) } }
        if (!master) ToolSwitch("Solo", "S", track.solo, Colors.on) { controller.updateTrack(track.id) { it.copy(solo = !it.solo) } }
        if (voice) Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (track.monitor) Colors.on else Colors.raised)
                .clickable { controller.setMonitor(track.id, !track.monitor) }
                .semantics { contentDescription = if (track.monitor) "Hear yourself, on" else "Hear yourself, off" },
            contentAlignment = Alignment.Center,
        ) { Canvas(Modifier.size(20.dp)) { HeadphonesGlyph(if (track.monitor) Colors.ink else Colors.text) } }
    }
}

/** A page of the track: a picture with its name under it, in the track's
 *  colour while it is open. [lit] when there is something on it, [badge] says
 *  how much. */
@Composable
private fun RowScope.ToolTab(
    name: String, glyph: Glyph, open: Boolean, color: Color, badge: String? = null, lit: Boolean = false, tint: Color? = null, onClick: () -> Unit,
) {
    val c = if (open) color else Colors.dim
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(Dimens.corner)).clickable(onClick = onClick)
            .semantics { contentDescription = name; selected = open },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(22.dp)) { glyph(tint ?: if (lit && !open) Colors.text else c) }
            if (badge != null) Text(
                badge, style = NumberStyle.copy(fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, color = tint ?: if (lit && !open) Colors.text else c), maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.TopStart).offset(x = 24.dp, y = (-1).dp),
            )
        }
        Text(name, style = ButtonStyle.copy(fontSize = 11.sp, color = if (tint != null && !open && (name == "Retake" || name == "Lost")) tint else if (lit && !open) Colors.text else c), maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ToolSwitch(name: String, letter: String, on: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(Dimens.corner)).background(if (on) color else Colors.raised)
            .clickable(onClick = onClick).semantics { contentDescription = if (on) "$name, on" else "$name, off" },
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, style = ButtonStyle.copy(color = if (on) Colors.ink else Colors.dim, fontSize = 14.sp, fontWeight = FontWeight.Bold))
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
            style = NumberStyle.copy(fontSize = 15.sp, color = if (controller.status.recording) Colors.red else Colors.text),
            maxLines = 1, overflow = TextOverflow.Clip, softWrap = false,
        )
    }
}
