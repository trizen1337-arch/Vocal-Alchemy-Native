package org.paw.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.paw.app.barvis.Barvis
import org.paw.app.barvis.Miss
import org.paw.app.barvis.SmallEar

/** Barvis, once for the whole app: read when he is first opened, so whoever never asks him pays nothing. */
object BarvisHome {
    var context: Context? = null
    var barvis: Barvis? by mutableStateOf(null)
        private set
    /** The last line and what he made of it, until the app is closed or it was sent. Kept nowhere else. */
    var last: Miss? by mutableStateOf(null)

    suspend fun load() {
        if (barvis != null) return
        val assets = context?.assets
        // Without his table he still knows the wordings.
        val made = withContext(Dispatchers.IO) { Barvis(runCatching { SmallEar(assets!!.open("barvis/ear.bin").use { it.readBytes() }) }.getOrNull()) }
        if (barvis == null) barvis = made
    }
}
