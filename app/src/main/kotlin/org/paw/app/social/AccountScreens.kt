package org.paw.app.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.launch
import org.paw.app.ui.Colors

// Getting in, staying in and keeping others out.

private enum class Way { Pick, Mail, Join, In, Back }
private fun authFailure(way: Way, error: IOException): String {
    if (error is ApiException) {
        if (error.status == 426 || error.code == "update_app") return "Update Deivox and sign in again. [DX-UPDATE]"
        if (error.status in 400..499 && error.status != 408) return error.message ?: "Check the form and retry."
    }
    val kind = if (error is ApiException && error.status != 0) "SERVICE" else "NETWORK"
    return when (way) {
        Way.Join, Way.Pick, Way.Mail -> "Could not confirm registration. Try signing in with the same handle before joining again. [DX-JOIN-$kind]"
        Way.Back -> "Could not confirm reset. Try signing in with the new password before retrying. [DX-RESET-$kind]"
        Way.In -> "Could not confirm sign-in. Check your connection and retry. [DX-LOGIN-$kind]"
    }
}

private enum class SignupField { Handle, Invite, Referral, Birth, Code, Mail }
private const val HANDLE_HINT = "Your @name here. 3 to 20 letters, numbers or underscores, without spaces."
private const val HANDLE_WRONG = "Only letters, numbers and underscores work, 3 to 20 of them. No spaces or dashes."
/** The nearest handle to what was typed, like sots_the_artist for SotS the Artist. As on the website. */
internal fun handleLike(typed: String): String = java.text.Normalizer.normalize(typed, java.text.Normalizer.Form.NFKD)
    .replace(Regex("[\\u0300-\\u036f'’.]"), "").lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9_]+"), "_").trim('_').take(20).trimEnd('_')
private val signupHandle = Regex("[a-z0-9_]{3,20}")
private fun signupField(code: String): SignupField? = when (code) {
    "bad_handle", "handle_taken" -> SignupField.Handle
    "bad_invite", "invite_required" -> SignupField.Invite
    "bad_referral" -> SignupField.Referral
    "age_required" -> SignupField.Birth
    "email_taken", "bad_email_code", "email_expired" -> SignupField.Mail
    else -> null
}

@Composable
private fun SignupError(message: String?) {
    message?.let { Text(it, style = Type.small.copy(color = Color(0xFFFF8A8F), fontSize = 14.sp)) }
}

