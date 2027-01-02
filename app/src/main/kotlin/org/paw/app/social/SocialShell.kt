package org.paw.app.social

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.paw.app.ui.Colors

/**
 * The app's frame, laid out like Rap Fame's: the feed, the studio, a big +,
 * discover and your own page along the bottom, and whatever plays over it.
 * [studio] is the song list as it always was, and every song still opens full
 * screen. The social tabs need an account and a connection; the studio needs
 * neither.
 */
@Composable
fun SocialShell(session: SocialSession, studio: @Composable () -> Unit) {
    BackHandler(enabled = session.stack.isNotEmpty() || session.sheet != null) { session.back() }
    LaunchedEffect(session.token) { session.refreshMe() }
    Work(session.token) { if (session.signedIn) session.lookForNewer() }
    // The badges: a light look every half minute while signed in.
    Work(session.token) {
        while (session.signedIn) {
            session.whenSeen()
            session.pulse()
            delay(30_000)
        }
    }
    val msg = session.message
    LaunchedEffect(msg) {
        if (msg != null) {
            delay(4_000)
            if (session.message == msg) session.message = null
        }
    }

    CompositionLocalProvider(LocalPictures provides session.pictures) {
        Box(Modifier.fillMaxSize().background(Colors.bg)) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                val top = session.stack.lastOrNull()
                val bar = top == null
                val mini = session.young == null && !session.unsure && session.player.about != null && top !is Route.Judge && top != Route.Playing && (top as? Route.TrackPage)?.id != session.player.current
                // What stands under the screen keeps clear of the phone's own bar for it.
                val youngMini = session.young != null && session.youngSong != null
                val under = (if (bar) BAR else 0.dp) + (if (mini || youngMini) MINI else 0.dp)
                Box(
                    (if (under > 0.dp) Modifier.consumeWindowInsets(WindowInsets.navigationBars).consumeWindowInsets(PaddingValues(bottom = under)) else Modifier)
                        .weight(1f).then(if (top == null && session.tab == Tab.Studio) Modifier.fillMaxWidth() else Modifier.widthIn(max = 560.dp).fillMaxWidth()),
                ) {
                    val screens = rememberSaveableStateHolder()
                    val key = if (top == null) "tab-${session.tab}" else "${session.stack.size}-$top"
                    val open = remember { mutableListOf<String>() }
                    LaunchedEffect(key) {
                        // A screen that was closed starts afresh the next time.
                        open.filter { it.first().isDigit() && it.substringBefore('-').toInt() > session.stack.size }.forEach { screens.removeState(it); open.remove(it) }
                        if (key !in open) open += key
                        session.tidyDrafts()
                    }
                    screens.SaveableStateProvider(key) {
                        when {
                            session.young != null && top != null && !youngAllows(session.young, top) -> YoungSongsPage(session)
                            top == Route.Shelf -> ShelfSongsPage(session)
                            session.young != null && top == null && session.tab == Tab.Studio -> studio()
                            session.young != null && top == null && session.tab == Tab.Me -> YoungMePage(session)
                            session.young?.canChat == true && top == null && session.tab == Tab.Chat -> YoungChatPage(session, root = true)
                            session.young != null && top == null -> YoungSongsPage(session)
                            session.unsure && !(top == null && session.tab == Tab.Studio) && top != Route.Account && top != Route.Problem && top != Route.Credits -> Empty(Glyph.Lock, "Checking your account", "Your studio still works on this device.", "Try again") { session.refreshMe() }
                            top == Route.Account -> AccountScreen(session)
                            // Not being able to sign in is a problem too.
                            top == Route.Problem || top == Route.Credits -> Screen(top, session)
                            top != null && !session.signedIn -> AccountScreen(session)
                            top != null -> Screen(top, session)
                            session.tab == Tab.Studio -> studio()
                            !session.signedIn -> AccountScreen(session)
                            session.tab == Tab.Feed -> FeedScreen(session)
                            session.tab == Tab.Radio -> RadioPage(session)
                            session.tab == Tab.Discover -> DiscoverScreen(session)
                            else -> MyPage(session)
                        }
                    }
                }
                val ways = if (session.young != null || session.unsure) emptyList() else session.uploads.all.take(3) + listOfNotNull(session.fetching)
                ways.forEachIndexed { i, p -> GoingUp(session, p, last = !bar && !mini && i == ways.lastIndex) }
                if (mini) MiniPlayer(session, last = !bar)
                if (youngMini) YoungMini(session, last = !bar)
                if (bar) BottomBar(session)
            }
            if (msg != null) Text(
                msg, style = Type.body, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(horizontal = 16.dp).padding(bottom = 96.dp).widthIn(max = 480.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Colors.up).clickable { session.message = null }.padding(horizontal = 18.dp, vertical = 13.dp),
            )
            Sheet(session)
            if (session.signedIn && session.rulesNeeded) RulesPrompt(session)
            session.freshRecoveryCode?.let { RecoveryCard(session, it) }
        }
    }
}

