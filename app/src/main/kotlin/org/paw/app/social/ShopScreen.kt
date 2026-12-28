package org.paw.app.social

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.paw.app.ui.Colors

// The shop in the app. How something is paid for is the Till's business, and
// there are two of them: the Deivox people get from us pays on the page of
// Stripe that the website uses (src/early), the one from Google Play pays
// through Google (src/play). Only one of them is ever in an app. Neither gives
// anything out: the server does, once it has heard that it was paid.

/** Where the money goes through. */
interface Till {
    /** What each thing costs, as it will be charged, by "member", "gift" and "credits_60". Empty while nothing can be bought. [said] is the server's word on the shop. */
    suspend fun prices(session: SocialSession, packs: List<Pack>, said: JSONObject): Map<String, String>
    /** Off to pay for one of them. What comes of it shows in [SocialSession.payment]. */
    suspend fun pay(session: SocialSession, activity: Activity, item: String, to: String?, quiet: Boolean)
    /** Back in the app: whatever was paid and not told to the server yet. */
    suspend fun settle(session: SocialSession)
    /** Said before anybody pays. */
    val how: String
    /** "card" or "play", as the server calls the ways to pay. */
    val via: String
}

/** Where Google lets people see, change and stop what they pay for every month. */
private const val PLAY_SUBSCRIPTION = "https://play.google.com/store/account/subscriptions?sku=member&package=com.deivox"

data class Pack(val id: String, val credits: Int, val cents: Int)
data class Bought(val item: String, val credits: Int, val cents: Int, val at: Long, val refunded: Boolean, val back: Int, val to: String?)

/** What is for sale, what renews and what was bought before. */
class Shop(val packs: List<Pack>, val prices: Map<String, String>, val credits: Int, val renews: Boolean?, val until: Long?, val via: String, val seller: String?, val bought: List<Bought>) {
    val open: Boolean get() = prices.isNotEmpty()
    fun price(item: String) = prices[item]
}

/** Something that was paid for, or is about to be: waiting until the server has heard of it. */
data class Payment(val order: String, val item: String, val done: String? = null, val slow: Boolean = false)

suspend fun SocialSession.shop(): Shop {
    val o = api.get("/v1/shop")
    val packs = o.list("packs") { Pack(it.optString("id"), it.optInt("credits"), it.optInt("cents")) }
    val renews = o.optJSONObject("renews")
    return Shop(
        packs, till.prices(this, packs, o), o.optInt("credits"), renews?.optBoolean("on"), renews?.optLong("until"), renews?.str("via") ?: "card", o.str("seller"),
        o.list("orders") { Bought(it.optString("item"), it.optInt("credits"), it.optInt("cents"), it.optLong("at"), it.optBoolean("refunded"), it.optInt("back"), it.str("to")) },
    )
}

private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

/** What it costs, for how long, and that whoever pays is old enough, said once more before the page to pay on. */
private fun SocialSession.goPay(item: String, what: String, to: String? = null, quiet: Boolean = false) = show { close ->
    val context = LocalContext.current
    SheetBody(what) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (org.paw.app.BuildConfig.PLAY) till.how else "You need to be 18, or have a parent's okay. ${till.how}", style = Type.body.copy(color = Colors.dim))
            TextAction("What holds when you buy", { openLink(context, api.url("/terms")) })
            Push("That's fine, go to pay", { close(); context.activity()?.let { a -> call { till.pay(this@goPay, a, item, to, quiet) } } }, Modifier.fillMaxWidth())
            Push("Cancel", close, Modifier.fillMaxWidth(), look = Look.Quiet)
        }
    }
}

/** Not enough credits: how many are missing, the smallest pack that covers it, and that they can be earned. */
@Composable
fun Missing(session: SocialSession, cost: Int, have: Int, then: () -> Unit = {}) {
    val shop = session.load("shop") { session.shop() }.value
    val short = cost - have
    val pack = shop?.packs?.firstOrNull { it.credits >= short && shop.price(it.id) != null }
    LaunchedEffect(session.payment?.done) { if (session.payment?.done != null) then() }
    Text("You have $have, so ${count(short, "credit is", "credits are")} missing.", style = Type.small.copy(color = Colors.warn))
    if (pack != null) Push("Get ${pack.credits} credits for ${shop.price(pack.id)}", { session.goPay(pack.id, "${pack.credits} credits for ${shop.price(pack.id)}, once") }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Wallet)
    Push("Earn them by judging", { session.open(Route.Judge) }, Modifier.fillMaxWidth(), look = if (pack != null) Look.Quiet else Look.Main, icon = Glyph.Gem)
}

