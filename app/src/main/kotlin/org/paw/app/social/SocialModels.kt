package org.paw.app.social

import org.json.JSONArray
import org.json.JSONObject

// What the social backend (social/worker) sends back, as plain values.
// Parsing is forgiving: a field the server adds later is ignored, and one it
// leaves out falls back to empty.

data class Person(
    val handle: String,
    val displayName: String = "",
    val avatar: String? = null,
    val verified: Boolean = false,
    val rookie: Boolean = false,
    val id: String = "",
    val online: Boolean = false,
    /** Null where the server didn't say, as on a song. */
    val youFollow: Boolean? = null,
    val followers: Int = 0,
    val crowns: Int = 0,
    val judged: Int = 0,
    val respect: Int = 0,
    /** Has a membership now, and the ring that goes with it. */
    val member: Boolean = false,
    /** What they wear around their picture. Null while titles are off, and from a server from before them. */
    val title: Title? = null,
    /** "admin" or "mod": who runs the place. Kept apart from what anybody can earn. */
    val staff: String? = null,
) {
    val label: String get() = displayName.ifBlank { handle }

    companion object {
        fun from(o: JSONObject?): Person? = o?.takeIf { it.optString("handle").isNotEmpty() }?.let {
            Person(
                it.optString("handle"), it.optString("displayName"), it.str("avatar"), it.optBoolean("verified"), it.optBoolean("rookie"),
                it.optString("id"), it.optBoolean("online"), if (it.has("youFollow")) it.optBoolean("youFollow") else null,
                it.optInt("followers"), it.optInt("crowns"), it.optInt("judged"), it.optInt("respect"), it.optBoolean("member") || it.optBoolean("premium"),
                Title.from(it.optJSONObject("title")), it.str("staff"),
            )
        }
    }
}

data class Link(val kind: String, val url: String)

data class CrewTag(val name: String, val slug: String, val picture: String?, val hiring: Boolean)

/** The server, not a local age guess, decides the restricted experience. */
data class YoungAccess(val group: String, val state: String, val mayPost: Boolean, val mayChat: Boolean) {
    val open get() = state == "open" && group in setOf("13_15", "16_17")
    val canPost get() = open && mayPost
    val canChat get() = open && mayChat
    companion object {
        fun from(o: JSONObject) = YoungAccess(o.optString("group"), o.optString("state", "closed"), o.optBoolean("mayPost"), o.optBoolean("mayChat"))
    }
}

data class Profile(
    val person: Person,
    val bio: String,
    val banner: String?,
    val city: String,
    val links: List<Link>,
    val since: Long,
    val following: Int,
    val tracks: Int,
    val plays: Int,
    val likes: Int,
    val featured: Int,
    val battles: Int,
    val wins: Int,
    val losses: Int,
    val contestWins: Int,
    val crew: CrewTag?,
    val pinned: Track?,
    val premium: Boolean,
    val youFollow: Boolean,
    val followsYou: Boolean,
    val youBlocked: Boolean,
    // Only on your own.
    val role: String?,
    val owner: Boolean,
    val credits: Int,
    val memberUntil: Long?,
    val storageUsed: Long,
    val storageLimit: Long,
    val hasPassword: Boolean,
    val twoStep: Boolean,
    val hideOnline: Boolean,
    val barvisOff: Boolean,
    val messagesFrom: String,
    /** Where you stand in the team: 0 not in it, 1 a mod, 2 an admin, 3 the owner. */
    val team: Int = 0,
    /** How much waits for you there. */
    val waiting: Int = 0,
    /** Writes team reviews; picks Featured songs. Each is a role of its own, whatever the place in the team. */
    val canReview: Boolean = false,
    val canCurate: Boolean = false,
    val mutedUntil: Long? = null,
    /** Whether other people can send your songs to Hot. */
    val othersMaySend: Boolean = true,
    /** Whether Barvis brings you up when others look for people to make a song with. */
    val suggestMe: Boolean = true,
    /** What they came for: "listen", "make" or "both". An older server doesn't say, and those are all artists. */
    val hereFor: String = "make",
    /** Whether the house rules are agreed to. Null from a server that doesn't say. */
    val rulesAccepted: Boolean? = null,
    val publicProfileUrl: String? = null,
    val young: YoungAccess? = null,
    val plain: Boolean = false,
    /** From before birthdays were asked, and now younger people can be here: ask once whether this is a grown-up. */
    val askAdult: Boolean = false,
    /** Up to three titles, in words. */
    val tags: List<Title> = emptyList(),
    /** Only on your own: whether there are titles here at all. */
    val titlesOn: Boolean = false,
) {
    val handle: String get() = person.handle
    val isTeam: Boolean get() = team > 0
    val isAdmin: Boolean get() = role == "admin"
    val isReviewer: Boolean get() = role == "reviewer" || isAdmin

    companion object {
        fun from(o: JSONObject): Profile {
            val b = o.optJSONObject("battles")
            return Profile(
                person = Person.from(o) ?: Person(""),
                bio = o.optString("bio"),
                banner = o.str("banner"),
                city = o.optString("city"),
                links = o.list("links") { Link(it.optString("kind"), it.optString("url")) },
                since = o.optLong("since"),
                following = o.optInt("following"),
                tracks = o.optInt("tracks"),
                plays = o.optInt("plays"),
                likes = o.optInt("likes"),
                featured = o.optInt("featured"),
                battles = b?.optInt("n") ?: 0,
                wins = b?.optInt("wins") ?: 0,
                losses = b?.optInt("losses") ?: 0,
                contestWins = o.optInt("contestWins"),
                crew = o.optJSONObject("crew")?.let { CrewTag(it.optString("name"), it.optString("slug"), it.str("picture"), it.optBoolean("hiring")) },
                pinned = o.optJSONObject("pinned")?.let(Track::from),
                premium = o.optBoolean("premium"),
                youFollow = o.optBoolean("youFollow"),
                followsYou = o.optBoolean("followsYou"),
                youBlocked = o.optBoolean("youBlocked"),
                role = o.str("role"),
                owner = o.optBoolean("owner"),
                credits = o.optInt("credits"),
                memberUntil = if (o.isNull("memberUntil")) null else o.optLong("memberUntil").takeIf { it > 0 },
                storageUsed = o.optLong("storageUsed"),
                storageLimit = o.optLong("storageLimit"),
                hasPassword = o.optBoolean("hasPassword", true),
                twoStep = o.optBoolean("twoStep"),
                hideOnline = o.optBoolean("hideOnline"),
                barvisOff = o.optBoolean("barvisOff"),
                messagesFrom = o.optString("messagesFrom", "requests"),
                othersMaySend = o.optBoolean("othersMaySend", true),
                suggestMe = o.optBoolean("suggestMe", true),
                hereFor = o.str("hereFor") ?: "make",
                rulesAccepted = if (o.has("rulesAccepted")) o.optBoolean("rulesAccepted") else null,
                publicProfileUrl = o.str("publicProfileUrl"),
                young = o.optJSONObject("young")?.let(YoungAccess::from),
                plain = o.optBoolean("plain") || o.optJSONObject("young") != null,
                askAdult = o.optBoolean("askAdult"),
                tags = o.optJSONArray("tags")?.let { a -> (0 until a.length()).mapNotNull { Title.from(a.optJSONObject(it)) } } ?: emptyList(),
                titlesOn = o.optBoolean("titlesOn"),
                // A server from before there were mods only says that someone is an admin.
                team = o.optInt("team", if (o.optBoolean("owner")) 3 else if (o.str("role") == "admin") 2 else 0),
                waiting = o.optInt("waiting"),
                canReview = o.optBoolean("canReview"),
                canCurate = o.optBoolean("canCurate"),
                mutedUntil = if (o.isNull("mutedUntil")) null else o.optLong("mutedUntil").takeIf { it > 0 },
            )
        }
    }
}

