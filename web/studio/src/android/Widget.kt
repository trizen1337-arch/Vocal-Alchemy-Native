package android.widget

import android.content.Context

/** Shown by the page (page/studio.js), where the app's own would be. */
class Toast private constructor(private val text: String) {
    fun show() { web.toast(text) }
    companion object {
        const val LENGTH_LONG = 1
        const val LENGTH_SHORT = 0
        fun makeText(@Suppress("UNUSED_PARAMETER") c: Context, text: CharSequence, @Suppress("UNUSED_PARAMETER") long: Int) = Toast(text.toString())
    }
}
