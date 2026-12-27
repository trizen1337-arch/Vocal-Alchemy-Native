package org.paw.app.social

import android.app.Activity
import org.json.JSONObject

/** The Deivox people get from us, and not from a store: they pay by card on the page of Stripe that the website uses. */
class OurTill : Till {
    override val how = "You pay on a page of Stripe, and your card number never comes to us."
    override val via = "card"
    private var asking = false

    override suspend fun prices(session: SocialSession, packs: List<Pack>, said: JSONObject): Map<String, String> {
        if (!said.optBoolean("open")) return emptyMap()
        fun dollars(cents: Int) = "$%.2f".format(java.util.Locale.US, cents / 100.0)
        val month = dollars(said.optJSONObject("member")?.optInt("cents") ?: return emptyMap())
        return packs.associate { it.id to dollars(it.cents) } + mapOf("member" to month, "gift" to month)
    }

    override suspend fun pay(session: SocialSession, activity: Activity, item: String, to: String?, quiet: Boolean) {
        val r = session.api.post("/v1/shop/checkout", "item" to item, "ageOk" to true, "app" to activity.packageName, "to" to to, "quiet" to if (to != null) quiet else null)
        session.payment = Payment(r.getString("order"), item)
        openLink(activity, r.getString("url"))
    }

    override suspend fun settle(session: SocialSession) {
        val p = session.payment?.takeIf { it.done == null } ?: return
        if (asking) return
        asking = true
        try { session.payment = p.copy(slow = false); session.awaitPayment(p.order) } finally { asking = false }
    }
}
