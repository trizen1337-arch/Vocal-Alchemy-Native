package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import org.paw.app.SongController
import org.paw.app.model.Clip
import org.paw.app.model.MAX_SEMITONES
import org.paw.app.model.MAX_STRETCH
import org.paw.app.model.MIN_CLIP_FRAMES
import org.paw.app.model.MIN_STRETCH
import org.paw.app.model.Track

// What can be done to the selected clip: a floating row of the everyday tools
// beside it, a menu with the rest, and a strip under the timeline for the ones
// that take a slider, so the clip stays in view while it changes.

private val PILL_H = 48.dp

private fun Modifier.floating(): Modifier {
    val shape = RoundedCornerShape(PILL_H / 2)
    return this.shadow(8.dp, shape).background(Colors.up, shape).clip(shape)
}

/**
 * Under the selected clip's track, or over it when there is no room below.
 * Away while a finger is moving something and while a take runs.
 */
@Composable
internal fun BoxScope.ClipToolbar(
    controller: SongController,
    ui: SongUi,
    tl: TimelineState,
    laneScroll: ScrollState,
    laneHPx: Float,
    viewportPx: Int,
) {
    val (trackId, clipId) = controller.selectedClip ?: return
    val st = controller.status
    if (ui.edit.drag != null || st.recording || st.recPending) return
    val song = controller.song
    val index = song.tracks.indexOfFirst { it.id == trackId }
    val track = song.tracks.getOrNull(index) ?: return
    val clip = track.clips.find { it.id == clipId } ?: return
    val gap = with(LocalDensity.current) { 4.dp.toPx() }
    val pill = with(LocalDensity.current) { PILL_H.toPx() }
    val menu = ui.edit.menuClip == clipId

    Row(
        Modifier
            .align(Alignment.TopEnd)
            .offset {
                val top = index * laneHPx - laneScroll.value
                val below = top + laneHPx + gap
                val y = if (below + pill <= viewportPx) below else top - pill - gap
                IntOffset(0, y.coerceIn(gap, (viewportPx - pill - gap).coerceAtLeast(gap)).roundToInt())
            }
            .padding(end = 8.dp)
            .height(PILL_H)
            .floating()
            .testTag("clip-toolbar")
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tool("Delete clip", TrashGlyph) { controller.deleteClip(trackId, clipId) }
        Tool("Copy", CopyGlyph) { controller.copyClip(trackId, clipId) }
        Tool("Split", SplitGlyph) {
            val at = tl.lineFrame
            if (at > clip.start + MIN_CLIP_FRAMES && at < clip.end - MIN_CLIP_FRAMES) controller.splitClip(trackId, clipId, at)
            else controller.message = "Slide the clip under the line where you want the cut"
        }
        Tool("Duplicate", DuplicateGlyph) { controller.duplicateClip(trackId, clipId) }
        Box {
            Tool("More", MoreGlyph) { ui.edit.menuClip = clipId }
            ClipMenu(controller, ui, track, clip, menu) { ui.edit.menuClip = null }
        }
    }
}

@Composable
private fun Tool(name: String, glyph: Glyph, onClick: () -> Unit) {
    IconButton(glyph, onClick = onClick, size = 46.dp, glyphSize = 22.dp, modifier = Modifier.semantics { contentDescription = name })
}

