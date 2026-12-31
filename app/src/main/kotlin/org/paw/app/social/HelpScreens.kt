package org.paw.app.social

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.paw.app.BuildConfig
import org.paw.app.Fault
import org.paw.app.Faults
import org.paw.app.ui.Colors

// Saying that something went wrong, what Deivox is made of, and newer
// versions. The first two also open from the studio's settings, over a song
// and without an account, so they stand on their own.

@Composable
private fun Alone(title: String, onBack: () -> Unit, close: Boolean = false, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Colors.bg), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize().safeDrawingPadding()) {
            TopBar(title, onBack, close = close)
            content()
        }
    }
}

/** What went wrong, in someone's own words, and what goes along with them. */
@Composable
fun ProblemPage(session: SocialSession, onBack: () -> Unit, fault: Fault? = null, more: String? = null) {
    val context = LocalContext.current
    var what by rememberSaveable { mutableStateOf("") }
    var along by rememberSaveable { mutableStateOf(true) }
    var open by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // null until it was sent; then whether it has arrived.
    var arrived by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val details = remember(fault, more) { session.problems.details(fault, more) }
    val base = remember { "Deivox ${Faults.app(context)}\n${Faults.phone()}" }
    Alone("Report a problem", onBack, close = true) {
        val sent = arrived
        if (sent != null) {
            if (sent) Empty(Glyph.Check, "Thank you", if (session.signedIn) "Your report arrived. If there's something to ask, you'll get a message in your chats." else "Your report arrived.", "Done", onAction = onBack)
            else Empty(Glyph.Clock, "It's kept on your phone", "It couldn't go out right now. It does the next time you open Deivox with a connection.", "Done", onAction = onBack)
            return@Alone
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (fault != null) Text("${Problems.titleOf(fault)}, ${day(fault.at, "d MMM, HH:mm")}.", style = Type.title)
            Text(if (fault != null) "What were you doing?" else "What went wrong?", style = Type.body)
            Input(what, { what = it }, if (fault != null) "If you remember. It helps, but you can leave it empty" else "What you did, what you expected, and what happened", maxLength = 2000, lines = 6)
            if (!session.signedIn) Text("You're not signed in. If you want an answer, say how to reach you.", style = Type.small)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Colors.panel)) {
                if (details.isNotEmpty()) SwitchRow("Send what Deivox noted", along, about = if (fault != null) "Where in the app it stopped" else "How the sound was set up") { along = it }
                MenuRow(if (open) "Hide what goes along" else "See what goes along", trail = { Icon(if (open) Glyph.Up else Glyph.Down, Colors.dim, 18.dp) }) { open = !open }
                if (open) Text(base + if (along && details.isNotEmpty()) "\n\n$details" else "", style = Type.tiny.copy(fontFamily = FontFamily.Monospace, lineHeight = 16.sp), modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
            }
            Text("Your songs and recordings are never part of a report.", style = Type.small)
        }
        Push(if (busy) "One moment" else "Send", {
            busy = true
            // On its own, so leaving this page doesn't stop it.
            session.scope.launch {
                arrived = session.problems.send(what, fault, if (along) details else "")
                if (fault != null) Faults.seen(context)
                busy = false
            }
        }, Modifier.fillMaxWidth().padding(16.dp), enabled = !busy && (what.trim().length >= 3 || (fault != null && along)))
    }
}

// Credits --------------------------------------------------------------------

private class Part(val name: String, val by: String, val what: String, val license: String, val link: String, vararg val texts: String)

private const val PAW = "https://github.com/Dirt-m/paw"

