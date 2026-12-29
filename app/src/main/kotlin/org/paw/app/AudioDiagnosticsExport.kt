package org.paw.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

internal fun exportAudioDiagnostics(context: Context, report: String) {
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Deivox audio diagnostics", report))
    Toast.makeText(context, "Audio diagnostic report copied", Toast.LENGTH_SHORT).show()
}
