package org.paw.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import org.paw.app.MasterDesk
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import org.paw.app.model.MasterStyle
import org.paw.app.model.Mastering

// Mastering has the whole screen: what it should sound like, how much of it,
// and the song to listen to while choosing. Everything is heard at once and
// nothing is on the song until Apply.

private val CardShape = RoundedCornerShape(16.dp)

@Composable
internal fun MasteringPage(controller: SongController, onClose: () -> Unit) {
    var desk by remember(controller) { mutableStateOf<MasterDesk?>(null) }
    DisposableEffect(controller) {
        val opened = controller.openMasterDesk()
        desk = opened
        if (opened == null) onClose()
        onDispose { opened?.close() }
    }
    BackHandler(onBack = onClose)
    val d = desk
    BoxWithConstraints(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
        if (d == null) return@BoxWithConstraints
        var eq by remember(d) { mutableStateOf(d.choice.run { low != 0f || mid != 0f || high != 0f }) }
        val columns = if (maxWidth < COMPACT_WIDTH) 2 else 4
        if (maxHeight < SHORT_HEIGHT) Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Header(controller, d, onClose)
                Sounds(controller, d, eq, { eq = it }, 4, Modifier.weight(1f))
            }
            Column(Modifier.width(320.dp).fillMaxHeight().background(Colors.panel).verticalScroll(rememberScrollState()).padding(12.dp)) { Listen(controller, d, onClose) }
        } else Column(Modifier.fillMaxSize()) {
            Header(controller, d, onClose)
            Sounds(controller, d, eq, { eq = it }, columns, Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().background(Colors.panel).padding(horizontal = 16.dp, vertical = 10.dp)) { Listen(controller, d, onClose) }
        }
    }
}

@Composable
private fun Header(controller: SongController, desk: MasterDesk, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(CloseGlyph, onClick = onClose, size = 48.dp, modifier = Modifier.semantics { contentDescription = "Close mastering" })
        Text("Mastering", style = TitleStyle, modifier = Modifier.weight(1f).padding(start = 4.dp))
        // Louder always sounds better: this takes that out of the comparison.
        Toggle("Same volume", desk.sameVolume, Colors.warn, onClick = { desk.compareAtSameVolume(!desk.sameVolume) }, modifier = Modifier.padding(end = 8.dp))
    }
}

/** The choices: a song to match, the styles, the three-band EQ. */
@Composable
private fun Sounds(controller: SongController, desk: MasterDesk, eq: Boolean, onEq: (Boolean) -> Unit, columns: Int, modifier: Modifier) {
    val m = desk.choice
    val scroll = rememberScrollState()
    Column(modifier.fillMaxWidth().verticalScrollbar(scroll).verticalScroll(scroll).padding(horizontal = 12.dp)) {
        References(controller, desk)
        Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp).clip(CardShape).background(Colors.panel).border(1.dp, Colors.line, CardShape).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Toggle(if (m.on) "On" else "Off", m.on, Colors.green, onClick = { desk.choose(m.copy(on = !m.on)) }, modifier = Modifier.width(56.dp).testTag("mastering-switch"))
                Text(if (m.on) "Mastering" else "Hearing the mix", style = NameStyle, modifier = Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val plain = Mastering(on = m.on)
                AppButton("Reset", enabled = !m.sameChoices(plain), accent = Colors.dim, onClick = { desk.choose(plain); onEq(false) }, padding = 10.dp)
                HSpace(6.dp)
                Toggle("EQ", eq, Colors.accent, onClick = { onEq(!eq) }, modifier = Modifier.width(52.dp))
            }
            if (eq) {
                VSpace(6.dp)
                EqRow("Lows", m.low) { desk.choose(desk.choice.copy(low = it, on = true)) }
                EqRow("Mids", m.mid) { desk.choose(desk.choice.copy(mid = it, on = true)) }
                EqRow("Highs", m.high) { desk.choose(desk.choice.copy(high = it, on = true)) }
            }
            VSpace(10.dp)
            for (row in MasterStyle.entries.chunked(columns)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in row) StyleCard(s, m.reference == null && m.style == s, m.on, Modifier.weight(1f)) {
                        desk.choose(m.copy(style = s, reference = null, on = true))
                    }
                }
                VSpace(8.dp)
            }
            Text(m.reference?.let { "The balance and width of ${it.name}, at its loudness" } ?: m.style.line, style = DimStyle)
        }
    }
}

