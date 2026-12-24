package org.paw.app.social

import org.json.JSONArray
import org.json.JSONObject

// What the social backend (social/worker) sends back, as plain values.
// Parsing is forgiving: a field the server adds later is ignored, and one it
// leaves out falls back to empty.

data class Person(val handle: String, val displayName: String) {
    val label: String get() = displayName.ifBlank { handle }

    companion object {
        fun from(o: JSONObject?): Person? = o?.let { Person(it.optString("handle"), it.optString("displayName")) }
    }
}

data class Profile(
    val id: String,
    val handle: String,
    val displayName: String,
    val bio: String,
    val followers: Int,
    val following: Int,
    val tracks: Int,
    val premium: Boolean,
    val role: String? = null,
    val credits: Int? = null,
    val storageUsed: Long? = null,
    val youFollow: Boolean = false,
    val followsYou: Boolean = false,
    val youBlocked: Boolean = false,
) {
    val isAdmin: Boolean get() = role == "admin"
    val isReviewer: Boolean get() = role == "reviewer" || role == "admin"

    companion object {
        fun from(o: JSONObject) = Profile(
            id = o.optString("id"),
            handle = o.optString("handle"),
            displayName = o.optString("displayName"),
            bio = o.optString("bio"),
            followers = o.optInt("followers"),
            following = o.optInt("following"),
            tracks = o.optInt("tracks"),
            premium = o.optBoolean("premium"),
            role = o.optStringOrNull("role"),
            credits = if (o.has("credits")) o.optInt("credits") else null,
            storageUsed = if (o.has("storageUsed")) o.optLong("storageUsed") else null,
            youFollow = o.optBoolean("youFollow"),
            followsYou = o.optBoolean("followsYou"),
            youBlocked = o.optBoolean("youBlocked"),
        )
    }
}

/** How judging went, seen by the artist alone. Never who judged. */
data class Judged(val count: Int, val rating: Double?, val guaranteed: Int, val bonusLeft: Int)

data class Track(
    val id: String,
    val title: String,
    val description: String,
    val durationMs: Long,
    val artist: Person,
    val status: String,
    val likes: Int,
    val comments: Int,
    val plays: Int,
    val audio: String?,
    val preview: String?,
    val youLiked: Boolean,
    /** organic | push | crew | boost, in the Hot feed only. */
    val slot: String?,
    val judged: Judged?,
    val contestId: String?,
) {
    val boosted: Boolean get() = slot == "boost"

    companion object {
        fun from(o: JSONObject): Track {
            val j = o.optJSONObject("judged")
            return Track(
                id = o.optString("id"),
                title = o.optString("title"),
                description = o.optString("description"),
                durationMs = o.optLong("durationMs"),
                artist = Person.from(o.optJSONObject("artist")) ?: Person("", ""),
                status = o.optString("status", "live"),
                likes = o.optInt("likes"),
                comments = o.optInt("comments"),
                plays = o.optInt("plays"),
                audio = o.optStringOrNull("audio"),
                preview = o.optStringOrNull("preview"),
                youLiked = o.optBoolean("youLiked"),
                slot = o.optStringOrNull("slot"),
                judged = j?.let {
                    Judged(
                        it.optInt("count"),
                        if (it.isNull("rating")) null else it.optDouble("rating"),
                        it.optInt("guaranteed", 10),
                        it.optInt("bonusLeft"),
                    )
                },
                contestId = o.optStringOrNull("contestId"),
            )
        }
    }
}

data class Comment(val id: String, val body: String, val at: Long, val fromJudge: Boolean, val author: Person?) {
    companion object {
        fun from(o: JSONObject) = Comment(
            o.optString("id"), o.optString("body"), o.optLong("at"), o.optBoolean("judge"),
            Person.from(o.optJSONObject("author")),
        )
    }
}

/** A judging slot: no title, no artist, no track id until the rating is in. */
data class Assignment(
    val id: String,
    val durationMs: Long,
    val needMs: Long,
    val heardMs: Long,
    val audio: String,
    val skipsLeft: Int,
) {
    companion object {
        fun from(o: JSONObject) = Assignment(
            o.optString("id"), o.optLong("durationMs"), o.optLong("needMs"), o.optLong("heardMs"),
            o.optString("audio"), o.optInt("skipsLeft"),
        )
    }
}

data class Reveal(val trackId: String, val title: String, val artist: Person, val creditsEarned: Int, val credits: Int, val capReached: Boolean)

data class ChartEntry(val rank: Int, val score: Double, val track: Track)