/** How judging went, seen by the artist alone. Never who judged. */
data class Judged(val count: Int, val rating: Double?, val guaranteed: Int, val bonusLeft: Int, val feedbackOnly: Int = 0)

data class BeatTag(val id: String, val title: String, val by: Person?)

data class Track(
    val id: String,
    val title: String,
    val artist: Person,
    val durationMs: Long = 0,
    val description: String = "",
    /** song, or photo: a post that is only a picture. */
    val kind: String = "song",
    val status: String = "live",
    val likes: Int = 0,
    val comments: Int = 0,
    val plays: Int = 0,
    val audio: String? = null,
    val preview: String? = null,
    val youLiked: Boolean = false,
    val cover: String? = null,
    val feats: List<Person> = emptyList(),
    /** Names of people on it who aren't here. */
    val guests: List<String> = emptyList(),
    /** Asked to be on it, and not answered yet: only the one whose song it is sees them. */
    val asked: List<Person> = emptyList(),
    /** The viewer is one of them. */
    val asksYou: Boolean = false,
    val genre: String = "",
    /** What kind of song it is, in its artist's words: how it sounds, and what kind of writing it is. */
    val sound: List<String> = emptyList(),
    val writing: List<String> = emptyList(),
    /** For the artist alone: what they told Barvis they were going for, and whether he leaves this one be. */
    val goingFor: String = "",
    val barvisOff: Boolean = false,
    val explicit: Boolean = false,
    val peaks: String = "",
    val lyrics: String = "",
    val beat: BeatTag? = null,
    val beatCredit: String = "",
    val featured: Boolean = false,
    val battleOnly: Boolean = false,
    /** The verse of a blind call nobody has answered: whoever sent it hears it, and nobody else. */
    val sealed: Boolean = false,
    val at: Long = 0,
    val reactions: Map<String, Int> = emptyMap(),
    val yourReactions: Set<String> = emptySet(),
    /** Its place in this week's chart. */
    val rank: Int? = null,
    /** organic | push | crew | boost, in the Hot feed only. */
    val slot: String? = null,
    val link: String? = null,
    val publicShareUrl: String? = null,
    val judged: Judged? = null,
    val canFinish: Boolean = false,
    val contestId: String? = null,
    val battleId: String? = null,
    val collabId: String? = null,
    val canLinkProject: Boolean = false,
    val pinnedComment: String? = null,
) {
    val boosted: Boolean get() = slot == "boost"
    val isPhoto: Boolean get() = kind == "photo"
    val people: List<Person> get() = listOf(artist) + feats
    /** Everyone on it, here or not. */
    val together: Boolean get() = feats.isNotEmpty() || guests.isNotEmpty()
    fun names(between: String = ", ") = (people.map { it.label } + guests).joinToString(between)
    /** When the server said this, on the phone's running clock; 0 for a copy that was changed here. */
    internal var seen = 0L

    companion object {
        fun from(o: JSONObject): Track = Track(
            id = o.optString("id"),
            title = o.optString("title"),
            artist = Person.from(o.optJSONObject("artist")) ?: Person(""),
            durationMs = o.optLong("durationMs"),
            description = o.optString("description"),
            kind = o.optString("kind", "song"),
            status = o.optString("status", "live"),
            likes = o.optInt("likes"),
            comments = o.optInt("comments"),
            plays = o.optInt("plays"),
            audio = o.str("audio"),
            preview = o.str("preview"),
            youLiked = o.optBoolean("youLiked"),
            cover = o.str("cover"),
            feats = o.list("feats") { Person.from(it) },
            guests = o.strings("guests"),
            asked = o.list("asked") { Person.from(it) },
            asksYou = o.optBoolean("asksYou"),
            genre = o.optString("genre"),
            sound = o.strings("sound"),
            writing = o.strings("writing"),
            goingFor = o.optString("goingFor"),
            barvisOff = o.optBoolean("barvisOff"),
            explicit = o.optBoolean("explicit"),
            peaks = o.optString("peaks"),
            lyrics = o.optString("lyrics"),
            beat = o.optJSONObject("beat")?.let { BeatTag(it.optString("id"), it.optString("title"), Person.from(it.optJSONObject("by"))) },
            beatCredit = o.optString("beatCredit"),
            featured = o.optBoolean("featured"),
            battleOnly = o.optBoolean("battleOnly"),
            sealed = o.optBoolean("sealed") && o.str("audio") == null,
            at = o.optLong("liveAt"),
            reactions = o.optJSONObject("reactions")?.let { r -> r.keys().asSequence().associateWith { r.optInt(it) } } ?: emptyMap(),
            yourReactions = o.strings("yourReactions").toSet(),
            rank = if (o.isNull("rank")) null else o.optInt("rank"),
            slot = o.str("slot"),
            canFinish = o.optBoolean("canFinish"),
            link = o.str("link"),
            publicShareUrl = o.str("publicShareUrl"),
            judged = o.optJSONObject("judged")?.let {
                Judged(it.optInt("count"), if (it.isNull("rating")) null else it.optDouble("rating"), it.optInt("guaranteed", 10), it.optInt("bonusLeft"), it.optInt("feedbackOnly"))
            },
            contestId = o.str("contestId"),
            battleId = o.str("battleId"),
            collabId = o.str("collabId"), canLinkProject = o.optBoolean("canLinkProject"),
            pinnedComment = o.str("pinnedComment"),
        ).also { it.seen = System.nanoTime() }
    }
}

