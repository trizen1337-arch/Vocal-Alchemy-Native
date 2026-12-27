package org.paw.app

import android.content.Context

/** A page can't silence a phone. It can only ask for it, once per visit: see SongController.beforeTake. */
class QuietTakes(@Suppress("UNUSED_PARAMETER") context: Context) {
    val allowed = false
    val already = false
    fun look() {}
    fun begin() {}
    fun end() {}
    fun watch() {}
    fun close() {}
    fun openSettings(@Suppress("UNUSED_PARAMETER") from: Context) {}
    companion object { const val POSSIBLE = false }
}
