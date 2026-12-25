package androidx.activity.compose

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

class Launcher(private val go: (Array<String>) -> Unit) { fun launch(types: Array<String>) = go(types) }

@Composable
fun rememberLauncherForActivityResult(@Suppress("UNUSED_PARAMETER") what: ActivityResultContracts.OpenDocument, onResult: (Uri?) -> Unit): Launcher {
    val then by rememberUpdatedState(onResult)
    return remember { Launcher { types -> web.pick(types, many = false) { then(it.firstOrNull()) } } }
}
@Composable
fun rememberLauncherForActivityResult(@Suppress("UNUSED_PARAMETER") what: ActivityResultContracts.OpenMultipleDocuments, onResult: (List<Uri>) -> Unit): Launcher {
    val then by rememberUpdatedState(onResult)
    return remember { Launcher { types -> web.pick(types, many = true) { then(it) } } }
}

/** The newest one that is on takes the page's back. */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val back by rememberUpdatedState(onBack)
    if (enabled) DisposableEffect(Unit) {
        val mine: () -> Unit = { back() }
        web.backs += mine
        onDispose { web.backs -= mine }
    }
}