private val BAR = 60.dp
internal val MINI = 58.dp

/** The sheet over whatever is open, up from the bottom edge. */
@Composable
private fun Sheet(session: SocialSession) {
    val now = session.sheet
    var last by remember { mutableStateOf(now) }
    if (now != null) last = now
    AnimatedVisibility(now != null, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null) { session.hideSheet() }.semantics { contentDescription = "Close" })
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(now != null, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Colors.panel)
                    .clickable(remember { MutableInteractionSource() }, null) {}.imePadding().navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.padding(vertical = 10.dp).width(38.dp).height(4.dp).clip(PillShape).background(Colors.up))
                last?.invoke { session.hideSheet() }
            }
        }
    }
}

/** What's playing, over the tabs, so a song keeps going while you look around. */
@Composable
private fun MiniPlayer(session: SocialSession, last: Boolean) {
    val player = session.player
    val about = player.about ?: return
    val t = session.nowPlaying
    Column(Modifier.fillMaxWidth().background(Colors.raised)) {
        Bar(player.progress, height = 2.dp, back = Colors.line)
        Row(
            Modifier.fillMaxWidth().height(MINI - 2.dp).clickable(enabled = t != null) { session.open(if (t!!.artist.handle.isBlank()) Route.TrackPage(t.id) else Route.Playing) }.padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(about.cover, player.current?.substringAfter(':') ?: "", Modifier.size(42.dp), corner = 8.dp, peaks = t?.peaks ?: "", art = swaying(session, t?.id, player.playing))
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(about.title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(about.artist, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val busy = player.playing || player.loading
            if (session.onAir) { val on = session.station; Tag(if (on == null) "Radio" else "Station", Colors.warn, Glyph.Radio, Modifier.clip(PillShape).clickable { session.open(if (on == null) Route.Radio else Route.StationPage(on.key)) }); Spacer(Modifier.width(4.dp)) }
            if (busy && session.hasNext) IconButton(Glyph.Next, "Next", { session.skip(1) }, icon = 20.dp)
            IconButton(if (busy) Glyph.Pause else Glyph.Play, if (busy) "Pause" else "Play", { player.toggle() }, icon = 24.dp)
            if (!busy) IconButton(Glyph.Close, "Stop", { session.stopPlaying() }, tint = Colors.dim, icon = 20.dp)
        }
        if (last) Spacer(Modifier.navigationBarsPadding())
    }
}

/** An upload on its way, or one that didn't get there, whatever screen is open. */
@Composable
private fun GoingUp(session: SocialSession, p: Posting, last: Boolean) {
    val failed = p.failed
    val moving = p === session.uploads.current || p === session.fetching
    Column(Modifier.fillMaxWidth().background(Colors.raised)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (p === session.fetching) Glyph.Download else Glyph.Upload, if (failed != null) Colors.warn else Colors.on, 18.dp)
            Spacer(Modifier.width(11.dp))
            if (failed != null) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text("${p.title} didn't go up", style = Type.title.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(failed, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (p.refused) TextAction("Change it", { session.reopen(p) }) else TextAction("Try again", { session.uploads.again(p) })
            } else {
                Text(p.title, style = Type.title.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(if (moving) "${p.step}  ${(p.progress * 100).toInt()}%" else "Next in line", style = Type.small.copy(fontFeatureSettings = "tnum"))
            }
            IconButton(Glyph.Close, if (p === session.fetching) "Cancel the download" else "Cancel the upload", { session.cancel(p) }, tint = Colors.dim, icon = 18.dp)
        }
        if (moving) Bar(p.progress, height = 3.dp, color = Colors.on, back = Colors.line)
        if (last) Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun BottomBar(session: SocialSession) {
    if (session.unsure) {
        Row(Modifier.fillMaxWidth().background(Colors.panel).topLine().navigationBarsPadding().height(BAR), verticalAlignment = Alignment.CenterVertically) {
            for (t in listOf(Tab.Feed, Tab.Studio, Tab.Me)) {
                Column(Modifier.weight(1f).fillMaxHeight().clickable { session.select(t) }.semantics { contentDescription = if (t == Tab.Feed) "Songs" else t.label }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    BarGlyph(t.glyph, session.tab == t)
                    Text(if (t == Tab.Feed) "Songs" else t.label, style = Type.tiny)
                }
            }
        }
        return
    }
    val young = session.young != null
    Box(Modifier.fillMaxWidth().background(Colors.panel).topLine(), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.navigationBarsPadding().height(BAR).widthIn(max = 560.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val tabs = if (young) listOfNotNull(Tab.Feed, Tab.Studio, Tab.Chat.takeIf { session.young?.canChat == true }, Tab.Me) else if (session.listener) Tab.forListeners else Tab.forArtists
            // Each side of the + has half of the room, however many there are on it, so that the + stays in the middle.
            Row(Modifier.weight(1f)) { for (t in tabs.take(2)) BarItem(session, t) }
            Spacer(Modifier.width(70.dp))
            Row(Modifier.weight(1f)) { for (t in tabs.drop(2)) BarItem(session, t) }
        }
        Box(
            Modifier.offset(y = (-16).dp).size(62.dp).clip(CircleShape).background(Colors.panel).padding(4.dp).clip(CircleShape).background(Colors.accent)
                .combinedClickable(onLongClickLabel = if (young) null else "Speak to Barvis", onLongClick = if (young) null else ({ session.askBarvis(listening = true) })) { session.show { close -> if (young) YoungPlus(session, close) else if (session.listener) ListenerMenu(session, close) else PlusMenu(session, close) } }.semantics { contentDescription = if (session.listener) "More to do" else "Make something" },
            contentAlignment = Alignment.Center,
        ) { Icon(Glyph.Plus, Colors.ink, 28.dp) }
    }
}

/** A hair of light between the bar and what runs under it. */
private fun Modifier.topLine() = drawBehind { drawRect(Color.White.copy(alpha = 0.09f), size = Size(size.width, 1.dp.toPx())) }

/** The place you are in glows a little. */
@Composable
private fun BarGlyph(g: Glyph, on: Boolean) = Icon(g, if (on) Colors.accent else Colors.dim, 24.dp, if (on) Modifier.drawBehind { drawCircle(Brush.radialGradient(listOf(Colors.accent.copy(alpha = 0.34f), Color.Transparent), center, 22.dp.toPx()), 22.dp.toPx()) } else Modifier)

@Composable
private fun RowScope.BarItem(session: SocialSession, t: Tab) {
    val on = session.tab == t || (!session.listener && t == Tab.Feed && session.tab == Tab.Radio)
    val me = session.me
    Column(
        Modifier.weight(1f).fillMaxHeight().clickable { session.select(t) }.semantics { contentDescription = t.label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box {
            if (t == Tab.Me && me != null) Box(if (on) Modifier.border(2.dp, Colors.accent, CircleShape).padding(3.dp) else Modifier.padding(3.dp)) { Face(me.person.copy(online = false), 24.dp) }
            else Box(Modifier.height(30.dp), contentAlignment = Alignment.Center) { BarGlyph(t.glyph, on) }
        }
        Text(t.label, style = Type.tiny.copy(color = if (on) Colors.text else Colors.dim, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal))
    }
}

/** The same for somebody under 18: the studio, and posting when a parent switched it on. */
@Composable
private fun YoungPlus(session: SocialSession, close: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigTile("Record", "A new song in the studio", Glyph.Record, Colors.red) { close(); session.recordBare(null) }
            BigTile("Make a beat", "Pick a style, hear it", Glyph.Beat, Colors.on) { close(); session.studio?.makeBeat() }
            BigTile("Write", "Lyrics first", Glyph.Lyrics, Colors.warn) { close(); session.studio?.write() }
        }
        Spacer(Modifier.height(12.dp))
        if (session.young?.canPost == true) MenuRow("Post a song", Glyph.Upload, about = "A mix from the studio, or a file") { close(); session.open(Route.YoungPost) }
    }
}

/** Everything that can be made, behind the big +. */
@Composable
private fun PlusMenu(session: SocialSession, close: () -> Unit) {
    val go = { route: Route -> if (session.signedIn) session.open(route) else session.open(Route.Account) }
    Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigTile("Record", "A new song in the studio", Glyph.Record, Colors.red) { close(); session.recordBare(null) }
            BigTile("Find a beat", "And record on it", Glyph.Beat, Colors.on) { go(Route.Beats()) }
            BigTile("Write", "Lyrics first", Glyph.Lyrics, Colors.warn) { close(); session.studio?.write() }
        }
        Spacer(Modifier.height(12.dp))
        MenuRow("Make a beat", Glyph.Music, about = "Pick a style, hear a whole beat, change any of it") { close(); session.studio?.makeBeat() }
        MenuRow("Post a song", Glyph.Upload, about = "A mix from the studio, or a file") { go(Route.Post()) }
        MenuRow("Start a battle", Glyph.Battle, about = "Call someone out, or let anyone step up") { go(Route.GetVerse(Goal.CallOut(null))) }
        MenuRow("Post a photo", Glyph.Image) { go(Route.PostPhoto) }
        MenuRow("Share a beat", Glyph.Disc, about = "Others record on it, and you're credited") { go(Route.PostBeat) }
        MenuRow("Start a collab", Glyph.Handshake, about = "A song or a cypher, made with other people") { go(Route.NewCollab()) }
        BarvisRow(session)
    }
}

/** Behind the big + for whoever only listens. Making music is one tap away, and Settings takes it back. */
@Composable
private fun ListenerMenu(session: SocialSession, close: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigTile("Station", "Songs that fit you", Glyph.Headphones, Colors.accent) { session.open(Route.StationPage("you")) }
            BigTile("Judge", "Hear new songs first", Glyph.Gem, Colors.warn) { session.open(Route.Judge) }
            BigTile("Battles", "Pick a side", Glyph.Battle, Colors.red) { session.open(Route.Battles()) }
        }
        Spacer(Modifier.height(12.dp))
        MenuRow("Post a photo", Glyph.Image) { session.open(Route.PostPhoto) }
        MenuRow("Playlists", Glyph.List) { session.open(Route.Playlists(false)) }
        MenuRow("Make music too", Glyph.Mic, about = "Adds the studio, beats and collabs") {
            close()
            session.call {
                session.me = Profile.from(session.api.patch("/v1/me", "hereFor" to "both").getJSONObject("user"))
                session.select(Tab.Studio)
                session.message = "The studio is here now. Settings turns it off again"
            }
        }
        BarvisRow(session)
    }
}

