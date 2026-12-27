package web

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.staticCompositionLocalOf

/** page/studio.js: what the rest of the site does for the studio. */
var page: dynamic = null
fun toast(text: String) { page.toast(text) }

/** Set while the studio has the sound. */
var onSoundTaken: (() -> Unit)? = null
/** Set while a take is recorded. */
var onMicTaken: (() -> Unit)? = null

val backs = ArrayList<() -> Unit>()

lateinit var textFace: org.jetbrains.skia.Typeface

val pickedTypes = HashMap<String, String>()
private var picks = 0

/** Has the browser ask for files, and copies them in. */
fun pick(types: Array<String>, many: Boolean, then: (List<Uri>) -> Unit) {
    page.pick(types, many, { names: Array<String>, kinds: Array<String> ->
        names.forEachIndexed { i, n -> pickedTypes[n] = kinds[i] }
        then(names.map { Uri(it) })
    }, "/cache/picked/${picks++}")
}

val LocalContext = staticCompositionLocalOf { Context() }
val context = Context()

private var drawn = 0.0
/** Lets the page draw and answer, not more often than it has to. */
suspend fun breathe() {
    val now = js("performance.now()") as Double
    if (now - drawn < 24) return
    kotlinx.coroutines.delay(1)
    drawn = js("performance.now()") as Double
}

/** A file's bytes, in memory. For what the page's own thread reads. */
suspend fun bring(path: String): Boolean = waitFor(store.need(path)) as Boolean