/** Joining, signing in, or getting back in with the code that was written down. */
@Composable
fun AccountScreen(session: SocialSession) {
    if (session.serverUrl.isBlank()) {
        Empty(Glyph.Disc, "Studio preview", "Recording and mixing work offline. Social features are disconnected in this preview.", "Open Studio") {
            session.select(Tab.Studio)
        }
        return
    }
    // Everybody picks a way first. Somebody with a referral is past that, and whoever was signed in here before comes back.
    var way by rememberSaveable { mutableStateOf(if (session.knownHere) Way.In else Way.Pick) }
    var via by rememberSaveable { mutableStateOf<String?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var mailCode by remember { mutableStateOf("") }
    var handle by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var invite by rememberSaveable { mutableStateOf("") }
    var hereFor by rememberSaveable { mutableStateOf("both") }
    var referral by rememberSaveable { mutableStateOf(session.pendingReferral.orEmpty()) }
    val enrollment = session.load("enrollment") { session.api.get("/v1/enrollment") }
    // While joining is open to everybody the code is one box less, for whoever has none.
    val closed = enrollment.value?.let { !it.optBoolean("open") } ?: (enrollment.failed != null)
    var hasInvite by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(session.pendingReferral) {
        session.pendingReferral?.let { referral = it; way = Way.Join }
    }
    var password by remember { mutableStateOf("") }
    var confirmation by remember(way) { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var day by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    val dateOfBirth = if (year.length == 4 && month.isNotEmpty() && day.isNotEmpty())
        "$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}" else ""
    var code by remember { mutableStateOf("") }
    var needCode by remember(way) { mutableStateOf(false) }
    // Kept here, and through Android ending the app behind the browser: changing between joining and signing in goes on with it.
    var googleFlow by rememberSaveable { mutableStateOf<String?>(null) }
    // Signing in asks it too, unless younger people can have an account: then the account itself knows.
    val play = org.paw.app.BuildConfig.PLAY && !PlayAge.younger(LocalContext.current)
    var old by rememberSaveable(way, handle) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<String?>(null) }
    var wrongField by remember { mutableStateOf<SignupField?>(null) }
    // What was wrong is about what stood there then.
    LaunchedEffect(way, handle, password, code, invite, referral, dateOfBirth) { if (!busy) { wrong = null; wrongField = null } }
    fun go(to: Way, by: String? = null, say: String = "") { way = to; via = by; note = say; wrong = null; wrongField = null }
    // Under 18 goes on with a username, whatever was picked. What they typed stays.
    fun byName(e: ApiException): Boolean {
        if (e.code != "young_password") return false
        email = ""; mailCode = ""
        go(Way.Join, say = e.message.orEmpty())
        return true
    }
    fun showSignupError(e: ApiException): Boolean {
        if (byName(e)) return true
        val field = when {
            way == Way.Join -> signupField(e.code)
            e.code == "bad_login" -> SignupField.Handle
            e.code == "bad_code" || e.code == "no_claim" -> SignupField.Code
            else -> null
        }
        if (field == null) return false
        wrongField = field
        wrong = e.message
        return true
    }
    val context = LocalContext.current
    val h = handle.trim().removePrefix("@").lowercase()
    val handleError = when {
        way == Way.Join && handle.isNotBlank() && !signupHandle.matches(h) -> HANDLE_WRONG
        way == Way.Back && '@' in h -> "A code belongs to a handle. Type your handle here, not your email."
        else -> null
    }
    val matches = way == Way.In || confirmation == password
    // Said beside the button for as long as it is grey. Somebody on a phone doesn't see the boxes further up.
    val missing = listOfNotNull(
        if (h.isEmpty()) (if (way == Way.In) "your handle or email" else "a handle") else if (h.length < 3 || handleError != null) (if (way == Way.Join) "a handle with 3 to 20 letters, numbers or underscores" else "your whole handle") else null,
        "the code".takeIf { way == Way.Back && code.isBlank() },
        if (password.isEmpty()) (if (way == Way.In) "your password" else "a password") else "a password with at least ${PasswordKey.SHORTEST} characters".takeIf { password.length < PasswordKey.SHORTEST },
        (if (confirmation.isEmpty()) "the password a second time, under Confirm password" else "the same password in both boxes").takeIf { !matches && password.length >= PasswordKey.SHORTEST },
        "the six digits from your authenticator app".takeIf { way == Way.In && needCode && code.length < 6 },
        "an invite code".takeIf { way == Way.Join && enrollment.value != null && closed && invite.isBlank() && referral.isBlank() },
        "your whole date of birth".takeIf { way == Way.Join && dateOfBirth.isBlank() },
        "the tick at I'm 18 or older".takeIf { play && !old && way != Way.Join },
    )
    val ready = missing.isEmpty() && way != Way.Pick && way != Way.Mail
    val submit = {
        if (ready && !busy) {
            busy = true
            wrong = null
            wrongField = null
            session.scope.launch {
                try {
                    when (way) {
                        Way.Join -> session.signup(h, name.trim(), invite.trim(), dateOfBirth, password, referral.trim(), hereFor, email.trim().lowercase().takeIf { via == "mail" }, mailCode.takeIf { via == "mail" })
                        Way.In -> session.login(h, password, code.trim())
                        Way.Back -> session.claim(h, password, code.trim())
                        else -> {}
                    }
                } catch (e: ApiException) {
                    if (e.code == "code_needed") needCode = true else if (!showSignupError(e)) wrong = authFailure(way, e)
                } catch (e: IOException) { wrong = authFailure(way, e) } finally { busy = false }
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Colors.accent.copy(alpha = 0.22f), 0.45f to Colors.bg)), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Spacer(Modifier.height(30.dp))
            Wordmark(150.dp)
            val google: @Composable ((suspend () -> org.json.JSONObject)?) -> Unit = { signup ->
                GoogleEntry(session, googleFlow, { googleFlow = it }, available = !busy && (way != Way.Join || ready), onSignupError = ::showSignupError, signup = signup,
                    onNew = { go(Way.Join, "google", "One more step: pick a handle, and a password for when Google isn’t around.") })
            }
            if (way == Way.Pick) {
                Text("Join Deivox", style = Type.h1)
                Text("Create. Connect. Be heard.", style = Type.body)
                google(null)
                if (enrollment.value?.optBoolean("email") == true) Push("Continue with email", { go(Way.Mail) }, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Mail, height = 52.dp)
                Push("Create a username-based account", { go(Way.Join) }, Modifier.fillMaxWidth(), icon = Glyph.Person, height = 52.dp)
                Text("Already a member?", style = Type.small, modifier = Modifier.align(Alignment.CenterHorizontally))
                Push("Sign in", { go(Way.In) }, Modifier.fillMaxWidth(), look = Look.Quiet, height = 52.dp)
                TextAction("Recover your account", { go(Way.Back) }, Modifier.align(Alignment.CenterHorizontally))
            } else if (way == Way.Mail) {
                MailStep(session, email, { email = it }, mailCode, { mailCode = it }, dateOfBirth, { BirthFields(month, day, year, { month = it }, { day = it }, { year = it }) }, ::byName, { go(Way.In) }, { go(Way.Join) }, { go(Way.Join, "mail") })
                TextAction("Back", { go(Way.Pick) }, Modifier.align(Alignment.CenterHorizontally))
            } else {
            Text(when (way) { Way.Join -> if (hereFor == "listen") "Hear new artists first" else "Get heard by people who write too"; Way.In -> "Good to see you"; else -> "Get back in" }, style = Type.h1)
            Text(when (way) { Way.Join -> if (hereFor == "listen") "Radio without ads, playlists, battles to vote on, and chats with the people behind the songs." else "Every song you post is judged without your name on it. Battle, collab and run with a crew."; Way.In -> "Your studio works without this. Signing in is for the rest."; else -> "With the recovery code you wrote down when you joined, or a reset code from the team." }, style = Type.body.copy(color = Colors.dim))
            if (note.isNotEmpty()) Text(note, style = Type.small)
            if (way == Way.Join && via == "mail") {
                Text("${email.trim()} is yours. You can sign in with it or with your handle.", style = Type.small)
                wrong.takeIf { wrongField == SignupField.Mail }?.let { SignupError(it); TextAction("Back to the code", { go(Way.Mail) }) }
            }
            if (way == Way.Join) HereFor(hereFor) { hereFor = it }
            Labeled(if (way == Way.In) "Handle or email" else "Handle", handle, { handle = it; needCode = false }, "yourname", maxLength = if (way == Way.In) 254 else 40, hint = if (way == Way.Join && handleError == null) HANDLE_HINT else null)
            SignupError(handleError ?: wrong.takeIf { wrongField == SignupField.Handle })
            if (way == Way.Join && handleError != null && handleLike(handle).length >= 3) TextAction("Use ${handleLike(handle)}", { handle = handleLike(handle) })
            if (way == Way.Join) Labeled(if (hereFor == "listen") "Name" else "Artist name", name, { name = it }, if (hereFor == "listen") "How people see you" else "How it's written on a cover", maxLength = 40, capitals = true, hint = "Optional display name. Spaces and punctuation are welcome.")
            if (way == Way.Back) Labeled("Code", code, { code = it }, "XXXX-XXXX-XXXX-XXXX", maxLength = 40)
            if (way == Way.Back) SignupError(wrong.takeIf { wrongField == SignupField.Code })
            PasswordInput(if (way == Way.Back) "New password" else "Password", password, { password = it }, hint = if (way != Way.In) "At least ${PasswordKey.SHORTEST} characters. A few words in a row are hard to guess and easy to keep" else null, onDone = if (way == Way.In) submit else null)
            if (way != Way.In) {
                PasswordInput("Confirm password", confirmation, { confirmation = it })
                if (confirmation.isNotEmpty() && !matches) SignupError("Passwords differ. Type the same password in both fields.")
            }
            if (way == Way.In && needCode) Labeled("Six digits", code, { x -> code = x.filter { it.isDigit() } }, "From your authenticator app", maxLength = 6, type = KeyboardType.Number)
            if (way == Way.In) SignupError(wrong.takeIf { wrongField == SignupField.Code })
            if (way == Way.Join) {
                if (closed || hasInvite || invite.isNotEmpty() || wrongField == SignupField.Invite)
                    Labeled("Invite code", invite, { invite = it }, "From whoever told you", maxLength = 16, hint = if (closed) "Deivox is invite-only for now" else "Optional")
                else if (enrollment.value != null) TextAction("I have an invite code", { hasInvite = true })
                SignupError(wrong.takeIf { wrongField == SignupField.Invite })
                if (enrollment.value?.optBoolean("referrals") == true || referral.isNotEmpty() || wrongField == SignupField.Referral) {
                    Labeled("Referral code", referral, { referral = it }, "Optional", maxLength = 16)
                    SignupError(wrong.takeIf { wrongField == SignupField.Referral })
                }
            }
            if (way == Way.Join) {
                BirthFields(month, day, year, { month = it }, { day = it }, { year = it })
                SignupError(wrong.takeIf { wrongField == SignupField.Birth })
            }
            if (way != Way.Join && play) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { old = !old }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(if (old) Colors.accent else Colors.up), contentAlignment = Alignment.Center) { if (old) Icon(Glyph.Check, Colors.ink, 17.dp) }
                    Text("   I'm 18 or older", style = Type.body)
                }
            }
            SignupError(wrong.takeIf { wrongField == null })
            if (!ready && !busy && (way != Way.In || handle.isNotEmpty() || password.isNotEmpty()))
                Text("Still missing: ${missing.joinToString(", ")}.", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            if (!(way == Way.Join && via == "google")) Push(if (busy) "One moment" else when (way) { Way.In -> "Sign in"; Way.Back -> "Set the password and sign in"; else -> "Join" }, submit, Modifier.fillMaxWidth(), enabled = ready && !busy, height = 52.dp)
            if (way != Way.Back && via != "mail" && (!play || old || way == Way.Join)) {
                google(if (way != Way.Join) null else ({
                    org.json.JSONObject().put("handle", h).put("displayName", name.trim()).put("inviteCode", invite.trim())
                        .put("referralCode", referral.trim()).put("dateOfBirth", dateOfBirth).put("hereFor", hereFor).put("key", PasswordKey.of(h, password))
                }))
            }
            when (way) {
                Way.Join -> { Push("I have an account", { go(Way.In) }, Modifier.fillMaxWidth(), look = Look.Quiet); TextAction("Back", { go(Way.Pick) }, Modifier.align(Alignment.CenterHorizontally)) }
                Way.In -> { Push("Join instead", { go(Way.Pick) }, Modifier.fillMaxWidth(), look = Look.Quiet); TextAction("I lost my password", { code = ""; go(Way.Back) }, Modifier.align(Alignment.CenterHorizontally)) }
                else -> TextAction("Back to signing in", { code = ""; go(Way.In) }, Modifier.align(Alignment.CenterHorizontally))
            }
            if (way == Way.Join) Text("Your password never leaves this phone; only a scrambled key made from it does.", style = Type.tiny, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            if (way == Way.Join) Text("You’ll be asked to accept the house rules before posting.", style = Type.tiny, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            Row(Modifier.align(Alignment.CenterHorizontally)) {
                for ((name, path) in listOf("House rules" to "/rules", "Privacy" to "/privacy", "Takedowns" to "/takedown"))
                    Text(name, style = Type.small.copy(color = Colors.accent), modifier = Modifier.clip(PillShape).clickable { openLink(context, session.api.url(path)) }.padding(horizontal = 11.dp, vertical = 12.dp))
            }
            if (session.load("features") { session.api.features() }.value?.kidsShelf == true) TextAction("Hear songs without an account", { session.open(Route.Shelf) }, Modifier.align(Alignment.CenterHorizontally))
            TextAction("Something isn't working", { session.open(Route.Problem) }, Modifier.align(Alignment.CenterHorizontally))
            // Clear of the big + that stands over the end of the page.
            Spacer(Modifier.height(36.dp))
        }
    }
}

@Composable
private fun BirthFields(month: String, day: String, year: String, onMonth: (String) -> Unit, onDay: (String) -> Unit, onYear: (String) -> Unit) {
    Text("Date of birth", style = Type.body)
    Labeled("Month", month, { onMonth(it.filter(Char::isDigit)) }, "MM", maxLength = 2, type = KeyboardType.Number)
    Labeled("Day", day, { onDay(it.filter(Char::isDigit)) }, "DD", maxLength = 2, type = KeyboardType.Number)
    Labeled("Year", year, { onYear(it.filter(Char::isDigit)) }, "YYYY", maxLength = 4, type = KeyboardType.Number)
}

/** An address and a birthday, then the code from the mail. The birthday comes first because under 18 no address is kept (emailJoin.js on the server). */
@Composable
private fun MailStep(
    session: SocialSession, email: String, onEmail: (String) -> Unit, code: String, onCode: (String) -> Unit, dateOfBirth: String, birth: @Composable () -> Unit,
    young: (ApiException) -> Boolean, taken: () -> Unit, byName: () -> Unit, done: () -> Unit,
) {
    var sent by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<String?>(null) }
    var has by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    val address = email.trim().lowercase()
    fun run(block: suspend () -> Unit) {
        busy = true; wrong = null; has = false; full = false
        session.scope.launch {
            try { block() } catch (e: ApiException) { if (!young(e)) { has = e.code == "email_taken"; full = e.code == "mail_full"; wrong = authFailure(Way.Mail, e) } } catch (e: IOException) { wrong = authFailure(Way.Mail, e) } finally { busy = false }
        }
    }
    val send = { run { session.api.post("/v1/email/start", "email" to address, "dateOfBirth" to dateOfBirth); onCode(""); sent = true } }
    Text(if (sent) "Look in your mail" else "Join with your email", style = Type.h1)
    if (sent) {
        Text("We sent six digits to $address. They work for 15 minutes. The mail can land in your spam folder.", style = Type.body)
        Labeled("Six digits from the mail", code, { x -> onCode(x.filter(Char::isDigit)) }, maxLength = 6, type = KeyboardType.Number)
    } else {
        Labeled("Email", email, onEmail, "you@example.com", maxLength = 254, type = KeyboardType.Email)
        birth()
    }
    SignupError(wrong)
    if (has) Push("Sign in", taken, Modifier.fillMaxWidth(), look = Look.Quiet)
    if (full) Push("Join with a username", byName, Modifier.fillMaxWidth(), height = 52.dp)
    if (sent) {
        Push("Next", { run { session.api.post("/v1/email/check", "email" to address, "emailCode" to code); done() } }, Modifier.fillMaxWidth(), enabled = !busy && code.length == 6, height = 52.dp)
        TextAction("Send a new one", { if (!busy) send() })
    } else Push(if (busy) "One moment" else "Send me a code", send, Modifier.fillMaxWidth(), enabled = !busy && dateOfBirth.isNotEmpty() && Regex("\\S+@\\S+\\.\\S+").matches(address), height = 52.dp)
}