/** Last and quiet: nobody needs him, and he is where the thumb is. */
@Composable
private fun BarvisRow(session: SocialSession) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(1.dp).background(Colors.line))
    MenuRow("Ask Barvis", Glyph.Ask, about = org.paw.app.barvis.BARVIS_LINE, trail = {
        if (session.studio?.ears?.here == true) IconButton(Glyph.Record, "Speak to Barvis", { session.askBarvis(listening = true) }, tint = Colors.accent)
    }) { session.askBarvis() }
}

@Composable
private fun RowScope.BigTile(title: String, about: String, g: Glyph, color: Color, onClick: () -> Unit) {
    Column(Modifier.weight(1f).height(128.dp).clip(RoundedCornerShape(18.dp)).background(Colors.raised).clickable(onClick = onClick).padding(13.dp)) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(color.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) { Icon(g, color, 21.dp) }
        Spacer(Modifier.weight(1f))
        Text(title, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(about, style = Type.tiny, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RulesPrompt(session: SocialSession) {
    val context = LocalContext.current
    var version by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var refresh by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    Work(refresh) {
        busy = true
        error = null
        version = null
        try { version = session.api.get("/v1/community-rules").getString("version") }
        catch (e: java.io.IOException) { error = e.message }
        finally { busy = false }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) session.rulesNeeded = false }) {
        Column(
            Modifier.clip(RoundedCornerShape(18.dp)).background(Colors.panel)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("House rules", style = Type.h1)
            Text("Read and accept the house rules before posting or sharing content.", style = Type.body)
            val current = version
            if (current != null) Text("Version $current", style = Type.small)
            Push("Read the house rules",
                { openLink(context, session.api.url("/rules")) }, Modifier.fillMaxWidth(), look = Look.Quiet)
            error?.let { Text(it, style = Type.small) }
            if (current == null) {
                Push(if (busy) "Loading…" else "Try again", { refresh++ }, Modifier.fillMaxWidth(), enabled = !busy)
            } else {
                Push("Accept house rules", {
                    busy = true
                    session.call {
                        try {
                            session.api.post("/v1/me/rules", "version" to current, "accepted" to true)
                            session.rulesNeeded = false
                            session.me = session.me?.copy(rulesAccepted = true)
                            session.message = "House rules accepted. You can post now."
                        } catch (e: ApiException) {
                            if (e.code == "rules_changed") refresh++ else error = e.message
                        } catch (e: java.io.IOException) {
                            error = e.message
                        } finally { busy = false }
                    }
                }, Modifier.fillMaxWidth(), enabled = !busy)
            }
            Push("Not now", { session.rulesNeeded = false }, Modifier.fillMaxWidth(), enabled = !busy, look = Look.Quiet)
        }
    }
}

/** The code that brings an account back, shown once until it is written down. */
@Composable
private fun RecoveryCard(session: SocialSession, code: String) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Colors.bg).clickable(remember { MutableInteractionSource() }, null) {}.verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 440.dp).padding(horizontal = 24.dp, vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(72.dp).clip(CircleShape).background(Colors.raised), contentAlignment = Alignment.Center) { Icon(Glyph.Key, Colors.warn, 32.dp) }
            Text("Write this down", style = Type.h1)
            Text("If you ever lose your password or your phone, this code and your handle get you back in. Nobody can send it to you again, us included.", style = Type.body.copy(color = Colors.dim), textAlign = TextAlign.Center)
            Text(code, style = Type.h1.copy(fontFeatureSettings = "tnum", letterSpacing = 1.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Colors.raised).padding(vertical = 22.dp, horizontal = 12.dp))
            Push("Copy it", { copy(context, code); session.message = "Copied" }, Modifier.fillMaxWidth(), look = Look.Quiet, icon = Glyph.Copy)
            session.emailOff?.let { (email, password) -> EmailBack(session, email, password) }
            Push("I have it somewhere safe", { session.recoveryWritten() }, Modifier.fillMaxWidth())
        }
    }
}

