package org.paw.app.social

import android.app.Activity
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlin.coroutines.resume
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * The Deivox from Google Play: everything is bought through Google, at the
 * price it shows in the money of the country. The app gives nothing out and
 * tells Google nothing: it hands the server Google's token for a purchase, and
 * the server asks Google and does the rest (social/worker/src/play.js).
 */
class OurTill : Till {
    override val how = "You pay through Google Play, with whatever you use there."
    override val via = "play"

    private var client: BillingClient? = null
    private var on: SocialSession? = null
    /** The order Google's window is open for. */
    private var open: String? = null

    /** Connected to Google Play, or null where there is none. */
    private suspend fun shop(session: SocialSession): BillingClient? {
        on = session
        val c = client ?: BillingClient.newBuilder(session.appContext)
            .setListener { r, bought -> came(r, bought) }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build().also { client = it }
        if (c.isReady) return c
        val ok = withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine { go ->
                c.startConnection(object : BillingClientStateListener {
                    override fun onBillingSetupFinished(r: BillingResult) { if (go.isActive) go.resume(r.responseCode == BillingResponseCode.OK) }
                    override fun onBillingServiceDisconnected() { /* it connects again by itself */ }
                })
            }
        }
        // One that never connected is thrown away, so that the next try starts fresh.
        if (ok != true) { client = null; runCatching { c.endConnection() }; return null }
        return c
    }

    private suspend fun details(c: BillingClient, type: String, ids: List<String>): List<ProductDetails> = suspendCancellableCoroutine { go ->
        val ask = QueryProductDetailsParams.newBuilder().setProductList(ids.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build() }).build()
        c.queryProductDetailsAsync(ask) { r, found -> if (go.isActive) go.resume(if (r.responseCode == BillingResponseCode.OK) found.productDetailsList else emptyList()) }
    }

    private fun ProductDetails.monthly() = subscriptionOfferDetails?.firstOrNull { it.offerId == null } ?: subscriptionOfferDetails?.firstOrNull()
    private fun ProductDetails.once() = oneTimePurchaseOfferDetailsList?.firstOrNull { it.offerId == null } ?: oneTimePurchaseOfferDetailsList?.firstOrNull()

    override suspend fun prices(session: SocialSession, packs: List<Pack>, said: JSONObject): Map<String, String> {
        if (!said.optBoolean("play")) return emptyMap()
        val c = shop(session) ?: return emptyMap()
        val once = details(c, ProductType.INAPP, packs.map { it.id } + "gift").mapNotNull { d -> d.once()?.let { d.productId to it.formattedPrice } }
        val month = details(c, ProductType.SUBS, listOf("member")).mapNotNull { d -> d.monthly()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.let { d.productId to it.formattedPrice } }
        return (once + month).toMap()
    }

    override suspend fun pay(session: SocialSession, activity: Activity, item: String, to: String?, quiet: Boolean) {
        val c = shop(session) ?: throw ApiException(0, "play_away", "Google Play can't be reached on this phone")
        // Asked for just before, because what Google said earlier may not hold any more.
        val d = details(c, if (item == "member") ProductType.SUBS else ProductType.INAPP, listOf(item)).firstOrNull() ?: throw ApiException(0, "play_none", "Google Play doesn't sell that right now")
        val offer = if (item == "member") d.monthly()?.offerToken else d.once()?.offerToken
        val o = session.api.post("/v1/play/orders", "item" to item, "ageOk" to true, "to" to to, "quiet" to if (to != null) quiet else null)
        val order = o.getString("order")
        val what = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).apply { offer?.let { setOfferToken(it) } }.build()
        open = order
        val r = c.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(what)).setObfuscatedAccountId(o.getString("account")).setObfuscatedProfileId(order).build())
        if (r.responseCode == BillingResponseCode.ITEM_ALREADY_OWNED) { open = null; settle(session) }
        else if (r.responseCode != BillingResponseCode.OK) { open = null; throw ApiException(0, "play_no", "Google Play didn't open. Try again") }
    }

    /** Google's window has closed. */
    private fun came(r: BillingResult, bought: List<Purchase>?) {
        val session = on ?: return
        val order = open
        open = null
        when (r.responseCode) {
            BillingResponseCode.OK -> {
                if (order != null) session.payment = Payment(order, bought?.firstOrNull()?.products?.firstOrNull() ?: "")
                session.scope.launch { for (p in bought.orEmpty()) hand(session, p) }
            }
            BillingResponseCode.USER_CANCELED -> Unit
            BillingResponseCode.ITEM_ALREADY_OWNED -> session.scope.launch { settle(session) }
            else -> session.message = "Google Play says that didn't work. Nothing was charged"
        }
    }

    private val handing = mutableSetOf<String>()

    /** Told to the server, once at a time: Google's window closing and the app coming back happen together. */
    private suspend fun hand(session: SocialSession, p: Purchase) {
        if (!handing.add(p.purchaseToken)) return
        try { told(session, p) } finally { handing.remove(p.purchaseToken) }
    }

    private suspend fun told(session: SocialSession, p: Purchase) {
        if (p.purchaseState == Purchase.PurchaseState.PENDING) {
            session.payment = null
            session.message = "It arrives as soon as Google Play has your payment"
            return
        }
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val said = session.quietly { session.api.post("/v1/play/purchases", "token" to p.purchaseToken, "renews" to ("member" in p.products)) }
        val order = said?.str("order")
        if (order != null && said.optString("state") == "done") {
            if (session.payment?.done == null) session.payment?.let { session.awaitPayment(order) }
        } else session.payment = session.payment?.copy(slow = true)
    }

    /**
     * Everything Google has down as this person's: what was paid while the app
     * was gone, and membership that goes on. The server knows what it had
     * before, and an old one costs it nothing.
     */
    override suspend fun settle(session: SocialSession) {
        if (!session.signedIn) return
        val c = shop(session) ?: return
        for (type in listOf(ProductType.INAPP, ProductType.SUBS)) {
            val mine = suspendCancellableCoroutine { go ->
                c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { r, all -> if (go.isActive) go.resume(if (r.responseCode == BillingResponseCode.OK) all else emptyList()) }
            }
            for (p in mine) if (p.purchaseState == Purchase.PurchaseState.PURCHASED && (type == ProductType.INAPP || !p.isAcknowledged)) hand(session, p)
        }
    }
}
