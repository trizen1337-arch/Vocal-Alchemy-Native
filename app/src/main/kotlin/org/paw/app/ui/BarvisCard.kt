package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.DisposableEffect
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
import org.paw.app.BarvisHome
import org.paw.app.barvis.BARVIS_ASKS
import org.paw.app.barvis.Choice
import org.paw.app.barvis.Done
import org.paw.app.barvis.EXAMPLES_IN_APP
import org.paw.app.barvis.EXAMPLES_IN_SONG
import org.paw.app.barvis.Ears
import org.paw.app.barvis.Miss
import org.paw.app.barvis.Next
import org.paw.app.barvis.Reply
import org.paw.app.barvis.Step
import org.paw.app.barvis.Where
import org.paw.app.barvis.explain
import org.paw.app.barvis.reply
import org.paw.app.barvis.spoken

// Barvis on the screen: one line to write in or to speak, and what came of it.
// It closes as soon as something is done, so it is never in the way of the song.

private const val LONGEST = 300

/** What the card needs of wherever it stands. */
class BarvisHost(
    val where: Where,
    /** Does the steps and says what became of them. */
    val run: (List<Step>) -> Done,
    /** Shows a line once the card is gone. */
    val say: (String) -> Unit,
    /** People they know, to be found by name alone. */
    val names: Collection<String> = emptyList(),
    val next: () -> Next? = { null },
    /** A take is running: then he only answers to stop. */
    val taking: () -> Boolean = { false },
    /** Sends a line he got wrong. Only ever called after a yes. */
    val send: (Miss) -> Unit = {},
    /** Null where nothing can be spoken. */
    val ears: Ears? = null,
    val project: Any? = null,
    val guard: () -> (() -> Boolean) = { { true } },
    /** Whether the default-off picture lessons are switched on here. */
    val lessonsOpen: Boolean = false,
    /** Opens a registered tutorial; false when it is unavailable in this place. */
    val openTutorial: (String) -> Boolean = { false },
    /** Opens the first-recording guide; false when the studio cannot show it. */
    val openGuide: (String) -> Boolean = { false },
)