private fun nameOf(b: Bought) = when {
    b.item == "gift" -> "A month of membership" + if (b.to != null) " for @${b.to}" else ", as a gift"
    b.item == "member" -> "Membership, a month"
    else -> "${b.credits} credits"
}
private fun dollars(cents: Int) = "$%.2f".format(java.util.Locale.US, cents / 100.0)

@Composable
fun ShopPage(session: SocialSession) {
    val load = session.load("shop") { session.shop() }
    val context = LocalContext.current
    LaunchedEffect(session.payment?.done) { if (session.payment?.done != null) load.again() }
    Page("Get more", session) {
        Ready(load) { s ->
            if (!s.open) return@Ready Empty(Glyph.Wallet, "Nothing for sale yet", "Until then, everything here can be had with credits, and you earn those by taking part.", "See how") { session.open(Route.MembershipPage) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 30.dp)) {
                PaymentCard(session)
                val member = s.price("member")
                if (member != null || s.renews != null) Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(listOf(Colors.warn.copy(alpha = 0.2f), Colors.panel))).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Membership", style = Type.h1)
                    if (member != null) Text("$member a month. It renews every month until you stop it.", style = Type.body.copy(color = Colors.dim))
                    if (s.renews != null && s.until != null) {
                        Text(if (s.renews) "You're a member, and it renews on ${day(s.until, "d MMMM")}." else "You're a member until ${day(s.until, "d MMMM")}. It won't renew.", style = Type.body)
                        if (s.via == "play") Push("Manage it in Google Play", { openLink(context, PLAY_SUBSCRIPTION) }, Modifier.fillMaxWidth(), look = Look.Quiet)
                        else if (s.renews) Push("Stop renewing", {
                            session.ask("Stop renewing?", "You stay a member until ${day(s.until, "d MMMM")}, and nothing more is charged.", "Stop it") { session.call { session.api.delete("/v1/shop/renewal"); load.again(); session.message = "It won't renew" } }
                        }, Modifier.fillMaxWidth(), look = Look.Quiet)
                        else if (s.via == session.till.via) Push("Keep it going", { session.call { session.api.put("/v1/shop/renewal"); load.again(); session.message = "It renews again" } }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Star)
                    } else if (member != null) Push("Be a member for $member a month", { session.goPay("member", "$member today, and every month until you stop it") }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Star)
                    if (s.renews == true && s.via == "card" && session.till.via == "card") TextAction("Change the card", { session.call { openLink(context, session.api.post("/v1/shop/card").getString("url")) } })
                    TextAction("What members get", { session.open(Route.MembershipPage) })
                }
                Section("Credits")
                Text("For a judge session, a review by the team, Barvis's full read, a boost in Hot, extra listens or membership, for you or somebody else. They don't run out. You have ${count(s.credits, "credit")}.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp))
                for (two in s.packs.filter { s.price(it.id) != null }.chunked(2)) Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (p in two) Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Colors.raised).clickable { session.goPay(p.id, "${p.credits} credits for ${s.price(p.id)}, once") }.padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Glyph.Gem, Colors.warn, 24.dp)
                        Text("%,d".format(java.util.Locale.US, p.credits), style = Type.h2)
                        Text("credits", style = Type.small)
                        Box(Modifier.padding(top = 6.dp).clip(PillShape).background(Gold).padding(horizontal = 14.dp, vertical = 6.dp)) { Text(s.price(p.id)!!, style = Type.title.copy(color = Colors.ink)) }
                    }
                    if (two.size == 1) Box(Modifier.weight(1f))
                }
                if (s.seller != null) Text("Sold by ${s.seller}. ${session.till.how}", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Section("What money doesn't buy")
                Panel { Text("A better rating, a place in a chart, a win or a crown. Judges never know who paid.", style = Type.body) }
                if (s.bought.isNotEmpty()) Section("What you bought")
                for (b in s.bought) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(nameOf(b), style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(day(b.at) + if (b.refunded) ", refunded" else if (b.back > 0) ", ${dollars(b.back)} refunded" else "", style = Type.small) }
                    Text(dollars(b.cents), style = Type.small)
                }
            }
        }
    }
}