data class Comment(
    val id: String, val body: String, val at: Long, val author: Person?, val parentId: String?, val likes: Int, val youLiked: Boolean, val artistLiked: Boolean,
    /** From a judge, whose name nobody gets; [score] and the rest come with it. */
    val fromJudge: Boolean, val score: Double?, val bars: Int?, val delivery: Int?, val impression: Int?, val mark: Int,
    /** What the judge ranked when they wrote it, never who it was. */
    val rank: String? = null,
) {
    companion object {
        fun from(o: JSONObject) = Comment(
            o.optString("id"), o.optString("body"), o.optLong("at"), Person.from(o.optJSONObject("author")), o.str("parentId"),
            o.optInt("likes"), o.optBoolean("youLiked"), o.optBoolean("artistLiked"), o.optBoolean("judge"),
            o.num("score"), o.num("bars")?.toInt(), o.num("delivery")?.toInt(), o.num("impression")?.toInt(), o.optInt("mark"), o.str("rank"),
        )
    }
}

// Judging --------------------------------------------------------------------

/** A judging slot: no title, no artist, no track id until the rating is in. */
data class Assignment(
    val id: String, val durationMs: Long, val needMs: Long, val heardMs: Long, val audio: String, val skipsLeft: Int,
    val lyrics: String, val peaks: String, val genre: String, val explicit: Boolean,
    /** The credit is for what is written, not for being there. */
    val wordsPay: Boolean = false,
) {
    companion object {
        fun from(o: JSONObject) = Assignment(
            o.optString("id"), o.optLong("durationMs"), o.optLong("needMs"), o.optLong("heardMs"), o.optString("audio"), o.optInt("skipsLeft"),
            o.optString("lyrics"), o.optString("peaks"), o.optString("genre"), o.optBoolean("explicit"), o.optBoolean("wordsPay"),
        )
    }
}

/** What a rating brought: whose song it was, and a credit or a listen for your own song. */
data class Verdict(val track: Track, val creditsEarned: Int, val credits: Int, val capReached: Boolean, val listensFor: String?, val listens: Int, val words: Words? = null) {
    /** What the server made of the words: useful, thin, generic, insult, hate, pasted, off, unread or none, and the parts of the song it found in them. */
    data class Words(val kind: String, val parts: List<String>)

    companion object {
        fun from(o: JSONObject): Verdict {
            val v = o.getJSONObject("revealed")
            val song = o.optJSONObject("creditsForSong")
            val track = v.optJSONObject("track")?.let(Track::from)
                ?: Track(v.optString("trackId"), v.optString("title"), Person.from(v.optJSONObject("artist")) ?: Person(""))
            return Verdict(track, o.optInt("creditsEarned"), o.optInt("credits"), o.optBoolean("capReached"), song?.str("title"), song?.optInt("listens") ?: 0,
                o.optJSONObject("words")?.let { Words(it.optString("kind"), it.strings("parts")) })
        }
    }
}

data class JudgeDesk(val credits: Int, val today: Int, val creditsToday: Int, val dailyCap: Int, val respect: Int, val judged: Int, val waiting: Int, val unread: Int, val judgeFor: Track?, val rank: String? = null) {
    companion object {
        fun from(o: JSONObject) = JudgeDesk(
            o.optInt("credits"), o.optInt("today"), o.optInt("creditsToday"), o.optInt("dailyCap", 30), o.optInt("respect"), o.optInt("judgments"),
            o.optInt("waiting"), o.optInt("unread"), o.optJSONObject("judgeFor")?.let(Track::from), o.str("rank"),
        )
    }
}

/** What a judge said about one of your songs. */
data class Feedback(
    val track: Track, val at: Long, val score: Double, val bars: Int?, val delivery: Int?, val impression: Int?, val commentId: String?, val body: String,
    /** 1 it helped, -1 generic, 0 not said yet. */
    val mark: Int,
    val rank: String? = null,
) {
    companion object {
        fun from(o: JSONObject): Feedback? = o.optJSONObject("track")?.let {
            Feedback(Track.from(it), o.optLong("at"), o.optDouble("score"), o.num("bars")?.toInt(), o.num("delivery")?.toInt(), o.num("impression")?.toInt(),
                o.str("commentId"), o.optString("body"), o.optInt("mark"), o.str("rank"))
        }
    }
}

// Battles --------------------------------------------------------------------

data class Battle(
    val id: String, val title: String, val status: String, val direct: Boolean, val at: Long, val answerBy: Long, val votingEnds: Long,
    val by: Track?, val to: Track?, val calledOut: Person?, val votes: Int, val comments: Int,
    /** "by" or "to": which verse is yours, and which one you voted for. */
    val yourSide: String?, val yourVote: String?,
    /** The first verse's share of the votes, hidden until you voted. */
    val byShare: Float?,
    /** by | to | draw, once it is over. */
    val winner: String?,
    val heardBy: Long, val heardTo: Long, val needBy: Long, val needTo: Long,
    /** Nobody hears the first verse until it is answered. */
    val blind: Boolean = false,
) {
    val live: Boolean get() = status == "voting"
    val label: String get() = title.ifBlank { listOfNotNull(by?.title, to?.title).joinToString(" / ") }

    companion object {
        fun from(o: JSONObject): Battle {
            val heard = o.optJSONObject("heard")
            val need = o.optJSONObject("need")
            return Battle(
                o.optString("id"), o.optString("title"), o.optString("status"), o.optBoolean("direct"), if (o.has("at")) o.optLong("at") else o.optLong("createdAt"),
                o.optLong("answerBy"), o.optLong("votingEnds"),
                o.optJSONObject("by")?.let(Track::from), o.optJSONObject("to")?.let(Track::from), Person.from(o.optJSONObject("calledOut")),
                o.optInt("votes"), o.optInt("comments"), o.str("yourSide"), o.str("yourVote"), o.num("byShare")?.toFloat(), o.str("winner"),
                heard?.optLong("by") ?: 0, heard?.optLong("to") ?: 0, need?.optLong("by") ?: 0, need?.optLong("to") ?: 0, o.optBoolean("blind"),
            )
        }
    }
}

// Cyphers --------------------------------------------------------------------

/** Someone in the lineup. [verse] is where theirs plays, for whoever may hear it. */
data class Rapper(val who: Person, val sent: Boolean, val ms: Long, val dueAt: Long?, val note: String, val verse: String?)