/** [listening] starts with the microphone lit, [how] with that answer on it. */
@Composable
fun BarvisCard(host: BarvisHost, onClose: () -> Unit, modifier: Modifier = Modifier, listening: Boolean = false, how: org.paw.app.barvis.HowTo? = null,
    onMinimize: ((org.paw.app.barvis.HowTo) -> Unit)? = null,
) {
    var words by rememberSaveable { mutableStateOf("") }
    var reply by remember(host.project) { mutableStateOf(how?.let(::explain)) }
    // What didn't work, or why there is nothing to do.
    var trouble by remember { mutableStateOf<String?>(null) }
    var lit by remember { mutableStateOf(false) }
    // The line that went wrong: first asked about, then sent, never without the yes.
    var miss by remember { mutableStateOf<Miss?>(null) }
    var thanks by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val ears = host.ears?.takeIf { it.here }
    var language by remember { mutableStateOf(ears?.language.orEmpty()) }
    var regions by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(Unit) { BarvisHome.load() }
    val barvis = BarvisHome.barvis

    var request by remember { mutableStateOf("") }
    var current by remember(host.project) { mutableStateOf(host.guard()) }
    val topic = reply?.took?.takeIf { it.startsWith("how:") }?.let { key ->
        org.paw.app.barvis.HowTo.entries.firstOrNull { key == "how:" + it.id }
    }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun run(steps: List<Step>, fromAnswer: Boolean = false) {
        if (steps.any { it.act != org.paw.app.barvis.Act.Stop } && !current()) {
            trouble = "The song or selection changed. Ask again."
            reply = null
            return
        }
        if (request.isNotBlank()) org.paw.app.barvis.checkMixRequest(request, steps)?.let {
            trouble = it
            reply = null
            return
        }
        when (val d = host.run(steps)) {
            is Done.Yes -> {
                if (fromAnswer && topic != null && onMinimize != null && steps.all { it.act.inSong } && !host.taking()) {
                    focusManager.clearFocus()
                    current = host.guard()
                } else onClose()
                d.say?.let(host.say)
            }
            is Done.Not -> { trouble = d.why; reply = null }
            Done.Elsewhere -> { trouble = "I can't do that from here"; reply = null }
        }
    }
    fun ask(line: String, speech: Boolean = false) {
        if (lit || line.isBlank() || barvis == null) return
        trouble = null; miss = null; thanks = false
        if (!speech) { heard = emptyList(); current = host.guard() }
        val r = if (speech) barvis.spoken(line, host.where, host.names, host.next, host.taking(), host.lessonsOpen)
            else barvis.reply(line, host.where, host.names, host.next, host.taking(), host.lessonsOpen)
        request = line
        BarvisHome.last = Miss(line.trim(), host.where, r.took)
        if (r.tutorial != null && host.openTutorial(r.tutorial)) { onClose(); return }
        if (r.guide != null && host.openGuide(r.guide)) { onClose(); return }
        if (r.tutorial != null || r.guide != null) {
            trouble = "That tutorial isn't available here."
            reply = null
        } else if (r.go.isNotEmpty()) run(r.go, fromAnswer = false) else {
            reply = r
            if (r.took.startsWith("how:") && onMinimize != null) focusManager.clearFocus()
        }
    }
    fun listen() {
        val e = ears ?: return
        if (host.taking()) { trouble = "You're recording. The microphone is taken"; return }
        words = ""; reply = null; trouble = null; miss = null; heard = emptyList(); regions = false; lit = true
        current = host.guard()
        e.listen(part = { words = it.take(LONGEST) }, done = { line ->
            lit = false
            words = line.take(LONGEST)
            heard = (listOf(line) + e.alternatives).filter { it.length <= LONGEST }.distinct()
            if (line.length > LONGEST) trouble = "Too long. Try a shorter command." else ask(words, true)
        }, trouble = { lit = false; trouble = it })
    }
    DisposableEffect(Unit) { onDispose { ears?.stop() } }
    LaunchedEffect(barvis != null) { if (barvis != null) { if (listening && ears != null) listen() else if (how == null) runCatching { focus.requestFocus() } } }
    val text = BodyStyle.copy(fontSize = 15.sp, lineHeight = 21.sp)

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 14.dp).testTag("barvis"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The confirmation replaces the answer so both decisions fit in a docked card.
        val pending = miss
        if (pending != null) {
            Text("Send “${pending.line}” to the people who make Deivox, so he learns it? Only this line and what he made of it go out.", style = text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton("Send it", accent = Colors.accent, filled = true, onClick = {
                    host.send(pending)
                    miss = null
                    thanks = true
                    BarvisHome.last = null
                })
                AppButton("No", accent = Colors.dim, onClick = { miss = null; BarvisHome.last = null })
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Barvis", style = TitleStyle.copy(fontSize = 18.sp), modifier = Modifier.weight(1f))
            if (topic != null && onMinimize != null && !lit) {
                AppButton("Minimize", { onMinimize(topic) }, Modifier.testTag("barvis-minimize"))
            }
            IconButton(CloseGlyph, onClick = onClose, tint = Colors.dim, modifier = Modifier.semantics { contentDescription = "Close Barvis" })
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Dimens.corner)).background(Colors.well), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                BasicTextField(
                    words, { words = it.take(LONGEST); reply = null; trouble = null; heard = emptyList() }, readOnly = lit, singleLine = true, textStyle = NameStyle, cursorBrush = SolidColor(Colors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { ask(words, heard.isNotEmpty()) }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp).focusRequester(focus).testTag("barvis-words"),
                )
                if (words.isEmpty()) Text(if (lit) "Listening…" else BARVIS_ASKS, style = DimStyle.copy(color = if (lit) Colors.on else Colors.dim), modifier = Modifier.padding(horizontal = 13.dp, vertical = 15.dp))
            }
            if (words.isNotEmpty() && !lit) IconButton(CloseGlyph, onClick = { heard = emptyList(); words = ""; reply = null; trouble = null; miss = null; runCatching { focus.requestFocus() } }, tint = Colors.dim, modifier = Modifier.semantics { contentDescription = "Clear the words" })
            if (ears != null) IconButton(
                if (lit) StopGlyph else MicGlyph, onClick = { if (lit) ears.enough() else listen() }, tint = if (lit) Colors.on else Colors.accent,
                modifier = Modifier.testTag("barvis-mic").semantics { contentDescription = if (lit) "Done speaking" else "Speak" },
            )
        }
        if (lit) ears?.note?.let { Text(it, style = DimStyle) }
        trouble?.let { Text(it, style = text, modifier = Modifier.testTag("barvis-answer")) }
        val r = reply
        if (r != null) {
            r.title?.let { Text(it, style = NameStyle) }
            Text(r.text, style = text, modifier = Modifier.testTag("barvis-answer"))
            for (c in r.buttons) AppButton(c.label, accent = Colors.accent, filled = c.main, modifier = Modifier.fillMaxWidth(), onClick = {
                val t = c.tutorial
                val g = c.guide
                when {
                    t != null -> if (host.openTutorial(t)) onClose() else { trouble = "That tutorial isn't available here."; reply = null }
                    g != null -> if (host.openGuide(g)) onClose() else { trouble = "That guide isn't available here."; reply = null }
                    c.how != null -> reply = explain(c.how)
                    else -> run(c.steps, fromAnswer = true)
                }
            })
        }
        if (!lit && (r?.examples == true || r == null && trouble == null)) Examples(host.where) { words = it; ask(it) }
        if (!lit && words.isNotBlank() && r == null) AppButton("Ask Barvis", { ask(words, heard.isNotEmpty()) })
        if (!lit && ears != null) {
            for (other in heard.filter { it != words }) {
                AppButton(other, { words = other; ask(other, true) }, modifier = Modifier.fillMaxWidth())
            }
            Row {
                AppButton("Speech · $language", { regions = !regions })
                if (heard.isNotEmpty() || trouble != null) AppButton("Try again", { listen() })
            }
            if (regions) {
                Text("English speech region. Availability depends on your device.", style = DimStyle)
                for (tag in listOf("en-US","en-GB","en-AU","en-CA","en-IN","en-IE","en-NZ","en-ZA","en-NG","en-JM")) {
                    AppButton(tag, { ears.language = tag; language = tag; regions = false })
                }
            }
        }
        val last = BarvisHome.last
        when {
            thanks -> Text("Thank you. He learns from it", style = DimStyle)
            // Under an answer, or when he is opened again after he went somewhere else.
            last != null && !lit -> Text(
                if (r == null && trouble == null) "“${last.line.take(40)}” wasn't what I meant" else "That's not what I meant", style = DimStyle,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { miss = last }.padding(vertical = 10.dp).testTag("barvis-miss"),
            )
        }
    }
}

@Composable
private fun Examples(where: Where, onPick: (String) -> Unit) {
    val row = rememberScrollState()
    Row(Modifier.fillMaxWidth().scrollCues(row, vertical = false, color = Colors.panel).horizontalScroll(row), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (e in if (where == Where.Song) EXAMPLES_IN_SONG else EXAMPLES_IN_APP) AppButton(e, accent = Colors.text, onClick = { onPick(e) })
    }
}