private val PARTS = listOf(
    Part("TAP-plugins", "Tom Szilagyi", "De-Esser and Tube Warmth, changed for Deivox", "GPL 2.0 or later", "https://github.com/LMMS/tap-plugins", "tap-GPL-2.0.txt"),
    Part("FluidSynth", "Peter Hanappe and others", "Plays the instruments", "LGPL 2.1 or later", "https://github.com/FluidSynth/fluidsynth", "fluidsynth-LGPL-2.1.txt"),
    Part("GCE-Math", "Keith O'Hara", "Used by FluidSynth", "Apache 2.0", "https://github.com/kthohr/gcem", "gcem-Apache-2.0.txt"),
    Part("Signalsmith Stretch and Linear", "Geraint Luff, Signalsmith Audio", "Transpose and time stretch", "MIT", "https://github.com/Signalsmith-Audio/signalsmith-stretch", "signalsmith-stretch-MIT.txt", "signalsmith-linear-MIT.txt"),
    Part("libebur128", "Jan Kokemüller", "Measures loudness for mastering", "MIT", "https://github.com/jiixyj/libebur128", "libebur128.txt"),
    Part("LADSPA", "Richard W.E. Furse, Paul Barton-Davis, Stefan Westerfeld", "How effects plug in", "LGPL 2.1 or later", "https://www.ladspa.org", "fluidsynth-LGPL-2.1.txt"),
    Part("Oboe", "The Android Open Source Project", "Sound in and out", "Apache 2.0", "https://github.com/google/oboe", "gcem-Apache-2.0.txt"),
    Part("AndroidX and Jetpack Compose", "The Android Open Source Project", "Draws the screens", "Apache 2.0", "https://github.com/androidx/androidx", "gcem-Apache-2.0.txt"),
    Part("Kotlin", "JetBrains and contributors", "The language and its libraries", "Apache 2.0", "https://github.com/JetBrains/kotlin", "gcem-Apache-2.0.txt"),
    Part("libc++", "The LLVM Project", "The engine's C++ library", "Apache 2.0 with LLVM exceptions", "https://libcxx.llvm.org", "gcem-Apache-2.0.txt"),
    Part("Groove MIDI Dataset", "Google LLC", "How six drummers lean on the beat, in the beats Deivox makes", "CC BY 4.0", "https://magenta.tensorflow.org/datasets/groove", "groove-CC-BY-4.0.txt"),
    Part("Virtuosity Drums", "Austin McMahon, Virtuosity Musical Instruments", "The recorded drums in Dusty breaks, Studio kit, Heavy kit, Night trap, Drill, tight, Dusty room and Slow jam", "CC0 1.0", "https://github.com/sfzinstruments/virtuosity_drums", "virtuosity-drums-CC0-1.0.txt"),
    Part("VSCO 2 Community Edition", "Versilian Studios", "The recorded piano, strings, fiddle, flute, brass, trumpet and trombone", "CC0 1.0", "https://github.com/sgossner/VSCO-2-CE", "vsco-2-CC0-1.0.txt"),
    Part("Versilian Community Sample Library", "Versilian Studios and contributors", "The recorded grand piano, FM keys, harp, vibraphone, chimes, thumb piano and ocarina; claps and cymbals in the kits", "CC0 1.0", "https://github.com/sgossner/VCSL", "vsco-2-CC0-1.0.txt"),
    Part("jRhodes3d", "Jeffrey Learman", "The recorded Rhodes, made shorter", "CC BY 4.0", "https://github.com/sfzinstruments/jlearman.jRhodes3d", "jrhodes3d-CC-BY-4.0.txt"),
    Part("Meatbass, Weresax, Emilyguitar, Shinyguitar, Black And Blue Basses", "Karoryfer Samples", "The recorded basses, guitars and saxophone", "CC0 1.0", "https://github.com/sfzinstruments", "karoryfer-CC0-1.0.txt"),
    Part("Ganjo", "itsclipping", "The banjo", "CC0 1.0", "https://github.com/sfzinstruments/ganjo", "ganjo-CC0-1.0.txt"),
    Part("CMU Pronouncing Dictionary", "Carnegie Mellon University", "How words sound, so Barvis finds the rhymes", "BSD", "https://github.com/cmusphinx/cmudict", "cmudict-BSD.txt"),
    Part("wordfreq", "Robyn Speer", "Which words are common", "CC BY-SA 4.0", "https://github.com/rspeer/wordfreq", "wordfreq-CC-BY-SA-4.0.txt"),
    Part("Whisper", "OpenAI", "Writes down the words Barvis hears, on the server", "MIT", "https://github.com/openai/whisper", "whisper-MIT.txt"),
    Part("DeepSeek V4.1 Flash", "DeepSeek", "Reads the lyrics for Barvis, on the server", "MIT", "https://huggingface.co/deepseek-ai/DeepSeek-V4.1-Flash", "deepseek-MIT.txt"),
    Part("Lucide", "Lucide Icons and contributors", "The icons", "ISC", "https://lucide.dev", "Lucide-LICENSE.txt"),
    Part("Onest", "The Onest Project Authors", "The lettering", "SIL Open Font License 1.1", "https://github.com/googlefonts/onest", "onest-OFL-1.1.txt"),
) + if (BuildConfig.PLAY) listOf(Part("Google Play Billing Library", "Google LLC", "Buying in the app", "Android Software Development Kit License", "https://developer.android.com/studio/terms")) else emptyList()

