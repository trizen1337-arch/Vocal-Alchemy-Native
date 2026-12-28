package org.paw.app.social

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.paw.app.ui.Colors

@Composable
fun LeagueBoard(session: SocialSession) {
    val load = session.load("leagues") { session.api.get("/v1/leagues") }
    Ready(load, big = true) { data ->
        val week = data.getLong("next")
        LaunchedEffect(week) {
            kotlinx.coroutines.delay((week - System.currentTimeMillis()).coerceAtLeast(60000L))
            load.again()
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Section("Weekly leagues", "Refresh") { load.again() }
                Text("Choose your weeks. No automatic entry. Casual battles never change your rank.", style = Type.small)
                Text("Next draw · ${day(week,"EEE d MMM, HH:mm")}", style = Type.title)
            }
            items(data.list("leagues") { it }) { league ->
                val mode = league.getString("mode")
                val checked = league.getInt("checked")
                val counts = league.getJSONArray("counts")
                val match = league.optJSONObject("match")
                fun enter(n: Int) {
                    session.call {
                        session.api.post("/v1/leagues/$mode", "week" to week, "rounds" to n)
                        load.again()
                        session.message = if (n == 0) "Paused for next week" else "Entered for one week"
                    }
                }
                Panel {
                    Text(if (mode == "beat") "On Beat" else "Acapella", style = Type.h1)
                    Text(if (mode == "beat") "Both artists get the same Beat of the Day at the draw." else "Voice only. No instrumental.", style = Type.small)
                    if (match != null) {
                        Text("This week · @${match.getString("against")}", style = Type.title.copy(color = Colors.warn))
                        for (link in match.list("links") { it }) {
                            TextAction("Listen to round ${link.getInt("round")}", { session.open(Route.BattlePage(link.getString("id"))) })
                        }
                        val n = match.getInt("round")
                        val due = match.getLong("due")
                        when {
                            n > match.getInt("rounds") -> Text("All rounds submitted", style = Type.small)
                            due <= System.currentTimeMillis() -> Text("Round closed without a pair. No ranking loss.", style = Type.small)
                            match.getBoolean("sent") -> Text("Waiting for the other verse", style = Type.small)
                            else -> {
                                Text("Round $n due ${day(due,"EEE d MMM, HH:mm")}", style = Type.small)
                                Push(if (n == 1) "Record opener" else "Record rebuttal", {
                                    val goal = Goal.CallOut(match.getString("against"),match.getString("id"),n)
                                    session.open(Route.GetVerse(goal,match.str("beat")?.let { BeatTag(it,match.optString("title"),null) }))
                                }, Modifier.fillMaxWidth())
                            }
                        }
                    } else if (league.getBoolean("entered")) Text("No eligible pairing this week. No loss.", style = Type.small)
                    Text(if (checked == 0) "Next week · sitting out" else "Next week · ${count(checked,"round")}", style = Type.title)
                    Text("90 seconds per verse. Five days split evenly across rounds. Both sides unlock together for rebuttals.", style = Type.small)
                    for (n in 1..3) {
                        val name = count(n,"round")
                        Push("${if (checked == n) "Entered · " else ""}$name · ${counts.getInt(n-1)} signed up", {
                            session.ask("Join for $name?", "One matchup only. You can pause before the draw. An unmatched entry costs nothing.", "Join", danger = false) { enter(n) }
                        }, Modifier.fillMaxWidth(), look = if (checked == n) Look.Main else Look.Quiet, enabled = checked != n)
                    }
                    if (checked != 0) TextAction("Pause next week", { enter(0) })
                    Text("Standings · ${data.getString("season")}", style = Type.title)
                    Text("3 points for a win, 1 for a draw. Each round needs 3 votes. Equal points share rank.", style = Type.small)
                    val standings = league.list("standings") { it }
                    if (standings.isEmpty()) Text("No ranked results yet", style = Type.small)
                    val last = league.list("last") { it }
                    for (row in standings) Text("#${row.getInt("rank")}  @${row.getString("handle")}   ·   ${row.getInt("points")} pts", style = Type.body)
                    if (last.isNotEmpty()) {
                        var history by remember(mode) { mutableStateOf(false) }
                        TextAction(if (history) "Hide previous month" else "Previous month", { history = !history })
                        if (history) for (row in last) Text("#${row.getInt("rank")}  @${row.getString("handle")}   ·   ${row.getInt("points")} pts", style = Type.small)
                    }
                }
            }
        }
    }
}

