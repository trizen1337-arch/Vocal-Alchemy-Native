package org.paw.app.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.paw.app.BuildConfig
import org.paw.app.ui.Colors

/** Never reuse an earlier signup's 13+ answer. No birthday or ID is collected. */
internal object PlayAge {
    private const val FILE = "play_eligibility"
    private const val KEY = "confirmed_18_v1"
    fun allowed(context: Context, play: Boolean = BuildConfig.PLAY): Boolean =
        !play || context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun confirm(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
    }
}

@Composable
internal fun AgeConfirmation(confirm: () -> Unit, exit: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Colors.bg).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Deivox", style = Type.h2.copy(color = Colors.accent))
            Text("Are you 18 or older?", style = Type.h1)
            Text("You must be at least 18 to use this Google Play version of Deivox. Your answer stays on this device.", style = Type.body)
            Push("I'm 18 or older", confirm, Modifier.fillMaxWidth())
            Push("Exit Deivox", exit, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}
