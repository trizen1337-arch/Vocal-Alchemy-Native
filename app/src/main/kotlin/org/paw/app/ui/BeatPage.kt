package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.BeatRoom
import org.paw.app.model.BeatLength
import org.paw.app.model.BeatStyle
import org.paw.app.model.MadeBeat
import org.paw.app.model.barStartFrame

// "Make a beat": pick a style, hear a whole beat, roll the part that isn't
// right, and open the one that is. What it plays is what opens.

@Composable
fun BeatPage(room: BeatRoom, onOpen: () -> Unit, onClose: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val short = maxHeight < SHORT_HEIGHT
        Column(Modifier.fillMaxSize().widthIn(max = if (short) 1000.dp else 560.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(CloseGlyph, onClick = onClose, size = 48.dp, modifier = Modifier.semantics { contentDescription = "Close Make a beat" })
                Text("Make a beat", style = TitleStyle, modifier = Modifier.weight(1f).padding(start = 4.dp))
                if (room.canGoBack) AppButton("The one before", onClick = { room.back() }, accent = Colors.dim, modifier = Modifier.padding(end = 8.dp).testTag("beat-back"))
            }
            if (short) Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) { TheBeat(room, 62.dp) }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) { Rolls(room); VSpace(10.dp); OpenIt(room, onOpen); VSpace(12.dp) }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    TheBeat(room)
                    VSpace(16.dp)
                    Rolls(room)
                    VSpace(12.dp)
                }
                Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) { OpenIt(room, onOpen) }
            }
        }
    }
}

/** The styles, what came of it, and the beat to listen to. */
@Composable
private fun TheBeat(room: BeatRoom, tall: Dp = 116.dp) {
    val scroll = rememberScrollState()
    val chosen = keepInSight(scroll, room.recipe.style)
    Row(Modifier.fillMaxWidth().scrollCues(scroll, vertical = false).horizontalScroll(scroll).testTag("beat-style"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (s in BeatStyle.entries) (s == room.recipe.style).let { on -> NameChip(s.title, on, if (on) chosen else Modifier) { room.style(s) } }
    }
    VSpace(14.dp)
    val made = room.made
    Column(Modifier.fillMaxWidth().card().padding(horizontal = 14.dp, vertical = if (tall < 100.dp) 10.dp else 14.dp)) {
        Text(room.recipe.name, style = TitleStyle.copy(fontSize = 22.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (room.making || made == null) "Making it…" else "${made.key}, ${made.song.tempoBpm.toInt()} BPM, ${made.chords}",
            style = DimStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp).testTag("beat-about"),
        )
        VSpace(12.dp)
        Arrangement(room, made, tall)
        VSpace(12.dp)
        val error = room.error
        if (error != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error, style = DimStyle.copy(color = Colors.warn), modifier = Modifier.weight(1f))
            AppButton("Again", onClick = { room.again() }, accent = Colors.dim)
        } else Box(Modifier.fillMaxWidth().heightIn(min = 60.dp)) { PagePlayer(room.controller, "beat-seek") }
        room.unmixed?.let { Text(it, style = DimStyle.copy(color = Colors.warn), modifier = Modifier.padding(top = 8.dp)) }
    }
}