@Composable
fun BattleRadio(session: SocialSession) {
    val load = session.load("battle-radio") { session.api.get("/v1/battle-radio") }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(300_000); load.again() } }
    Ready(load, big = true) { data ->
        val line = data.list("battles", Battle::from)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
            item {
                Section("Battle Radio","Refresh") { load.again() }
                Panel {
                    Text("Listen to both sides, then vote. The lineup refreshes every five minutes.", style = Type.small)
                    if (line.isNotEmpty()) Push("Play the lineup", { session.playBattleRadio(line) }, Modifier.fillMaxWidth(), icon = Glyph.Radio)
                    else Text("No battles on air yet.", style = Type.body)
                    if (session.battleStation) Text("Battle Radio · Playback controls in the player", style = Type.small)
                    TextAction("Hot beat · Beat of the Day", { session.open(Route.BeatDayPage) })
                }
            }
            items(line, key = { it.id }) { b ->
                if (b.id == data.str("spotlight")) Section("Battle of the Week")
                if (b.id == data.str("sponsored")) Section("Sponsored matchup")
                BattleCard(b,session)
                b.by?.beat?.let { beat ->
                    TextAction("Hear the beat · ${beat.title}", { session.open(Route.BeatPage(beat.id)) })
                }
            }
            if (data.optBoolean("team")) item { PlaylistInbox(session) }
        }
    }
}

@Composable
private fun PlaylistInbox(session: SocialSession) {
    val load = session.load("playlist-inbox") { session.api.get("/v1/pitches").list("tracks", Track::from) }
    Column {
        Section("Playlist submissions", "Refresh") { load.again() }
        Ready(load) { tracks ->
            for (t in tracks) {
                SongRow(t,session)
                Row {
                    TextAction("Add to playlist", { session.addToPlaylist(t) })
                    TextAction("Clear", { session.call { session.api.delete("/v1/pitches/${t.id}"); load.again() } })
                }
            }
        }
    }
}

fun SocialSession.boostBattle(id: String) = call {
    val path = "/v1/battles/$id/promote"
    val quote = api.get(path)
    show { close ->
        var pushes by remember { mutableIntStateOf(1) }
        val cost = quote.getInt("cost") * pushes
        val share = 100.0 * (quote.getLong("pushes") + pushes) / (quote.getLong("total") + pushes)
        SheetBody("Promote the whole battle", "Both verses play together. Either artist can add pushes until one hour before voting ends.") {
            Text("You have ${quote.getInt("credits")} credits", style = Type.body)
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly) {
                for (n in listOf(1,2,5,10,20)) TextAction(if (pushes == n) "✓ $n" else "$n", { pushes = n })
            }
            Text("${count(pushes,"push","pushes")} · ${"%.1f".format(share)}% estimated share of sponsored slots", style = Type.title)
            Text("One draw every five minutes until voting closes. Shares change with other purchases. No guaranteed plays or extra vote weight.", style = Type.small)
            Push("Spend $cost credits", {
                close()
                ask("Spend $cost credits?", "This promotes both artists until voting closes.", "Promote", danger = false) {
                    call {
                        api.post(path,"with" to "credits","cost" to cost,"pushes" to pushes,"request" to quote.getString("request"))
                        refreshMe()
                        message = "Battle Radio promotion active"
                    }
                }
            }, Modifier.fillMaxWidth(), enabled = quote.getInt("credits") >= cost)
        }
    }
}