data class CrewSummary(val name: String, val slug: String, val role: String, val members: Int)

data class Crew(
    val id: String,
    val name: String,
    val slug: String,
    val members: List<Pair<Person, String>>,
    val youAreMember: Boolean,
    val youOwn: Boolean,
    val inviteCode: String?,
    val pushAvailable: Boolean,
    val tracks: List<Track>,
)

data class Contest(
    val id: String,
    val title: String,
    val rules: String,
    val prize: String,
    val startsAt: Long,
    val endsAt: Long,
    val open: Boolean,
    val beat: String,
) {
    companion object {
        fun from(o: JSONObject) = Contest(
            o.optString("id"), o.optString("title"), o.optString("rules"), o.optString("prize"),
            o.optLong("startsAt"), o.optLong("endsAt"), o.optBoolean("open"), o.optString("beat"),
        )
    }
}

data class CollabFile(val id: String, val kind: String, val name: String, val bytes: Long, val turn: Int, val from: Person?, val download: String)

data class Collab(
    val id: String,
    val title: String,
    val owner: Person?,
    val partner: Person?,
    val yourTurn: Boolean,
    val status: String,
    val files: List<CollabFile>,
) {
    companion object {
        fun from(o: JSONObject) = Collab(
            o.optString("id"), o.optString("title"),
            Person.from(o.optJSONObject("owner")), Person.from(o.optJSONObject("partner")),
            o.optBoolean("yourTurn"), o.optString("status"),
            o.optJSONArray("files").objects().map {
                CollabFile(
                    it.optString("id"), it.optString("kind"), it.optString("name"), it.optLong("bytes"),
                    it.optInt("turn"), Person.from(it.optJSONObject("from")), it.optString("download"),
                )
            },
        )
    }
}

data class Conversation(val person: Person, val lastAt: Long, val unread: Int)

data class Message(val id: String, val mine: Boolean, val body: String, val at: Long)

/** A chat room: public, private or a crew's own. */
data class Room(
    val id: String,
    val kind: String,
    val name: String,
    val topic: String,
    val members: Int,
    val joined: Boolean,
    val role: String?,
    val canManage: Boolean,
    val lastAt: Long,
    val lastFrom: String?,
    val lastBody: String?,
    val unread: Int,
) {
    companion object {
        fun from(o: JSONObject): Room {
            val last = o.optJSONObject("last")
            return Room(
                id = o.optString("id"),
                kind = o.optString("kind"),
                name = o.optString("name"),
                topic = o.optString("topic"),
                members = o.optInt("members"),
                joined = o.optBoolean("joined"),
                role = o.optStringOrNull("role"),
                canManage = o.optBoolean("canManage"),
                lastAt = o.optLong("lastAt"),
                lastFrom = last?.optStringOrNull("handle"),
                lastBody = last?.optStringOrNull("body"),
                unread = o.optInt("unread"),
            )
        }
    }
}

/** One line of the chat list: a room, or a direct conversation. */
sealed interface ChatRow {
    val at: Long
    val unread: Int
    data class RoomRow(val room: Room) : ChatRow {
        override val at: Long get() = room.lastAt
        override val unread: Int get() = room.unread
    }
    data class DmRow(val person: Person, override val at: Long, override val unread: Int, val lastMine: Boolean, val lastBody: String?) : ChatRow

    companion object {
        fun from(o: JSONObject): ChatRow? = when (o.optString("type")) {
            "room" -> o.optJSONObject("room")?.let { RoomRow(Room.from(it)) }
            "dm" -> o.optJSONObject("dm")?.let { d ->
                val last = d.optJSONObject("last")
                DmRow(Person(d.optString("handle"), d.optString("displayName")), o.optLong("at"), d.optInt("unread"),
                    last?.optBoolean("mine") ?: false, last?.optStringOrNull("body"))
            }
            else -> null
        }
    }
}

data class RoomLine(val id: String, val body: String, val at: Long, val mine: Boolean, val canRemove: Boolean, val from: Person)

data class RoomPerson(val person: Person, val role: String)

data class ReportItem(
    val targetType: String,
    val targetId: String,
    val reports: Int,
    val reasons: List<String>,
    val status: String,
    val preview: String,
)

data class Product(val id: String, val kind: String, val suggestedPrice: String)

data class Store(val enabled: Boolean, val products: List<Product>)

internal fun JSONObject.optStringOrNull(name: String): String? =
    if (!has(name) || isNull(name)) null else optString(name)

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
