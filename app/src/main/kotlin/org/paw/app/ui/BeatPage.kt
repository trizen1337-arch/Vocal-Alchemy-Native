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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.BeatRoom
import org.paw.app.model.BEAT_PARTS
import org.paw.app.model.BeatLayer
import org.paw.app.model.BeatLength
import org.paw.app.model.BeatMood
import org.paw.app.model.BeatStyle
import org.paw.app.model.HUMAN_BODY_KIT
import org.paw.app.model.BEATBOX_KIT
import org.paw.app.model.Blend
import org.paw.app.model.MadeBeat
import org.paw.app.model.NOTE_NAMES
import org.paw.app.model.Scale
import org.paw.app.model.Sky
import org.paw.app.model.SkyRecipe
import org.paw.app.model.Voice
import org.paw.app.model.barStartFrame
import org.paw.app.model.held
import org.paw.app.model.node
import org.paw.app.model.roomWord

// "Make a beat": pick a style, hear a whole beat, roll the part that isn't
// right, and open the one that is. What it plays is what opens.

@Composable
fun BeatPage(room: BeatRoom, onOpen: () -> Unit, onClose: () -> Unit, /** Null when nobody is signed in to share it. */ onShare: (() -> Unit)? = null) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val short = maxHeight < SHORT_HEIGHT
        Column(Modifier.fillMaxSize().widthIn(max = if (short) 1000.dp else 560.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(CloseGlyph, onClick = onClose, size = 48.dp, modifier = Modifier.semantics { contentDescription = "Close Make a beat" })
                Text("Make a beat", style = TitleStyle, modifier = Modifier.weight(1f).padding(start = 4.dp))
                if (room.canGoOn) AppButton("Forward", onClick = { room.on() }, accent = Colors.dim, modifier = Modifier.padding(end = 6.dp).testTag("beat-on"))
                if (room.canGoBack) AppButton("The one before", onClick = { room.back() }, accent = Colors.dim, modifier = Modifier.padding(end = 8.dp).testTag("beat-back"))
            }
            // Always in sight, however far down the thing was that was touched.
            Asked(room)
            if (short) Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) { TheBeat(room, 62.dp) }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) { Rolls(room); VSpace(10.dp); ShapeIt(room); VSpace(10.dp); OpenIt(room, onOpen, onShare); VSpace(12.dp) }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    TheBeat(room)
                    VSpace(16.dp)
                    Rolls(room)
                    VSpace(10.dp)
                    ShapeIt(room)
                    VSpace(12.dp)
                }
                Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) { OpenIt(room, onOpen, onShare) }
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
                    val color = trackColor(t)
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
                        for (h in p.hits) mark(h.tick, 60f, ((h.sample - 1) / 15f).coerceAtMost(1f))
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
        roll("Another", if (room.recipe.locks.isEmpty()) "A new beat" else "New around what is locked", "beat-another", Modifier.weight(1f)) { room.another() }
        roll("Close variation", "The same beat, played a little differently", "beat-variation", Modifier.weight(1f)) { room.variation() }
    }
    VSpace(10.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        roll("New melody", if (BeatLayer.Melody in room.recipe.locks) "Locked" else "The drums and chords stay", "beat-melody", Modifier.weight(1f)) { room.newMelody() }
        roll("New drums", if (BeatLayer.Drums in room.recipe.locks) "Locked" else "The melody and chords stay", "beat-drums", Modifier.weight(1f)) { room.newDrums() }
    }
    VSpace(14.dp)
    val lengths = if (room.recipe.engine == 1) listOf(BeatLength.Short to "Short", BeatLength.Full to "Full song") else listOf(BeatLength.Loop to "Loop", BeatLength.Short to "Short", BeatLength.Full to "Full song", BeatLength.Long to "Long")
    Segmented(lengths.map { it.second }, lengths.indexOfFirst { it.first == room.recipe.length }, { room.length(lengths[it].first) }, Modifier.fillMaxWidth().testTag("beat-length"))
}

private fun namesOf(all: Collection<BeatLayer>) = all.sortedBy { it.ordinal }.map { it.partName().lowercase() }.let { if (it.size < 2) it.joinToString() else it.dropLast(1).joinToString(", ") + " and " + it.last() }
private fun BeatLayer.partName() = if (this == BeatLayer.Form) "Arrangement" else name

/** Something that is locked would have to move: it doesn't, until somebody says so. */
@Composable
private fun Asked(room: BeatRoom) {
    val a = room.asking ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).card().padding(14.dp).testTag("beat-asks")) {
        Text("This would change your locked ${namesOf(a.locked)}.", style = NameStyle)
        VSpace(10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Keep it as it is", onClick = { room.answer(false) }, modifier = Modifier.testTag("beat-asks-no"))
            AppButton("Change it", onClick = { room.answer(true) }, accent = Colors.warn, modifier = Modifier.testTag("beat-asks-yes"))
        }
    }
    VSpace(12.dp)
}

