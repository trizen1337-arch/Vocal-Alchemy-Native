package org.paw.app.barvis

/** What became of a step. */
sealed interface Done {
    /** It is done; [say] when it can't be seen on the screen. */
    data class Yes(val say: String? = null) : Done
    /** It isn't, and why. */
    data class Not(val why: String) : Done
    /** It belongs to the other side of the app: leave the song, or open one. */
    data object Elsewhere : Done
}