data class Cypher(
    val id: String, val title: String, val status: String, val host: Person?, val yours: Boolean,
    val beatId: String?, val beatTitle: String, val beatBy: Person?, val beatAudio: String,
    val bpm: Double, val introBars: Int, val bars: Int, val spots: Int, val free: Int, val anyone: Boolean, val trackId: String?,
    /** "asked", "in" without a verse, "sent", or null. */
    val you: String?, val yourDue: Long?, val yourNote: String, val people: List<Rapper>, val asked: List<Person>, val at: Long = 0,
) {
    val plan: org.paw.app.model.CypherPlan get() = org.paw.app.model.CypherPlan(id, title, bpm.toFloat(), introBars, bars)
    val beatTag: BeatTag? get() = beatId?.let { BeatTag(it, beatTitle, beatBy) }

    companion object {
        fun from(o: JSONObject): Cypher {
            val beat = o.optJSONObject("beat") ?: JSONObject()
            fun time(x: JSONObject, key: String) = if (x.isNull(key)) null else x.optLong(key)
            return Cypher(
                o.optString("id"), o.optString("title"), o.optString("status"), Person.from(o.optJSONObject("host")), o.optBoolean("yours"),
                beat.str("id"), beat.optString("title"), Person.from(beat.optJSONObject("by")), o.optString("beatAudio"),
                o.optDouble("bpm", 90.0), o.optInt("introBars"), o.optInt("bars", 8), o.optInt("spots"), o.optInt("free"), o.optBoolean("anyone"), o.str("trackId"),
                o.str("you"), time(o, "yourDue"), o.optString("yourNote"),
                o.list("people") { Rapper(Person.from(it.optJSONObject("who")) ?: Person(""), it.optBoolean("sent"), it.optLong("ms"), time(it, "dueAt"), it.optString("note"), it.str("verse")) },
                o.list("asked") { Person.from(it) }, o.optLong("createdAt"),
            )
        }
    }
}

// Songs made together --------------------------------------------------------

data class Contributor(val who: Person, val what: String, val did: Boolean)
data class Need(val what: String, val by: String?)
data class SongPart(val name: String, val by: Person?, val from: Int, val to: Int)
/** Lyrics that go into the song with the next save. */
data class WaitingWords(val id: String, val who: Person?, val heading: String, val body: String, val mine: Boolean)
data class SongVersion(val n: Int, val who: Person?, val back: Boolean, val at: Long)
data class WantsIn(val who: Person, val what: String)

/** A song several people work on in turns. What is only for them is empty for everybody else. */
data class Shared(
    val id: String, val title: String, val status: String, val host: Person?, val yours: Boolean, val anyone: Boolean,
    /** "in", "asked", "wants" to be let in, or null. */
    val you: String?,
    val people: List<Contributor>, val needs: List<Need>, val bpm: Double?, val version: Int, val updatedAt: Long, val trackId: String?,
    /** Who has it open in the studio, and whether that is oneself. */
    val inStudio: Person?, val youAreIn: Boolean, val fresh: Boolean, val waiting: Int,
    val lyrics: String, val parts: List<SongPart>, val mix: String?, val mixMs: Long, val mixOf: Int, val words: List<WaitingWords>, val versions: List<SongVersion>, val asked: List<Person>, val wants: List<WantsIn>,
    /** True only when the editing lease has a recent server heartbeat. Older servers omit it. */
    val studioLive: Boolean = false,
) {
    companion object {
        fun from(o: JSONObject): Shared {
            val there = o.optJSONObject("inStudio")
            val mix = o.optJSONObject("mix")
            return Shared(
                o.optString("id"), o.optString("title"), o.optString("status"), Person.from(o.optJSONObject("host")), o.optBoolean("yours"), o.optBoolean("anyone"), o.str("you"),
                o.list("people") { x -> Person.from(x.optJSONObject("who"))?.let { Contributor(it, x.str("what") ?: "", x.optBoolean("did")) } }, o.list("needs") { Need(it.optString("what"), it.str("by")) },
                o.num("bpm")?.takeIf { it > 0 }, o.optInt("version"), o.optLong("updatedAt"), o.str("trackId"), Person.from(there?.optJSONObject("who")), there?.optBoolean("you") == true, o.optBoolean("fresh"), o.optInt("waiting"),
                o.str("lyrics") ?: "", o.list("parts") { SongPart(it.optString("name"), Person.from(it.optJSONObject("by")), it.optInt("from"), it.optInt("to")) }, mix?.str("path"), mix?.optLong("ms") ?: 0, mix?.optInt("of") ?: 0,
                o.list("words") { WaitingWords(it.optString("id"), Person.from(it.optJSONObject("who")), it.optString("heading"), it.optString("body"), it.optBoolean("mine")) },
                o.list("versions") { SongVersion(it.optInt("n"), Person.from(it.optJSONObject("who")), it.optBoolean("back"), it.optLong("at")) },
                o.list("asked") { Person.from(it) }, o.list("wants") { x -> Person.from(x.optJSONObject("who"))?.let { WantsIn(it, x.str("what") ?: "") } },
                there?.optBoolean("live") == true,
            )
        }
    }
}

// Beats ----------------------------------------------------------------------

data class Beat(
    val id: String, val title: String, val by: Person, val about: String, val genre: String, val bpm: Double?, val key: String, val durationMs: Long,
    val cover: String?, val peaks: String, val uses: Int, val saves: Int, val taken: Int, val at: Long, val audio: String?, val youSaved: Boolean, val yours: Boolean,
) {
    val facts: String get() = listOfNotNull(bpm?.let { "${tidy(it)} BPM" }, key.ifBlank { null }, genre.ifBlank { null }?.let(::genreName)).joinToString(" · ")

    companion object {
        fun from(o: JSONObject) = Beat(
            o.optString("id"), o.optString("title"), Person.from(o.optJSONObject("by")) ?: Person(""), o.optString("about"), o.optString("genre"), o.num("bpm"),
            o.optString("key"), o.optLong("durationMs"), o.str("cover"), o.optString("peaks"), o.optInt("uses"), o.optInt("saves"), o.optInt("taken"),
            o.optLong("liveAt"), o.str("audio"), o.optBoolean("youSaved"), o.optBoolean("yours"),
        )
    }
}

fun tidy(n: Double): String = if (n % 1.0 == 0.0) "${n.toInt()}" else "%.1f".format(java.util.Locale.US, n)

val GENRES = listOf(
    "boom-bap" to "Boom bap", "trap" to "Trap", "drill" to "Drill", "melodic" to "Melodic", "lo-fi" to "Lo-fi", "conscious" to "Conscious",
    "storytelling" to "Storytelling", "freestyle" to "Freestyle", "gospel" to "Gospel", "r-and-b" to "R&B", "rock" to "Rock", "electronic" to "Electronic", "other" to "Other",
)
fun genreName(key: String): String = GENRES.firstOrNull { it.first == key }?.second ?: key

