package org.paw.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.paw.app.AppPrefs
import org.paw.app.KeepAwakeMode
import org.paw.app.SongController
import org.paw.app.model.InputDevice

// Settings: only what applies to every song. Screen, meters,
// then where things live on the phone and, with a song open, the read-only
// audio status. Anything one song owns (the metronome, the mic boost) is on
// that song's own screens.

@Composable
fun OptionsScreen(
    prefs: AppPrefs,
    songsPath: String,
    effectsPath: String,
    onBack: () -> Unit,
    backLabel: String,
    controller: SongController? = null,
    latencyMs: Float = 0f,
    onBringSongs: (() -> Unit)? = null,
    onProblem: () -> Unit = {},
    onCredits: () -> Unit = {},
    /** The picture lessons; null while they are off. */
    onLessons: (() -> Unit)? = null,
) {
    val scroll = rememberScrollState()
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "Unknown" }

    Column(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding()) {
        ScreenTopBar(title = "Settings", onBack = onBack, backLabel = backLabel)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Colors.line))

        Column(
            Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScrollbar(scroll)
                .verticalScroll(scroll)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Section("Deivox") {
                ReadoutRow("Version", version)
                onLessons?.let { AppButton("Lessons", accent = Colors.accent, onClick = it, modifier = Modifier.padding(bottom = 8.dp)) }
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("Report a problem", onClick = onProblem)
                    AppButton("Credits and licenses", onClick = onCredits)
                }
            }

            Section("Screen") {
                SettingRow("Keep awake") {
                    Segmented(
                        listOf("Off", "5 min", "On"),
                        selected = when (prefs.keepAwakeMode) {
                            KeepAwakeMode.Off -> 0
                            KeepAwakeMode.FiveMinutes -> 1
                            KeepAwakeMode.On -> 2
                        },
                        onSelect = {
                            prefs.updateKeepAwakeMode(
                                when (it) {
                                    0 -> KeepAwakeMode.Off
                                    1 -> KeepAwakeMode.FiveMinutes
                                    else -> KeepAwakeMode.On
                                },
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Section("Recording") {
                val quiet = remember(controller) { controller?.quiet ?: org.paw.app.QuietTakes(context) }
                // Back from Android's own page, it may be allowed.
                LaunchedEffect(quiet) { while (true) { quiet.look(); delay(1_000) } }
                QuietSettings(prefs, quiet.allowed) { quiet.openSettings(context) }
            }

            Section("Meters") {
                SettingRow("Peak hold") {
                    Segmented(
                        listOf("Off", "2 s", "6 s", "∞"),
                        selected = when (prefs.meterHold) {
                            null -> 0
                            2.seconds -> 1
                            6.seconds -> 2
                            Duration.INFINITE -> 3
                            else -> 1
                        },
                        onSelect = {
                            prefs.updateMeterHold(
                                when (it) {
                                    0 -> null
                                    1 -> 2.seconds
                                    2 -> 6.seconds
                                    else -> Duration.INFINITE
                                },
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (controller != null) {
                Section("Audio") {
                    val st = controller.status
                    val input = when {
                        st.deviceLost -> "device lost"
                        !st.inputOpen -> "closed"
                        else -> {
                            val label = controller.inputOptions.find { it.device == controller.currentInput }?.label
                                ?: controller.currentInput.serialize()
                            "$label · ${st.inChannels} ch" +
                                if (controller.currentInput == InputDevice.Mic) " · boost +%.0f dB".format(controller.micBoostDb)
                                else " · bit-perfect"
                        }
                    }
                    val output = controller.outputOptions.find { it.key == controller.activeOutputRoute }?.label
                        ?: if (st.outputOpen) controller.activeOutputRoute.ifEmpty { "open" } else "closed"
                    ReadoutRow("Input", input)
                    ReadoutRow("Output", output)
                    ReadoutRow("Latency", "%.1f ms compensated".format(latencyMs))
                    // Dropouts include measured xruns and playback starvation.
                    // Monitor dips count when hearing yourself ran dry.
                    val h = controller.audioHealth
                    fun ms(frames: Long) = frames * 1000f / org.paw.app.model.SAMPLE_RATE
                    ReadoutRow("Dropouts", "${h.dropoutSummary} · speaker buffer %.1f ms".format(ms(h.bufferFrames)))
                    ReadoutRow("Hear yourself", "adds about %.1f ms · ${h.monitorDips} dips".format(ms(h.monitorCushion)))
                    InputCalibrationPanel(controller)
                }
            }

            Section("Songs folder") {
                Text(songsPath, style = NumberDimStyle, modifier = Modifier.padding(vertical = 8.dp))
                if (onBringSongs != null) {
                    Text(
                        "Songs from an earlier install, another phone or a backup can be copied in from their folder.",
                        style = DimStyle,
                    )
                    VSpace(8.dp)
                    AppButton("Bring in songs…", onClick = onBringSongs)
                    VSpace(8.dp)
                }
            }

            Section("Effects folder") {
                Text(effectsPath, style = NumberDimStyle, modifier = Modifier.padding(vertical = 8.dp))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun Section(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column {
        SectionLabel(title)
        VSpace(6.dp)
        Column(
            Modifier.fillMaxWidth().card().padding(horizontal = 12.dp, vertical = 4.dp),
            content = content,
        )
    }
}

@Composable
private fun ReadoutRow(label: String, value: String) {
    SettingRow(label) {
        Text(value, style = NumberStyle, modifier = Modifier.weight(1f), maxLines = 2)
    }
}
