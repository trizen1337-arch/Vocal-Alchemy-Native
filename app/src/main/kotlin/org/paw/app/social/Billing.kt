package org.paw.app.social

/**
 * Stage 7's way to pay: Premium, boosts and pro reviews through Google Play
 * Billing. This is the seam only. No Play Billing library is linked and no
 * product exists in Play Console, so [DisabledBilling] answers every purchase
 * with a no. The server refuses purchases too while PAYMENTS_ENABLED is off,
 * and checks every token against Play before it grants anything.
 *
 * Turning it on later: add com.android.billingclient:billing, implement
 * [Billing] with BillingClient.launchBillingFlow, and acknowledge or consume a
 * purchase once POST /v1/purchases has taken its token (StoreScreen sends it).
 */
interface Billing {
    val available: Boolean

    /** Starts a purchase of [productId]; [done] gets a Play purchase token, or null with why. */
    fun buy(productId: String, done: (token: String?, why: String?) -> Unit)
}

object DisabledBilling : Billing {
    override val available = false
    override fun buy(productId: String, done: (token: String?, why: String?) -> Unit) =
        done(null, "Purchases aren't open yet")
}
