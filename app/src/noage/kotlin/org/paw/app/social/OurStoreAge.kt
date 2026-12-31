package org.paw.app.social

import android.app.Activity

/** This copy asks no store for an age, and has no code of a store's in it to do so. */
class OurStoreAge : StoreAge {
    override val here = false
    override val source = ""
    override suspend fun ask(activity: Activity): AgeSaid? = null
}