/** What Deivox is built on, under which licenses, and where its own source is. */
@Composable
fun CreditsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    // The license being read: its name and its files.
    var reading by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val now = reading
    if (now != null) {
        BackHandler { reading = null }
        LicensePage(now.first(), now.drop(1)) { reading = null }
        return
    }
    Alone("Credits and licenses", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            Panel(Modifier.padding(top = 10.dp)) {
                Text("Built on PAW", style = Type.h2)
                Text("Deivox grew out of PAW, a recorder for Android by Dirt-m and the PAW contributors. The recording engine, the timeline, the song files and many of the studio's screens began there. Deivox has been changing and adding to it since December 23, 2026.", style = Type.body)
                TextAction("PAW on GitHub", { openLink(context, PAW) })
            }
            Panel(Modifier.padding(top = 12.dp)) {
                Text("Free software", style = Type.h2)
                Text("Like PAW, Deivox is under the GNU General Public License, version 3. You may use, study, share and change it under that license. It comes with no warranty, as far as the law allows.", style = Type.body)
                Row { TextAction("The source of this version", { openLink(context, BuildConfig.SOURCE) }); Spacer(Modifier.width(6.dp)); TextAction("The license", { reading = listOf("GPL 3.0", "deivox-GPL-3.0.txt") }) }
            }
            Section("Also in here")
            for (p in PARTS) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { if (p.texts.isEmpty()) openLink(context, p.link) else reading = listOf(p.name) + p.texts }) {
                    Text(p.name, style = Type.title)
                    Text(p.by, style = Type.small)
                    Text("${p.what}. ${p.license}", style = Type.small)
                }
                IconButton(Glyph.Link, "${p.name} on the web", { openLink(context, p.link) }, tint = Colors.dim, icon = 18.dp)
            }
            Spacer(Modifier.height(10.dp))
            Text("The drum kits, the starter instruments and the rest of the effects were made for Deivox. Version ${Faults.app(context)}.", style = Type.small, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun LicensePage(title: String, files: List<String>, onBack: () -> Unit) {
    val context = LocalContext.current
    var parts by remember(files) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(files) {
        parts = withContext(Dispatchers.IO) {
            files.flatMap { f -> context.assets.open("third-party-licenses/$f").bufferedReader().use { it.readText() }.split(Regex("\\n\\s*\\n")).filter { it.isNotBlank() } }
        }
    }
    Alone(title, onBack) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // The files are set for a typewriter's width; here each paragraph finds its own.
            items(parts) { p -> Text(p.lines().joinToString(" ") { it.trim() }.trim(), style = Type.small.copy(lineHeight = 20.sp)) }
        }
    }
}

// Newer versions -------------------------------------------------------------