/** What brings somebody here. It decides what the app shows first, and Settings changes it. */
@Composable
private fun HereFor(value: String, onChange: (String) -> Unit) {
    val all = listOf(
        Triple("listen", "Listener", "A simpler app: listen, vote and chat, without the studio. You can change this in Settings."),
        Triple("make", "Artist", "The studio, beats, battles and your own page."),
        Triple("both", "Both", "Everything Deivox has."),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("What are you here as?", style = Type.small)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Colors.raised).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((id, name) in all) {
                val on = id == value
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(11.dp)).background(if (on) Colors.accent else Color.Transparent)
                        .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) { onChange(id) },
                    contentAlignment = Alignment.Center,
                ) { Text(name, style = Type.title.copy(fontSize = 14.sp, color = if (on) Colors.ink else Colors.dim)) }
            }
        }
        Text(all.first { it.first == value }.third, style = Type.tiny)
    }
}

// Settings -------------------------------------------------------------------

@Composable
fun SettingsPage(session: SocialSession) {
    var beta by remember { mutableStateOf(false) }
    if (beta) PlayBetaDialog(session) { beta = false }
    val p = session.me ?: return
    val context = LocalContext.current
    fun set(field: Pair<String, Any?>) = session.call { session.me = Profile.from(session.api.patch("/v1/me", field).getJSONObject("user")) }
    Page("Settings", session) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            if (!p.hasPassword) Warning("Your account has no password", "If you lose this phone or uninstall the app, you're locked out. Set one now.") { session.open(Route.NewPassword) }
            Section("You")
            MenuRow("Your page", Glyph.Person, about = "Picture, name, motto, links", arrow = true) { session.open(Route.EditProfile) }
            MenuRow("Sign-in and safety", Glyph.Shield, about = if (p.twoStep) "Two-step sign-in is on" else "Password, two-step sign-in, devices", arrow = true) { session.open(Route.Security) }
            SwitchRow("Listener mode", p.hereFor == "listen", about = "A simpler app without the studio. Nothing is deleted, and you can switch back anytime", g = Glyph.Headphones) { set("hereFor" to if (it) "listen" else "both") }
            SwitchRow("Show when I'm around", !p.hideOnline, about = "The green dot on your picture", g = Glyph.Eye) { set("hideOnline" to !it) }
            SwitchRow("Take messages from anyone", p.messagesFrom == "requests", about = "First messages wait as requests. Off, only people you follow back can write", g = Glyph.Chat) { set("messagesFrom" to if (it) "requests" else "connected") }
            if (!session.listener) SwitchRow("Others can send my songs to Hot", p.othersMaySend, about = "With their own free sends or credits. You hear who it was", g = Glyph.Rocket) { set("othersMaySend" to it) }
            var still by remember { mutableStateOf(session.flag(STILL_COVERS)) }
            SwitchRow("Covers move with the music", !still, about = "On this device", g = Glyph.Disc) { still = !it; session.flag(STILL_COVERS, still) }
            if (!session.listener) SwitchRow("Barvis can suggest me", p.suggestMe, about = "When somebody looks for people to make a song with. They see one of your songs, and he writes to nobody", g = Glyph.Follow) { set("suggestMe" to it) }
            if (session.load("barvis") { session.api.barvisSelf() }.value?.here == true && !session.listener) SwitchRow("Barvis listens to my songs", !p.barvisOff, about = "Automatic feedback. Off, he leaves all of them alone, and what he said is hidden", g = Glyph.Ear) { set("barvisOff" to !it) }
            if (session.load("quiet") { session.api.quiet() }.value?.let { it.on && it.invited } == true) MenuRow("Quiet pages", Glyph.Lock, about = "Songs only people with your link can hear", arrow = true) { session.open(Route.QuietPages) }
            val parentFeatures = session.load("features") { session.api.features() }.value
            val parentPeople = session.load("young-parent") { session.api.get("/v1/parent") }.value?.optJSONArray("people")?.length() ?: 0
            if (parentFeatures?.youngGroups?.isNotEmpty() == true || parentPeople > 0) MenuRow("Someone young you look after", Glyph.Group, about = "Say yes for a child of 13 to 17, and decide what they may do", arrow = true) { session.open(Route.Parent) }
            MenuRow("Blocked people", Glyph.Block, arrow = true) { session.open(Route.Blocked) }
            MenuRow("Phone notifications", Glyph.Bell, detail = if (PulseJob.allowed(context)) "On" else "Off", arrow = true) {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Section("Space")
            Panel {
                Row { Text("${size(p.storageUsed)} of ${size(p.storageLimit)}", style = Type.title, modifier = Modifier.weight(1f)); if (p.premium) Tag("Member", Colors.warn) }
                Bar(p.storageUsed.toFloat() / p.storageLimit.coerceAtLeast(1), color = if (p.storageUsed > p.storageLimit * 0.9) Colors.red else Colors.on, height = 7.dp)
                Text("Songs, previews, beats, pictures and files you share. The studio's own songs are on your phone and don't count.", style = Type.small)
            }
            Section("App")
            if (!session.listener) MenuRow("Studio settings", Glyph.Settings, about = "Sound, latency, screen", arrow = true) { session.studio?.settings() }
            MenuRow("Membership", Glyph.Star, about = "More sends to Hot, more space", detail = p.memberUntil?.let { "Until ${day(it, "d MMM")}" }, arrow = true) { session.open(Route.MembershipPage) }
            session.newer?.let { r -> MenuRow("Get Deivox ${r.name}", Glyph.Download, about = r.notes.ifBlank { "A newer version is out" }, tint = Colors.on) { openLink(context, r.url) } }
            Section("Help")
            if (remember { Lessons.shown(context) }) MenuRow("Lessons", Glyph.Help, about = "How to use Deivox, in pictures", arrow = true) { session.open(Route.Lessons()) }
            MenuRow("Android beta", Glyph.Info) { beta = true }
            MenuRow("Report a problem", Glyph.Info, about = "Something broke, or isn't right", arrow = true) { session.open(Route.Problem) }
            MenuRow("House rules", Glyph.Shield) { openLink(context, session.api.url("/rules")) }
            if (p.rulesAccepted == true) MenuRow("Take back my agreement", Glyph.Block, about = "You agreed to the house rules. Without that you can't post") {
                session.ask("Take back your agreement?", "You can't post, comment or send messages until you agree to the house rules again. What you already posted stays.", "Take it back") {
                    session.call {
                        session.api.delete("/v1/me/rules")
                        session.me = session.me?.copy(rulesAccepted = false)
                        session.message = "Taken back. You can't post until you agree again"
                    }
                }
            }
            if (p.rulesAccepted == false) MenuRow("Agree to the house rules", Glyph.Check, about = "You need to before you can post") { session.rulesNeeded = true }
            MenuRow("Privacy", Glyph.Lock, about = "What Deivox keeps about you, and what it doesn't") { openLink(context, session.api.url("/privacy")) }
            MenuRow("Have something taken down", Glyph.Flag, about = "Copyright and abuse") { openLink(context, session.api.url("/takedown")) }
            MenuRow("Credits and licenses", Glyph.Heart, about = "Version ${remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }}", arrow = true) { session.open(Route.Credits) }
            Spacer(Modifier.height(18.dp))
            MenuRow("Sign out", Glyph.Leave) {
                if (p.hasPassword) session.ask("Sign out on this phone?", "Your studio and your songs stay.", "Sign out", danger = false) { session.signout() }
                else session.ask("Sign out without a password?", "This account has none, so you couldn't get back in. Set one first.", "Set a password", danger = false) { session.open(Route.NewPassword) }
            }
            MenuRow("Delete my account", Glyph.Trash, color = Color(0xFFFF8A8F)) {
                session.ask("Delete your account?", "Your page, songs, beats, comments and messages are deleted for good. Nobody can bring them back. The songs in your studio stay on this phone.", "Delete it all") { session.deleteAccount() }
            }
        }
    }
}

