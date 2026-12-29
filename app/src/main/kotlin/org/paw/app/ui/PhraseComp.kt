package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Canvas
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
import org.paw.app.model.VocalRead
import org.paw.app.model.alignVocal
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
internal fun PhraseComp(c: SongController, track: Track, phrase: VocalPhrase, marks: List<Triple<Int, String, VocalPhrase>>, takes: List<Clip>, /** What a mark is called on its button. */ word: String = "Line", onDismiss: () -> Unit) {
    val rate = c.song.sampleRate
    val first = if (word != "Line" && marks.isNotEmpty()) 0 else -1
    var line by remember(phrase) { mutableIntStateOf(first) }
    var stack by remember { mutableStateOf(false) }
    var profile by remember { mutableStateOf(c.vocalProfile) }
    var selected by remember { mutableStateOf(emptyList<Int>()) }
    var range by remember(phrase) { mutableStateOf(marks.getOrNull(first)?.third ?: phrase) }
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
    fun focusLine(i: Int) {
        val mark = marks.getOrNull(i)?.third ?: phrase
        change(mark.start, mark.end)
        line = i
        selected = emptyList()
    }
    val choices = takes.filter { it.overlapWith(range) == range }
    val chosen = selected.mapNotNull { id -> choices.find { it.id == id } }
    // A partial pass may stop covering the selection after a range edit.
    // Keep the chosen lead explicit instead of silently promoting a double.
    LaunchedEffect(range) {
        if (chosen.size != selected.size) selected = emptyList()
    }
    var reads by remember(chosen, range, stack) { mutableStateOf<List<VocalRead>?>(null) }
    LaunchedEffect(chosen, range, stack) {
        if (stack && chosen.isNotEmpty()) reads = chosen.mapNotNull { c.readVocal(it, range) }
    }
    PhraseSheet("Takes · " + track.name, onDismiss) {
        if (marks.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppButton("All ${word.lowercase()}s", { focusLine(-1) }, filled = line == -1, accent = color, padding = 10.dp)
                for (i in marks.indices) AppButton(word + " " + (marks[i].first + 1), { focusLine(i) },
                    Modifier.testTag("comp-line-$i"), accent = color, filled = line == i, padding = 10.dp)
            }
        }
        Text(marks.getOrNull(line)?.second ?: if (word == "Line") marks.joinToString("\n") { it.second } else "${marks.size} pieces",
            style = BodyStyle.copy(color = color), maxLines = 4, overflow = TextOverflow.Ellipsis)
        Segmented(listOf("Comp", "Vocal stack"), if (stack) 1 else 0, {
            stop()
            stack = it == 1
            selected = emptyList()
        }, Modifier.fillMaxWidth())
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
            AppButton("Full range", { focusLine(-1) }, enabled = range != phrase, padding = 8.dp)
        }
        error?.let { Text(it, style = DimStyle.copy(color = Colors.red)) }
        if (stack) {
            Text("Choose the lead first, then up to two doubles or harmonies. Each layer uses a separate performance.", style = DimStyle)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Toggle("Level", profile.level, Colors.on, { profile = profile.copy(level = !profile.level) })
                Toggle("Align", profile.align, Colors.on, { profile = profile.copy(align = !profile.align) })
                Toggle("Wide", profile.wide, Colors.on, { profile = profile.copy(wide = !profile.wide) })
                Toggle("Quiet gaps", profile.quiet, Colors.on, { profile = profile.copy(quiet = !profile.quiet) })
                if (c.song.tracks.any { it.backing }) Toggle("Make room", profile.room, Colors.on, {
                    profile = profile.copy(room = !profile.room)
                })
            }
            if (profile.quiet) Text("Softens quiet gaps where the volume lane is free.", style = DimStyle)
            if (profile.room && c.song.tracks.any { it.backing }) Text("Adds Make room to backing tracks for the entire song.", style = DimStyle)
            if (range.length > 120L * rate) Text("Choose up to two minutes to build a stack.", style = DimStyle)
            val ready = reads
            if (chosen.isNotEmpty()) Text(chosen.mapIndexed { i, clip ->
                val role = if (i == 0) "Lead" else "Layer $i"
                "$role · Take ${takes.indexOf(clip) + 1}"
            }.joinToString("    "), style = DimStyle.copy(color = Colors.on))
            if (chosen.isNotEmpty() && ready == null) Text("Measuring takes…", style = DimStyle)
            if (ready != null && ready.size != chosen.size) Text("Check the recording or shorten the range.", style = DimStyle)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppButton("Remember", { c.vocalProfile = profile }, enabled = c.vocalProfile != profile, padding = 9.dp)
                AppButton("Apply · ${chosen.size}", {
                    if (ready != null && c.putVocalStack(track.id, range, ready, profile)) onDismiss()
                    else error = "Choose different passes and try again"
                }, Modifier.weight(1f).testTag("stack-apply"), enabled = chosen.isNotEmpty() && ready?.size == chosen.size,
                    filled = true, accent = color, padding = 8.dp)
            }
        }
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
                // Read while drawing: only the line moves.
                if (playing) Canvas(Modifier.fillMaxSize()) {
                    val at = c.playheadFrame
                    if (at in phrase.start..phrase.end) drawRect(Colors.on, androidx.compose.ui.geometry.Offset(size.width * fraction(at), 0f), androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height))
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
                if (stack) {
                    val index = chosen.indexOf(clip)
                    val current = chosen.map { it.id }
                    val duplicate = chosen.any { it.take == clip.take && it.srcStart - it.start == clip.srcStart - clip.start }
                    AppButton(when (index) { -1 -> "Choose"; 0 -> "Lead"; else -> "Layer $index" }, {
                        selected = if (index >= 0) current - clip.id else current + clip.id
                    }, Modifier.testTag("stack-pick-${clip.id}"), enabled = index >= 0 || (chosen.size < 3 && !duplicate && part == range),
                        accent = color, filled = index >= 0, padding = 8.dp)
                } else {
                    val advance = line >= 0 && line < marks.lastIndex
                    AppButton(if (part != range) "Keep part" else if (advance) "Keep & next" else "Keep", {
                        if (c.keepPhrase(track.id, clip.id, part)) {
                            if (advance) focusLine(line + 1) else onDismiss()
                        } else error = "Couldn’t keep this selection"
                    }, Modifier.testTag("comp-keep-${clip.id}"), enabled = usable, accent = color, filled = true, padding = 9.dp)
                }
            }
            val analyzed = reads
            val read = analyzed?.find { it.clip.id == clip.id }
            if (read != null) {
                val shift = remember(analyzed, read, profile.align) {
                    if (!profile.align || read == analyzed.first()) 0L else alignVocal(analyzed.first().envelope, read.envelope)
                }
                val gain = if (profile.level && read.clip.gain > 0f) formatDb(read.gain() / read.clip.gain) else "Original level"
                Text("$gain  ·  ${shift * 1000 / rate} ms", style = NumberDimStyle)
            }
        }
        Text("Keeping a selection leaves every original take in place. Undo restores the previous vocal.", style = DimStyle)
    }
}