/** Back from paying: waits for the word that it went through. It usually takes a second or two. */
@Composable
fun PaymentCard(session: SocialSession) {
    val p = session.payment ?: return
    Panel(Modifier.padding(bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (p.done != null) Glyph.Check else Glyph.Clock, if (p.done != null) Colors.green else Colors.warn, 26.dp)
            Column(Modifier.weight(1f)) {
                Text(p.done ?: if (p.slow) "It's taking longer than usual" else "Waiting for the payment to come through", style = Type.title)
                if (p.done == null && p.slow) Text("If you paid, it arrives by itself, and nothing is charged twice.", style = Type.small)
            }
            if (p.done != null || p.slow) IconButton(Glyph.Close, "Close", { session.payment = null }, size = 36.dp, icon = 18.dp, tint = Colors.dim)
        }
    }
}

/** Asks the server about an order until it has been paid, for as long as somebody would wait. */
suspend fun SocialSession.awaitPayment(order: String) {
    repeat(26) { n ->
        val r = quietly { api.get("/v1/shop/orders/$order") }?.optJSONObject("order")
        if (r?.optBoolean("paid") == true) {
            payment = Payment(order, r.optString("item"), done = thanks(r))
            refreshMe()
            message = payment?.done
            return
        }
        delay(if (n < 8) 1_500L else 4_000L)
    }
    payment = payment?.takeIf { it.order == order }?.copy(slow = true)
}

internal fun thanks(r: JSONObject) = when {
    r.optString("item") == "gift" && r.optInt("credits") == 0 -> "Thank you. ${r.str("to")?.let { "@$it is" } ?: "They are"} a member now"
    r.optString("item") == "member" -> "Thank you. You're a member"
    else -> "Thank you. ${count(r.optInt("credits"), "credit")} are yours"
}

/** Membership for somebody else: for credits, or with money. It never renews. */
fun SocialSession.giftTo(p: Person) = show { close ->
    val desk = load("gift-${p.handle}") { api.get("/v1/gift/${SocialApi.q(p.handle)}") }
    val shop = load("shop") { shop() }.value
    var quiet by remember { mutableStateOf(false) }
    val name = p.label
    fun give(days: Int, cost: Int) = ask("Give $name ${if (days == 7) "a week" else "a month"}?", "It takes $cost of your ${count(desk.value?.optInt("credits") ?: 0, "credit")}.", "Give it", danger = false) {
        call { api.post("/v1/gift/${SocialApi.q(p.handle)}", "days" to days, "quiet" to quiet); refreshMe(); message = "$name is a member now" }
    }
    SheetBody("Give $name membership", "It adds to the time they have, and never renews by itself.") {
        Ready(desk) { d ->
            val have = d.optInt("credits")
            val sizes = d.list("sizes") { it.optInt("days") to it.optInt("credits") }
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (d.optBoolean("enough")) { Text("$name is a member for a good while already.", style = Type.body.copy(color = Colors.dim)); return@Column }
                val card = shop?.price("gift")
                if (card != null) Push("A month for $card", { goPay("gift", "A month for $name, $card once", p.handle, quiet) }, Modifier.fillMaxWidth(), look = Look.Fame, icon = Glyph.Star)
                for ((days, cost) in sizes) Push("${if (days == 7) "A week" else "A month"} for $cost credits", { give(days, cost) }, Modifier.fillMaxWidth(), look = if (card == null) Look.Fame else Look.Quiet, enabled = have >= cost, icon = Glyph.Gem)
                Text("You have ${count(have, "credit")}." + if (have < (sizes.minOfOrNull { it.second } ?: 0)) " Judging songs earns one each." else "", style = Type.small)
            }
            SwitchRow("Leave my name out", quiet, about = "They hear that somebody gave it to them, and not who") { quiet = it }
        }
    }
}