@Composable
private fun ClipMenu(controller: SongController, ui: SongUi, track: Track, clip: Clip, open: Boolean, close: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = close, containerColor = Colors.raised) {
        @Composable
        fun row(label: String, detail: String? = null, enabled: Boolean = true, onClick: () -> Unit) = DropdownMenuItem(
            text = { Text(label, style = BodyStyle.copy(fontSize = 16.sp, color = if (enabled) Colors.text else Colors.dim)) },
            trailingIcon = detail?.let { { Text(it, style = NumberDimStyle) } },
            enabled = enabled,
            onClick = { close(); onClick() },
        )
        row("Duplicate track") {
            controller.duplicateTrack(track.id)?.let { selectTrack(controller, ui, it) }
        }
        row("Duplicate clip") { controller.duplicateClip(track.id, clip.id) }
        HorizontalDivider(color = Colors.line)
        val page = { t: ClipTool -> ui.edit.openTool(clip.id, t) }
        if (!clip.isPattern) {
            val made = controller.renderOf(clip)
            row("Volume", formatDb(clip.gain)) { page(ClipTool.Volume) }
            row("Normalize") { controller.normalizeClip(track.id, clip.id) }
            row("Transpose", if (made.semitones != 0f) "%+.0f".format(made.semitones) else "›") { page(ClipTool.Pitch) }
            row("Time-stretch", if (made.stretch != 1f) "%.0f%%".format(made.stretch * 100) else "›") { page(ClipTool.Stretch) }
            row("Shift", "›") { page(ClipTool.Shift) }
            row("Fade", "›") { page(ClipTool.Fade) }
            row("Chop", "›") { ui.edit.openChop(clip.id) }
            row("Even out", "›") { ui.edit.openChop(clip.id, level = true) }
            HorizontalDivider(color = Colors.line)
            if (made.beatRemoved || controller.canRemoveBeat(clip)) row("Remove the beat", if (made.beatRemoved) "On" else null) {
                controller.removeBeat(track.id, clip.id, on = !made.beatRemoved)
            }
            row("Clean noise", if (made.cleaned) "On" else null) {
                controller.renderClip(track.id, clip.id) { it.copy(cleaned = !it.cleaned) }
            }
            row("Reverse", if (made.reversed) "On" else null) {
                controller.renderClip(track.id, clip.id) { it.copy(reversed = !it.reversed) }
            }
            if (!made.isOriginal) row("Back to the recording") {
                controller.renderClip(track.id, clip.id) { org.paw.app.model.Render(source = it.source, srcFrom = it.srcFrom, srcLength = it.srcLength) }
            }
            HorizontalDivider(color = Colors.line)
            val under = controller.clipsUnder(track.id, clip.id).size
            if (under > 0) row("Takes under this", "$under") { page(ClipTool.Takes) }
            row("Sample to kit", "›") { ui.open(SongPanel.SampleToKit(track.id, clip.id)) }
        }
        row("Loop this part") { controller.setLoopRegion(clip.start, clip.end) }
    }
}

/** The offer to put down what was copied, at the line on the chosen track. */
@Composable
internal fun BoxScope.PasteChip(
    controller: SongController,
    ui: SongUi,
    tl: TimelineState,
    laneScroll: ScrollState,
    laneHPx: Float,
) {
    if (controller.selectedClip != null || ui.edit.drag != null || controller.status.recording) return
    val index = controller.song.tracks.indexOfFirst { it.id == controller.selectedTrack }
    val track = controller.song.tracks.getOrNull(index) ?: return
    if (!controller.canPasteOn(track)) return
    val h = with(LocalDensity.current) { 44.dp.toPx() }
    Row(
        Modifier
            .align(Alignment.TopEnd)
            .offset { IntOffset(0, (index * laneHPx - laneScroll.value + (laneHPx - h) / 2f).roundToInt()) }
            .padding(end = 8.dp)
            .height(44.dp)
            .floating(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.height(44.dp).clickable { controller.pasteClip(track.id, tl.lineFrame) }.padding(start = 18.dp, end = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Paste", style = ButtonStyle.copy(color = Colors.accent, fontSize = 15.sp)) }
        IconButton(CloseGlyph, onClick = controller::clearClipboard, tint = Colors.dim, glyphSize = 16.dp,
            modifier = Modifier.semantics { contentDescription = "Forget the copy" })
    }
}

// ---------------------------------------------------------------- tool pages --

/** The strip for the open tool. Every change is a step to undo. */
@Composable
internal fun ClipToolPage(controller: SongController, ui: SongUi, modifier: Modifier = Modifier) {
    val (trackId, clipId) = controller.selectedClip ?: return
    val track = controller.song.track(trackId) ?: return
    val clip = track.clips.find { it.id == clipId } ?: return
    when (ui.edit.toolFor(clipId) ?: return) {
        ClipTool.Volume -> VolumePage(controller, ui, track, clip, modifier)
        ClipTool.Shift -> ShiftPage(controller, ui, track, clip, modifier)
        ClipTool.Fade -> FadePage(controller, ui, track, clip, modifier)
        ClipTool.Pitch -> PitchPage(controller, ui, track, clip, modifier)
        ClipTool.Stretch -> StretchPage(controller, ui, track, clip, modifier)
        ClipTool.Takes -> TakesPage(controller, ui, track, clip, modifier)
        ClipTool.Chop -> ChopPage(controller, ui, track, clip, level = false, modifier)
        ClipTool.Even -> ChopPage(controller, ui, track, clip, level = true, modifier)
    }
}

/** A page's frame: its name, how things stand, and Done. */
@Composable
internal fun ToolPage(
    title: String,
    value: String,
    ui: SongUi,
    modifier: Modifier,
    /** False for a page that has its own buttons to leave it by. */
    done: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(Colors.panel).padding(horizontal = 14.dp, vertical = 6.dp).testTag("tool-page")) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = NameStyle, maxLines = 1)
            Text(
                value,
                style = NumberStyle.copy(color = Colors.dim, fontSize = 14.sp, textAlign = TextAlign.End),
                maxLines = 1,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            if (done) IconButton(CheckGlyph, onClick = ui.edit::closeTool, tint = Colors.accent, size = 44.dp,
                modifier = Modifier.semantics { contentDescription = "Done" })
        }
        content()
    }
}

