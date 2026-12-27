package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import kotlin.math.roundToLong
import org.paw.app.SongController
import org.paw.app.model.Clip
import org.paw.app.model.MIN_CLIP_FRAMES
import org.paw.app.model.Track
import org.paw.app.model.VocalPhrase
import org.paw.app.model.overlapWith

@Composable
private fun PhraseSheet(title: String, onDismiss: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Colors.bg, RoundedCornerShape(18.dp))
        .verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = NameStyle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            AppButton("Close", onDismiss, padding = 8.dp)
        }
        body()
    }
}

@Composable
private fun Boundary(label: String, frame: Long, rate: Int, shift: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label + "  " + formatTime(frame, rate), style = NumberStyle, modifier = Modifier.widthIn(min = 116.dp))
        AppButton("−10", { shift(-rate / 100L) }, padding = 8.dp)
        AppButton("+10", { shift(rate / 100L) }, padding = 8.dp)
        AppButton("−100", { shift(-rate / 10L) }, padding = 8.dp)
        AppButton("+100", { shift(rate / 10L) }, padding = 8.dp)
    }
}

@Composable
internal fun CueEditor(c: SongController, line: Int, phrase: VocalPhrase, onDismiss: () -> Unit) {
    val rate = c.song.sampleRate
    var start by remember { mutableLongStateOf(phrase.start) }
    var end by remember { mutableLongStateOf(phrase.end) }
    var auto by remember { mutableStateOf(c.song.lyricCues.find { it.line == line }?.end == 0L) }
    var error by remember { mutableStateOf<String?>(null) }
    PhraseSheet("Line ${line + 1} · timing", onDismiss) {
        Text(c.song.lyrics.lines()[line], style = BodyStyle)
        Text("Adjust in milliseconds", style = DimStyle)
        Boundary("Start", start, rate) { start = maxOf(0L, start + it) }
        Boundary("End", end, rate) { auto = false; end = maxOf(0L, end + it) }
        Toggle("Follow next line", auto, Colors.on, { auto = !auto })
        if (auto) Text("Ends at the next mark, or one bar after the last mark.", style = DimStyle)
        error?.let { Text(it, style = DimStyle.copy(color = Colors.red)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Unmark", { if (c.setLyricCue(line, null)) onDismiss() }, accent = Colors.red)
            AppButton("Apply", {
                if (!auto && end <= start) error = "Set the end after the start"
                else if (c.setLyricCue(line, start, if (auto) 0L else end)) onDismiss()
                else error = c.message
            }, Modifier.weight(1f), accent = Colors.accent, filled = true)
        }
    }
}

@Composable
internal fun PhraseComp(c: SongController, track: Track, phrase: VocalPhrase, words: String, takes: List<Clip>, onDismiss: () -> Unit) {
    val rate = c.song.sampleRate
    var range by remember(phrase) { mutableStateOf(phrase) }
    var listening by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val color = Colors.accent
    DisposableEffect(c, track.id, phrase) { onDispose { c.endAudition() } }
    fun stop() {
        c.endAudition()
        listening = null
        error = null
    }
    fun change(start: Long, end: Long) {
        if (end - start < MIN_CLIP_FRAMES || start < phrase.start || end > phrase.end) return
        stop()
        range = VocalPhrase(start, end)
    }
    fun listen(id: Int?, part: VocalPhrase) {
        val key = id ?: -1
        if (listening == key) stop()
        else if (c.auditionPhrase(track.id, id, part)) {
            error = null
            listening = key
        } else error = "Couldn’t start playback. Stop recording and try again."
    }
    PhraseSheet("Takes · " + track.name, onDismiss) {
        Text(words, style = BodyStyle.copy(color = Colors.accent))
        Text("Drag the handles to choose words. Fine-tune in milliseconds.", style = DimStyle)
        fun fraction(frame: Long) = (frame - phrase.start).toFloat() / phrase.length
        fun frame(fraction: Float) = phrase.start + (fraction.toDouble() * phrase.length).roundToLong()
        RangeSlider(value = fraction(range.start)..fraction(range.end),
            onValueChange = { change(frame(it.start), frame(it.endInclusive)) }, modifier = Modifier.testTag("comp-range"))
        Boundary("Start", range.start, rate) { change(range.start + it, range.end) }
        Boundary("End", range.end, rate) { change(range.start, range.end + it) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppButton(if (listening == -1) "Stop" else "Hear current", { listen(null, range) },
                Modifier.weight(1f).testTag("comp-current"), accent = Colors.on, filled = listening == -1, padding = 8.dp)
            AppButton("Full range", { change(phrase.start, phrase.end) }, enabled = range != phrase, padding = 8.dp)
        }
        error?.let { Text(it, style = DimStyle.copy(color = Colors.red)) }
        for (i in takes.indices.reversed()) {
            val clip = takes[i]
            val part = clip.overlapWith(range)
            val usable = part.length >= MIN_CLIP_FRAMES
            val playing = listening == clip.id
            val coverage = clip.overlapWith(phrase)
            BoxWithConstraints(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp)).background(Colors.well)) {
                // Every pass uses the same timeline, including an early stop.
                val offset = fraction(coverage.start)
                TakeWave(c, clip.take, clip.srcStart + (coverage.start - clip.start), coverage.length,
                    Modifier.offset(x = maxWidth * offset).width(maxWidth * (fraction(coverage.end) - offset)).fillMaxHeight())
                val a = fraction(range.start)
                val b = fraction(range.end)
                Box(Modifier.width(maxWidth * a).fillMaxHeight().background(Colors.bg.copy(alpha = .78f)))
                Box(Modifier.offset(x = maxWidth * b).width(maxWidth * (1f - b)).fillMaxHeight().background(Colors.bg.copy(alpha = .78f)))
                if (playing && c.playheadFrame in phrase.start..phrase.end) {
                    Box(Modifier.offset(x = maxWidth * fraction(c.playheadFrame)).width(2.dp).fillMaxHeight().background(Colors.on))
                }
            }
            Row(Modifier.fillMaxWidth().background(Colors.well, RoundedCornerShape(12.dp)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Take ${i + 1}", style = NameStyle)
                    if (!usable) Text("Outside range", style = DimStyle)
                    else if (part != range) Text("Partial\n" + formatTime(part.start, rate) + " – " + formatTime(part.end, rate),
                        style = NumberDimStyle)
                }
                AppButton(if (playing) "Stop" else "Hear", { listen(clip.id, part) },
                    Modifier.testTag("comp-hear-${clip.id}"), enabled = usable, accent = Colors.on, filled = playing, padding = 9.dp)
                AppButton(if (part == range) "Keep" else "Keep part", {
                    if (c.keepPhrase(track.id, clip.id, part)) onDismiss()
                    else error = "Couldn’t keep this selection"
                }, Modifier.testTag("comp-keep-${clip.id}"), enabled = usable, accent = color, filled = true, padding = 9.dp)
            }
        }
        Text("Keeping a selection leaves every original take in place. Undo restores the previous vocal.", style = DimStyle)
    }
}
