package org.paw.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.SongController
import org.paw.app.model.Pattern
import org.paw.app.model.Sample

// The step grid of Beats mode: a row for each sound, its name in front.

private val LabelShape = RoundedCornerShape(Dimens.corner)
/** The beat numbers over the grid. */
internal val BeatsHeadH = 20.dp
private const val FIT_STEPS = 16
private val CELL_MAX = 64.dp

/**
 * The grid of [pattern] over [samples]. Rows
 * grow from [rowMin] to [rowMax] to fill the height and scroll past it. With
 * no pattern the grid is an empty bar of 4/4 and the first tap on it makes the
 * pattern, through [onFirstStep].
 */
@Composable
internal fun BeatsSteps(
    controller: SongController,
    trackId: Int,
    samples: List<Sample>,
    pattern: Pattern?,
    rowMin: Dp,
    rowMax: Dp,
    onFirstStep: (sampleId: Int, step: Int) -> Unit,
    modifier: Modifier = Modifier,
    onTouch: (Int) -> Unit = {},
    desktop: Boolean = false,
    chosen: Int? = null,
) {
    val color = controller.song.track(trackId)?.let { trackColor(it) } ?: trackColor(trackId)
    BoxWithConstraints(modifier) {
        val n = samples.size.coerceAtLeast(1)
        val rowH = ((maxHeight - BeatsHeadH - Dimens.gap) / n).coerceIn(rowMin, rowMax)
        val p = pattern ?: Pattern(id = -1, name = "")
        val labelW = if (desktop) 148.dp else BeatsLabelW
        val gridW = maxWidth - labelW - Dimens.gap * 2
        // Show a whole bar, and a second when it fits at a comfortable size.
        val cellW = if (desktop) (gridW / p.steps.coerceIn(1, 32)).coerceIn(26.dp, 46.dp)
            else (gridW / p.steps.coerceIn(1, FIT_STEPS)).coerceAtMost(CELL_MAX)
        val hScroll = rememberScrollState()
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().height(BeatsHeadH)) {
                Box(Modifier.width(labelW + Dimens.gap * 3 / 2).fillMaxHeight().padding(start = Dimens.gap), contentAlignment = Alignment.CenterStart) {
                    if (desktop) Text("Sound", style = NumberDimStyle.copy(fontSize = 11.sp))
                }
                Box(Modifier.weight(1f).horizontalScroll(hScroll)) { BeatNumbers(p, cellW) }
            }
            val vScroll = rememberScrollState()
            Row(Modifier.fillMaxWidth().scrollCues(vScroll, vertical = true).verticalScroll(vScroll)) {
                Column(Modifier.padding(start = Dimens.gap, end = Dimens.gap / 2)) {
                    for (s in samples) {
                        AuditionLabel(s.name, rowH, color, labelW, selected = desktop && chosen == s.id) { onTouch(s.id); controller.triggerSample(trackId, s.id) }
                    }
                }
                Box(
                    Modifier.weight(1f).scrollCues(hScroll, vertical = false)
                        .horizontalScroll(hScroll).padding(end = Dimens.gap),
                ) {
                    StepCells(controller, samples, p, real = pattern != null, cellW, rowH, color, onFirstStep, desktop)
                }
            }
        }
    }
}