/** A newer Deivox is out: a row over the feed until it is closed. */
@Composable
fun NewerRow(session: SocialSession) {
    val r = session.newer ?: return
    val context = LocalContext.current
    var closed by remember(r.code) { mutableStateOf(session.flag("newer_${r.code}")) }
    if (closed) return
    Row(Modifier.fillMaxWidth().background(Colors.raised).clickable { openLink(context, r.url) }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Glyph.Download, Colors.on, 20.dp)
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text("Deivox ${r.name} is out", style = Type.title.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (r.notes.isNotBlank()) Text(r.notes, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextAction("Get it", { openLink(context, r.url) }, color = Colors.on)
        IconButton(Glyph.Close, "Not now", { closed = true; session.flag("newer_${r.code}", true) }, tint = Colors.dim, size = 42.dp, icon = 17.dp)
    }
}

// For the team ---------------------------------------------------------------

/** What people reported, newest first. */
@Composable
fun ProblemsPage(session: SocialSession) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val load = session.load("problems-$tab") { session.api.get("/v1/admin/problems" + if (tab == 1) "?done=1" else "").list("problems", ProblemItem::from) }
    Page("Problems", session) {
        Tabs(listOf("Open", "Done"), tab, { tab = it })
        Ready(load) { list ->
            if (list.isEmpty()) Empty(Glyph.Check, if (tab == 0) "Nothing is waiting" else "Nothing yet", if (tab == 0) "When someone reports a problem, it shows up here." else "Problems you're done with stay here for 30 days.")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(list, key = { it.id }) { p ->
                    var all by rememberSaveable(p.id) { mutableStateOf(false) }
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Tag(if (p.crash) "Stopped" else "Told", if (p.crash) Colors.warn else Colors.on)
                            Spacer(Modifier.width(9.dp))
                            Text(if (p.by != null) "@${p.by}" else "Not signed in", style = Type.small.copy(color = if (p.by != null) Colors.accent else Colors.dim), modifier = Modifier.weight(1f).then(if (p.by != null) Modifier.clickable { session.open(Route.ProfilePage(p.by)) } else Modifier))
                            Text(ago(p.at), style = Type.small)
                        }
                        if (p.what.isNotBlank()) Text(p.what, style = Type.body)
                        Text("${p.app}, ${p.phone}", style = Type.small)
                        if (p.details.isNotBlank()) Text(p.details, style = Type.tiny.copy(fontFamily = FontFamily.Monospace, lineHeight = 16.sp), maxLines = if (all) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().clickable { all = !all })
                        Row {
                            TextAction("Copy it all", { copy(context, p.all()); session.message = "Copied" })
                            if (p.by != null && !p.by.equals(session.me?.handle, true)) TextAction("Write back", { session.open(Route.Chat(p.by)) })
                            Spacer(Modifier.weight(1f))
                            TextAction(if (tab == 0) "Done" else "Open again", { session.call { session.api.set("/v1/admin/problems/${p.id}/done", tab == 0); load.again() } }, color = if (tab == 0) Colors.green else Colors.accent)
                        }
                    }
                }
            }
        }
    }
}

/** Tells everyone's app that there is a newer one, and where. */
@Composable
fun NewReleasePage(session: SocialSession) {
    val context = LocalContext.current
    val mine = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
    var name by rememberSaveable { mutableStateOf(mine.versionName.orEmpty()) }
    var code by rememberSaveable { mutableStateOf(mine.longVersionCode.toString()) }
    var notes by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    Page("Tell people of a version", session, close = true) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Everyone with an older version gets a note over the feed that leads to the link. Filled in is the version on this phone.", style = Type.small)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(2f)) { Labeled("Version", name, { name = it }, maxLength = 40) }
                Box(Modifier.weight(1f)) { Labeled("Number", code, { x -> code = x.filter { it.isDigit() } }, maxLength = 9, type = KeyboardType.Number) }
            }
            Labeled("What's new", notes, { notes = it }, "One or two lines", maxLength = 200, lines = 3)
            Labeled("Where to get it", url, { url = it.trim() }, "https://", maxLength = 300, type = KeyboardType.Uri, hint = "The page or the file people download it from. Open it yourself first")
        }
        Push("Tell everyone", { session.guarded {
            session.api.post("/v1/admin/releases", JSONObject().put("code", code.toLong()).put("name", name.trim()).put("notes", notes.trim()).put("url", url))
            session.back()
            session.message = "People with an older version will see it"
        } }, Modifier.fillMaxWidth().padding(16.dp), enabled = name.isNotBlank() && (code.toLongOrNull() ?: 0) > 0 && url.length > 11 && url.startsWith("https://"))
    }
}
