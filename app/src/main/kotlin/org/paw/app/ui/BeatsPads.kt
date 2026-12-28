package org.paw.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.paw.app.SongController
import org.paw.app.model.Pattern
import org.paw.app.model.Sample

// The kit as pads to play by hand. A pad fires the moment a finger lands,
// each pad takes its own fingers, so two sounds hit together play together.
// While the pattern previews, each pad lights faintly as the grid plays it.

private val PadShape = RoundedCornerShape(14.dp)

@Composable
internal fun BeatsPads(
    controller: SongController,
    trackId: Int,
    samples: List<Sample>,
    pattern: Pattern?,
    columns: Int,
    modifier: Modifier = Modifier,
    chosen: Int? = null,
    onTouch: (Int) -> Unit = {},
) {
    val color = controller.song.track(trackId)?.let { trackColor(it) } ?: trackColor(trackId)
    val rows = samples.chunked(columns)
    val step by remember(controller, pattern) { derivedStateOf { playingStep(controller, pattern) } }
    val hitsNow = remember(pattern, step) {
        if (pattern == null || step < 0) emptySet()
        else pattern.hits.filter { pattern.stepOf(it.tick) == step }.mapTo(HashSet()) { it.sample }
    }
    Column(
        modifier.padding(Dimens.gap),
        verticalArrangement = Arrangement.spacedBy(Dimens.gap),
    ) {
        for (row in rows) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.gap)) {
                for (s in row) {
                    Pad(
                        s.name, if (s.id in hitsNow) step else -1, color, s.id == chosen, Modifier.weight(1f).fillMaxHeight().testTag("pad-${s.id}"),
                        onHit = { at -> onTouch(s.id); controller.padDown(trackId, s.id, at) }, onRelease = { at -> controller.padUp(trackId, s.id, at) },
                    )
                }
                // A short last row keeps its pads the size of the others.
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** The grid step the preview is on, or -1. */
private fun playingStep(controller: SongController, p: Pattern?): Int {
    if (p == null || controller.previewing != p.id) return -1
    val frame = controller.previewFrame
    if (frame < 0) return -1
    val tick = (frame / controller.song.framesPerTick).toLong()
    return ((tick % p.lengthTicks) / p.ticksPerStep).toInt()
}

@Composable
private fun Pad(name: String, sequencedAt: Int, color: Color, chosen: Boolean, modifier: Modifier, onHit: (Long) -> Unit, onRelease: (Long) -> Unit) {
    val flash = remember { Animatable(0f) }
    val pulse = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val hit by rememberUpdatedState(onHit)
    val release by rememberUpdatedState(onRelease)
    LaunchedEffect(sequencedAt) {
        if (sequencedAt >= 0) {
            pulse.snapTo(1f)
            pulse.animateTo(0f, tween(260))
        }
    }
    BoxWithConstraints(
        modifier
            .clip(PadShape)
            .drawBehind {
                // Struck: the track's colour, fading out; played by the grid:
                // a faint wash of it.
                val base = lerp(Colors.raised, color, pulse.value * 0.4f)
                drawRect(lerp(base, color, flash.value))
            }
            .then(if (chosen) Modifier.border(1.5.dp, color, PadShape) else Modifier)
            .semantics { contentDescription = name; onClick { hit(android.os.SystemClock.uptimeMillis()); true } }
            .pointerInput(Unit) {
                awaitEachGesture {
                    hit(awaitFirstDown(requireUnconsumed = false).uptimeMillis)
                    scope.launch { flash.snapTo(1f) }
                    // A second finger on the same pad strikes it again, so
                    // two fingers can roll on one sound.
                    do {
                        val event = awaitPointerEvent()
                        event.changes.firstOrNull { it.changedToDown() }?.let {
                            hit(it.uptimeMillis)
                            scope.launch { flash.snapTo(1f) }
                        }
                        val up = event.changes.none { it.pressed }
                        if (up) release(event.changes.firstOrNull()?.uptimeMillis ?: android.os.SystemClock.uptimeMillis())
                    } while (!up)
                    scope.launch { flash.animateTo(0f, tween(220)) }
                }
            }
            .padding(horizontal = 10.dp),
    ) {
        // A tall pad wears its name at the top, a short one in the middle.
        val tall = maxHeight >= 72.dp && maxWidth >= 110.dp
        Text(
            name,
            style = NameStyle.copy(color = if (flash.value > 0.5f) Colors.bg else Colors.text, fontSize = if (maxWidth < 110.dp) 13.sp else 16.sp, lineHeight = if (maxWidth < 110.dp) 15.sp else 20.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = if (tall) Modifier.align(Alignment.TopStart).padding(top = 12.dp)
            else Modifier.align(Alignment.Center),
        )
    }
}
