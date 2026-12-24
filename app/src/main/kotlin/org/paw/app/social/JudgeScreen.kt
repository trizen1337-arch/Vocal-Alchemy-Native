package org.paw.app.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.paw.app.ui.AppButton
import org.paw.app.ui.Colors
import org.paw.app.ui.LabelStyle
import org.paw.app.ui.NumberStyle
import org.paw.app.ui.NameStyle

/**
 * Judge sessions. The server picks the song; this screen shows no title and
 * no artist, only a length, until the rating is locked in. It reports how
 * far playback got every few seconds, and the server decides what counts.
 */
@Composable
fun JudgeScreen(session: SocialSession) {
    var assignment by remember { mutableStateOf<Assignment?>(null) }
    var empty by remember { mutableStateOf(false) }
    var heard by remember { mutableLongStateOf(0L) }
    var score by remember { mutableStateOf<Int?>(null) }
    var comment by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf<Reveal?>(null) }
    var credits by remember { mutableIntStateOf(session.me?.credits ?: 0) }
    var today by remember { mutableIntStateOf(0) }
    var cap by remember { mutableIntStateOf(30) }
    var round by remember { mutableIntStateOf(0) }
    val player = session.player
    val key = assignment?.let { "judge:${it.id}" }

    LaunchedEffect(round) {
        session.call {
            val s = session.api.judgeStats()
            credits = s.optInt("credits")
            today = s.optInt("creditsToday")
            cap = s.optInt("dailyCap", 30)
        }
    }
    // Tell the server where playback is, every few seconds while it plays.
    LaunchedEffect(key) {
        val a = assignment ?: return@LaunchedEffect
        while (isActive) {
            delay(5_000)
            if (player.current == key && player.playing) {
                val pos = player.positionMs
                session.call {
                    val r = session.api.judgePing(a.id, pos)
                    heard = r.optLong("heardMs")
                }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { if (player.current?.startsWith("judge:") == true) player.release() } }

    fun next() {
        reveal = null
        score = null
        comment = ""
        heard = 0
        empty = false
        session.call {
            val a = session.api.judgeNext()
            assignment = a
            empty = a == null
            heard = a?.heardMs ?: 0
            if (a != null) player.play("judge:${a.id}", session.api.url(a.audio), session.api.authHeaders())
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
    TopBar("Judge")
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Note("$credits credits · $today of $cap earned today. One credit for each song you rate; spend them on judged listens for your own songs.")
        val r = reveal
        val a = assignment
        when {
            r != null -> Card {
                Text("That was", style = LabelStyle)
                Text(r.title, style = org.paw.app.ui.TitleStyle)
                Text("by @${r.artist.handle}", style = NameStyle)
                Note(if (r.capReached) "You've reached today's credit limit; ratings still help the artist." else "+${r.creditsEarned} credit")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton("Next song", accent = Colors.accent, filled = true, onClick = { next() })
                    AppButton("See the song", onClick = { session.open(Route.TrackPage(r.trackId)) })
                }
            }
            a == null && !empty -> Card {
                Text("Rate new songs one at a time. You won't see whose song it is until your rating is in, and they'll never see it was you.", style = org.paw.app.ui.BodyStyle)
                AppButton("Start judging", accent = Colors.accent, filled = true, onClick = { next() })
            }
            a == null -> Card {
                Note("Nothing to judge right now. Come back later.")
                AppButton("Try again", onClick = { next() })
            }
            else -> {
                val ready = heard >= a.needMs
                Card {
                    Text("New song", style = LabelStyle)
                    val mine = player.current == key
                    Bar(if (mine && player.durationMs > 0) player.positionMs.toFloat() / player.durationMs else 0f,
                        mark = a.needMs.toFloat() / a.durationMs.coerceAtLeast(1))
                    Row {
                        Text("${clock(if (mine) player.positionMs else 0)} / ${clock(a.durationMs)}", style = NumberStyle, modifier = Modifier.weight(1f))
                        Text(if (ready) "Ready to rate" else "Rate after ${clock(a.needMs)}", style = NumberStyle.copy(color = if (ready) Colors.green else Colors.dim))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppButton(if (mine && player.playing) "Pause" else "Play", accent = Colors.accent, filled = true, onClick = {
                            if (mine) player.toggle() else player.play("judge:${a.id}", session.api.url(a.audio), session.api.authHeaders())
                        })
                        AppButton("Skip (${a.skipsLeft} left)", accent = Colors.dim, enabled = a.skipsLeft > 0, onClick = {
                            session.call { session.api.judgeSkip(a.id); player.release(); next() }
                        })
                    }
                }
                Text("Your rating", style = LabelStyle)
                ScoreRow(score) { score = it }
                TextArea(comment, { comment = it }, "What works, what doesn't (optional, anonymous)", 500)
                AppButton(
                    "Lock in rating",
                    accent = Colors.accent,
                    filled = true,
                    enabled = score != null && ready,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val s = score ?: return@AppButton
                        val pos = player.positionMs
                        session.call {
                            // One last report, so the server has the newest position.
                            heard = session.api.judgePing(a.id, pos).optLong("heardMs")
                            val res = session.api.judgeRate(a.id, s, comment)
                            player.release()
                            reveal = res
                            assignment = null
                            credits = res.credits
                            round++
                        }
                    },
                )
            }
        }
    }
}
}