// Charts and contests --------------------------------------------------------

/** One place in a chart; exactly one of the things it can be is set. */
data class Place(
    val rank: Int, val points: Double,
    /** Places won since last week; null when there is nothing to compare, and [fresh] for a newcomer. */
    val move: Int?, val fresh: Boolean,
    val track: Track? = null, val artist: Person? = null, val beat: Beat? = null, val battle: Battle? = null, val crew: CrewCard? = null,
    /** In a contest: how many judges have heard it. */
    val judged: Int = 0,
) {
    companion object {
        fun from(o: JSONObject): Place {
            val move = o.opt("move")
            return Place(
                o.optInt("rank"), if (o.has("points")) o.optDouble("points") else o.optDouble("rating", 0.0), (move as? Number)?.toInt(), move == "new",
                o.optJSONObject("track")?.let(Track::from), Person.from(o.optJSONObject("artist")), o.optJSONObject("beat")?.let(Beat::from),
                o.optJSONObject("battle")?.let(Battle::from), o.optJSONObject("crew")?.let(CrewCard::from), o.optInt("judged"),
            )
        }
    }
}

data class Chart(val kind: String, val endsAt: Long, val places: List<Place>)

data class Contest(
    val id: String, val title: String, val rules: String, val prize: String, val startsAt: Long, val endsAt: Long, val open: Boolean, val beat: String,
    val beatTitle: String, val bpm: Double?, val banner: String?, val entries: Int, val crowns: List<Int>, val credits: List<Int>, val entryCredits: Int,
) {
    companion object {
        fun from(o: JSONObject) = Contest(
            o.optString("id"), o.optString("title"), o.optString("rules"), o.optString("prize"), o.optLong("startsAt"), o.optLong("endsAt"), o.optBoolean("open"),
            o.optString("beat"), o.optString("beatTitle"), o.num("bpm"), o.str("banner"), o.optInt("entries"),
            o.optJSONArray("crowns")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(),
            o.optJSONArray("credits")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(), o.optInt("entryCredits"),
        )
    }
}

data class ContestPage(val contest: Contest, val places: List<Place>, val yours: String?)

data class BeatDay(val beat: Beat, val songs: List<Track>, val endsAt: Long, val crowns: List<Int>, val lastBeat: Beat?, val lastSongs: List<Track>)

// Crews ----------------------------------------------------------------------

data class CrewCard(val name: String, val slug: String, val about: String, val picture: String?, val hiring: Boolean, val joining: String, val members: Int, val role: String?) {
    companion object {
        fun from(o: JSONObject) = CrewCard(
            o.optString("name"), o.optString("slug"), o.optString("about"), o.str("picture"), o.optBoolean("hiring"), o.optString("joining", "ask"), o.optInt("members"), o.str("role"),
        )
    }
}

data class CrewMember(val person: Person, val role: String, val title: String, val city: String, val plays: Int, val crowns: Int)

data class Crew(
    val id: String, val name: String, val slug: String, val about: String, val picture: String?, val banner: String?, val since: Long, val joining: String, val hiring: Boolean,
    val members: List<CrewMember>, val membersMax: Int, val power: Int, val rank: Int?, val songs: Int, val plays: Int, val likes: Int, val battlesWon: Int, val clashesWon: Int,
    val hottest: Person?, val star: Person?, val youAreMember: Boolean, val yourRole: String?, val youAsked: Boolean, val requests: Int, val inviteCode: String?,
    val pushAvailable: Boolean, val tracks: List<Track>, val beats: List<Beat>,
) {
    val youRun: Boolean get() = yourRole == "owner" || yourRole == "mod"

    companion object {
        fun from(r: JSONObject): Crew {
            val o = r.getJSONObject("crew")
            return Crew(
                o.optString("id"), o.optString("name"), o.optString("slug"), o.optString("about"), o.str("picture"), o.str("banner"), o.optLong("since"), o.optString("joining", "ask"), o.optBoolean("hiring"),
                o.list("members") { m -> Person.from(m)?.let { CrewMember(it, m.optString("role"), m.optString("title"), m.optString("city"), m.optInt("plays"), m.optInt("crowns")) } },
                o.optInt("membersMax", 50), o.optInt("power"), if (o.isNull("rank")) null else o.optInt("rank"), o.optInt("songs"), o.optInt("plays"), o.optInt("likes"),
                o.optInt("battlesWon"), o.optInt("clashesWon"), Person.from(o.optJSONObject("hottest")), Person.from(o.optJSONObject("star")), o.optBoolean("youAreMember"), o.str("yourRole"),
                o.optBoolean("youAsked"), o.optInt("requests"), o.str("inviteCode"), o.optBoolean("pushAvailable"), r.list("tracks", Track::from), r.list("beats", Beat::from),
            )
        }
    }
}

data class CrewRequest(val who: Person, val note: String, val at: Long)

// Working together -----------------------------------------------------------

data class CollabFile(val id: String, val kind: String, val name: String, val bytes: Long, val turn: Int, val from: Person?, val download: String, val mine: Boolean, val at: Long)

data class Collab(
    val id: String, val title: String, val owner: Person?, val partner: Person?, val yourTurn: Boolean, val status: String,
    /** Someone asked you, and you haven't answered. */
    val asked: Boolean, val turn: Int, val files: List<CollabFile>,
) {
    companion object {
        fun from(o: JSONObject) = Collab(
            o.optString("id"), o.optString("title"), Person.from(o.optJSONObject("owner")), Person.from(o.optJSONObject("partner")), o.optBoolean("yourTurn"),
            o.optString("status"), o.optBoolean("asked"), o.optInt("turn", 1),
            o.list("files") {
                CollabFile(it.optString("id"), it.optString("kind"), it.optString("name"), it.optLong("bytes"), it.optInt("turn"), Person.from(it.optJSONObject("from")),
                    it.optString("download"), it.optBoolean("mine"), it.optLong("at"))
            },
        )
    }
}

// Chat -----------------------------------------------------------------------

/** A song, beat, battle or playlist sent along with a message. */
data class Attachment(val kind: String, val id: String, val title: String, val cover: String?, val by: Person?, val durationMs: Long, val audio: String?) {
    companion object {
        fun from(o: JSONObject?): Attachment? = o?.let {
            Attachment(it.optString("kind"), it.optString("id"), it.optString("title"), it.str("cover"), Person.from(it.optJSONObject("by")), it.optLong("durationMs"), it.str("audio"))
        }
    }
}

data class Quote(val id: String, val name: String, val body: String)

data class ChatEmoji(val emoji: String, val count: Int, val mine: Boolean)