@Composable
private fun References(controller: SongController, desk: MasterDesk) {
    val m = desk.choice
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { controller.addReference(it) { ref -> desk.choose(desk.choice.copy(reference = ref, on = true)) } }
    }
    var deleting by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Colors.panel).border(1.dp, Colors.line, CardShape).padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Sound like another song", style = NameStyle)
                Text(if (controller.addingReference) "Listening to it…" else "Pick any song on your phone. Only its sound is kept", style = DimStyle)
            }
            HSpace(8.dp)
            AppButton("+ Song", enabled = !controller.addingReference, accent = Colors.accent, onClick = { picker.launch(arrayOf("*/*")) })
        }
        val asked = deleting
        if (asked != null) ConfirmRow(
            question = "Remove $asked?", confirmLabel = "Remove", onCancel = { deleting = null },
            onConfirm = {
                if (desk.choice.reference?.name == asked) desk.choose(desk.choice.copy(reference = null))
                controller.deleteReference(asked)
                deleting = null
            },
        ) else if (controller.masterReferences.isNotEmpty() || m.reference != null) {
            // One the song was matched to stays on offer, even when it was removed since.
            val all = controller.masterReferences.let { l -> m.reference?.takeIf { r -> l.none { it.name == r.name } }?.let { listOf(it) + l } ?: l }
            val chips = rememberScrollState()
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).scrollCues(chips, vertical = false, color = Colors.panel).horizontalScroll(chips),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                for (r in all) {
                    val on = m.reference?.name == r.name
                    Toggle(r.name, on, Colors.accent, onClick = { desk.choose(m.copy(reference = r.takeUnless { on }, on = true)) })
                    if (on) IconButton(TrashGlyph, onClick = { deleting = r.name }, tint = Colors.dim, modifier = Modifier.semantics { contentDescription = "Remove ${r.name}" })
                }
            }
        }
    }
}

@Composable
private fun StyleCard(style: MasterStyle, chosen: Boolean, on: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val color = StyleColors[style.ordinal]
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.height(92.dp).clip(shape).background(if (chosen && on) color.copy(alpha = 0.16f) else Colors.raised)
            .border(if (chosen) 2.dp else 1.dp, if (chosen) color.copy(alpha = if (on) 1f else 0.4f) else Colors.line, shape)
            .clickable(onClick = onPick).semantics { selected = chosen }.padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(34.dp)) { StyleGlyphs[style.ordinal](if (on) color else Colors.dim) }
        VSpace(8.dp)
        Text(style.title, style = NameStyle.copy(fontSize = 14.sp, color = if (chosen) Colors.text else Colors.dim), maxLines = 1)
    }
}

/** From -6 to +6 dB in half steps; the choice is made when the finger lifts. */
@Composable
private fun EqRow(label: String, db: Float, onSet: (Float) -> Unit) {
    var live by remember { mutableStateOf<Float?>(null) }
    val shown = live ?: db
    val most = Mastering.EQ_MOST
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = BodyStyle, modifier = Modifier.width(56.dp))
        MiniSlider(
            (shown + most) / (2 * most), { live = ((it * 2 * most - most) * 2).roundToInt() / 2f }, Modifier.weight(1f).testTag("master-$label"), centerTick = true,
            onCommit = { live?.let(onSet); live = null }, onReset = { live = null; onSet(0f) },
        )
        HSpace(8.dp)
        ValueReadout(if (shown == 0f) "0 dB" else "%+.1f dB".format(shown), Modifier.width(72.dp), style = MonoStyle.copy(textAlign = TextAlign.End), onReset = { onSet(0f) })
    }
}

