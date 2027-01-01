package org.paw.app.social

import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import org.paw.app.barvis.Act
import org.paw.app.barvis.Done
import org.paw.app.barvis.Step
import org.paw.app.barvis.Miss
import org.paw.app.barvis.Where
import org.paw.app.barvis.plainName
import org.paw.app.barvis.runSteps
import org.paw.app.ui.BarvisCard
import org.paw.app.ui.BarvisHost

// What Barvis does outside a song. It opens screens and starts music. It never
// posts, sends, follows, blocks, deletes or spends: for those it opens the
// place where that is done, and says which button.

/** Barvis's card, up from the bottom. [listening] starts with the microphone lit, [how] with what he knows about that. */
fun SocialSession.askBarvis(listening: Boolean = false, how: org.paw.app.barvis.HowTo? = null) = show { close ->
    val people = barvisNames()
    BarvisCard(
        BarvisHost(
            Where.App, run = ::barvisDo, say = { message = it }, names = people, next = { studio?.whatNext() }, send = ::barvisMissed, ears = studio?.ears,
            lessonsOpen = lessonsAvailable(), openTutorial = ::openTutorial, openGuide = ::openGuide,
        ),
        onClose = close, listening = listening, how = how,
    )
}

/** Whoever they follow or write with can be called by name alone. Asked for once, and never waited for. */
@Composable
fun SocialSession.barvisNames(): List<String> {
    val handle = me?.handle ?: return emptyList()
    return load("barvis-names-$handle") {
        (api.follows(handle, false) + runCatching { api.chats().rows.mapNotNull { it.person } }.getOrDefault(emptyList())).flatMap { listOf(it.handle, it.displayName) }.filter { it.isNotBlank() }.distinct()
    }.value.orEmpty()
}

/** Does what he understood; what needs a song that is only opening waits for it. */
fun SocialSession.barvisDo(steps: List<Step>): Done = runSteps(steps, act = { barvis(it) }, later = { studio?.later(it) })

/** A line he got wrong, on its way to whoever runs Deivox. They said yes to it. */
fun SocialSession.barvisMissed(m: Miss) { scope.launch { problems.send(m.title, null, m.details) } }

