package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.WriterHome
import org.paw.app.barvis.beatFacts
import org.paw.app.model.framesPerBar

// Barvis under the words while they are written: what the beat is, how the line
// sits on it, and what rhymes. It is there for everybody, and all of it happens
// on the phone. He writes nothing by himself: a word goes in with a tap.

/** Opens him. No crown on it: he costs nothing. */
@Composable
internal fun WriterPill(modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.padding(12.dp).clip(RoundedCornerShape(24.dp)).background(Colors.raised).clickable(onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 16.dp)
        .testTag("writer-open").semantics { contentDescription = "Barvis helps you write" },
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    androidx.compose.foundation.Canvas(Modifier.size(18.dp)) { LinesGlyph(Colors.accent) }
    Text("Barvis", style = NameStyle.copy(fontSize = 15.sp))
}

/** The line the cursor is in, and the last one before it with words. */
internal fun linesAt(v: TextFieldValue): Pair<String, String?> {
    val before = v.text.substring(0, v.selection.min.coerceIn(0, v.text.length))
    val from = before.lastIndexOf('\n') + 1
    val line = v.text.substring(from).substringBefore('\n')
    return line to v.text.substring(0, from).lines().lastOrNull { it.isNotBlank() }
}

/** [word] where the cursor is, with the space it needs. */
internal fun TextFieldValue.with(word: String): TextFieldValue {
    val a = selection.min.coerceIn(0, text.length); val b = selection.max.coerceIn(a, text.length)
    val put = (if (a > 0 && !text[a - 1].isWhitespace()) " " else "") + word
    return TextFieldValue(text.substring(0, a) + put + text.substring(b), TextRange(a + put.length))
}

@Composable
internal fun WriterTray(controller: SongController, value: TextFieldValue, onPut: (TextFieldValue) -> Unit, onClose: () -> Unit) {
    LaunchedEffect(Unit) { WriterHome.load() }
    val writer = WriterHome.writer
    val song = controller.song
    val beat = remember(song.tracks, song.patterns, song.tempoBpm, song.name) { song.beatFacts() }
    val bar by remember(controller) { derivedStateOf { (controller.playheadFrame / controller.song.framesPerBar).toInt() } }
    val part = beat.partAt(bar)
    val (line, above) = linesAt(value)
    // To rhyme with the line above, or with this one: whoever writes says which.
    val ends = remember(writer, line, above) { listOfNotNull(above?.let { writer?.lastWord(it) }, writer?.lastWord(line)).distinct() }
    var chosen by remember { mutableStateOf<String?>(null) }
    val to = chosen?.takeIf { it in ends } ?: ends.firstOrNull()
    val found = remember(writer, to, ends) { to?.let { writer?.rhymes(it, not = ends.toSet()) } }
    val fit = remember(writer, line, beat) { writer?.fit(line, beat) }
    Column(Modifier.fillMaxWidth().background(Colors.panel).padding(vertical = 8.dp).testTag("writer"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    beat.line + (part?.let { ". ${it.name}, bars ${it.bar + 1} to ${it.bar + it.bars}" } ?: ""),
                    style = NameStyle.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("writer-beat"),
                )
                Text(fit?.says ?: "A bar on this beat holds ${beat.room.first} to ${beat.room.last} syllables", style = DimStyle.copy(color = if ((fit?.bars ?: 1) > 1) Colors.warn else Colors.dim), maxLines = 2, modifier = Modifier.testTag("writer-fit"))
            }
            IconButton(CloseGlyph, onClick = onClose, tint = Colors.dim, glyphSize = 16.dp, modifier = Modifier.semantics { contentDescription = "Close Barvis" })
        }
        if (ends.isEmpty()) Text("Write a line, and the rhymes for it show up here", style = DimStyle, modifier = Modifier.padding(horizontal = 16.dp))
        else {
            Line {
                Text("Rhymes with", style = DimStyle)
                for (e in ends) Word(e, lit = e == to) { chosen = e }
            }
            if (found != null) {
                if (found.full.isEmpty() && found.near.isEmpty()) Text("Nothing I know rhymes with that", style = DimStyle, modifier = Modifier.padding(horizontal = 16.dp))
                if (found.full.isNotEmpty()) Line { for (w in found.full) Word(w) { onPut(value.with(w)) } }
                if (found.near.isNotEmpty()) Line { Text("Close", style = DimStyle); for (w in found.near) Word(w) { onPut(value.with(w)) } }
            }
        }
    }
}

@Composable
private fun Line(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = content,
)

@Composable
private fun Word(word: String, lit: Boolean = false, onClick: () -> Unit) = Text(
    word, style = NameStyle.copy(fontSize = 15.sp, color = if (lit) Colors.ink else Colors.text), maxLines = 1,
    modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(if (lit) Colors.accent else Colors.raised).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp).testTag("word-$word"),
)