/** Every track a lane, with what it plays where; a tap goes there. */
@Composable
private fun Arrangement(room: BeatRoom, made: MadeBeat?, tall: Dp) {
    val c = room.controller
    val bars = made?.sections?.sumOf { it.bars } ?: 28
    val now by rememberUpdatedState(made)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(20.dp)) {
            for (s in made?.sections.orEmpty()) Text(s.name, style = NumberDimStyle.copy(fontSize = 10.sp), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, modifier = Modifier.weight(s.bars.toFloat()))
        }
        Box(Modifier.fillMaxWidth().height(tall)) {
            // Drawn once a beat. Only the line over it moves.
            Canvas(
                Modifier.matchParentSize().testTag("beat-picture").semantics { contentDescription = "The beat from start to end" }.pointerInput(Unit) {
                    detectTapGestures { at -> now?.let { m -> if (!room.making) c.seek(m.song.barStartFrame((at.x / size.width * m.sections.sumOf { it.bars }).toInt())) } }
                },
            ) {
                val m = made ?: return@Canvas
                val lanes = m.song.tracks
                val end = m.song.barStartFrame(bars).toFloat()
                val lane = size.height / lanes.size
                val dim = if (room.making) 0.35f else 1f
                for ((i, t) in lanes.withIndex()) {
                    val color = trackColor(t.id)
                    for (clip in t.clips) {
                        val p = m.song.pattern(clip.pattern) ?: continue
                        val x = clip.start / end * size.width + 1f; val w = clip.length / end * size.width - 2f
                        drawRoundRect(color.copy(alpha = 0.2f * dim), Offset(x, i * lane + 2f), Size(w, lane - 4f), CornerRadius(4.dp.toPx()))
                        val ticks = clip.length / m.song.framesPerTick
                        val from = clip.srcStart / m.song.framesPerTick
                        val inside = lane - 10f
                        val low = p.notes.minOfOrNull { it.pitch } ?: 0; val span = ((p.notes.maxOfOrNull { it.pitch } ?: 0) - low).coerceAtLeast(1)
                        fun mark(tick: Int, long: Float, height: Float) {
                            var at = (tick - from).mod(p.lengthTicks.toDouble())  // a long clip goes round more than once
                            while (at < ticks) {
                                val left = (at / ticks * w).toFloat()
                                drawRect(color.copy(alpha = 0.9f * dim), Offset(x + left, i * lane + 5f + inside * height - 1.5f), Size((long / ticks * w).toFloat().coerceAtMost(w - left).coerceAtLeast(1.5f), 3f))
                                at += p.lengthTicks
                            }
                        }
                        for (n in p.notes) mark(n.tick, n.length.toFloat(), 1f - (n.pitch - low) / span.toFloat())
                        for (h in p.hits) mark(h.tick, 60f, (h.sample - 1) / 15f)
                    }
                }
                var bar = 0
                for (s in m.sections) { bar += s.bars; val x = bar / bars.toFloat() * size.width; drawLine(Colors.line, Offset(x, 0f), Offset(x, size.height), 1f) }
            }
            if (!room.making) Canvas(Modifier.matchParentSize()) {
                val end = c.song.barStartFrame(bars).coerceAtLeast(1)
                val x = (c.playheadFrame / end.toFloat()).coerceIn(0f, 1f) * size.width
                drawLine(Colors.text, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }
        }
    }
}

/** What can be rolled again, and what stays when it is. */
@Composable
private fun Rolls(room: BeatRoom) {
    @Composable
    fun roll(title: String, about: String, tag: String, modifier: Modifier, on: () -> Unit) = Tile(title, about, modifier.testTag(tag), on)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        roll("Another", "A new beat", "beat-another", Modifier.weight(1f)) { room.another() }
        roll("Close variation", "The same beat, played a little differently", "beat-variation", Modifier.weight(1f)) { room.variation() }
    }
    VSpace(10.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        roll("New melody", "The drums and chords stay", "beat-melody", Modifier.weight(1f)) { room.newMelody() }
        roll("New drums", "The melody and chords stay", "beat-drums", Modifier.weight(1f)) { room.newDrums() }
    }
    VSpace(14.dp)
    Segmented(listOf("Short", "Full song"), if (room.recipe.length == BeatLength.Short) 0 else 1, { room.length(if (it == 0) BeatLength.Short else BeatLength.Full) }, Modifier.fillMaxWidth().testTag("beat-length"))
}

@Composable
private fun Tile(title: String, about: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.heightIn(min = 76.dp).clip(RoundedCornerShape(Dimens.corner)).background(Colors.up).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = NameStyle, maxLines = 1)
        Text(about, style = DimStyle.copy(fontSize = 12.sp, lineHeight = 15.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun OpenIt(room: BeatRoom, onOpen: () -> Unit) = AppButton(
    if (room.making) "Making it…" else if (room.opening) "Opening it…" else "Open in the studio", onClick = onOpen, enabled = !room.making && !room.opening && room.error == null, accent = Colors.accent, filled = true,
    height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().testTag("beat-open"),
)