@Composable
private fun VolumePage(controller: SongController, ui: SongUi, track: Track, clip: Clip, modifier: Modifier) {
    // -30 to +54 dB: what a phone mic's boost needs, and quiet enough to tuck.
    fun posOf(gain: Float) = ((20f * kotlin.math.log10(gain.coerceAtLeast(1e-3f)) + 30f) / 84f).coerceIn(0f, 1f)
    fun gainOf(pos: Float) = Math.pow(10.0, (pos * 84f - 30f) / 20.0).toFloat()
    var live by remember(clip.id) { mutableStateOf<Float?>(null) }
    ToolPage("Volume", formatDb(live?.let(::gainOf) ?: clip.gain), ui, modifier) {
        MiniSlider(
            value = live ?: posOf(clip.gain),
            onChange = { live = it },
            onCommit = {
                live?.let { controller.setClipGain(track.id, clip.id, gainOf(it)) }
                live = null
            },
            onReset = { live = null; controller.setClipGain(track.id, clip.id, controller.defaultGainOf(clip)) },
            modifier = Modifier.fillMaxWidth(),
        )
        ButtonRow {
            PageButton("Normalize", modifier = Modifier.weight(1f)) { controller.normalizeClip(track.id, clip.id) }
            PageButton("Reset", modifier = Modifier.weight(1f)) { controller.setClipGain(track.id, clip.id, controller.defaultGainOf(clip)) }
        }
    }
}

@Composable
private fun ButtonRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** AppButton with its action last, for rows of them. */
@Composable
private fun PageButton(label: String, modifier: Modifier, enabled: Boolean = true, primary: Boolean = false, onClick: () -> Unit) =
    AppButton(label, onClick, modifier, enabled = enabled, accent = if (primary) Colors.accent else Colors.text, filled = primary, padding = 4.dp, height = 44.dp)

private const val SHIFT_MS = 300

@Composable
private fun ShiftPage(controller: SongController, ui: SongUi, track: Track, clip: Clip, modifier: Modifier) {
    // Measured from where the clip was when the page opened.
    val home = remember(clip.id) { clip.start }
    val perMs = controller.song.sampleRate / 1000f
    var live by remember(clip.id) { mutableStateOf<Int?>(null) }
    val ms = live ?: ((clip.start - home) / perMs).roundToInt()
    fun to(v: Int) = controller.placeClip(track.id, clip.id, track.id, home + (v * perMs).toLong())
    ToolPage("Shift", "%+d ms".format(ms), ui, modifier) {
        MiniSlider(
            value = (ms + SHIFT_MS) / (2f * SHIFT_MS),
            onChange = { live = ((it * 2 - 1) * SHIFT_MS).roundToInt() },
            onCommit = { live?.let(::to); live = null },
            onReset = { live = null; to(0) },
            centerTick = true,
            modifier = Modifier.fillMaxWidth(),
        )
        ButtonRow {
            for (step in listOf(-20, -5, 5, 20)) {
                PageButton(if (step > 0) "+$step" else "−${-step}", Modifier.weight(1f), enabled = step > 0 || clip.start > 0) {
                    controller.nudgeClip(track.id, clip.id, step)
                }
            }
        }
    }
}