/** How much, how it stands, the song, and the way out. */
@Composable
private fun Listen(controller: SongController, desk: MasterDesk, onClose: () -> Unit) {
    val m = desk.choice
    var step by remember { mutableStateOf<Int?>(null) }
    val shown = step ?: m.step
    val color = if (m.reference != null) Colors.accent else StyleColors[m.style.ordinal]
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Intensity", style = NameStyle, modifier = Modifier.weight(1f))
        Text(Mastering.stepName(shown), style = MonoStyle)
    }
    MiniSlider(
        shown / Mastering.STEPS.toFloat(), { step = (it * Mastering.STEPS).roundToInt() }, Modifier.fillMaxWidth().testTag("master-intensity"), accent = color,
        onCommit = { step?.let { desk.choose(desk.choice.copy(step = it, on = true)) }; step = null },
        onReset = { step = null; desk.choose(desk.choice.copy(step = Mastering.NORMAL, on = true)) },
    )
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        for (i in 0..Mastering.STEPS) {
            val x = size.width * i / Mastering.STEPS
            drawLine(if (i == shown) color else Colors.dim.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, if (i % 5 == 0) size.height else size.height * 0.6f), 1.5.dp.toPx())
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Text("Light", style = DimStyle.copy(fontSize = 11.sp), modifier = Modifier.weight(1f))
        Text("Normal", style = DimStyle.copy(fontSize = 11.sp), modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Text("Heavy", style = DimStyle.copy(fontSize = 11.sp), modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
    VSpace(8.dp)
    Standing(controller, desk)
    VSpace(4.dp)
    Player(controller)
    VSpace(8.dp)
    AppButton(
        when {
            desk.working -> "Finding the right loudness…"
            !desk.changed -> "This is on your song"
            else -> "Apply"
        },
        enabled = desk.ready, accent = Colors.accent, filled = true, modifier = Modifier.fillMaxWidth().testTag("master-apply"), height = 50.dp, fontSize = 15.sp,
        onClick = { if (desk.apply()) onClose() },
    )
}

/** What is known about the loudness, or what is being done about it. */
@Composable
private fun Standing(controller: SongController, desk: MasterDesk) {
    val f = desk.found
    val mix = desk.mixLufs
    val error = desk.error ?: controller.message
    Column(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalArrangement = Arrangement.Center) {
        when {
            error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, style = DimStyle.copy(color = Colors.warn), modifier = Modifier.weight(1f))
                if (desk.error != null) AppButton("Again", onClick = { desk.retry() }, accent = Colors.dim, padding = 10.dp)
            }
            mix == null && desk.working -> Text(if (desk.outdated) "The mix has changed since. Listening to it again…" else "Listening to your mix…", style = DimStyle)
            !desk.choice.on -> Text("Your mix as it is" + (mix?.let { ", at %.1f LUFS".format(it + desk.faderDb) } ?: ""), style = DimStyle)
            f == null -> Text("You can listen already. The exact level follows…", style = DimStyle)
            else -> {
                Text(
                    (mix?.let { "%.1f to ".format(it + desk.faderDb) } ?: "") + "%.1f LUFS, peaks at %.1f dB".format(f.mastering.lufs!! + desk.faderDb, f.mastering.peakDb!! + desk.faderDb),
                    style = MonoStyle.copy(color = Colors.text),
                )
                if (!f.onTarget) Text("As loud as this mix goes cleanly. Turn down its loudest sound for more", style = DimStyle)
            }
        }
    }
}

@Composable
private fun Player(controller: SongController) {
    val end = controller.song.endFrame.coerceAtLeast(1)
    val rate = controller.song.sampleRate
    var live by remember { mutableStateOf<Float?>(null) }
    val at = live ?: (controller.playheadFrame / end.toFloat()).coerceIn(0f, 1f)
    val playing = controller.status.transport != TRANSPORT_STOPPED
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(if (playing) PauseGlyph else PlayGlyph, onClick = { controller.playPause() }, size = 48.dp, glyphSize = 24.dp, modifier = Modifier.semantics { contentDescription = if (playing) "Pause" else "Play" })
        HSpace(4.dp)
        Text(formatTime((at * end).toLong(), rate), style = MonoDimStyle)
        HSpace(8.dp)
        MiniSlider(at, { live = it }, Modifier.weight(1f).testTag("master-seek"), onCommit = { live?.let { controller.seek((it * end).toLong()) }; live = null })
        HSpace(8.dp)
        Text(formatTime(end, rate), style = MonoDimStyle)
    }
    MeterBar(controller.masterPeak, Modifier.fillMaxWidth(), hold = controller.meterHold, thickness = 4.dp)
}

