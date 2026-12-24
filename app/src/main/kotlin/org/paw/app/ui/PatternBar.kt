package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.model.Clip
import org.paw.app.model.Track
import org.paw.app.model.barBeatAt

// The strip for a selected pattern clip: which pattern it plays, how often, and
// the way into Beats. What every clip can do floats beside it (ClipTools.kt).

private val ROW_H = 52.dp

@Composable
internal fun PatternBar(controller: SongController, ui: SongUi, modifier: Modifier = Modifier) {
    val sel = controller.selectedClip ?: return
    val track = controller.song.track(sel.first) ?: return
    val clip = track.clips.find { it.id == sel.second }?.takeIf { it.isPattern } ?: return
    var choosing by remember(sel) { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(Colors.panel).padding(horizontal = 8.dp)) {
        if (choosing) PatternsPage(controller, track, clip) { choosing = false }
        else Row(
            Modifier.fillMaxWidth().height(ROW_H),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) { PatternMain(controller, ui, track, clip) { choosing = true } }
    }
}

/** Pattern ▾, its repeats with − and +, and Edit. */
@Composable
private fun RowScope.PatternMain(
    controller: SongController,
    ui: SongUi,
    track: Track,
    clip: Clip,
    onChoose: () -> Unit,
) {
    val pattern = controller.song.pattern(clip.pattern)
    AppButton(
        "${pattern?.name ?: "Pattern"} ▾",
        onClick = onChoose,
        accent = Colors.accent,
        modifier = Modifier.weight(1f),
        fontSize = 12.sp,
        padding = 6.dp,
    )
    val n = controller.patternRepeats(clip)
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppButton("−", enabled = n > 1, onClick = { controller.setPatternRepeats(track.id, clip.id, n - 1) },
            modifier = Modifier.width(Dimens.touch), fontSize = 16.sp, padding = 0.dp)
        Text(
            "×$n",
            style = NumberStyle.copy(fontSize = 13.sp),
            maxLines = 1,
            modifier = Modifier.widthIn(min = 30.dp).padding(horizontal = 3.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        AppButton("+", onClick = { controller.setPatternRepeats(track.id, clip.id, n + 1) },
            modifier = Modifier.width(Dimens.touch), fontSize = 16.sp, padding = 0.dp)
    }
    AppButton("Edit", onClick = { ui.openBeats(track.id, clip.pattern) }, fontSize = 12.sp, padding = 10.dp)
}

/** The track's patterns to swap in, and a fresh copy for this clip alone. */
@Composable
private fun PatternsPage(controller: SongController, track: Track, clip: Clip, back: () -> Unit) {
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().height(ROW_H).scrollCues(scroll, vertical = false, color = Colors.panel)
            .horizontalScroll(scroll).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(ChevronLeftGlyph, onClick = back, tint = Colors.dim, modifier = Modifier.semantics { contentDescription = "Back" })
        for (p in controller.patternsFor(track.id)) {
            val current = p.id == clip.pattern
            AppButton(
                p.name,
                filled = current,
                accent = if (current) Colors.accent else Colors.text,
                fontSize = 12.sp,
                padding = 12.dp,
                onClick = {
                    if (!current) controller.setClipPattern(track.id, clip.id, p.id)
                    back()
                },
            )
        }
        AppButton("+ New variation", accent = Colors.accent, fontSize = 12.sp, padding = 12.dp, onClick = {
            controller.makeVariation(track.id, clip.id)
            back()
        })
    }
}

/**
 * The older takes this clip covers, newest first. Bringing one to the top
 * selects it, so the clip it replaced is in its own list to bring back.
 */
@Composable
internal fun TakesPage(controller: SongController, ui: SongUi, track: Track, clip: Clip, modifier: Modifier) {
    val under = controller.clipsUnder(track.id, clip.id)
    val song = controller.song
    // Where each take sits, in whatever the clock reads.
    fun at(frame: Long): String =
        if (ui.clockAsTime) formatShortTime(frame, song.sampleRate)
        else song.barBeatAt(frame).let { "${it.bar}.${it.beat}" }
    ToolPage("Takes under this", takeLabel(clip.take), ui, modifier) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxWidth().heightIn(max = 210.dp).verticalScroll(scroll)) {
            for (c in under) Row(Modifier.fillMaxWidth().height(ROW_H), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(takeLabel(c.take), style = NameStyle.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${at(c.start)} to ${at(c.end)}", style = NumberDimStyle.copy(fontSize = 11.sp), maxLines = 1)
                }
                AppButton("Bring to top", accent = Colors.accent, fontSize = 12.sp, padding = 12.dp, onClick = {
                    controller.bringClipToTop(track.id, c.id)
                    controller.selectedClip = track.id to c.id
                    ui.edit.openTool(c.id, ClipTool.Takes)
                })
            }
            if (under.isEmpty()) Text("Nothing under this clip", style = DimStyle, modifier = Modifier.padding(vertical = 12.dp))
        }
    }
}

private val EditName = Regex("""(?:import_)?edit-\d{8}-(\d{2})(\d{2})\d{2}-\w+""")
private val TakeName = Regex("""take_\d{8}-(\d{2})(\d{2})(\d{2})(?:-\w+)?_t(\d+)""")

/** "audio/take_20260805-141210_t1.wav" reads as "Take 14:12:10 · 1". */
internal fun takeLabel(take: String): String {
    val file = take.substringAfterLast('/').substringBeforeLast('.')
    EditName.matchEntire(file)?.let { return "Edit made ${it.groupValues[1]}:${it.groupValues[2]}" }
    val m = TakeName.matchEntire(file) ?: return file
    val (h, min, s, t) = m.destructured
    return "Take $h:$min:$s · $t"
}