@Composable
private fun FadePage(controller: SongController, ui: SongUi, track: Track, clip: Clip, modifier: Modifier) {
    val sr = controller.song.sampleRate.toFloat()
    // Short fades are the common ones, so they get most of the travel.
    fun posOf(frames: Long) = kotlin.math.sqrt(frames / clip.length.toFloat()).coerceIn(0f, 1f)
    fun framesOf(pos: Float) = (pos * pos * clip.length).toLong()
    var liveIn by remember(clip.id) { mutableStateOf<Float?>(null) }
    var liveOut by remember(clip.id) { mutableStateOf<Float?>(null) }
    val fadeIn = liveIn?.let(::framesOf) ?: clip.fadeIn
    val fadeOut = liveOut?.let(::framesOf) ?: clip.fadeOut
    ToolPage("Fade", "in %.2f s  out %.2f s".format(fadeIn / sr, fadeOut / sr), ui, modifier) {
        @Composable
        fun line(label: String, value: Float, change: (Float) -> Unit, commit: () -> Unit, reset: () -> Unit) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = DimStyle, modifier = Modifier.width(36.dp))
                MiniSlider(value, change, Modifier.weight(1f), onCommit = commit, onReset = reset)
            }
        }
        line("In", posOf(fadeIn), { liveIn = it }, {
            liveIn?.let { controller.setClipFades(track.id, clip.id, framesOf(it), clip.fadeOut) }
            liveIn = null
        }) { controller.setClipFades(track.id, clip.id, 0, clip.fadeOut) }
        line("Out", posOf(fadeOut), { liveOut = it }, {
            liveOut?.let { controller.setClipFades(track.id, clip.id, clip.fadeIn, framesOf(it)) }
            liveOut = null
        }) { controller.setClipFades(track.id, clip.id, clip.fadeIn, 0) }
        VSpace(6.dp)
    }
}

@Composable
private fun PitchPage(controller: SongController, ui: SongUi, track: Track, clip: Clip, modifier: Modifier) {
    val made = controller.renderOf(clip)
    var semis by remember(clip.id, clip.take) { mutableStateOf(made.semitones.roundToInt()) }
    var natural by remember(clip.id, clip.take) { mutableStateOf(made.natural) }
    val working = controller.renderingClip == clip.id
    ToolPage("Transpose", "%+d semitones".format(semis), ui, modifier) {
        MiniSlider(
            value = (semis + MAX_SEMITONES) / (2f * MAX_SEMITONES),
            onChange = { semis = ((it * 2 - 1) * MAX_SEMITONES).roundToInt() },
            onReset = { semis = 0 },
            centerTick = true,
            modifier = Modifier.fillMaxWidth(),
        )
        ButtonRow {
            PageButton("−1", Modifier.weight(0.6f), enabled = semis > -MAX_SEMITONES) { semis-- }
            PageButton("+1", Modifier.weight(0.6f), enabled = semis < MAX_SEMITONES) { semis++ }
            Toggle("Natural voice", natural, Colors.accent, { natural = !natural }, Modifier.weight(1.5f).height(44.dp))
            PageButton(
                if (working) "Working…" else "Apply", Modifier.weight(1f), primary = true,
                enabled = !working && (semis != made.semitones.roundToInt() || semis != 0 && natural != made.natural),
            ) {
                controller.renderClip(track.id, clip.id) { it.copy(semitones = semis.toFloat(), natural = natural && semis != 0) }
            }
        }
    }
}

@Composable
private fun StretchPage(controller: SongController, ui: SongUi, track: Track, clip: Clip, modifier: Modifier) {
    val made = controller.renderOf(clip)
    var percent by remember(clip.id, clip.take) { mutableStateOf((made.stretch * 100).roundToInt()) }
    val seconds = clip.length / made.stretch * (percent / 100f) / controller.song.sampleRate
    val working = controller.renderingClip == clip.id
    val lo = (MIN_STRETCH * 100).roundToInt()
    val hi = (MAX_STRETCH * 100).roundToInt()
    // The middle of the slider is the original length.
    fun posOf(p: Int) = if (p <= 100) (p - lo) / (100f - lo) / 2 else 0.5f + (p - 100f) / (hi - 100) / 2
    fun percentOf(pos: Float) = if (pos <= 0.5f) lo + pos * 2 * (100 - lo) else 100 + (pos - 0.5f) * 2 * (hi - 100)
    ToolPage("Time-stretch", "$percent%%  %.2f s".format(seconds), ui, modifier) {
        MiniSlider(
            value = posOf(percent),
            onChange = { percent = percentOf(it).roundToInt() },
            onReset = { percent = 100 },
            centerTick = true,
            modifier = Modifier.fillMaxWidth(),
        )
        ButtonRow {
            PageButton("−1%", Modifier.weight(1f), enabled = percent > lo) { percent-- }
            PageButton("+1%", Modifier.weight(1f), enabled = percent < hi) { percent++ }
            PageButton(
                if (working) "Working…" else "Apply", Modifier.weight(1.4f), primary = true,
                enabled = !working && percent != (made.stretch * 100).roundToInt(),
            ) {
                controller.renderClip(track.id, clip.id) { it.copy(stretch = percent / 100f) }
            }
        }
    }
}