/** Does [step]. */
fun SocialSession.barvis(step: Step): Done {
    if (studio == null && step.act in org.paw.app.barvis.OPENS_SONG) return Done.Not("Studio isn't available here.")
    val who = step.slot.trim().removePrefix("@")
    // The studio, a new song and the settings of both work without an account.
    if (!signedIn && step.act !in WITHOUT_ACCOUNT) { open(Route.Account); return Done.Not("That needs an account. You can join or sign in here") }
    fun go(r: Route): Done { open(r); return Done.Yes() }
    fun theirs(r: Route, how: String): Done { open(r); return Done.Yes(how) }
    fun mine(how: String): Done { select(Tab.Me); return Done.Yes(how) }
    return when (step.act) {
        Act.Feed -> { select(Tab.Feed); Done.Yes() }
        Act.Studio -> { select(Tab.Studio); Done.Yes() }
        Act.Discover -> { select(Tab.Discover); Done.Yes() }
        Act.Me -> { select(Tab.Me); Done.Yes() }
        Act.Search -> go(Route.Search(step.slot.trim()))
        Act.Person -> { if (who.isEmpty()) open(Route.Search()) else findPerson(who) { open(Route.ProfilePage(it.handle)) }; Done.Yes() }
        Act.Followers -> me?.let { go(Route.Follows(it.handle, true)) } ?: mine("Your followers are on your page")
        Act.MyStats -> go(Route.MyStats)
        Act.Charts -> go(Route.Charts())
        Act.CrewClash -> go(Route.Charts("crews"))
        Act.Battles -> go(Route.Battles())
        Act.Contests -> go(Route.Contests)
        Act.Beats -> go(Route.Beats())
        Act.BeatDay -> go(Route.BeatDayPage)
        Act.Crews -> go(Route.Crews)
        Act.Chats -> go(Route.Chats)
        Act.Chat -> { if (who.isEmpty()) open(Route.Chats) else findPerson(who) { open(Route.Chat(it.handle)) }; Done.Yes() }
        Act.Activity -> go(Route.Activity)
        Act.Judge -> go(Route.Judge)
        Act.Feedback -> go(Route.FeedbackPage())
        Act.Listened -> { whatBarvisSaid(); Done.Yes() }
        Act.Career -> go(Route.CareerPage)
        Act.Radio -> go(if (who.isEmpty()) Route.Radio else Route.StationPage("say:$who"))
        Act.MusicPlay -> if (nowPlaying == null) go(Route.Radio) else { if (!player.playing) player.toggle(); Done.Yes() }
        Act.Featured -> go(Route.Featured)
        Act.Playlists -> go(Route.Playlists(false))
        Act.Collabs -> go(Route.Collabs())
        Act.EditProfile -> go(Route.EditProfile)
        Act.Settings -> go(Route.Settings)
        Act.StudioSettings -> { studio?.settings(); Done.Yes() }
        Act.Membership -> go(Route.MembershipPage)
        Act.Security -> go(Route.Security)
        Act.Blocked -> go(Route.Blocked)
        Act.ReportProblem -> go(Route.Problem)
        Act.CreditsPage -> go(Route.Credits)
        Act.NewSong -> { recordBare(null); Done.Yes() }
        Act.Write -> { studio?.write(); Done.Yes() }
        Act.MakeBeat -> { studio?.makeBeat(); Done.Yes() }
        Act.PostSong -> go(Route.Post())
        Act.PostPhoto -> go(Route.PostPhoto)
        Act.ShareBeat -> go(Route.PostBeat)
        Act.StartBattle -> { if (who.isEmpty()) open(Route.GetVerse(Goal.CallOut(null))) else findPerson(who) { open(Route.GetVerse(Goal.CallOut(it.handle))) }; Done.Yes() }
        Act.NewCollab -> { if (who.isEmpty()) open(Route.NewCollab()) else findPerson(who) { open(Route.NewCollab(it.handle)) }; Done.Yes() }
        Act.NewCrew -> go(Route.NewCrew)
        Act.NewRoom -> go(Route.NewRoom("private"))
        Act.OpenSong -> if (studio?.openSong(step.slot) == true) Done.Yes() else { select(Tab.Studio); if (step.slot.isBlank()) Done.Not("There's no song in your studio yet") else Done.Not("I couldn't find a unique song for “${step.slot}”. Select it in Studio.") }
        Act.WhatNow -> { select(Tab.Studio); Done.Yes() }
        Act.MusicPause -> { if (player.playing) player.toggle(); Done.Yes() }
        Act.MusicNext -> { if (hasNext) skip(1); Done.Yes() }

        // Theirs to tap.
        Act.SendToHot -> mine("Open the song and tap “Send to Hot”")
        Act.DeletePost -> mine("Open the song, tap ⋮ and then “Delete”")
        Act.DeleteSong -> { select(Tab.Studio); Done.Yes("Tap ⋮ on the song and then “Delete…”") }
        Act.DeleteAccount -> theirs(Route.Settings, "“Delete my account” is at the very bottom. It can't be undone")
        Act.SignOut -> theirs(Route.Settings, "“Sign out” is near the bottom")
        Act.SendMessage -> { if (who.isEmpty()) open(Route.NewChat) else findPerson(who) { open(Route.Chat(it.handle)) }; Done.Yes("Write it here. I don't send anything myself") }
        Act.Follow -> { if (who.isEmpty()) open(Route.Search()) else findPerson(who) { open(Route.ProfilePage(it.handle)) }; Done.Yes("Tap “Follow” on their page") }
        Act.Block -> { if (who.isEmpty()) open(Route.Search()) else findPerson(who) { open(Route.ProfilePage(it.handle)) }; Done.Yes("Tap ⋮ on their page, then “Block” or “Report”") }

        // Inside a song.
        Act.Tracks, Act.Mixer, Act.Pads, Act.Keys, Act.Lyrics, Act.SongSettings, Act.Input, Act.Takes, Act.Effects, Act.Tune, Act.MixForMe, Act.Mastering, Act.SaySound, Act.AddBeat, Act.Export, Act.Record, Act.Stop, Act.Play, Act.Pause, Act.Restart, Act.Undo,
        Act.Chop, Act.ToPads, Act.Analyze, Act.EvenOut, Act.Redo, Act.SetTempo, Act.Click, Act.CountIn, Act.Mute, Act.Solo, Act.Volume, Act.Autotune, Act.Loop, Act.AddDrums, Act.AddInstrument, Act.AddTrack, Act.Retake, Act.Monitor, Act.DeleteTake -> Done.Elsewhere
    }
}

/** What he said about the last song he listened to, or how he gets to hear one. */
private fun SocialSession.whatBarvisSaid() = call {
    val him = api.barvisSelf()
    when {
        !him.here -> open(Route.FeedbackPage())
        him.off -> { open(Route.Settings); message = "You switched my listening off. “Barvis listens to my songs” turns it back on" }
        him.latest != null -> open(Route.Listened(him.latest))
        him.next == "members" -> { open(Route.MembershipPage); message = "I listen to every song a member posts" }
        else -> { open(Route.Post()); message = "I haven't heard a song of yours yet. Post one and I listen" }
    }
}

private val WITHOUT_ACCOUNT = Act.entries.filter { it.inSong }.toSet() + setOf(Act.Studio, Act.NewSong, Act.Write, Act.MakeBeat, Act.OpenSong, Act.StudioSettings, Act.ReportProblem, Act.CreditsPage, Act.DeleteSong, Act.WhatNow, Act.MusicPause, Act.MusicNext)

/** The one artist who is called that; the search with the name in it when there are several, or none. */
private fun SocialSession.findPerson(name: String, then: (Person) -> Unit) {
    call {
        val found = api.search(name, "artists").artists
        val said = plainName(name)
        val same = found.filter { plainName(it.handle) == said || plainName(it.label) == said }
        val one = same.singleOrNull() ?: found.singleOrNull()?.takeIf { said.length >= 4 }
        if (one != null) then(one) else open(Route.Search(name))
    }
}
