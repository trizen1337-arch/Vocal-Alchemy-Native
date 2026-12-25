package org.paw.app

import web.Drawing
import web.Picture

/** The app's resources that the studio shows; Wordmark.kt is made from the app's drawing by sync.mjs. */
object R {
    object drawable {
        val deivox_mark = Picture("deivox_mark.png")
        val deivox_lockup = Picture("deivox_lockup.png")
        val deivox_wordmark = Drawing(web.wordmark)
    }
    object font { const val onest = "onest" }
}