private fun size(bytes: Long): String = if (bytes >= 1L shl 30) "%.1f GB".format(bytes / 1073741824.0) else "${bytes / 1048576} MB"

@Composable
private fun Warning(title: String, about: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(18.dp)).background(Colors.warn).clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Glyph.Key, Colors.ink, 26.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(title, style = Type.title.copy(color = Colors.ink)); Text(about, style = Type.small.copy(color = Colors.ink)) }
        Icon(Glyph.Right, Colors.ink, 20.dp)
    }
}

/** A Google sign-in that was called off, went wrong or ran out of time. */
internal val GOOGLE_OVER = setOf("google_cancelled", "google_expired")

@Composable
private fun GoogleEntry(
    session: SocialSession, pending: String?, keep: (String?) -> Unit,
    available: Boolean = true, link: Boolean = false,
    signup: (suspend () -> org.json.JSONObject)? = null,
    onSignupError: (ApiException) -> Boolean = { false },
    onNew: () -> Unit = {},
    onChanged: () -> Unit = {},
) {
    fun googleError(e: IOException): String = when {
        e is ApiException && e.code == "google_expired" -> "Google sign-in expired. Start again. [DX-GOOGLE-EXPIRED]"
        e is ApiException && e.status in 400..499 -> e.message ?: "Check your sign-in details."
        signup != null -> authFailure(Way.Join, e)
        else -> "Check your connection and retry Google sign-in. [DX-GOOGLE]"
    }
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(false) }
    var linked by remember { mutableStateOf(false) }
    val flow = remember(pending) { pending?.let { org.json.JSONObject(it) } }
    var busy by remember { mutableStateOf(false) }
    var needCode by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // What was wrong was about the other way in.
    LaunchedEffect(signup != null) { error = null }
    LaunchedEffect(session) {
        val status = runCatching { session.api.get("/v1/google") }.getOrNull()
        enabled = status?.optBoolean("enabled") == true && (!link || status.optBoolean("canLink"))
        linked = link && status?.optBoolean("linked") == true
    }
    if (linked) {
        MenuRow("Unlink Google sign-in", Glyph.Lock) {
            session.guarded { session.api.delete("/v1/me/google"); linked = false; onChanged(); session.message = "Google sign-in unlinked" }
        }
    }
    if (!enabled) return
    val active = flow
    if (active == null) {
        Push(if (link && linked) "Verify Google email" else if (link) "Link Google sign-in" else "Continue with Google", {
            busy = true; error = null
            session.scope.launch {
                try {
                    if (link) session.guarded { keep(session.api.post("/v1/google/start", "link" to true).toString()) }.join()
                    else keep(session.api.post("/v1/google/start").toString())
                }
                catch (e: IOException) { error = googleError(e) }
                finally { busy = false }
            }
        }, Modifier.fillMaxWidth(), look = Look.Quiet, enabled = !busy && available)
    } else {
        Push("Open Google", { openLink(context, active.getString("url")) }, Modifier.fillMaxWidth(), look = Look.Quiet)
        if (needCode) Labeled("Authenticator code", code, { code = it.filter(Char::isDigit) }, "From your authenticator app", maxLength = 6, type = KeyboardType.Number)
        fun finish() {
            busy = true; error = null
            session.scope.launch {
                try {
                    val result = session.finishGoogle(active, code, signup?.invoke(), link)
                    when {
                        result.optBoolean("pending") -> error = "Finish in the Google tab, then try again."
                        result.optBoolean("signupRequired") -> onNew()
                        else -> { keep(null); if (link) { linked = true; onChanged(); session.message = "Google sign-in linked" } }
                    }
                } catch (e: ApiException) {
                    when {
                        e.code == "code_needed" -> needCode = true
                        // Choosing an account at Google can take longer than a typed password counts for.
                        link && e.code == "confirm_first" -> session.show { close -> ConfirmSheet(session, close) { finish() } }
                        signup != null && onSignupError(e) -> Unit
                        else -> {
                            // Nothing is left to finish: back to where it starts.
                            if (e.code in GOOGLE_OVER) { keep(null); needCode = false; code = "" }
                            error = googleError(e)
                        }
                    }
                } catch (e: IOException) {
                    error = googleError(e)
                } finally { busy = false }
            }
        }
        Push("Finish Google sign-in", { finish() }, Modifier.fillMaxWidth(), look = Look.Quiet, enabled = !busy && available)
        TextAction("Cancel Google sign-in", { keep(null); needCode = false; code = ""; error = null })
    }
    error?.let { Text(it, style = Type.small) }
}

