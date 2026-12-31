package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.paw.app.Engine
import org.paw.app.Latency
import org.paw.app.SongController
import org.paw.app.model.INPUT_NONE
import org.paw.app.model.InputDevice
import org.paw.app.model.SAMPLE_RATE

// What the engine hears and where it plays: the input in use, the phone mic
// boost when the mic is in play, the output route and the latency that
// recordings are shifted by.

@Composable
internal fun IoPanel(controller: SongController, ui: SongUi, modifier: Modifier) {
    Column(modifier) {
        PanelHeader("Audio I/O", onClose = ui::close)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))
        PanelBody(Modifier.weight(1f)) { IoSettings(controller) }
    }
}

@Composable
internal fun ColumnScope.IoSettings(controller: SongController) {
    val st = controller.status
    val micInUse = controller.currentInput == InputDevice.Mic ||
        controller.song.tracks.any { controller.inputOf(it) == InputDevice.Mic }
    // The route playing now: the chosen one, or what Automatic landed on.
    val route = controller.outputDevice.ifEmpty { controller.activeOutputRoute }
    val bluetooth = route.startsWith("bt:")

    PanelGroup {
        SectionLabel("Input", Modifier.padding(top = 6.dp, bottom = 2.dp))
        val (inputName, inputDetail, inputColor) = when {
            st.deviceLost -> Triple("Device lost", "", Colors.red)
            !st.inputOpen -> Triple("No input open", "", Colors.dim)
            controller.currentInput == InputDevice.Mic -> Triple("Phone microphone", "${st.inChannels} ch", Colors.text)
            else -> Triple(
                controller.inputOptions.find { it.device == controller.currentInput }?.label
                    ?: (controller.currentInput as? InputDevice.Usb)?.name ?: "USB interface",
                "${st.inChannels} ch",
                Colors.text,
            )
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                inputName,
                style = NameStyle.copy(color = inputColor),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(inputDetail, style = NumberDimStyle.copy(fontSize = 13.sp))
        }
        if (micInUse) {
            SettingRow("Mic boost", labelWidth = 96.dp) {
                MicBoostSlider(controller, Modifier.weight(1f))
            }
        }
    }
    VSpace(10.dp)
    PanelGroup {
        SectionLabel("Output", Modifier.padding(top = 6.dp, bottom = 2.dp))
        val auto = controller.outputOptions.find { it.key == controller.activeOutputRoute }?.label
        RadioRow(
            "Automatic",
            controller.outputDevice == "",
            detail = if (controller.outputDevice == "" && auto != null) auto else null,
        ) { controller.setOutputRoute("") }
        controller.outputOptions.forEach { opt ->
            RadioRow(opt.label, controller.outputDevice == opt.key) { controller.setOutputRoute(opt.key) }
        }
        if (bluetooth) {
            Text(
                "Bluetooth output lags. Record with wired headphones.",
                style = BodyStyle.copy(color = Colors.warn),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
    VSpace(10.dp)
    val context = LocalContext.current
    // A JNI call that takes the engine's control lock: once per route,
    // and again when the stream reopens on it.
    val input = controller.latencyInput
    val latencyFrames = remember(controller.activeOutputRoute, st.outputOpen, input, controller.latencyVersion) {
        Latency.frames(context, controller.activeOutputRoute, Engine.routeLatencyFrames(), input)
    }
    val trim = remember(controller.activeOutputRoute, input, controller.latencyVersion) {
        Latency.trimMs(context, controller.activeOutputRoute, input)
    }
    val measured = remember(controller.activeOutputRoute, input, controller.latencyVersion) {
        Latency.isMeasured(context, controller.activeOutputRoute, input)
    }
    PanelGroup {
        SectionLabel("Take timing", Modifier.padding(top = 6.dp, bottom = 2.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (measured) "Latency, tested" else "Latency, estimated", style = BodyStyle, modifier = Modifier.weight(1f))
            Text("%.1f ms".format(latencyFrames * 1000f / SAMPLE_RATE), style = NumberStyle)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Move new takes earlier", style = BodyStyle, modifier = Modifier.weight(1f))
            Stepper(
                "%+d ms".format(trim),
                onDown = { controller.setLatencyTrim(trim - 5) },
                onUp = { controller.setLatencyTrim(trim + 5) },
                onTapValue = { controller.setLatencyTrim(0) },
            )
        }
        AppButton(
            if (controller.latencyTesting) "Listening…" else "Test timing",
            enabled = !controller.latencyTesting && st.inputOpen && !st.recording,
            accent = Colors.accent,
            onClick = { controller.runLatencyTest() },
            modifier = Modifier.fillMaxWidth(),
            height = 48.dp,
        )
        Text(
            "Turn the volume up. On headphones, hold one against the mic.",
            style = DimStyle,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }
    InputCalibrationPanel(controller)
    VSpace(10.dp)
    PanelGroup {
        SectionLabel("Recording diagnostics", Modifier.padding(top = 6.dp, bottom = 2.dp))
        Text(
            "Collects local audio statistics until you stop or leave the song. Audio is never included.",
            style = DimStyle,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        AppButton(
            if (controller.collectingAudioDiagnostics) "Stop diagnostics" else "Start diagnostics",
            accent = Colors.accent,
            onClick = controller::toggleAudioDiagnostics,
            modifier = Modifier.fillMaxWidth(),
            height = 48.dp,
        )
        if (controller.collectingAudioDiagnostics || controller.finishedAudioDiagnostics != null) {
            AppButton(
                "Copy diagnostic report",
                accent = Colors.accent,
                onClick = controller::copyAudioDiagnostics,
                modifier = Modifier.fillMaxWidth(),
                height = 48.dp,
            )
        }
    }
}
