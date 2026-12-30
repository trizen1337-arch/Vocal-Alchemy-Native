package org.paw.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.paw.app.barvis.Writer

/**
 * Barvis beside whoever writes, once for the whole app. His rhymes are read when
 * somebody first asks him while writing. All of it happens on the device: nothing is sent.
 */
object WriterHome {
    var writer: Writer? by mutableStateOf(null)
        private set

    suspend fun load() {
        if (writer != null) return
        val context = BarvisHome.context
        val made = withContext(Dispatchers.IO) { runCatching { Writer(context!!.assets.open("barvis/rhymes.txt").use { it.readBytes() }.decodeToString()) }.getOrNull() }
        if (writer == null) writer = made
    }
}
