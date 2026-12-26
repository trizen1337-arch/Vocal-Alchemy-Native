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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.barvis.Act
import org.paw.app.barvis.Barvis
import org.paw.app.barvis.Done
import org.paw.app.barvis.Heard
import org.paw.app.barvis.Kind
import org.paw.app.barvis.Step
import org.paw.app.barvis.Where

// Barvis on the screen: one line to write in, and what came of it. It closes
// as soon as something is done, so it is never in the way of the song.

private const val LONGEST = 300

/** One of each kind: a place, a thing to do and a question. */
private val IN_APP = listOf("Let's go record", "Make a beat", "What did judges say?", "How do I tune my voice?")
private val IN_SONG = listOf("Turn the voice up", "Mix for me", "Dark with a little echo", "How do I cut the start?")

/**
 * [act] does a step and says what became of it; [say] shows a line once the
 * card is gone. [names] are people they know, to be found by name alone.
 */
@Composable
fun BarvisCard(barvis: Barvis, where: Where, names: Collection<String>, act: (Step) -> Done, say: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var words by rememberSaveable { mutableStateOf("") }
    var heard by remember { mutableStateOf<Heard?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun run(steps: List<Step>) {
        var last: String? = null
        for (s in steps) when (val d = act(s)) {
            is Done.Yes -> last = d.say ?: last
            is Done.Not -> { trouble = d.why; heard = null; return }
            Done.Elsewhere -> { trouble = if (s.act.inSong) "Open a song first, then I can do that" else "That's outside this song"; heard = null; return }
        }
        onClose()
        last?.let(say)
    }
    fun ask(line: String) {
        if (line.isBlank()) return
        trouble = null
        val h = barvis.hear(line, where, names)
        // What is theirs to tap is shown before it opens, not run into.
        if (h is Heard.Do && h.steps.none { it.act.kind == Kind.Yours }) run(h.steps) else heard = h
    }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Barvis", style = TitleStyle.copy(fontSize = 18.sp), modifier = Modifier.weight(1f))
            AppButton("Close", accent = Colors.dim, onClick = onClose)
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.corner)).background(Colors.well), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                BasicTextField(
                    words, { words = it.take(LONGEST) }, singleLine = true, textStyle = NameStyle, cursorBrush = SolidColor(Colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { ask(words) }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp).focusRequester(focus).testTag("barvis-words"),
                )
                if (words.isEmpty()) Text("Where to, or what do you need?", style = DimStyle, modifier = Modifier.padding(horizontal = 13.dp, vertical = 15.dp))
            }
            if (words.isNotEmpty()) IconButton(CloseGlyph, onClick = { words = ""; heard = null; trouble = null }, tint = Colors.dim, modifier = Modifier.semantics { contentDescription = "Clear the words" })
        }
        VSpace(10.dp)
        trouble?.let { Text(it, style = BodyStyle.copy(fontSize = 15.sp, lineHeight = 21.sp), modifier = Modifier.testTag("barvis-answer")); VSpace(10.dp) }
        when (val h = heard) {
            null -> Examples(where) { words = it; ask(it) }
            is Heard.Do -> {
                Text("That one is yours to tap. I'll show you where.", style = BodyStyle.copy(fontSize = 15.sp, lineHeight = 21.sp), modifier = Modifier.testTag("barvis-answer"))
                VSpace(10.dp)
                AppButton("Show me", accent = Colors.accent, filled = true, onClick = { run(h.steps) })
            }
            is Heard.Which -> Choices("Which one?", h.any) { c -> if (c is Heard.Do) run(c.steps) else heard = c }
            is Heard.Explain -> {
                Text(h.how.title, style = NameStyle)
                Text(h.how.answer, style = BodyStyle.copy(fontSize = 15.sp, lineHeight = 21.sp), modifier = Modifier.padding(top = 6.dp).testTag("barvis-answer"))
                h.how.act?.let { a -> VSpace(10.dp); AppButton(a.button(), accent = Colors.accent, filled = true, onClick = { run(listOf(Step(a))) }) }
            }
            is Heard.No -> {
                Text(h.what?.answer ?: "Deivox can't do that, as far as I know.", style = BodyStyle.copy(fontSize = 15.sp, lineHeight = 21.sp), modifier = Modifier.testTag("barvis-answer"))
                h.what?.act?.let { a -> VSpace(10.dp); AppButton(a.button(), accent = Colors.accent, onClick = { run(listOf(Step(a))) }) }
            }
            is Heard.Lost -> if (h.near.isNotEmpty()) Choices("I didn't get that. Was it one of these?", h.near.map { Heard.Do(listOf(it)) }) { c -> if (c is Heard.Do) run(c.steps) } else {
                Text("I didn't get that. Say it another way, or try one of these.", style = BodyStyle.copy(fontSize = 15.sp, lineHeight = 21.sp), modifier = Modifier.testTag("barvis-answer"))
                VSpace(10.dp)
                Examples(where) { words = it; ask(it) }
            }
        }
    }
}

/** What stands on the button under an answer: what is theirs to tap is only shown. */
private fun Act.button(): String = if (kind == Kind.Yours) "Show me" else title

@Composable
private fun Examples(where: Where, onPick: (String) -> Unit) {
    val row = rememberScrollState()
    Row(Modifier.fillMaxWidth().horizontalScroll(row), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (e in if (where == Where.Song) IN_SONG else IN_APP) AppButton(e, accent = Colors.text, onClick = { onPick(e) })
    }
}

@Composable
private fun Choices(title: String, any: List<Heard>, onPick: (Heard) -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = BodyStyle.copy(fontSize = 15.sp), modifier = Modifier.testTag("barvis-answer"))
    for (h in any) {
        val label = when (h) {
            is Heard.Do -> h.steps.joinToString(", then ") { s -> if (s.slot.isNotEmpty() && s.act !in WHOLE_LINE) "${s.act.title}: ${s.slot}" else s.act.title }
            is Heard.Explain -> "How to: ${h.how.title.replaceFirstChar { it.lowercase() }}"
            else -> continue
        }
        AppButton(label, accent = Colors.accent, modifier = Modifier.fillMaxWidth(), onClick = { onPick(h) })
    }
}

private val WHOLE_LINE = setOf(Act.SaySound, Act.MixForMe)
