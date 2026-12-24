package org.paw.app.social

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A refusal from Deivox, with its short code ("push_used") and its words. */
class ApiException(val status: Int, val code: String, message: String) : IOException(message)

/**
 * The social backend over plain HTTPS. Every call runs off the main thread.
 * [baseUrl] is the Worker's address; [token] signs each call in.
 */
class SocialApi(
    private val baseUrl: () -> String,
    private val token: () -> String?,
) {
    fun url(path: String): String = baseUrl().trimEnd('/') + path

    /** Headers for a player streaming a protected file. */
    fun authHeaders(): Map<String, String> = token()?.let { mapOf("Authorization" to "Bearer $it") } ?: emptyMap()

    private suspend fun call(
        method: String,
        path: String,
        json: JSONObject? = null,
        file: File? = null,
        contentType: String? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val base = baseUrl()
        if (base.isBlank()) throw ApiException(0, "no_server", "Can't reach Deivox right now")
        val conn = URL(url(path)).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("Accept", "application/json")
            token()?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            when {
                json != null -> {
                    val bytes = json.toString().toByteArray()
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.outputStream.use { it.write(bytes) }
                }
                file != null -> {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", contentType ?: "application/octet-stream")
                    conn.setFixedLengthStreamingMode(file.length())
                    conn.outputStream.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
                }
            }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val obj = runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
            if (status >= 400) {
                throw ApiException(status, obj.optString("error", "http_$status"), obj.optString("message", friendly(obj.optString("error"), status)))
            }
            obj
        } finally {
            conn.disconnect()
        }
    }

    /** Saves a protected file (a contest beat, a collab stem) to [dest]. */
    suspend fun download(path: String, dest: File) = withContext(Dispatchers.IO) {
        val conn = URL(url(path)).openConnection() as HttpURLConnection
        try {
            token()?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            if (conn.responseCode >= 400) throw ApiException(conn.responseCode, "download_failed", "Couldn't download it")
            val part = File(dest.path + ".part")
            conn.inputStream.use { input -> part.outputStream().use { input.copyTo(it, 1 shl 16) } }
            if (!part.renameTo(dest)) throw IOException("Can't save ${dest.name}")
        } finally {
            conn.disconnect()
        }
    }

    private fun q(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().apply { pairs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }

    // Stage 1 ------------------------------------------------------------------
    suspend fun signup(handle: String, displayName: String, inviteCode: String, ageOk: Boolean, password: String = "") =
        call("POST", "/v1/signup", obj("handle" to handle, "displayName" to displayName.ifBlank { null }, "inviteCode" to inviteCode.ifBlank { null }, "ageOk" to ageOk, "password" to password))
    suspend fun login(handle: String, password: String) = call("POST", "/v1/login", obj("handle" to handle, "password" to password))
    suspend fun changePassword(current: String, password: String) = call("POST", "/v1/me/password", obj("current" to current, "password" to password))
    suspend fun claimPassword(handle: String, password: String, code: String = "") =
        call("POST", "/v1/password/claim", obj("handle" to handle, "password" to password, "code" to code.ifBlank { null }))
    /** Admins only: a one-time reset code for [handle], good for a day. */
    suspend fun adminReset(handle: String) = call("POST", "/v1/admin/password-reset", obj("handle" to handle)).optString("code")
    suspend fun signin(handle: String, recoveryCode: String) = call("POST", "/v1/signin", obj("handle" to handle, "recoveryCode" to recoveryCode))
    suspend fun signout() = call("POST", "/v1/signout")
    suspend fun me() = call("GET", "/v1/me")
    suspend fun updateMe(displayName: String, bio: String) = call("PATCH", "/v1/me", obj("displayName" to displayName, "bio" to bio))
    suspend fun createInvite() = call("POST", "/v1/invites", obj("uses" to 1)).optString("code")
    suspend fun profile(handle: String) = Profile.from(call("GET", "/v1/users/${q(handle)}").getJSONObject("user"))
    suspend fun userTracks(handle: String) = tracks(call("GET", "/v1/users/${q(handle)}/tracks"))
    suspend fun search(text: String) = call("GET", "/v1/users?q=${q(text)}").optJSONArray("users").objects().map { Person.from(it)!! }
    suspend fun follows(handle: String, followers: Boolean) =
        call("GET", "/v1/users/${q(handle)}/${if (followers) "followers" else "following"}").optJSONArray("users").objects().map { Person.from(it)!! }
    suspend fun follow(handle: String, on: Boolean) = call(if (on) "PUT" else "DELETE", "/v1/users/${q(handle)}/follow")
    suspend fun createTrack(title: String, description: String, durationMs: Long) =
        call("POST", "/v1/tracks", obj("title" to title, "description" to description, "durationMs" to durationMs)).getString("id")
    suspend fun uploadAudio(id: String, file: File) = call("PUT", "/v1/tracks/$id/audio", file = file, contentType = "audio/ogg")
    suspend fun uploadPreview(id: String, file: File) = call("PUT", "/v1/tracks/$id/preview", file = file, contentType = "audio/ogg")
    suspend fun publish(id: String) = Track.from(call("POST", "/v1/tracks/$id/publish").getJSONObject("track"))
    suspend fun track(id: String) = Track.from(call("GET", "/v1/tracks/$id").getJSONObject("track"))
    suspend fun deleteTrack(id: String) = call("DELETE", "/v1/tracks/$id")
    suspend fun play(id: String, source: String) = call("POST", "/v1/tracks/$id/play", obj("source" to source))
    suspend fun like(id: String, on: Boolean) = call(if (on) "PUT" else "DELETE", "/v1/tracks/$id/like")
    suspend fun comments(id: String) = call("GET", "/v1/tracks/$id/comments").optJSONArray("comments").objects().map(Comment::from)
    suspend fun comment(id: String, body: String) = call("POST", "/v1/tracks/$id/comments", obj("body" to body))
    suspend fun deleteComment(id: String) = call("DELETE", "/v1/comments/$id")

    // Stage 2 ------------------------------------------------------------------
    suspend fun block(handle: String, on: Boolean) = call(if (on) "PUT" else "DELETE", "/v1/users/${q(handle)}/block")
    suspend fun report(type: String, id: String, reason: String, note: String = "") =
        call("POST", "/v1/reports", obj("targetType" to type, "targetId" to id, "reason" to reason, "note" to note)).optBoolean("hidden")
    suspend fun reportQueue() = call("GET", "/v1/admin/reports").optJSONArray("items").objects().map {
        ReportItem(
            it.optString("targetType"), it.optString("targetId"), it.optInt("reports"),
            it.optJSONArray("reasons")?.let { a -> (0 until a.length()).map { i -> a.optString(i) } } ?: emptyList(),
            it.optString("status"), it.optString("preview"),
        )
    }
    suspend fun moderate(action: String, type: String, id: String) =
        call("POST", "/v1/admin/actions", obj("action" to action, "targetType" to type, "targetId" to id))

    // Stage 3 ------------------------------------------------------------------
    suspend fun judgeNext(): Assignment? = call("POST", "/v1/judge/next").optJSONObject("assignment")?.let(Assignment::from)
    suspend fun judgePing(id: String, positionMs: Long) = call("POST", "/v1/judge/$id/ping", obj("positionMs" to positionMs))
    suspend fun judgeSkip(id: String) = call("POST", "/v1/judge/$id/skip").optInt("skipsLeft")
    suspend fun judgeRate(id: String, score: Int, comment: String): Reveal {
        val r = call("POST", "/v1/judge/$id/rate", obj("score" to score, "comment" to comment.ifBlank { null }))
        val v = r.getJSONObject("revealed")
        return Reveal(
            v.optString("trackId"), v.optString("title"), Person.from(v.optJSONObject("artist"))!!,
            r.optInt("creditsEarned"), r.optInt("credits"), r.optBoolean("capReached"),
        )
    }
    suspend fun judgeStats() = call("GET", "/v1/judge/stats")
    suspend fun buyListens(trackId: String, count: Int) = call("POST", "/v1/tracks/$trackId/listens", obj("count" to count))

    // Stage 4 ------------------------------------------------------------------
    suspend fun feed(kind: String) = tracks(call("GET", "/v1/feed/$kind"))
    suspend fun push(trackId: String) = call("POST", "/v1/tracks/$trackId/push")
    suspend fun pushStatus() = call("GET", "/v1/push")
    suspend fun charts() = call("GET", "/v1/charts").optJSONArray("entries").objects().map {
        ChartEntry(it.optInt("rank"), it.optDouble("score"), Track.from(it.getJSONObject("track")))
    }

    // Stage 5 ------------------------------------------------------------------
    suspend fun myCrews() = call("GET", "/v1/crews").optJSONArray("crews").objects().map {
        CrewSummary(it.optString("name"), it.optString("slug"), it.optString("role"), it.optInt("members"))
    }
    suspend fun createCrew(name: String, slug: String) = crew(call("POST", "/v1/crews", obj("name" to name, "slug" to slug)))
    suspend fun joinCrew(code: String) = crew(call("POST", "/v1/crews/join", obj("code" to code)))
    suspend fun crew(slug: String) = crew(call("GET", "/v1/crews/${q(slug)}"))
    suspend fun leaveCrew(slug: String) = call("POST", "/v1/crews/${q(slug)}/leave")
    suspend fun crewInvite(slug: String) = call("POST", "/v1/crews/${q(slug)}/invites").optString("code")
    suspend fun crewPush(slug: String, trackId: String) = call("POST", "/v1/crews/${q(slug)}/push", obj("trackId" to trackId))
    suspend fun contests() = call("GET", "/v1/contests").optJSONArray("contests").objects().map(Contest::from)
    suspend fun contest(id: String): Pair<Contest, List<ChartEntry>> {
        val r = call("GET", "/v1/contests/$id")
        return Contest.from(r.getJSONObject("contest")) to r.optJSONArray("entries").objects().map {
            ChartEntry(it.optInt("rank"), it.optDouble("rating"), Track.from(it.getJSONObject("track")))
        }
    }
    suspend fun enterContest(id: String, trackId: String) = call("POST", "/v1/contests/$id/enter", obj("trackId" to trackId))

    // Stage 6 ------------------------------------------------------------------
    suspend fun collabs() = call("GET", "/v1/collabs").optJSONArray("collabs").objects().map(Collab::from)
    suspend fun collab(id: String) = Collab.from(call("GET", "/v1/collabs/$id").getJSONObject("collab"))
    suspend fun createCollab(partner: String, title: String) = Collab.from(call("POST", "/v1/collabs", obj("partner" to partner, "title" to title)).getJSONObject("collab"))
    suspend fun addCollabFile(id: String, kind: String, name: String, file: File) =
        call("PUT", "/v1/collabs/$id/files?kind=$kind&name=${q(name)}", file = file, contentType = "application/octet-stream")
    suspend fun passTurn(id: String) = Collab.from(call("POST", "/v1/collabs/$id/pass").getJSONObject("collab"))
    suspend fun finishCollab(id: String) = call("POST", "/v1/collabs/$id/done")
    suspend fun inbox() = call("GET", "/v1/messages").optJSONArray("conversations").objects().map {
        Conversation(Person(it.optString("handle"), it.optString("displayName")), it.optLong("lastAt"), it.optInt("unread"))
    }
    suspend fun thread(handle: String): Pair<Boolean, List<Message>> {
        val r = call("GET", "/v1/messages/${q(handle)}")
        return r.optBoolean("canSend") to r.optJSONArray("messages").objects().map {
            Message(it.optString("id"), it.optBoolean("mine"), it.optString("body"), it.optLong("at"))
        }
    }
    suspend fun send(handle: String, body: String) = call("POST", "/v1/messages/${q(handle)}", obj("body" to body))

    // Chat rooms ---------------------------------------------------------------
    suspend fun chats() = call("GET", "/v1/chats").optJSONArray("chats").objects().mapNotNull(ChatRow::from)
    suspend fun rooms(query: String = "") = call("GET", "/v1/rooms?q=${q(query)}").optJSONArray("rooms").objects().map(Room::from)
    suspend fun createRoom(kind: String, name: String, topic: String) =
        Room.from(call("POST", "/v1/rooms", obj("kind" to kind, "name" to name, "topic" to topic)).getJSONObject("room"))
    suspend fun room(id: String): Pair<Room, List<RoomPerson>> {
        val r = call("GET", "/v1/rooms/${q(id)}")
        return Room.from(r.getJSONObject("room")) to r.optJSONArray("people").objects().map {
            RoomPerson(Person.from(it)!!, it.optString("role"))
        }
    }
    suspend fun joinRoom(id: String) = Room.from(call("POST", "/v1/rooms/${q(id)}/join").getJSONObject("room"))
    suspend fun leaveRoom(id: String) = call("POST", "/v1/rooms/${q(id)}/leave")
    suspend fun addToRoom(id: String, handle: String) = call("POST", "/v1/rooms/${q(id)}/members", obj("handle" to handle))
    suspend fun removeFromRoom(id: String, handle: String) = call("DELETE", "/v1/rooms/${q(id)}/members/${q(handle)}")
    suspend fun crewRoom(slug: String) = Room.from(call("GET", "/v1/crews/${q(slug)}/room").getJSONObject("room"))
    /** Lines in a room, all of the newest 100 or only those after [after]; and whether you can post. */
    suspend fun roomLines(id: String, after: Long = 0): Pair<Boolean, List<RoomLine>> {
        val r = call("GET", "/v1/rooms/${q(id)}/messages?after=$after")
        return r.optBoolean("canPost") to r.optJSONArray("messages").objects().map {
            RoomLine(it.optString("id"), it.optString("body"), it.optLong("at"), it.optBoolean("mine"), it.optBoolean("canRemove"),
                Person.from(it.optJSONObject("from")) ?: Person("", ""))
        }
    }
    suspend fun sayInRoom(id: String, body: String) = call("POST", "/v1/rooms/${q(id)}/messages", obj("body" to body))
    suspend fun removeLine(id: String, lineId: String) = call("DELETE", "/v1/rooms/${q(id)}/messages/${q(lineId)}")

    // Stage 7 ------------------------------------------------------------------
    suspend fun store(): Store {
        val r = call("GET", "/v1/store")
        return Store(r.optBoolean("enabled"), r.optJSONArray("products").objects().map {
            Product(it.optString("id"), it.optString("kind"), it.optString("suggestedPrice"))
        })
    }
    suspend fun verifyPurchase(productId: String, purchaseToken: String, trackId: String?) =
        call("POST", "/v1/purchases", obj("productId" to productId, "purchaseToken" to purchaseToken, "trackId" to trackId))

    private fun tracks(r: JSONObject) = r.optJSONArray("tracks").objects().map(Track::from)

    private fun crew(r: JSONObject): Crew {
        val c = r.getJSONObject("crew")
        return Crew(
            id = c.optString("id"),
            name = c.optString("name"),
            slug = c.optString("slug"),
            members = c.optJSONArray("members").objects().map { Person.from(it)!! to it.optString("role") },
            youAreMember = c.optBoolean("youAreMember"),
            youOwn = c.optBoolean("youOwn"),
            inviteCode = c.optStringOrNull("inviteCode"),
            pushAvailable = c.optBoolean("pushAvailable"),
            tracks = r.optJSONArray("tracks").objects().map(Track::from),
        )
    }

    companion object {
        /** Words for the codes the server sends, where it sends none of its own. */
        fun friendly(code: String, status: Int): String = when (code) {
            "signed_out" -> "Signed out. Sign in again"
            "banned" -> "This account is suspended"
            "handle_taken" -> "That name is taken"
            "storage_full" -> "Your cloud space is full"
            "too_big" -> "That file is too big"
            "not_connected" -> "You can only reach mutual follows and crew members"
            "payments_disabled" -> "Purchases aren't open yet"
            "no_track" -> "That song isn't there any more"
            "no_room" -> "That room isn't there any more"
            "bad_login" -> "That handle and password don't match"
            "weak_password" -> "Use at least 8 characters"
            "too_many_tries" -> "Too many tries. Wait 15 minutes and try again"
            "no_password" -> "This account has no password yet. Tap Forgot password"
            "no_claim" -> "That reset code is wrong or used up"
            "join_first" -> "Join the room to post"
            "slow_down" -> "Slow down a little"
            "room_name_taken" -> "A public room already has that name"
            else -> if (status == 0) "Can't reach Deivox right now" else "Something went wrong ($status)"
        }
    }
}