/** A sound's name at the head of its row; touching it plays the sound. */
@Composable
private fun AuditionLabel(name: String, rowH: Dp, color: Color, labelW: Dp, selected: Boolean, onHit: () -> Unit) {
    var down by remember { mutableStateOf(false) }
    val hit by rememberUpdatedState(onHit)
    Box(
        Modifier
            .padding(vertical = 3.dp)
            .width(labelW)
            .height(rowH - 6.dp)
            .clip(LabelShape)
            .background(if (down) color else if (selected) color.copy(alpha = 0.18f) else Colors.raised)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    hit()
                    down = true
                    waitForUpOrCancellation()
                    down = false
                }
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            name,
            style = NameStyle.copy(color = if (down) Colors.bg else Colors.text, fontSize = 13.sp, lineHeight = 15.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Where each group of beats starts within a bar: 0, 2, 4 for 2+2+3. */
private fun groupStarts(p: Pattern): Set<Int> = p.grouping.runningFold(0) { a, g -> a + g }.dropLast(1).toSet()

@Composable
private fun BeatNumbers(p: Pattern, cellW: Dp) {
    val groups = groupStarts(p)
    Row(Modifier.height(BeatsHeadH), verticalAlignment = Alignment.CenterVertically) {
        for (bar in 0 until p.bars) for (beat in 0 until p.beats) {
            // A bar starts with its own number; inside a bar the beats count.
            val label = if (beat == 0 && p.bars > 1) "${bar + 1}." else "${beat + 1}"
            Text(
                label,
                style = NumberDimStyle.copy(
                    fontSize = 11.sp,
                    color = when {
                        beat == 0 -> Colors.text
                        beat in groups -> Colors.dim
                        else -> Colors.dim.copy(alpha = 0.55f)
                    },
                ),
                modifier = Modifier.width(cellW * p.stepsPerBeat).padding(start = 4.dp),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun StepCells(
    controller: SongController,
    samples: List<Sample>,
    p: Pattern,
    real: Boolean,
    cellW: Dp,
    rowH: Dp,
    color: Color,
    onFirstStep: (Int, Int) -> Unit,
    desktop: Boolean,
) {
    val steps = p.steps
    val on = remember(p.hits, p.ticksPerStep, samples) {
        samples.map { s -> p.hits.filter { it.sample == s.id }.map { p.stepOf(it.tick) }.toSet() }
    }
    val groups = groupStarts(p)
    val bounds = p.grouping.runningFold(0) { a, g -> a + g }
    val song = controller.song
    val first by rememberUpdatedState(onFirstStep)

    Canvas(
        Modifier
            .width(cellW * steps)
            .height(rowH * samples.size)
            .testTag(if (desktop) "desktop-beat-grid" else "beat-grid")
            .pointerInput(p.id, real, samples, on, cellW, rowH, desktop, steps) {
                fun edit(pos: Offset, erase: Boolean) {
                    val col = (pos.x / cellW.toPx()).toInt()
                    val row = (pos.y / rowH.toPx()).toInt()
                    val s = samples.getOrNull(row) ?: return
                    if (pos.x < 0f || pos.y < 0f || col !in 0 until steps) return
                    if (real) {
                        if (!erase || col in on[row]) controller.setStep(p.id, s.id, col, !erase && col !in on[row])
                    } else if (!erase) first(s.id, col)
                }
                if (desktop) {
                    awaitEachGesture {
                        val down = awaitGridDown()
                        val erase = currentEvent.buttons.isSecondaryPressed
                        down.consume()
                        val up = waitForUpOrCancellation()
                        if (up != null) {
                            up.consume()
                            edit(down.position, erase)
                        }
                    }
                } else detectTapGestures { pos -> edit(pos, false) }
            },
    ) {
        // Read here, in drawing, so the moving step redraws the grid
        // without recomposing it.
        val playStep = if (real && controller.previewing == p.id && controller.previewFrame >= 0) {
            val tick = (controller.previewFrame / song.framesPerTick).toLong()
            ((tick % p.lengthTicks) / p.ticksPerStep).toInt()
        } else -1
        val cw = cellW.toPx()
        val rh = rowH.toPx()
        val inset = (if (desktop) 4.dp else 3.dp).toPx()
        val radius = CornerRadius(4.dp.toPx())
        for (col in 0 until steps) {
            val beatInBar = (col / p.stepsPerBeat) % p.beats
            val beatStart = col % p.stepsPerBeat == 0
            val groupIdx = bounds.indexOfLast { it <= beatInBar }
            // Alternate shading per group, so 2+2+3 reads at a glance.
            if ((if (desktop) beatInBar else groupIdx) % 2 == 1) {
                drawRect(Colors.panel, Offset(col * cw, 0f), Size(cw, size.height))
            }
            if (col == playStep) {
                drawRect(color.copy(alpha = 0.16f), Offset(col * cw, 0f), Size(cw, size.height))
            }
            if (beatStart && col > 0) {
                val barStart = beatInBar == 0
                val ink = when {
                    barStart -> Colors.dim
                    beatInBar in groups -> Colors.line
                    else -> Colors.line.copy(alpha = 0.5f)
                }
                drawLine(ink, Offset(col * cw, 0f), Offset(col * cw, size.height), strokeWidth = if (barStart) 2.dp.toPx() else 1f)
            }
            for (row in samples.indices) {
                val hit = col in on[row]
                val ink = when {
                    hit && col == playStep -> Colors.text
                    hit -> color
                    desktop && beatInBar % 2 == 1 -> Colors.up
                    beatStart -> Colors.raised
                    else -> Colors.raised.copy(alpha = 0.7f)
                }
                drawRoundRect(
                    ink,
                    topLeft = Offset(col * cw + inset, row * rh + inset),
                    size = Size(cw - 2 * inset, rh - 2 * inset),
                    cornerRadius = radius,
                )
            }
        }
    }
}
