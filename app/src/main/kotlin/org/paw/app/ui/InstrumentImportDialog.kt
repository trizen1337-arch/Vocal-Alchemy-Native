// SPDX-License-Identifier: GPL-3.0-or-later
package org.paw.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.paw.app.SongController

/** Preview's initial entry point. Explicit revoice, never changes project
 * tempo, and never silently replaces MIDI program changes with a default. */
@Composable
internal fun InstrumentImportDialog(controller: SongController, close: () -> Unit) {
    var font by remember { mutableStateOf<Uri?>(null) }
    var midi by remember { mutableStateOf<Uri?>(null) }
    var bank by remember { mutableStateOf("0") }
    var program by remember { mutableStateOf("0") }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) font = it }
    val pickMidi = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) midi = it }
    val b = bank.toIntOrNull()
    val p = program.toIntOrNull()
    AlertDialog(onDismissRequest = close, title = { Text("Import MIDI instrument") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Choose your SoundFont (SF2) and MIDI file. This first preview uses one selected preset for all MIDI channels; initial program choices in the MIDI are replaced. Mid-song program changes and unsupported events are refused.")
                TextButton(onClick = { pickFont.launch(arrayOf("*/*")) }) {
                    Text(if (font == null) "Choose SoundFont (.sf2)" else "SoundFont selected • Change")
                }
                TextButton(onClick = { pickMidi.launch(arrayOf("*/*")) }) {
                    Text(if (midi == null) "Choose MIDI (.mid)" else "MIDI selected • Change")
                }
                OutlinedTextField(bank, { bank = it.filter(Char::isDigit).take(5) }, label = { Text("Preset bank (0–16383)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(program, { program = it.filter(Char::isDigit).take(3) }, label = { Text("Preset program (0–127)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Original MIDI timing is preserved. It will appear at bar 1 as a non-recordable audio lane that can be mixed and exported. The source files are kept in the project.")
            }
        },
        confirmButton = {
            TextButton(enabled = font != null && midi != null && b != null && b in 0..16383 && p != null && p in 0..127,
                onClick = {
                    controller.importInstrument(font!!, midi!!, b!!, p!!)
                    close()
                }) { Text("Render instrument") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}