private val StyleColors = listOf(
    Color(0xFF9E8CFF), Color(0xFFFF6F61), Color(0xFF45A6F5), Color(0xFFF2913C), Color(0xFF5DBB63), Color(0xFF38BCCB), Color(0xFFE3C547), Color(0xFFEE6BB0),
)

/** Drawn like the app's other signs: what each style does to a sound. */
private val StyleGlyphs: List<Glyph> = listOf(
    // Balanced: even bars.
    { c -> for ((i, h) in listOf(0.5f, 0.7f, 0.6f, 0.7f, 0.5f).withIndex()) bar(c, 0.14f + 0.18f * i, h) },
    // Loud: all the way up.
    { c -> for ((i, h) in listOf(0.7f, 1f, 0.9f, 1f, 0.8f).withIndex()) bar(c, 0.14f + 0.18f * i, h, 0.14f) },
    // Clarity: a spark.
    { c -> strokePath(c, 0.5f, 0.06f, 0.59f, 0.41f, 0.94f, 0.5f, 0.59f, 0.59f, 0.5f, 0.94f, 0.41f, 0.59f, 0.06f, 0.5f, 0.41f, 0.41f, 0.5f, 0.06f) },
    // Tape: two reels and what runs between them.
    { c ->
        for (x in listOf(0.27f, 0.73f)) { drawCircle(c, size.width * 0.2f, Offset(size.width * x, size.height * 0.42f), style = androidx.compose.ui.graphics.drawscope.Stroke(size.width * 0.075f)); drawCircle(c, size.width * 0.05f, Offset(size.width * x, size.height * 0.42f)) }
        strokePath(c, 0.14f, 0.58f, 0.3f, 0.86f, 0.7f, 0.86f, 0.86f, 0.58f)
    },
    // Natural: a leaf.
    { c ->
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(size.width * 0.2f, size.height * 0.8f)
            cubicTo(size.width * 0.05f, size.height * 0.3f, size.width * 0.45f, size.height * 0.1f, size.width * 0.88f, size.height * 0.12f)
            cubicTo(size.width * 0.9f, size.height * 0.55f, size.width * 0.7f, size.height * 0.95f, size.width * 0.2f, size.height * 0.8f)
        }
        drawPath(p, c, style = androidx.compose.ui.graphics.drawscope.Stroke(size.width * 0.075f))
        strokePath(c, 0.1f, 0.92f, 0.62f, 0.4f)
    },
    // Wide: out to both sides.
    { c -> strokePath(c, 0.24f, 0.28f, 0.05f, 0.5f, 0.24f, 0.72f); strokePath(c, 0.76f, 0.28f, 0.95f, 0.5f, 0.76f, 0.72f); strokePath(c, 0.05f, 0.5f, 0.38f, 0.5f); strokePath(c, 0.62f, 0.5f, 0.95f, 0.5f) },
    // Cinema: a wide screen and its beam.
    { c -> strokePath(c, 0.06f, 0.2f, 0.94f, 0.2f, 0.94f, 0.66f, 0.06f, 0.66f, 0.06f, 0.2f); strokePath(c, 0.3f, 0.86f, 0.7f, 0.86f); strokePath(c, 0.2f, 0.52f, 0.4f, 0.36f, 0.55f, 0.5f, 0.68f, 0.4f, 0.8f, 0.52f) },
    // Punch: a hit and its waves.
    { c -> drawCircle(c, size.width * 0.14f); for (a in 0 until 8) { val r = Math.PI * a / 4; val x = kotlin.math.cos(r).toFloat(); val y = kotlin.math.sin(r).toFloat(); strokePath(c, 0.5f + 0.28f * x, 0.5f + 0.28f * y, 0.5f + 0.46f * x, 0.5f + 0.46f * y) } },
)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.bar(c: Color, x: Float, h: Float, w: Float = 0.1f) =
    drawLine(c, Offset(size.width * x, size.height * (0.5f - h / 2.3f)), Offset(size.width * x, size.height * (0.5f + h / 2.3f)), size.width * w, androidx.compose.ui.graphics.StrokeCap.Round)
