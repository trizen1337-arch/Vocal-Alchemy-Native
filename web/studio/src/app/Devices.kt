// What a browser knows of microphones and speakers, in the app's words
// (AudioDevices.kt there).
package org.paw.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

data class DeviceOption(val key: String, val label: String)
enum class OutputKind { Usb, Wired, Bluetooth, Other, Speaker }
data class OutputDevice(val id: Int, val name: String, val key: String, val kind: OutputKind)
data class UsbAudioDevice(val id: Int, val name: String, val isInput: Boolean)
data class AudioEndpoints(val usb: List<UsbAudioDevice> = emptyList(), val outputs: List<OutputDevice> = listOf(OutputDevice(1, "Phone speaker", "phone", OutputKind.Speaker)))

/** Android's service that keeps a take going off screen. A browser has none, and doesn't cut the microphone while the page shows. */
object RecordingService {
    enum class State { Down, Starting, Up, Refused }
    val state = State.Up
    fun start(@Suppress("UNUSED_PARAMETER") c: Context) {}
    fun stop(@Suppress("UNUSED_PARAMETER") c: Context) {}
}

@Composable
fun rememberAudioEndpoints(): AudioEndpoints {
    var ends by remember { mutableStateOf(AudioEndpoints()) }
    DisposableEffect(Unit) {
        val stop = web.host.watchDevices { inputs: Array<dynamic>, outputs: Array<dynamic> ->
            ends = AudioEndpoints(
                inputs.map { UsbAudioDevice(it.id as Int, it.name as String, true) },
                outputs.map { d ->
                    val name = d.name as String
                    val kind = when (d.kind as String) { "usb" -> OutputKind.Usb; "wired" -> OutputKind.Wired; "bluetooth" -> OutputKind.Bluetooth; "speaker" -> OutputKind.Speaker; else -> OutputKind.Other }
                    val key = when (kind) { OutputKind.Speaker -> "phone"; OutputKind.Usb -> "usb:$name"; OutputKind.Wired -> "wired"; OutputKind.Bluetooth -> "bt:$name"; OutputKind.Other -> "out:$name" }
                    OutputDevice(d.id as Int, name, key, kind)
                }.distinctBy { it.key }.sortedBy { it.kind.ordinal },
            )
        }
        onDispose { stop() }
    }
    return ends
}
