package org.paw.app.social

import android.app.Activity

/**
 * Asks the store this copy came from how old the person is, as a range. Only a copy built with -PvaAge=true has
 * anything to ask with (app/src/age); every other one never asks (app/src/noage). docs/age-access/HANDOFF.md says why.
 */
interface StoreAge {
    /** Whether there is a store to ask. */
    val here: Boolean
    /** What the server calls the store. */
    val source: String
    /** Null when it couldn't be asked just now. It never throws for that: nobody is kept out by a store that doesn't answer. */
    suspend fun ask(activity: Activity): AgeSaid?
}

/** The lower end of the store's range, or null when the person didn't share it. The rest of the answer is let go. */
data class AgeSaid(val lower: Int?)