/** Getting back in turned signing in by email off. It is on again only when whoever it is says that the address is theirs. */
@Composable
private fun EmailBack(session: SocialSession, email: String, password: String) {
    var on by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<String?>(null) }
    if (on) {
        Text("You can sign in with $email and your new password.", style = Type.small, textAlign = TextAlign.Center)
        return
    }
    Text("Signing in with $email is off now, in case somebody else had it. If the address is yours, turn it back on, here or later under Sign-in and safety.", style = Type.small, textAlign = TextAlign.Center)
    wrong?.let { Text(it, style = Type.small.copy(color = Colors.warn), textAlign = TextAlign.Center) }
    Push(if (busy) "One moment" else "Turn email sign-in back on", {
        busy = true; wrong = null
        session.scope.launch { try { session.enableEmailSignIn(email, password); on = true } catch (e: java.io.IOException) { wrong = e.message } finally { busy = false } }
    }, Modifier.fillMaxWidth(), look = Look.Quiet, enabled = !busy)
}

@Composable
private fun Screen(route: Route, session: SocialSession) {
    when (route) {
        is Route.TrackPage -> TrackPage(session, route.id)
        Route.MyStats -> MyStatsPage(session)
        is Route.StatsPage -> StatsPage(session, route.id)
        is Route.EditTrack -> EditTrackPage(session, route.id)
        is Route.Listened -> ListenedPage(session, route.id)
        Route.Styles -> StylesPage(session)
        is Route.StylePage -> StylePage(session, route.key, route.name)
        is Route.Likers -> LikersPage(session, route.id)
        is Route.ProfilePage -> ProfilePage(session, route.handle)
        is Route.Follows -> FollowsPage(session, route.handle, route.followers)
        Route.EditProfile -> EditProfilePage(session)
        is Route.CrewPage -> CrewPage(session, route.slug)
        Route.Crews -> CrewsPage(session)
        Route.NewCrew -> EditCrewPage(session, null)
        is Route.EditCrew -> EditCrewPage(session, route.slug)
        Route.Contests -> ContestsPage(session)
        is Route.ContestPage -> ContestScreen(session, route.id)
        Route.BeatDayPage -> BeatDayScreen(session)
        is Route.Charts -> ChartsPage(session, route.kind)
        is Route.Battles -> BattlesPage(session, route.tab)
        is Route.BattlePage -> BattleScreen(session, route.id)
        is Route.CypherPage -> CypherScreen(session, route.id)
        is Route.NewCypher -> NewCypherPage(session, route)
        is Route.GetVerse -> GetVersePage(session, route.goal, route.beat)
        is Route.Beats -> BeatsPage(session, route.goal)
        is Route.BeatPage -> BeatScreen(session, route.id, route.goal)
        Route.PostBeat -> PostBeatPage(session)
        is Route.Post -> PostPage(session, route)
        Route.PostPhoto -> PostPhotoPage(session)
        Route.Judge -> JudgePage(session)
        is Route.FeedbackPage -> FeedbackScreen(session, route.track)
        is Route.GetFeedback -> GetFeedbackPage(session, route.id)
        is Route.WriteReview -> WriteReviewPage(session, route.id)
        Route.ShopPage -> ShopPage(session)
        Route.Activity -> ActivityPage(session)
        Route.CareerPage -> CareerScreen(session)
        Route.Titles -> TitlesScreen(session)
        is Route.Search -> SearchPage(session, route.text)
        is Route.TagPage -> TagScreen(session, route.tag)
        Route.Featured -> FeaturedPage(session)
        is Route.PlaylistPage -> PlaylistScreen(session, route.id)
        is Route.Playlists -> PlaylistsPage(session, route.official)
        Route.Chats -> ChatsPage(session)
        is Route.Chat -> ChatPage(session, route.handle)
        is Route.RoomPage -> RoomScreen(session, route.id)
        is Route.RoomInfo -> RoomInfoPage(session, route.id)
        is Route.NewRoom -> NewRoomPage(session, route.kind)
        is Route.AddToRoom -> AddToRoomPage(session, route.id)
        Route.NewChat -> NewChatPage(session)
        is Route.Collabs -> CollabsPage(session, route.tab)
        is Route.NewCollab -> NewCollabPage(session, route)
        // Two people passing files on is how it was up to alpha 26.
        is Route.CollabPage -> if (route.id.startsWith("o_")) SharedScreen(session, route.id) else CollabScreen(session, route.id)
        Route.Account -> AccountScreen(session)
        Route.Settings -> SettingsPage(session)
        Route.Security -> SecurityPage(session)
        Route.TwoStep -> TwoStepPage(session)
        Route.NewPassword -> NewPasswordPage(session)
        Route.Blocked -> BlockedPage(session)
        Route.YoungPost -> YoungPostPage(session)
        Route.YoungChat -> YoungChatPage(session)
        Route.YoungPeople -> YoungPeoplePage(session)
        Route.Shelf -> ShelfSongsPage(session)
        Route.QuietPages -> QuietPagesPage(session)
        is Route.QuietPageRoute -> QuietPageScreen(session, route.id)
        is Route.QuietSongRoute -> QuietSongPage(session, route.page)
        Route.QuietPeople -> QuietPeoplePage(session)
        Route.MembershipPage -> MembershipPage(session)
        Route.ReviewQueue -> ReviewQueuePage(session)
        Route.Team -> TeamPage(session)
        Route.Reports -> ReportsPage(session)
        Route.TeamLog -> TeamLogPage(session)
        Route.Helpers -> HelpersPage(session)
        is Route.HelperPage -> HelperPage(session, route.handle)
        Route.Money -> MoneyPage(session)
        Route.Radio -> RadioPage(session)
        Route.RadioPicks -> RadioPicksPage(session)
        is Route.StationPage -> StationPage(session, route.key)
        Route.Playing -> PlayingPage(session)
        is Route.Explore -> ExplorePage(session, route.facet)
        is Route.WordPage -> WordPage(session, route.facet, route.term)
        Route.Liked -> LikedPage(session)
        Route.History -> HistoryPage(session)
        Route.Listening -> ListeningPage(session)
        is Route.BeatsLike -> BeatsLikePage(session, route.of)
        Route.NewContest -> NewContestPage(session)
        Route.NewNews -> NewNewsPage(session)
        Route.Problem -> ProblemPage(session, { session.back() })
        Route.Credits -> CreditsPage { session.back() }
        is Route.Lessons -> LessonsPage({ session.flag("lesson_$it") }, { session.flag("lesson_$it", true) }, { session.back() }, first = route.first, young = session.young != null)
        Route.Problems -> ProblemsPage(session)
        Route.NewRelease -> NewReleasePage(session)
    }
}
