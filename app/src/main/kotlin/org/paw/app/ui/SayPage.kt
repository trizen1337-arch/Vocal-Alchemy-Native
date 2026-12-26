package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.model.Track
import org.paw.app.model.shownEffects

// "Say the sound": type what you want of a track, and it becomes a chain of
// effects with a name, like any other preset. What was understood stands there
// while you type, and so does what wasn't.

private const val MOST_WORDS = 300

/** Numbers first, then moods: both work, and together. */
private val EXAMPLES = listOf(
    "Cut 300 Hz by 3 dB", "Compressor 4:1", "A little reverb", "Dark and wide", "1/8 echo, left to right", "Warm and close", "More air", "Less mud", "Plate 2 s, 20%", "Old radio", "Dreamy", "Gritty", "Harmony a third up", "No echo",
)

@Composable
internal fun SayTheSound(controller: SongController, track: Track, modifier: Modifier, onCancel: () -> Unit, start: String? = null, onMade: () -> Unit) {
    var words by rememberSaveable(track.id, start) { mutableStateOf(start?.take(MOST_WORDS) ?: track.rack?.said ?: "") }
    val said = remember(words, controller.song.tempoBpm, controller.catalog) { if (words.isBlank()) null else controller.readSound(words) }
    val can = said != null && (said.effects.isNotEmpty() || said.faderDb != 0f)
    PanelBody(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Say the sound", style = TitleStyle.copy(fontSize = 18.sp), modifier = Modifier.weight(1f))
            AppButton("Cancel", accent = Colors.dim, onClick = onCancel)
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.corner)).background(Colors.well)) {
            BasicTextField(
                words, { words = it.take(MOST_WORDS) }, textStyle = NameStyle.copy(lineHeight = 21.sp), cursorBrush = SolidColor(Colors.accent), minLines = 2, maxLines = 5,
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = if (words.isEmpty()) 12.dp else 48.dp, top = 10.dp, bottom = 10.dp).testTag("say-words"),
            )
            if (words.isEmpty()) Text("Numbers or moods: “cut 300 Hz by 3 dB, compressor 4:1, a little reverb”", style = DimStyle.copy(lineHeight = 19.sp), modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp))
            else IconButton(CloseGlyph, onClick = { words = "" }, tint = Colors.dim, modifier = Modifier.align(Alignment.TopEnd).semantics { contentDescription = "Clear the words" })
        }
        VSpace(8.dp)
        val row = rememberScrollState()
        val parts = words.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        Row(Modifier.fillMaxWidth().scrollCues(row, vertical = false, color = Colors.panel).horizontalScroll(row), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (e in EXAMPLES) {
                // One with a comma of its own is in there as two.
                val mine = e.split(",").map { it.trim() }
                val on = mine.all { m -> parts.any { it.equals(m, ignoreCase = true) } }
                Toggle(e, on, Colors.on, onClick = {
                    words = (if (on) parts.filterNot { p -> mine.any { it.equals(p, ignoreCase = true) } } else parts + mine.filter { m -> parts.none { it.equals(m, ignoreCase = true) } }.mapIndexed { i, s -> if (parts.isEmpty() && i == 0) s else s.replaceFirstChar { it.lowercase() } }).joinToString(", ").take(MOST_WORDS)
                })
            }
        }
        if (said != null) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                for (line in said.heard) SaidLine(line, Colors.on)
                if (said.basics) SaidLine("Under it: what every voice needs, a low cut, less mud, a light compressor, softer S sounds", Colors.dim)
                for (line in said.elsewhere) SaidLine(line, Colors.dim)
                if (said.heard.isEmpty() && said.lost.isEmpty() && said.elsewhere.isEmpty()) SaidLine("Nothing in there to build a sound from yet. Try a number or a mood", Colors.dim)
                if (said.lost.isNotEmpty()) SaidLine("Not understood: ${said.lost.joinToString(", ")}", Colors.warn, "say-lost")
            }
        }
        VSpace(14.dp)
        AppButton(
            if (said != null && can) "Make “${said.name}”" else "Make it", enabled = can, accent = Colors.accent, filled = true, height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().testTag("say-make"),
            onClick = { if (said != null && controller.applySaid(track.id, said, words)) onMade() },
        )
        if (track.shownEffects.isNotEmpty()) Text("This replaces the track's effects. Undo brings them back.", style = DimStyle, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SaidLine(text: String, color: Color, tag: String = "say-heard") = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
    StatusDot(color, Modifier.padding(top = 5.dp))
    HSpace(9.dp)
    Text(text, style = BodyStyle.copy(fontSize = 14.sp, lineHeight = 18.sp, color = if (color == Colors.on) Colors.text else if (color == Colors.warn) Colors.warn else Colors.dim), modifier = Modifier.testTag(tag))
}
