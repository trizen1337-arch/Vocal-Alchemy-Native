package org.paw.app.social

import android.app.Activity
import com.google.android.gms.tasks.Task
import com.google.android.play.agesignals.AgeSignalsAccessRequest
import com.google.android.play.agesignals.AgeSignalsManagerFactory
import com.google.android.play.agesignals.AgeSignalsRequest
import com.google.android.play.agesignals.model.AgeSignalsStatus
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Google Play's age signal. Google asks the person whether to share their range, and only then says it. It answers
 * only for a copy that Google Play installed. Google's library is closed: a copy with this in it isn't handed out
 * before the owner has read "Google's age libraries and the GPL" in docs/age-access/HANDOFF.md.
 */
class OurStoreAge : StoreAge {
    override val here = true
    override val source = "google_play"

    override suspend fun ask(activity: Activity): AgeSaid? = runCatching {
        val play = AgeSignalsManagerFactory.create(activity.applicationContext)
        val access = play.requestAgeSignalsAccess(AgeSignalsAccessRequest.builder().setActivity(activity).build()).answer() ?: return null
        if (access.ageSignalsStatus() != AgeSignalsStatus.SHARED) return AgeSaid(null)
        val said = play.checkAgeSignals(AgeSignalsRequest.builder().build()).answer() ?: return null
        AgeSaid(said.ageLower())
    }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; null }

    /** Null for any error of Google's: an old Play Store, no network, a copy that came from elsewhere. */
    private suspend fun <T> Task<T>.answer(): T? = suspendCancellableCoroutine { go ->
        addOnCompleteListener { if (go.isActive) go.resume(if (it.isSuccessful) it.result else null) }
    }
}