/** One line in a conversation, in a room or with one person. */
data class Line(
    val id: String, val body: String, val at: Long, val mine: Boolean, val from: Person?, val role: String?, val likes: Int, val youLiked: Boolean,
    val attach: Attachment?, val replyTo: Quote?, val canRemove: Boolean, val read: Boolean?,
    /** Taken down since the last look. */
    val gone: Boolean,
    val reactions: List<ChatEmoji> = emptyList(),
) {
    companion object {
        fun from(o: JSONObject): Line {
            val mine = o.optBoolean("mine")
            val liked = o.optBoolean("liked")
            return Line(
                o.optString("id"), o.optString("body"), o.optLong("at"), mine, Person.from(o.optJSONObject("from")), o.str("role"),
                if (o.has("likes")) o.optInt("likes") else if (liked) 1 else 0, if (o.has("youLiked")) o.optBoolean("youLiked") else liked && !mine,
                Attachment.from(o.optJSONObject("attach")),
                o.optJSONObject("replyTo")?.let { Quote(it.optString("id"), it.optString("name").ifBlank { it.optString("handle") }, it.optString("body")) },
                if (o.has("canRemove")) o.optBoolean("canRemove") else mine, if (o.has("read")) o.optBoolean("read") else null, o.optBoolean("gone"),
                o.list("reactions") { ChatEmoji(it.getString("emoji"), it.getInt("count"), it.getBoolean("mine")) },
            )
        }
    }
}

data class Talk(
    val lines: List<Line>, val cursor: Long, val more: Boolean, val canPost: Boolean,
    /** With one person: who, how you may write (yes, request, waiting, no), and whether they wrote first and wait for a yes. */
    val with: Person? = null, val how: String = "yes", val request: Boolean = false, val muted: Boolean = false, val seenAt: Long = 0,
) {
    companion object {
        fun from(o: JSONObject): Talk {
            val w = o.optJSONObject("with")
            return Talk(
                o.list("messages", Line::from), o.optLong("cursor"), o.optBoolean("more"), if (o.has("canPost")) o.optBoolean("canPost") else o.optBoolean("canSend"),
                Person.from(w), o.optString("how", "yes"), o.optBoolean("request"), o.optBoolean("muted"), w?.optLong("seen") ?: 0,
            )
        }
    }
}

/** A chat room: public, private or a crew's own. */
data class Room(
    val id: String, val kind: String, val name: String, val topic: String, val picture: String?, val official: Boolean, val members: Int, val joined: Boolean, val role: String?,
    val muted: Boolean, val canManage: Boolean, val lastAt: Long, val lastFrom: String?, val lastBody: String?, val unread: Int,
) {
    companion object {
        fun from(o: JSONObject): Room {
            val last = o.optJSONObject("last")
            return Room(
                o.optString("id"), o.optString("kind"), o.optString("name"), o.optString("topic"), o.str("picture"), o.optBoolean("official"), o.optInt("members"),
                o.optBoolean("joined"), o.str("role"), o.optBoolean("muted"), o.optBoolean("canManage"), o.optLong("lastAt"),
                last?.let { it.str("name")?.ifBlank { null } ?: it.str("handle") }, last?.str("body"), o.optInt("unread"),
            )
        }
    }
}

data class RoomPerson(val person: Person, val role: String)

data class RoomPage(val room: Room, val online: Int, val people: List<RoomPerson>)

/** One line of the chat list: a room, or a direct conversation. */
data class ChatRow(val at: Long, val unread: Int, val muted: Boolean, val room: Room? = null, val person: Person? = null, val lastMine: Boolean = false, val lastBody: String = "") {
    val key: String get() = room?.let { "r${it.id}" } ?: "d${person?.handle}"

    companion object {
        fun from(o: JSONObject): ChatRow? = o.optJSONObject("room")?.let(Room::from)?.let { ChatRow(it.lastAt, it.unread, it.muted, room = it) }
            ?: o.optJSONObject("dm")?.let { d ->
                val last = d.optJSONObject("last")
                Person.from(d)?.let { ChatRow(o.optLong("at"), d.optInt("unread"), d.optBoolean("muted"), person = it, lastMine = last?.optBoolean("mine") ?: false, lastBody = last?.optString("body") ?: "") }
            }
    }
}

data class ChatList(val rows: List<ChatRow>, val requests: Int)

// Around the feed ------------------------------------------------------------

data class Playlist(
    val id: String, val title: String, val about: String, val cover: String?, val covers: List<String>, val official: Boolean, val open: Boolean, val songs: Int, val by: Person?, val yours: Boolean,
    /** In "add to playlist": whether it already holds the song. */
    val has: Boolean,
) {
    companion object {
        fun from(o: JSONObject) = Playlist(
            o.optString("id"), o.optString("title"), o.optString("about"), o.str("cover"), o.strings("covers"), o.optBoolean("official"), o.optBoolean("open", true), o.optInt("songs"),
            Person.from(o.optJSONObject("by")), o.optBoolean("yours"), o.optBoolean("has"),
        )
    }
}

data class Notice(
    val id: String, val kind: String, val at: Long, val fresh: Boolean, val who: Person?, val more: Int, val trackId: String?, val title: String?, val cover: String?, val ref: String?, val body: String,
) {
    companion object {
        fun from(o: JSONObject) = Notice(
            o.optString("id"), o.optString("kind"), o.optLong("at"), o.optBoolean("fresh"), Person.from(o.optJSONObject("who")), o.optInt("more"), o.str("trackId"), o.str("title"), o.str("cover"),
            o.str("ref"), o.optString("body"),
        )
    }
}

data class News(val id: String, val title: String, val body: String, val picture: String?, val target: String, val pinned: Boolean, val at: Long) {
    companion object {
        fun from(o: JSONObject) = News(o.optString("id"), (if (o.optJSONObject("author")?.optString("id") == "system_barvis") "Official · @BARVIS — " else "") + o.optString("title"), o.optString("body"), o.str("picture"), o.optString("target"), o.optBoolean("pinned"), o.optLong("at"))
    }
}

/** A page of a feed, with the battles that belong between its songs. */
data class Feed(val tracks: List<Track>, val battles: List<Battle>, val next: Long?) {
    companion object {
        fun from(o: JSONObject) = Feed(o.list("tracks", Track::from), o.list("battles", Battle::from), if (o.isNull("next")) null else o.optLong("next"))
    }
}

data class ArtistSpotlight(val track: Track, val note: String, val endsAt: Long)

