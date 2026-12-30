package org.paw.app.social

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.io.IOException
import kotlinx.coroutines.launch
import org.paw.app.ui.Colors
import org.json.JSONObject

@Composable
internal fun PlayBetaDialog(session: SocialSession, close: () -> Unit) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<JSONObject?>(null) }
    var enabled by remember { mutableStateOf(false) }
    var flow by remember { mutableStateOf<JSONObject?>(null) }
    var consent by remember { mutableStateOf(false) }
    var birthday by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    fun run(action: suspend () -> Unit) {
        busy = true; note = null
        session.scope.launch {
            try { action() } catch (e: IOException) {
                if (e is ApiException && e.code in GOOGLE_OVER) flow = null
                note = e.message
            } finally { busy = false }
        }
    }
    suspend fun loadStatus() {
        status = session.api.get("/v1/play-beta")
        enabled = session.api.get("/v1/google").optBoolean("enabled")
    }
    LaunchedEffect(session) {
        try { loadStatus() } catch (e: IOException) { note = e.message }
    }
    Dialog(onDismissRequest = { if (!busy) close() }) {
        androidx.compose.material3.Surface(color = Colors.panel, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                androidx.compose.material3.Text("Android beta", style = Type.h1)
                androidx.compose.material3.Text("Google Play testing is optional. Browser, Windows, APK and Studio access are separate.", style = Type.body)
                val data = status
                val entry = data?.optJSONObject("application")
                val state = entry?.optString("status")
                state?.let { androidx.compose.material3.Text(it.replaceFirstChar(Char::uppercaseChar), style = Type.h2) }
                entry?.str("email")?.let { androidx.compose.material3.Text(it, style = Type.small) }
                if (state == "approved") androidx.compose.material3.Text("Approved. Wait for confirmation that you were added in Google Play Console.", style = Type.small)
                data?.str("optIn")?.let { link ->
                    Push("Join on Google Play", { openLink(context, link) }, Modifier.fillMaxWidth())
                }
                if (data == null) {
                    Push("Try again", { run { loadStatus() } }, Modifier.fillMaxWidth(), enabled = !busy)
                } else if (state == null || state == "withdrawn") {
                    if (data.optBoolean("needsBirthday")) {
                        Labeled("Date of birth", birthday, { birthday = it }, "YYYY-MM-DD", maxLength = 10)
                    }
                    androidx.compose.material3.Text(
                        (if (consent) "✓ " else "") + "Use my verified Google email for the Android testing list.",
                        style = Type.small, modifier = Modifier.toggleable(value = consent, role = Role.Checkbox, onValueChange = { consent = it }).padding(vertical = 10.dp),
                    )
                    val google = flow
                    if (google == null) {
                        Push("Request Android beta access", {
                            run { flow = session.api.post("/v1/google/start", "beta" to true, "consent" to consent) }
                        }, Modifier.fillMaxWidth(), enabled = enabled && consent && !busy && (!data.optBoolean("needsBirthday") || birthday.isNotBlank()))
                    } else {
                        Push("Open Google", { openLink(context, google.getString("url")) }, Modifier.fillMaxWidth(), look = Look.Quiet)
                        Push("Finish beta request", {
                            run {
                                val result = session.api.post("/v1/google/finish", "state" to google.getString("state"),
                                    "poll" to google.getString("poll"), "consent" to consent, "dateOfBirth" to birthday)
                                if (result.optBoolean("pending")) note = "Finish in the Google tab, then try again."
                                else { flow = null; birthday = ""; loadStatus() }
                            }
                        }, Modifier.fillMaxWidth(), enabled = consent && !busy)
                        TextAction("Start over", { flow = null; note = null })
                    }
                } else if (state != "declined") {
                    Push("Withdraw beta request", {
                        run { session.api.post("/v1/play-beta/withdraw"); loadStatus() }
                    }, Modifier.fillMaxWidth(), enabled = !busy, look = Look.Quiet)
                }
                note?.let { androidx.compose.material3.Text(it, style = Type.small) }
                Push("Close", close, Modifier.fillMaxWidth(), enabled = !busy, look = Look.Quiet)
            }
        }
    }
}
