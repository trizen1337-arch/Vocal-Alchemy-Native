package org.paw.app.social

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.paw.app.ui.AppButton
import org.paw.app.ui.BodyStyle
import org.paw.app.ui.Colors
import org.paw.app.ui.LabelStyle
import org.paw.app.ui.NumberStyle
import org.paw.app.ui.NameStyle

@Composable
fun CollabsScreen(session: SocialSession) {
    var list by remember { mutableStateOf<List<Collab>?>(null) }
    var partner by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { session.call { list = session.api.collabs() } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(title = "Collabs", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Text("Start one", style = LabelStyle)
                Note("Send a beat and stems, get takes back, one turn at a time. With mutual follows and crew members.")
                Field("With (handle)", partner, { partner = it.trim().removePrefix("@") }, 20)
                Field("Title", title, { title = it }, 80)
                AppButton("Start collab", accent = Colors.accent, filled = true, enabled = partner.length >= 3 && title.isNotBlank(), onClick = {
                    session.call { val c = session.api.createCollab(partner, title); session.open(Route.CollabPage(c.id)) }
                })
            }
            val l = list
            when {
                l == null -> Loading()
                l.isEmpty() -> Note("No collabs yet.")
                else -> {
for (c in l) {
                    Card(onClick = { session.open(Route.CollabPage(c.id)) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.title, style = NameStyle, modifier = Modifier.weight(1f))
                            if (c.yourTurn) Tag("Your turn", Colors.green)
                            if (c.status == "done") Tag("Done", Colors.dim)
                        }
                        Note("${c.owner?.label} and ${c.partner?.label} · ${c.files.size} files")
                    }
                }
}
            }
        }
    }
}

@Composable
fun CollabPage(session: SocialSession, id: String) {
    val context = LocalContext.current
    var collab by remember(id) { mutableStateOf<Collab?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var kind by remember { mutableStateOf("stem") }
    LaunchedEffect(id, reload) { session.call { collab = session.api.collab(id) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) session.call {
            val name = displayName(context, uri)
            val temp = File(context.cacheDir, "collab-upload")
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } }
            }
            try {
                session.api.addCollabFile(id, kind, name, temp)
            } finally {
                temp.delete()
            }
            reload++
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(title = collab?.title ?: "Collab", onBack = { session.back() })
        val c = collab ?: return@Column Loading()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Note("${c.owner?.label} and ${c.partner?.label}")
            if (c.status == "done") {
                Note("Finished.")
            } else if (c.yourTurn) {
                Card {
                    Text("Your turn", style = LabelStyle.copy(color = Colors.green))
                    org.paw.app.ui.Segmented(listOf("Beat", "Stem", "Take"), listOf("beat", "stem", "take").indexOf(kind), {
                        kind = listOf("beat", "stem", "take")[it]
                    }, Modifier.fillMaxWidth())
                    AppButton("Add a file", accent = Colors.accent, onClick = { picker.launch(arrayOf("audio/*", "application/octet-stream")) })
                    AppButton("Hand it over", accent = Colors.green, filled = true, onClick = {
                        session.call { collab = session.api.passTurn(id) }
                    })
                }
            } else {
                Note("Waiting for the other side to hand it back.")
            }
            Text("Files", style = LabelStyle)
            if (c.files.isEmpty()) Note("Nothing yet.")
            for (f in c.files) {
                Card {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, style = NameStyle, modifier = Modifier.weight(1f))
                        Tag(f.kind.replaceFirstChar { it.uppercase() }, Colors.accent)
                    }
                    Note("Turn ${f.turn} · from ${f.from?.label} · %.1f MB".format(f.bytes / 1e6))
                    AppButton("Save to Downloads", onClick = {
                        session.call {
                            val where = saveToDownloads(context, session.api, f.download, f.name, "application/octet-stream")
                            session.message = "Saved to $where"
                        }
                    })
                }
            }
            if (c.status != "done") AppButton("Mark finished", accent = Colors.dim, onClick = { session.call { session.api.finishCollab(id); reload++ } })
        }
    }
}

internal fun displayName(context: android.content.Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "file"

/** The owner's review queue: reports grouped by what they point at. */
@Composable
fun ReviewQueueScreen(session: SocialSession) {
    var items by remember { mutableStateOf<List<ReportItem>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { session.call { items = session.api.reportQueue() } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(title = "Reports", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val l = items
            when {
                l == null -> Loading()
                l.isEmpty() -> Note("Nothing to review.")
                else -> {
for (i in l) {
                    Card {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${i.targetType}: ${i.preview}", style = NameStyle, modifier = Modifier.weight(1f), maxLines = 2)
                            Tag("${i.reports} reports", Colors.warn)
                        }
                        Note(i.reasons.joinToString(", ") + " · now ${i.status}")
                        if (i.targetType == "track") {
                            AppButton("Listen", onClick = { session.open(Route.TrackPage(i.targetId)) })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            fun act(a: String) = session.call { session.api.moderate(a, i.targetType, i.targetId); reload++ }
                            if (i.targetType != "user") {
                                AppButton("Remove", accent = Colors.red, onClick = { act("remove") })
                                AppButton("Restore", onClick = { act("restore") })
                            }
                            AppButton("Dismiss", accent = Colors.dim, onClick = { act("dismiss") })
                            AppButton("Ban", accent = Colors.red, onClick = { act("ban") })
                        }
                    }
                }
}
            }
        }
    }
}

/** Stage 7, shown but switched off: nothing can be bought yet. */
@Composable
fun StoreScreen(session: SocialSession, billing: Billing = DisabledBilling) {
    var store by remember { mutableStateOf<Store?>(null) }
    LaunchedEffect(Unit) { session.call { store = session.api.store() } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(title = "Premium and boosts", onBack = { session.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Note("Money buys reach and expert ears, never a better score. Boosted songs are always labeled, and boosts never count toward charts.")
            val s = store ?: return@Column Loading()
            if (!s.enabled || !billing.available) Note("Not open yet. Everything on Deivox works without paying.", Colors.warn)
            for (p in s.products) {
                Card {
                    Text(
                        when (p.id) {
                            "premium_monthly" -> "Premium: 5 GB cloud space, more collab stems, listener stats"
                            "boost_24h" -> "Hot feed boost, 24 hours"
                            "boost_72h" -> "Hot feed boost, 3 days"
                            "boost_7d" -> "Hot feed boost, 7 days"
                            "pro_review" -> "Professional review, within 7 days"
                            else -> p.id
                        },
                        style = NameStyle,
                    )
                    Note("Suggested ${p.suggestedPrice}")
                    AppButton("Buy", enabled = s.enabled && billing.available, onClick = {
                        billing.buy(p.id) { _, why -> session.message = why }
                    })
                }
            }
        }
    }
}
