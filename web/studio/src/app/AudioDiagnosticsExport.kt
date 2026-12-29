package org.paw.app

import android.content.Context
import android.widget.Toast

internal fun exportAudioDiagnostics(context: Context, report: String) {
    web.host.copyAudioDiagnostics(
        report,
        { Toast.makeText(context, "Audio diagnostic report copied", Toast.LENGTH_SHORT).show() },
        { Toast.makeText(context, "Audio diagnostic report downloaded", Toast.LENGTH_SHORT).show() },
    )
}