@Composable
private fun EmailIdentity(session: SocialSession, identity: org.json.JSONObject, onChanged: () -> Unit) {
    val email = identity.str("verifiedEmail")
    if (email == null && !identity.optBoolean("canVerifyEmail")) return
    var password by remember(email) { mutableStateOf("") }
    var error by remember(email) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Section("Email sign-in")
    if (email == null) {
        Text("Link or verify a Gmail or Google Workspace account to add a verified email.", style = Type.small,
            modifier = Modifier.padding(horizontal = 16.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(email, style = Type.small)
        if (identity.optBoolean("emailSignIn")) {
            Text("You can sign in with this email and your Deivox password.", style = Type.small)
        } else {
            PasswordInput("Current password", password, { password = it })
            Push("Enable email sign-in", {
                busy = true
                session.scope.launch {
                    try {
                        session.enableEmailSignIn(email, password)
                        password = ""
                        onChanged()
                    } catch (e: IOException) { error = e.message }
                    finally { busy = false }
                }
            }, Modifier.fillMaxWidth(), enabled = !busy && password.isNotBlank())
        }
        error?.let { Text(it, style = Type.small) }
    }
    MenuRow("Remove verified email", Glyph.Close) {
        session.guarded { session.api.delete("/v1/me/email"); onChanged() }
    }
}

@Composable
fun SecurityPage(session: SocialSession) {
    val p = session.me ?: return
    val devices = session.load("devices") { session.api.devices() }
    var identityRefresh by remember { mutableStateOf(0) }
    var googleFlow by rememberSaveable { mutableStateOf<String?>(null) }
    var identity by remember { mutableStateOf<org.json.JSONObject?>(null) }
    LaunchedEffect(identityRefresh) { identity = runCatching { session.api.get("/v1/me/identity") }.getOrNull() }
    Page("Sign-in and safety", session) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            GoogleEntry(session, googleFlow, { googleFlow = it }, link = true, onChanged = { identityRefresh++ })
            identity?.let { EmailIdentity(session, it) { identityRefresh++ } }
            MenuRow(if (p.hasPassword) "Change the password" else "Set a password", Glyph.Key, about = if (p.hasPassword) "Every other phone is signed out" else "Without one you can't sign in anywhere else", arrow = true, tint = if (p.hasPassword) Colors.accent else Colors.warn) { session.open(Route.NewPassword) }
            MenuRow("Two-step sign-in", Glyph.Shield, about = "Six digits from an app on top of the password", detail = if (p.twoStep) "On" else "Off", arrow = true) { session.open(Route.TwoStep) }
            MenuRow("New recovery code", Glyph.Refresh, about = "Gets you back in if you lose the password. The old one stops working") {
                session.ask("Make a new recovery code?", "The one you wrote down before stops working.", "Make a new one", danger = false) { session.newRecoveryCode() }
            }
            Section("Where you're signed in")
            Ready(devices) { list ->
                Column {
                    for (d in list) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Glyph.Phone, if (d.here) Colors.green else Colors.dim, 22.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) { Text(d.name.ifBlank { "A phone" }, style = Type.title); Text(if (d.here) "This phone" else "Last seen ${ago(d.seen).let { if (it == "now") "just now" else it }}", style = Type.small.copy(color = if (d.here) Colors.green else Colors.dim)) }
                        if (!d.here) TextAction("Sign out", { session.guarded { session.api.delete("/v1/me/devices/${d.id}"); devices.again(); session.message = "Signed out there" } }, color = Color(0xFFFF8A8F))
                    }
                    if (list.size > 1) Push("Sign out everywhere else", { session.ask("Sign out everywhere else?", "Only this phone stays signed in.", "Sign them out") { session.guarded { session.api.delete("/v1/me/devices"); devices.again(); session.message = "Only this phone is signed in" } } }, Modifier.fillMaxWidth().padding(16.dp), look = Look.Quiet)
                }
            }
        }
    }
}