data class Discover(
    val contests: List<Contest>, val beatDay: Beat?, val clashLeader: String?, val clashEndsAt: Long, val clashCrews: Int, val top: List<Track>, val battles: List<Battle>, val featured: List<Track>,
    val playlists: List<Playlist>, val artistPlaylists: List<Playlist>, val artists: List<Person>, val tags: List<Pair<String, Int>>, val online: Int, val liveBattles: Int, val openCalls: Int, val beats: Int, val openCollabs: Int = 0,
    val spotlights: List<ArtistSpotlight> = emptyList(), val firstListen: List<Track> = emptyList(), val emerging: List<Track> = emptyList(),
) {
    companion object {
        fun from(o: JSONObject): Discover {
            val clash = o.optJSONObject("clash")
            val n = o.optJSONObject("counts") ?: JSONObject()
            return Discover(
                o.list("contests", Contest::from), o.optJSONObject("beatDay")?.let(Beat::from), clash?.optJSONObject("leader")?.str("name"), clash?.optLong("endsAt") ?: 0, clash?.optInt("crews") ?: 0,
                o.list("top", Track::from), o.list("battles", Battle::from), o.list("featured", Track::from), o.list("playlists", Playlist::from), o.list("artistPlaylists", Playlist::from),
                o.list("artists") { Person.from(it) }, o.list("tags") { it.optString("tag") to it.optInt("songs") }, n.optInt("online"), n.optInt("battles"), n.optInt("calls"), n.optInt("beats"), n.optInt("cyphers") + n.optInt("shared"),
                o.list("spotlights") { ArtistSpotlight(Track.from(it.getJSONObject("track")), it.optString("note"), it.optLong("endsAt")) },
                o.list("firstListen", Track::from), o.list("emerging", Track::from),
            )
        }
    }
}

data class Found(val artists: List<Person>, val songs: List<Track>, val battles: List<Battle>, val beats: List<Beat>, val crews: List<CrewCard>, val playlists: List<Playlist>) {
    val nothing: Boolean get() = artists.isEmpty() && songs.isEmpty() && battles.isEmpty() && beats.isEmpty() && crews.isEmpty() && playlists.isEmpty()

    companion object {
        fun from(o: JSONObject) = Found(
            o.list("artists") { Person.from(it) }, o.list("songs", Track::from), o.list("battles", Battle::from), o.list("beats", Beat::from), o.list("crews", CrewCard::from), o.list("playlists", Playlist::from),
        )
    }
}

data class CareerStep(val id: String, val have: Int, val need: Int, val credits: Int, val claimed: Boolean) {
    val done: Boolean get() = have >= need
}

data class Career(
    val credits: Int, val crowns: Int, val checkedIn: Boolean, val streak: Int, val days: List<Int>, val steps: List<CareerStep>, val week: List<CareerStep>, val weekCredits: Int,
    val weekClaimed: Boolean, val weekEndsAt: Long, val friendsPosted: Int, val friendCredits: Int,
) {
    companion object {
        fun from(o: JSONObject): Career {
            val c = o.optJSONObject("checkin") ?: JSONObject()
            val w = o.optJSONObject("week") ?: JSONObject()
            val f = o.optJSONObject("friends") ?: JSONObject()
            fun step(s: JSONObject) = CareerStep(s.optString("id"), s.optInt("have"), s.optInt("need", 1), s.optInt("credits"), s.optBoolean("claimed"))
            return Career(
                o.optInt("credits"), o.optInt("crowns"), c.optBoolean("today"), c.optInt("streak"), c.optJSONArray("days")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(),
                o.list("steps", ::step), w.list("tasks", ::step), w.optInt("credits"), w.optBoolean("claimed"), w.optLong("endsAt"), f.optInt("posted"), f.optInt("credits"),
            )
        }
    }
}

data class SongStats(
    val track: Track, val days: List<Pair<String, Int>>, val sources: Map<String, Int>, val listeners: Int, val nextMilestone: Int?, val judged: Int, val bars: Double?, val delivery: Double?, val impression: Double?,
) {
    companion object {
        fun from(o: JSONObject): SongStats {
            val j = o.optJSONObject("judged") ?: JSONObject()
            val s = o.optJSONObject("sources") ?: JSONObject()
            return SongStats(
                Track.from(o.getJSONObject("track")), o.list("days") { it.optString("day") to it.optInt("plays") }, s.keys().asSequence().associateWith { s.optInt(it) }, o.optInt("listeners"),
                if (o.isNull("nextMilestone")) null else o.optInt("nextMilestone"), j.optInt("count"), j.num("bars"), j.num("delivery"), j.num("impression"),
            )
        }
    }
}

data class PushDesk(val available: Boolean, val nextAt: Long, val hours: Int, val credits: Int, val cost: Int, val left: Int, val running: Map<String, Long>, val freeLeft: Int, val freeEach: Int, val memberEach: Int,
    /** About the one song it was asked for: whether it can be sent, by this person and right now. */
    val endsAt: Long? = null, val allowed: Boolean = true, val freeOk: Boolean = true, val room: Boolean = true) {
    companion object {
        fun from(o: JSONObject) = PushDesk(
            o.optBoolean("available"), o.optLong("nextAt"), o.optInt("hours", 24), o.optInt("credits"), o.optInt("creditCost", 20), o.optInt("creditPushesLeft"),
            o.list("running") { it.optString("trackId") to it.optLong("endsAt") }.toMap(),
            o.optInt("freeLeft", if (o.optBoolean("available")) 1 else 0), o.optInt("freeEach", 1), o.optInt("memberEach"),
            o.optJSONObject("song")?.let { if (it.isNull("endsAt")) null else it.optLong("endsAt") }, o.optJSONObject("song")?.optBoolean("allowed", true) ?: true, o.optJSONObject("song")?.optBoolean("freeOk", true) ?: true, o.optJSONObject("song")?.optBoolean("room", true) ?: true,
        )
    }
}

data class Device(val id: String, val name: String, val since: Long, val seen: Long, val here: Boolean)

data class ReportItem(
    val targetType: String, val targetId: String, val reports: Int, val reasons: List<String>, val note: String, val status: String, val ownerId: String, val ownerHandle: String?, val preview: String,
    /** Why this one is for someone else on the team. */
    val why: String? = null,
    /** With the owner's safety desk: there is nothing to see here. */
    val safety: Boolean = false,
)

/** What was done, by whom of the team. */
data class Deed(val at: Long, val by: String, val action: String, val note: String, val type: String, val id: String, val name: String) {
    companion object {
        fun from(o: JSONObject) = Deed(o.optLong("at"), o.optString("by"), o.optString("action"), o.optString("note"), o.optString("type"), o.optString("targetId"), o.optString("name"))
    }
}

