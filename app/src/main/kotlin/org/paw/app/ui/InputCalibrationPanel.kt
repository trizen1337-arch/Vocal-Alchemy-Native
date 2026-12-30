package org.paw.app.ui

import android.os.SystemClock
import androidx.annotation.Keep
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED
import kotlin.math.log10
import kotlin.math.roundToInt

@Keep
private object InputCalibrationBridge {
    external fun begin(quiet: Boolean): String
    external fun status(): String
    external fun version(): Long
    external fun finish(version: Long): String
    external fun cancel()
    external fun peak(): Float
    external fun inputLost(version: Long): Boolean
}

private enum class CalibrationStep { Start, CountQuiet, Quiet, Ready, CountPerformance, Performance, Result, Failed }

@Composable
internal fun InputCalibrationPanel(controller: SongController) {
    val st = controller.status
    val idle = st.transport == TRANSPORT_STOPPED && !st.recording && !st.recPending && !controller.latencyTesting
    var open by remember(controller) { mutableStateOf(false) }
    var step by remember(controller) { mutableStateOf(CalibrationStep.Start) }
    var message by remember(controller) { mutableStateOf("") }
    var version by remember(controller) { mutableStateOf(0L) }
    var deadline by remember(controller) { mutableStateOf(0L) }
    var countdown by remember(controller) { mutableStateOf(3) }
    var inputPeak by remember(controller) { mutableStateOf(0f) }
    var resultRoute by remember(controller) { mutableStateOf(controller.latencyInput to controller.activeOutputRoute) }

    fun fail(reason: String) {
        InputCalibrationBridge.cancel()
        controller.calibratingInput = false
        message = reason
        step = CalibrationStep.Failed
    }

    fun start(quiet: Boolean) {
        val problem = InputCalibrationBridge.begin(quiet)
        if (problem.isNotEmpty()) {
            fail(problem)
            return
        }
        version = InputCalibrationBridge.version()
        deadline = SystemClock.elapsedRealtime() + 8_000
        step = if (quiet) CalibrationStep.Quiet else CalibrationStep.Performance
    }

    fun explainChange() = if (InputCalibrationBridge.inputLost(version) || controller.status.deviceLost)
        "Microphone capture was interrupted. Reconnect the input and retry."
    else "The audio state changed. Start a fresh calibration."

    fun prepare(quiet: Boolean) {
        countdown = 3
        if (quiet) controller.calibratingInput = true
        step = if (quiet) CalibrationStep.CountQuiet else CalibrationStep.CountPerformance
    }

    if (open) {
        val preparing = step == CalibrationStep.CountQuiet || step == CalibrationStep.CountPerformance
        LaunchedEffect(preparing) {
            if (preparing) {
                val quiet = step == CalibrationStep.CountQuiet
                for (remaining in 3 downTo 1) {
                    countdown = remaining
                    delay(1000)
                }
                if (quiet) {
                    val until = SystemClock.elapsedRealtime() + 5000
                    while (!controller.status.inputOpen && controller.calibratingInput &&
                        SystemClock.elapsedRealtime() < until) delay(50)
                    if (controller.calibratingInput && controller.status.inputOpen) start(true)
                    else fail("Microphone unavailable. Check permission and reconnect the selected input.")
                } else if (InputCalibrationBridge.version() == version) start(false)
                else fail(explainChange())
            }
        }
        DisposableEffect(controller) {
            onDispose {
                InputCalibrationBridge.cancel()
                controller.calibratingInput = false
            }
        }
        LaunchedEffect(controller) {
            while (true) {
                inputPeak = if (controller.status.inputOpen && !controller.status.deviceLost)
                    InputCalibrationBridge.peak().takeIf { it.isFinite() } ?: 0f else 0f
                if (step == CalibrationStep.Quiet || step == CalibrationStep.Ready ||
                    step == CalibrationStep.Performance) {
                    val status = InputCalibrationBridge.status()
                    val interrupted = controller.status.deviceLost || status.startsWith("Microphone capture was interrupted")
                    if (interrupted) {
                        fail("Microphone capture was interrupted. Reconnect the input and retry.")
                    } else if (InputCalibrationBridge.version() != version) {
                        fail(explainChange())
                    } else if (step == CalibrationStep.Quiet || step == CalibrationStep.Performance) {
                        when (status) {
                            "quiet ready" -> {
                                step = CalibrationStep.Ready
                                deadline = SystemClock.elapsedRealtime() + 20_000
                            }
                            "complete" -> {
                                val expectedVersion = version
                                val report = withContext(Dispatchers.Default) { InputCalibrationBridge.finish(expectedVersion) }
                                if (report.isEmpty() || InputCalibrationBridge.version() != expectedVersion)
                                    fail(explainChange())
                                else {
                                    resultRoute = controller.latencyInput to controller.activeOutputRoute
                                    message = report
                                    step = CalibrationStep.Result
                                    controller.calibratingInput = false
                                }
                            }
                            "capturing" -> if (SystemClock.elapsedRealtime() >= deadline)
                                fail("Calibration did not receive enough microphone audio. Check the selected input and retry.")
                            else -> fail(status)
                        }
                    } else if (step == CalibrationStep.Ready) {
                        if (status != "quiet ready") fail(status)
                        else if (SystemClock.elapsedRealtime() >= deadline) fail("Calibration timed out. Measure quiet again.")
                    }
                }
                if (step == CalibrationStep.Result &&
                    resultRoute != (controller.latencyInput to controller.activeOutputRoute))
                    fail("The audio route changed. Start a fresh calibration.")
                delay(100)
            }
        }
    }

    VSpace(10.dp)
    PanelGroup {
        if (!open) {
            AppButton("Calibrate Input", enabled = idle, accent = Colors.accent,
                onClick = { open = true; step = CalibrationStep.Start },
                modifier = Modifier.fillMaxWidth(), height = 48.dp)
        } else {
            val instructions = when (step) {
                CalibrationStep.Start -> "Stop playback and turn off Hear yourself. When the countdown ends, stay quiet for two seconds."
                CalibrationStep.CountQuiet -> "Quiet measurement starts in $countdown"
                CalibrationStep.Quiet -> "Listening now. Stay quiet."
                CalibrationStep.Ready -> "Get ready. After the countdown, sing or play at your usual level for three seconds."
                CalibrationStep.CountPerformance -> "Performance starts in $countdown"
                CalibrationStep.Performance -> "Sing or play now, including the loudest part."
                CalibrationStep.Result, CalibrationStep.Failed -> message
            }
            val db = if (inputPeak > 0f) (20 * log10(inputPeak.toDouble())).roundToInt().coerceAtLeast(-80) else -80
            val meter = if (!st.inputOpen || st.deviceLost) "unavailable" else if (db == -80) "below -80 dBFS" else "$db dBFS"
            Text("Live input level · $meter", style = BodyStyle)
            LinearProgressIndicator(progress = { ((db + 80) / 80f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text(instructions, style = BodyStyle)
            if (step == CalibrationStep.Start || step == CalibrationStep.Failed || step == CalibrationStep.Ready || step == CalibrationStep.Result) {
                val label = when (step) {
                    CalibrationStep.Ready -> "Measure performance"
                    CalibrationStep.Result -> "Retry calibration"
                    else -> "Measure quiet"
                }
                AppButton(label, enabled = idle, accent = Colors.accent, onClick = { prepare(step != CalibrationStep.Ready) },
                    modifier = Modifier.fillMaxWidth(), height = 48.dp)
            }
            AppButton(if (step == CalibrationStep.Result) "Close calibration" else "Cancel calibration",
                accent = Colors.accent, onClick = { open = false },
                modifier = Modifier.fillMaxWidth(), height = 48.dp)
        }
    }
}