@Composable
fun NewPasswordPage(session: SocialSession) {
    var one by remember { mutableStateOf("") }
    var two by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Page(if (session.me?.hasPassword == false) "Set a password" else "New password", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PasswordInput("New password", one, { one = it }, hint = "At least ${PasswordKey.SHORTEST} characters. A few words in a row are hard to guess and easy to keep")
            PasswordInput("Once more", two, { two = it })
            if (two.isNotEmpty() && one != two) Text("They don't match yet.", style = Type.small.copy(color = Colors.warn))
        }
        Push(if (busy) "One moment" else "Set it", {
            busy = true
            session.guarded { try { session.newPassword(one); session.back(); session.message = "Set. Every other phone is signed out" } finally { busy = false } }
        }, Modifier.fillMaxWidth().padding(16.dp), enabled = !busy && one.length >= PasswordKey.SHORTEST && one == two)
    }
}

/** Turning on six digits from an authenticator app, or turning them off. */
@Composable
fun TwoStepPage(session: SocialSession) {
    val on = session.me?.twoStep == true
    val context = LocalContext.current
    var secret by rememberSaveable { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    Page("Two-step sign-in", session) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(76.dp).clip(CircleShape).background(if (on) Colors.green.copy(alpha = 0.2f) else Colors.raised), contentAlignment = Alignment.Center) { Icon(if (on) Glyph.Check else Glyph.Shield, if (on) Colors.green else Colors.accent, 34.dp) }
            if (on) {
                Text("It's on", style = Type.h1, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Text("Signing in on a new phone asks for the password and six digits from your authenticator app. Your recovery code still gets you in if you lose the app.", style = Type.body.copy(color = Colors.dim), textAlign = TextAlign.Center)
                Push("Turn it off", { session.ask("Turn it off?", "The password alone will be enough to get in.", "Turn it off") { session.guarded { session.api.delete("/v1/me/two-step"); session.refreshMe(); session.message = "It's off" } } }, Modifier.fillMaxWidth(), look = Look.Quiet)
            } else if (secret.isEmpty()) {
                Text("Even with your password, nobody gets in without your phone", style = Type.h2, textAlign = TextAlign.Center)
                Text("It uses any authenticator app: Google Authenticator, Aegis, Microsoft Authenticator or your password manager. You'll need one on this phone or another.", style = Type.body.copy(color = Colors.dim), textAlign = TextAlign.Center)
                Push("Set it up", { session.guarded { val r = session.api.post("/v1/me/two-step"); secret = r.getString("secret"); link = r.getString("link") } }, Modifier.fillMaxWidth())
            } else {
                Text("1. Add Deivox to your authenticator app", style = Type.title)
                Push("Open my authenticator app", { try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: android.content.ActivityNotFoundException) { session.message = "No authenticator app on this phone. Type the key into one on another" } }, Modifier.fillMaxWidth(), look = Look.Quiet)
                Text("Or type this key into it:", style = Type.small)
                Text(secret.chunked(4).joinToString(" "), style = Type.title.copy(letterSpacing = 1.sp, lineHeight = 26.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Colors.raised).clickable { copy(context, secret); session.message = "Copied" }.padding(16.dp))
                Text("2. Type the six digits it shows", style = Type.title)
                Input(code, { x -> code = x.filter { it.isDigit() } }, "000000", maxLength = 6, type = KeyboardType.Number)
                Push("Turn it on", { session.guarded { session.api.put("/v1/me/two-step", "code" to code); session.refreshMe(); secret = ""; session.message = "Two-step sign-in is on" } }, Modifier.fillMaxWidth(), enabled = code.length == 6)
            }
        }
    }
}

@Composable
fun BlockedPage(session: SocialSession) {
    val load = session.load("blocked-${session.blockTurn}") { session.api.blocks() }
    Page("Blocked", session) {
        Ready(load) { list ->
            if (list.isEmpty()) Empty(Glyph.Block, "Nobody blocked", "Block someone from their page and you won't see or hear each other.")
            else Column { for (p in list) PersonRow(p, session, follow = false, trail = { TextAction("Unblock", { session.block(p.handle, false) }) }) }
        }
    }
}