/** A picture on something, as the team sees it: [which] place it stands in, and whether the team took it off. */
data class TeamPicture(val which: String, val path: String, val off: Boolean)

/** The team's view of a thing and of whose it is, and what this member of the team can do about them. */
data class TeamCard(
    val can: List<String>, val why: String?, val name: String, val text: String, val status: String, val onRadio: Boolean, val radioNote: String, val featured: Boolean, val shelves: List<String>,
    val reports: Int, val reasons: List<String>, val notes: List<String>, val who: String, val handle: String?, val personId: String?, val role: String, val verified: Boolean, val memberUntil: Long?, val mutedUntil: Long?,
    val banned: Boolean, val since: Long?, val warned: Int, val taken: Int, val credits: Int?, val log: List<Deed>,
    val canSpotlight: Boolean = false, val spotlightNote: String? = null, val pictures: List<TeamPicture> = emptyList(),
    /** Whoever looks has a part in it, so someone else picks it. */
    val own: Boolean = false,
    /** Holds a role in the music. */
    val helps: Boolean = false,
) {
    fun can(action: String) = action in can

    companion object {
        fun from(o: JSONObject): TeamCard {
            val i = o.optJSONObject("item") ?: JSONObject()
            val r = o.optJSONObject("reports") ?: JSONObject()
            val p = o.optJSONObject("person") ?: JSONObject()
            val radio = i.optJSONObject("radio")
            fun time(name: String) = if (p.isNull(name)) null else p.optLong(name)
            return TeamCard(
                o.strings("can"), o.str("why"), i.optString("name"), i.optString("text"), i.optString("status"), radio != null, radio?.optString("note").orEmpty(), i.optBoolean("featured"), i.strings("shelves"),
                r.optInt("open"), r.strings("reasons"), r.strings("notes"), p.optString("name"), p.str("handle"), p.str("id"), p.optString("role"), p.optBoolean("verified"), time("memberUntil"), time("mutedUntil"),
                p.optBoolean("banned"), time("since"), p.optInt("warned"), p.optInt("taken"), if (p.isNull("credits")) null else p.optInt("credits"), o.list("log", Deed::from),
                i.optBoolean("canSpotlight"), i.optJSONObject("spotlight")?.str("note"),
                o.list("pictures") { TeamPicture(it.optString("which"), it.optString("path"), it.optBoolean("off")) },
                i.optBoolean("own"), p.optBoolean("helps"),
            )
        }
    }
}

/** A song the team put on the radio, and why. */
data class Pick(val track: Track?, val by: Person?, val note: String)

/** Why a song is where it is. [kind] is "team" for what people picked. */
data class Why(val kind: String, val text: String) {
    companion object {
        fun all(o: JSONObject?): Map<String, Why> = o?.keys()?.asSequence()?.mapNotNull { k -> o.optJSONObject(k)?.let { k to Why(it.optString("kind"), it.optString("text")) } }?.toMap().orEmpty()
    }
}

/** A station beside Deivox Radio. [by] is "team" for one that people put together. */
data class StationInfo(val key: String, val name: String, val about: String, val by: String) {
    companion object { fun from(o: JSONObject) = StationInfo(o.optString("key"), o.optString("name"), o.optString("about"), o.optString("by")) }
}

/** What is on Deivox Radio now, and what comes after it. */
data class Station(val line: List<Track>, val picks: Map<String, Pick>, val why: Map<String, Why> = emptyMap(), val station: StationInfo? = null) {
    companion object {
        fun from(o: JSONObject): Station {
            val p = o.optJSONObject("picks") ?: JSONObject()
            return Station(o.list("line", Track::from), why = Why.all(o.optJSONObject("why")), station = o.optJSONObject("station")?.let(StationInfo::from), picks = p.keys().asSequence().associateWith { k -> p.getJSONObject(k).let { Pick(null, Person.from(it.optJSONObject("by")), it.optString("note")) } })
        }
    }
}

/** A judge session that runs or has ended: so many judges asked for, so many came. */
data class JudgeSession(val judges: Int, val heard: Int, val endsAt: Long, val back: Int) {
    companion object { fun from(o: JSONObject?) = o?.let { JudgeSession(it.optInt("judges"), it.optInt("heard"), it.optLong("endsAt"), it.optInt("back")) } }
}

data class SessionSize(val judges: Int, val credits: Int, val open: Boolean)

data class SessionDesk(val credits: Int, val hours: Int, val around: Int, val running: JudgeSession?, val last: JudgeSession?, val sizes: List<SessionSize>, val feedbackOnly: Boolean = false) {
    companion object {
        fun from(o: JSONObject) = SessionDesk(
            o.optInt("credits"), o.optInt("hours", 72), o.optInt("judgesAround"), JudgeSession.from(o.optJSONObject("running")), JudgeSession.from(o.optJSONObject("last")),
            o.list("sizes") { SessionSize(it.optInt("judges"), it.optInt("credits"), it.optBoolean("open")) }, o.optBoolean("feedbackOnly"),
        )
    }
}

/** Something members have more of than everyone. */
data class Give(val id: String, val from: Long, val to: Long)

/** A way to earn credits. */
data class Earn(val id: String, val credits: Int, val most: Int, val least: Int)

data class Membership(val until: Long?, val credits: Int, val weekCost: Int, val weekDays: Int, val weekOpen: Boolean, val monthCost: Int, val monthDays: Int, val gives: List<Give>, val earns: List<Earn>, val fullPerWeek: Int = 1) {
    companion object {
        fun from(o: JSONObject): Membership {
            val w = o.optJSONObject("week") ?: JSONObject()
            val m = o.optJSONObject("month") ?: JSONObject()
            return Membership(
                if (o.isNull("until")) null else o.optLong("until"), o.optInt("credits"), w.optInt("credits"), w.optInt("days"), w.optBoolean("open"), m.optInt("credits"), m.optInt("days"),
                o.list("gives") { Give(it.optString("id"), it.optLong("from"), it.optLong("to")) }, o.list("earns") { Earn(it.optString("id"), it.optInt("credits"), it.optInt("most"), it.optInt("least")) },
                o.optInt("memberFullPerWeek", 1),
            )
        }
    }
}

// Reading JSON ---------------------------------------------------------------

internal fun JSONObject.str(name: String): String? = if (isNull(name)) null else optString(name)
internal fun JSONObject.num(name: String): Double? = if (isNull(name)) null else optDouble(name).takeIf { !it.isNaN() }

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal inline fun <T : Any> JSONObject.list(name: String, make: (JSONObject) -> T?): List<T> = optJSONArray(name).objects().mapNotNull { make(it) }

internal fun JSONObject.strings(name: String): List<String> = optJSONArray(name)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()