/** Everything that can be turned, folded away: one tap still makes a whole beat. */
@Composable
private fun ShapeIt(room: BeatRoom) {
    var open by rememberSaveable { mutableStateOf(false) }
    val r = room.recipe; val s = r.shape
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(Dimens.corner)).background(Colors.raised).clickable { open = !open }.padding(horizontal = 14.dp).semantics { stateDescription = if (open) "Open" else "Closed" }.testTag("beat-shape"), verticalAlignment = Alignment.CenterVertically) {
        Text("Shape it", style = NameStyle, modifier = Modifier.weight(1f)); Text(if (open) "Less" else "Mood, key, locks and more", style = DimStyle)
    }
    if (!open) return
    if (r.engine == 1) { VSpace(12.dp); Maker(room); return }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Group("Keep a part", "What is locked stays to the last note. New bass, chords or arrangement around it.") {
            for (l in BEAT_PARTS) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val on = l in r.locks; val held = l.node in r.held && !on
                Text(l.partName(), style = DimStyle.copy(color = Colors.text), modifier = Modifier.weight(1f))
                AppButton("New", onClick = { room.fresh(l) }, enabled = !on && !held, modifier = Modifier.testTag("beat-new-${l.name}"))
                Toggle(if (on) "Locked" else "Lock", on, Colors.accent, { room.lock(l) }, modifier = Modifier.testTag("beat-lock-${l.name}").semantics { contentDescription = "Lock ${l.partName().lowercase()}" })
            }
            if (r.locks.isNotEmpty()) Text("The key, tempo and arrangement stay with it.", style = DimStyle)
        }
        if (room.controller.kits.kit(HUMAN_BODY_KIT) != null) Group("Drum palette", if (BeatLayer.Drums in r.locks) "Unlock drums to change their sounds" else "Choose real body or vocal percussion") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton("Style kit", enabled = BeatLayer.Drums !in r.locks, filled = r.drumKit == null, modifier = Modifier.weight(1f).testTag("beat-kit-style"), onClick = { room.humanPercussion(false) })
                AppButton("Human percussion", enabled = BeatLayer.Drums !in r.locks, filled = r.drumKit == HUMAN_BODY_KIT, modifier = Modifier.weight(1f).testTag("beat-kit-human"), onClick = { room.humanPercussion(true) })
            }
            if (room.controller.kits.kit(BEATBOX_KIT) != null) AppButton("Vocal beatbox", enabled = BeatLayer.Drums !in r.locks, filled = r.drumKit == BEATBOX_KIT, modifier = Modifier.fillMaxWidth().testTag("beat-kit-beatbox"), onClick = { room.drumPalette(BEATBOX_KIT) })
        }
        Group("Mood", s.mood.line) { Chips(BeatMood.entries, s.mood, { it.title }, "mood") { room.shape(s.copy(mood = it)) } }
        Group("Energy", listOf("Very calm", "Calm", "As the style is", "Driving", "All out")[s.energy - 1]) { Segmented(listOf("1", "2", "3", "4", "5"), s.energy - 1, { room.shape(s.copy(energy = it + 1)) }, Modifier.fillMaxWidth().testTag("beat-energy")) }
        Group("Complexity", listOf("As plain as it gets", "Plain", "As the style is", "Busy", "A lot to hear")[s.complexity - 1]) { Segmented(listOf("1", "2", "3", "4", "5"), s.complexity - 1, { room.shape(s.copy(complexity = it + 1)) }, Modifier.fillMaxWidth().testTag("beat-complexity")) }
        val made = room.made; val bpm = s.bpm ?: made?.song?.tempoBpm?.toInt() ?: r.style.tempo.first
        Group("Tempo", if (s.bpm == null) "${r.style.title} is ${r.style.tempo.first} to ${r.style.tempo.last}" else null) {
            Row(verticalAlignment = Alignment.CenterVertically) { Stepper("$bpm BPM", { room.shape(s.copy(bpm = (bpm - 2).coerceAtLeast(40))) }, { room.shape(s.copy(bpm = (bpm + 2).coerceAtMost(240))) }); if (s.bpm != null) AppButton("Any", onClick = { room.shape(s.copy(bpm = null)) }, modifier = Modifier.padding(start = 10.dp)) }
        }
        Group("Key", null) { Chips(listOf<Int?>(null) + (0..11), s.key, { if (it == null) "Any" else NOTE_NAMES[it] }, "key") { room.shape(s.copy(key = it)) } }
        Group("Scale", s.scale?.let { null } ?: "What the style and the mood like") { Chips(listOf<Scale?>(null) + Scale.entries, s.scale, { it?.title ?: "Any" }, "scale") { room.shape(s.copy(scale = it)) } }
        Group("Room for a voice", if (s.voice == Voice.None) "Leaves the verses thinner for whoever sings on it" else made?.about?.crowd?.let { "${roomWord(it)}, by an estimate" }) { Segmented(Voice.entries.map { it.title }, s.voice.ordinal, { room.shape(s.copy(voice = Voice.entries[it])) }, Modifier.fillMaxWidth().testTag("beat-voice")) }
        Group("Blend with", s.blend?.let { b -> if (b.gifts.isEmpty()) "Nothing yet" else "${b.with.title} gives the ${b.gifts.joinToString(", ") { it.title }}. The drums' beat stays ${r.style.title}." } ?: "Another style gives its sounds, tunes or chords") {
            Chips(listOf<BeatStyle?>(null) + BeatStyle.entries.filter { it != r.style }, s.blend?.with, { it?.title ?: "Nothing" }, "blend") { w -> room.shape(s.copy(blend = w?.let { Blend(it, s.blend?.amount ?: 40) })) }
            s.blend?.let { b -> Segmented(listOf("A touch", "Some", "Half", "Most", "All"), (b.amount / 20 - 1).coerceIn(0, 4), { room.shape(s.copy(blend = b.copy(amount = 20 + it * 20))) }, Modifier.fillMaxWidth().testTag("beat-blend-amount")) }
        }
        Group("Close variation", "How much changes when you ask for one") { Segmented(listOf("A little", "Some", "A lot"), if (r.change < 35) 0 else if (r.change < 60) 1 else 2, { room.strength(listOf(25, 45, 75)[it]) }, Modifier.fillMaxWidth().testTag("beat-strength")) }
        Group("Harmonic Intelligence", s.sky?.recipe?.line ?: "Proportions, orbits and old scales as a guide. An experiment, off unless you turn it on.") {
            Chips(listOf<SkyRecipe?>(null) + SkyRecipe.entries, s.sky?.recipe, { it?.title ?: "Off" }, "sky") { k -> room.shape(s.copy(sky = k?.let { Sky(it, s.sky?.influence ?: 60) })) }
            s.sky?.let { k ->
                Segmented(listOf("A hint", "Some", "Strong", "Full"), (k.influence / 25 - 1).coerceIn(0, 3), { room.shape(s.copy(sky = k.copy(influence = 25 + it * 25))) }, Modifier.fillMaxWidth().testTag("beat-sky-amount"))
                for (line in k.recipe.about) Text(line, style = DimStyle.copy(fontSize = 12.sp, lineHeight = 16.sp))
                made?.about?.cents?.filter { it.second != 0 }?.takeIf { it.isNotEmpty() }?.let { c -> Text("Played on the nearest piano keys. Exact, they would lie ${c.joinToString(", ") { (r0, n) -> "$r0 ${if (n > 0) "+" else "−"}${kotlin.math.abs(n)}" }} cents away.", style = DimStyle.copy(fontSize = 12.sp, lineHeight = 16.sp)) }
            }
        }
        Maker(room)
    }
}

