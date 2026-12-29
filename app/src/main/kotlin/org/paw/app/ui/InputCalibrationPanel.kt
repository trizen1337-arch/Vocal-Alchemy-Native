package org.paw.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.annotation.Keep
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.paw.app.SongController
import org.paw.app.TRANSPORT_STOPPED

@Keep
private object InputCalibrationBridge {
    external fun begin(quiet: Boolean): String
    external fun status(): String
    external fun version(): Long
    external fun finish(version: Long): String
    external fun cancel()
}

private enum class CalibrationStep { Start, Quiet, Ready, Performance, Result, Failed }

@Composable
internal fun InputCalibrationPanel(controller: SongController) {
    val context = LocalContext.current
    val st = controller.status
    val idle = st.transport == TRANSPORT_STOPPED && !st.recording && !st.recPending && !controller.latencyTesting
    var open by remember(controller) { mutableStateOf(false) }
    var step by remember(controller) { mutableStateOf(CalibrationStep.Start) }
    var message by remember(controller) { mutableStateOf("") }
    var version by remember(controller) { mutableStateOf(0L) }
    var deadline by remember(controller) { mutableStateOf(0L) }

    fun fail(reason: String) {
        InputCalibrationBridge.cancel()
        message = reason
        step = CalibrationStep.Failed
    }

    fun start(quiet: Boolean) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            fail("Allow microphone access in Android Settings, then reopen Studio.")
            return
        }
        val problem = InputCalibrationBridge.begin(quiet)
        if (problem.isNotEmpty()) {
            fail(problem)
            return
        }
        version = InputCalibrationBridge.version()
        deadline = SystemClock.elapsedRealtime() + 8_000
        step = if (quiet) CalibrationStep.Quiet else CalibrationStep.Performance
    }

    if (open) {
        DisposableEffect(controller) { onDispose { InputCalibrationBridge.cancel() } }
        LaunchedEffect(controller) {
            while (true) {
                if (step != CalibrationStep.Start && step != CalibrationStep.Failed) {
                    if (InputCalibrationBridge.version() != version) {
                        fail("The audio state changed. Start a fresh calibration.")
                    } else if (step == CalibrationStep.Quiet || step == CalibrationStep.Performance) {
                        when (val status = InputCalibrationBridge.status()) {
                            "quiet ready" -> step = CalibrationStep.Ready
                            "complete" -> {
                                val expectedVersion = version
                                val report = withContext(Dispatchers.Default) { InputCalibrationBridge.finish(expectedVersion) }
                                if (report.isEmpty() || InputCalibrationBridge.version() != expectedVersion)
                                    fail("Calibration was interrupted. Start a fresh calibration.")
                                else {
                                    message = report
                                    step = CalibrationStep.Result
                                }
                            }
                            "capturing" -> if (SystemClock.elapsedRealtime() >= deadline)
                                fail("Calibration did not receive enough microphone audio. Check the selected input and retry.")
                            else -> fail(status)
                        }
                    } else if (step == CalibrationStep.Ready) {
                        val status = InputCalibrationBridge.status()
                        if (status != "quiet ready") fail(status)
                    }
                }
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
                CalibrationStep.Start -> "Stop playback and stay quiet for two seconds."
                CalibrationStep.Quiet -> "Listening to the background…"
                CalibrationStep.Ready -> "Sing or play at your usual level for three seconds, including the loudest part."
                CalibrationStep.Performance -> "Listening to your performance…"
                CalibrationStep.Result, CalibrationStep.Failed -> message
            }
            Text(instructions, style = BodyStyle)
            if (step == CalibrationStep.Start || step == CalibrationStep.Failed || step == CalibrationStep.Ready) {
                AppButton(if (step == CalibrationStep.Ready) "Measure performance" else "Measure quiet",
                    enabled = idle, accent = Colors.accent, onClick = { start(step != CalibrationStep.Ready) },
                    modifier = Modifier.fillMaxWidth(), height = 48.dp)
            }
            AppButton(if (step == CalibrationStep.Result) "Close calibration" else "Cancel calibration",
                accent = Colors.accent, onClick = { open = false },
                modifier = Modifier.fillMaxWidth(), height = 48.dp)
        }
    }
}