/** The one of before, for a number that somebody wrote down, and to hold the two against each other. */
@Composable
private fun Maker(room: BeatRoom) = Group("Maker", if (room.recipe.engine == 1) "The first one. A number from before comes to its beat here." else null) {
    Segmented(listOf("New", "First"), if (room.recipe.engine == 2) 0 else 1, { room.engine(if (it == 0) 2 else 1) }, Modifier.fillMaxWidth().testTag("beat-maker"))
}

@Composable
private fun Group(title: String, line: String?, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Column { Text(title, style = NameStyle, modifier = Modifier.semantics { heading() }); if (line != null) Text(line, style = DimStyle) }
    content()
}

@Composable
private fun <T> Chips(all: List<T>, chosen: T, title: (T) -> String, tag: String, onChoose: (T) -> Unit) {
    val scroll = rememberScrollState(); val here = keepInSight(scroll, chosen)
    Row(Modifier.fillMaxWidth().scrollCues(scroll, vertical = false).horizontalScroll(scroll).testTag("beat-$tag"), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (x in all) NameChip(title(x), x == chosen, if (x == chosen) here else Modifier) { onChoose(x) } }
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
private fun OpenIt(room: BeatRoom, onOpen: () -> Unit, onShare: (() -> Unit)?) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    val free = !room.making && !room.opening && !room.sharing && room.error == null
    if (onShare != null) AppButton(
        if (room.sharing) "Making its file…" else "Share as a beat", onClick = onShare, enabled = free,
        height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.weight(1f).testTag("beat-share"),
    )
    AppButton(
        if (room.making) "Making it…" else if (room.opening) "Opening it…" else "Open in the studio", onClick = onOpen, enabled = free, accent = Colors.accent, filled = true,
        height = Dimens.touchBig, fontSize = 15.sp, modifier = Modifier.weight(1f).testTag("beat-open"),
    )
}
