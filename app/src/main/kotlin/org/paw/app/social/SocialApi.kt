package org.paw.app.social

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A refusal from Deivox, with its short code ("push_used") and its words. */
class ApiException(val status: Int, val code: String, message: String, val missing: List<String> = emptyList()) : IOException(message)

/**
 * The social backend over plain HTTPS. Every call runs off the main thread.
 * [baseUrl] is the Worker's address; [token] signs each call in. Small
 * actions are said where they happen, [put]("/v1/tracks/$id/like"); what
 * brings something back has a function here that makes it a value.
 */
class SocialApi(
    private val baseUrl: () -> String,
    private val token: () -> String?,
) {
    var onRulesRequired: ((String?) -> Unit)? = null

    fun url(path: String): String = if (path.startsWith("http")) path else baseUrl().trimEnd('/') + path

    /** Headers for a player streaming a protected file. */
    fun authHeaders(): Map<String, String> = token()?.let { mapOf("Authorization" to "Bearer $it") } ?: emptyMap()

    suspend fun get(path: String): JSONObject = call("GET", path)
    suspend fun post(path: String, vararg body: Pair<String, Any?>): JSONObject = call("POST", path, obj(body))
    suspend fun post(path: String, body: JSONObject): JSONObject = call("POST", path, body)
    suspend fun put(path: String, vararg body: Pair<String, Any?>): JSONObject = call("PUT", path, if (body.isEmpty()) null else obj(body))
    suspend fun patch(path: String, vararg body: Pair<String, Any?>): JSONObject = call("PATCH", path, obj(body))
    suspend fun delete(path: String, vararg body: Pair<String, Any?>): JSONObject = call("DELETE", path, if (body.isEmpty()) null else obj(body))
    /** PUT where [on], DELETE where not: likes, follows, saves, mutes. */
    suspend fun set(path: String, on: Boolean): JSONObject = call(if (on) "PUT" else "DELETE", path)
    suspend fun upload(path: String, file: File, type: String, sent: (Float) -> Unit = {}): JSONObject = call("PUT", path, file = file, contentType = type, sent = sent)
    /**
     * Sends [file] so that a line that breaks costs one piece and never all of it. The
     * pieces shrink where it is bad and grow where it is good. [ask] runs one step again
     * for as long as only the connection is in its way; [path] is where the whole file would go.
     */
    suspend fun inPieces(path: String, file: File, type: String, sent: (Float) -> Unit, ask: suspend (suspend () -> JSONObject) -> JSONObject): JSONObject {
        // What the address asks besides goes along with every piece.
        val at = path.substringBefore('?')
        val and = if ('?' in path) "&" + path.substringAfter('?') else ""
        val size = file.length()
        suspend fun whole() = ask { upload(path, file, type, sent) }
        if (size <= PIECE) return whole()
        var long = PIECE
        var got = -1L
        while (true) {
            val a = try {
                ask {
                    try {
                        // After a break the server knows best what came through.
                        if (got < 0) got = get("$at/piece?size=$size$and").getLong("got")
                        sent(got.toFloat() / size)
                        val part = withContext(Dispatchers.IO) { java.io.RandomAccessFile(file, "r").use { f -> f.seek(got); ByteArray(minOf(long, size - got).toInt()).also { f.readFully(it) } } }
                        val t = System.nanoTime()
                        val from = got
                        call("PUT", "$at/piece?at=$from&size=$size$and", streamed = part, contentType = "application/octet-stream", sent = { sent((from + it * part.size) / size) })
                            .also { if (System.nanoTime() - t < 5_000_000_000L) long = minOf(4 * PIECE, long * 2) }
                    } catch (e: IOException) { got = -1; long = maxOf(PIECE / 8, long / 2); throw e }
                }
            } catch (e: ApiException) {
                if (e.code == "not_found") return whole()  // a server from before the pieces
                throw e
            }
            got = a.getLong("got")
            sent(got.toFloat() / size)
            if (a.optBoolean("done")) return a
        }
    }

    suspend fun picture(path: String, jpeg: ByteArray): JSONObject = call("PUT", path, bytes = jpeg, contentType = "image/jpeg")

    internal suspend fun call(
        method: String, path: String, json: JSONObject? = null, file: File? = null, bytes: ByteArray? = null, contentType: String? = null, streamed: ByteArray? = null, sent: (Float) -> Unit = {},
    ): JSONObject = withContext(Dispatchers.IO) {
        if (baseUrl().isBlank()) throw ApiException(0, "no_server", "Can't reach Deivox right now")
        val conn = URL(url(path)).openConnection() as HttpURLConnection
        // Not every HttpURLConnection knows PATCH; the server takes it this way too.
        conn.requestMethod = if (method == "PATCH") "POST" else method
        if (method == "PATCH") conn.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        conn.connectTimeout = 15_000
        // A file is in the phone's own buffer long before it is through.
        conn.readTimeout = if (file != null || streamed != null) 150_000 else 60_000
        conn.setRequestProperty("Accept", "application/json")
        val requestToken = token()
        requestToken?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        val out = json?.toString()?.toByteArray() ?: bytes
        when {
            out != null -> {
                conn.doOutput = true
                // Not streamed: a refused sign-in would come back without its reason.
                conn.setRequestProperty("Content-Type", contentType ?: "application/json")
                conn.outputStream.use { it.write(out) }
            }
            file != null || streamed != null -> {
                val size = streamed?.size?.toLong() ?: file!!.length()
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", contentType ?: "application/octet-stream")
                conn.setFixedLengthStreamingMode(size)
                // Writing has no time limit of its own: on a dead line it would sit there for a quarter of an hour, and through a cancel.
                val moved = java.util.concurrent.atomic.AtomicLong(System.nanoTime())
                val through = java.util.concurrent.atomic.AtomicBoolean()
                val watch = launch {
                    try {
                        while (System.nanoTime() - moved.get() < STALLED_NS) delay(1_000)
                    } finally {
                        if (!through.get()) conn.disconnect()
                    }
                }
                try {
                    conn.outputStream.use { o ->
                        (streamed?.inputStream() ?: file!!.inputStream()).use { i ->
                            val buf = ByteArray(1 shl 14)
                            var done = 0L
                            while (true) {
                                val n = i.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n)
                                done += n
                                moved.set(System.nanoTime())
                                sent(done.toFloat() / size.coerceAtLeast(1))
                            }
                        }
                    }
                } finally {
                    through.set(true)
                    watch.cancel()
                }
            }
        }
        // Read to the end and left open, so the next call finds the line still up.
        val status = conn.responseCode
        val text = (if (status >= 400) conn.errorStream else conn.inputStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        val answer = runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
        if (status == 403 && answer.optString("error") == "rules_required") onRulesRequired?.invoke(requestToken)
        if (status >= 400) throw ApiException(status, answer.optString("error", "http_$status"), answer.str("message")?.ifBlank { null } ?: friendly(answer.optString("error"), status), answer.strings("missing"))
        // A truncated success must not reach arrive() or replace a saved token.
        if (path == "/v1/google/start" && listOf("url", "poll", "state").any { answer.str(it).isNullOrBlank() })
            throw ApiException(502, "incomplete", "Start Google sign-in again.")
        val signingIn = path == "/v1/signup" || path == "/v1/login" || path == "/v1/password/claim" ||
            (path == "/v1/google/finish" && answer.has("token"))
        if (signingIn && (answer.str("token").isNullOrBlank() || answer.optJSONObject("user")?.str("id").isNullOrBlank()))
            throw ApiException(502, "incomplete", "Could not confirm sign-in. Try signing in again.")
        answer
    }

    /** Saves a protected file (a beat, a collab stem) to [dest]. */
    suspend fun download(path: String, dest: File, got: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val conn = URL(url(path)).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        token()?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        if (conn.responseCode >= 400) throw ApiException(conn.responseCode, "download_failed", "Couldn't download it")
        dest.parentFile?.mkdirs()
        val part = File(dest.path + ".part")
        val size = conn.contentLengthLong
        conn.inputStream.use { input ->
            part.outputStream().use { o ->
                val buf = ByteArray(1 shl 16)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    done += n
                    if (size > 0) got(done.toFloat() / size)
                }
            }
        }
        dest.delete()
        if (!part.renameTo(dest)) throw IOException("Can't save ${dest.name}")
    }

    /** Nulls are left out; JSONObject.NULL sends one. */
    private fun obj(pairs: Array<out Pair<String, Any?>>) = JSONObject().apply {
        for ((k, v) in pairs) when (v) {
            null -> {}
            is Collection<*> -> put(k, org.json.JSONArray(v))
            else -> put(k, v)
        }
    }

    // Getting in ---------------------------------------------------------------
    suspend fun signup(handle: String, name: String, invite: String, dateOfBirth: String, key: String, device: String, referral: String = "", hereFor: String = "make", ageSignal: JSONObject? = null,
                       email: String? = null, emailCode: String? = null, emailKey: String? = null) =
        post("/v1/signup", "email" to email, "emailCode" to emailCode, "emailKey" to emailKey, "handle" to handle, "displayName" to name.ifBlank { null }, "inviteCode" to invite.ifBlank { null }, "referralCode" to referral.ifBlank { null }, "dateOfBirth" to dateOfBirth, "hereFor" to hereFor, "key" to key, "device" to device, "ageSignal" to ageSignal)
    suspend fun login(handle: String, key: String, code: String?, device: String) =
        post("/v1/login", "handle" to handle, "key" to key, "code" to code?.ifBlank { null }, "device" to device)
    suspend fun loginByEmail(email: String, key: String, code: String?, device: String) =
        post("/v1/login", "email" to email, "key" to key, "code" to code?.ifBlank { null }, "device" to device)
    suspend fun claim(handle: String, key: String, code: String, device: String) =
        post("/v1/password/claim", "handle" to handle, "key" to key, "code" to code, "device" to device)

    // People -------------------------------------------------------------------
    suspend fun me(): JSONObject = get("/v1/me").also { answer ->
        // Startup polling must not treat a placeholder, empty response, or incomplete
        // success as an account. Keep the saved session until a real signed_out refusal.
        if (answer.optJSONObject("user")?.str("id").isNullOrBlank())
            throw ApiException(502, "incomplete", "Could not refresh your account. Try again when Deivox is available.")
    }
    suspend fun profile(handle: String) = Profile.from(get("/v1/users/${q(handle)}").getJSONObject("user"))
    suspend fun userTracks(handle: String) = get("/v1/users/${q(handle)}/tracks").list("tracks", Track::from)
    suspend fun userBattles(handle: String) = get("/v1/users/${q(handle)}/battles").list("battles", Battle::from)
    suspend fun userPlaylists(handle: String) = get("/v1/users/${q(handle)}/playlists").list("playlists", Playlist::from)
    suspend fun follows(handle: String, followers: Boolean) = people(get("/v1/users/${q(handle)}/${if (followers) "followers" else "following"}"))
    suspend fun suggest(start: String) = people(get("/v1/suggest?q=${q(start)}"))
    suspend fun search(text: String, only: String? = null) = Found.from(get("/v1/search?q=${q(text)}" + (only?.let { "&in=$it" } ?: "")))
    private fun people(o: JSONObject) = o.list("users") { Person.from(it) }

    // Songs --------------------------------------------------------------------
    suspend fun track(id: String) = Track.from(get("/v1/tracks/$id").getJSONObject("track"))
    suspend fun comments(path: String) = get(path).list("comments", Comment::from)
    suspend fun stats(id: String) = SongStats.from(get("/v1/tracks/$id/stats"))
    /** Your own statistics; months and days are this phone's. */
    suspend fun myStats(month: String?) = MyStats.from(get("/v1/me/stats?tz=${java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000}" + (month?.let { "&month=$it" } ?: "")))
    suspend fun feed(kind: String, next: Long? = null): Feed {
        val at = next?.let { if (kind == "hot") "&from=$it" else "&before=$it" } ?: ""
        return Feed.from(get("/v1/feed/$kind?photos=1&battles=1$at"))
    }
    suspend fun pushDesk(track: String) = PushDesk.from(get("/v1/push?track=$track"))

    // Judging ------------------------------------------------------------------
    suspend fun judgeDesk() = JudgeDesk.from(get("/v1/judge/stats"))
    suspend fun judgeNext(): Assignment? = post("/v1/judge/next").optJSONObject("assignment")?.let(Assignment::from)
    suspend fun judgeRate(id: String, bars: Int, delivery: Int, impression: Int, comment: String) =
        Verdict.from(post("/v1/judge/$id/rate", "bars" to bars, "delivery" to delivery, "impression" to impression, "comment" to comment.ifBlank { null }))
    suspend fun feedback(track: String? = null, fresh: Boolean = false) =
        get("/v1/judge/feedback?fresh=${if (fresh) 1 else 0}" + (track?.let { "&track=$it" } ?: "")).list("feedback", Feedback::from)

    // Battles, beats, charts, contests -----------------------------------------
    suspend fun battles(tab: String, next: Long? = null): Pair<List<Battle>, Long?> {
        val r = get("/v1/battles?tab=$tab" + (next?.let { "&before=$it" } ?: ""))
        return r.list("battles", Battle::from) to if (r.isNull("next")) null else r.optLong("next")
    }
    suspend fun sharedSongs(tab: String): List<Shared> = get("/v1/shared?tab=$tab").list("songs", Shared::from)
    suspend fun sharedSong(id: String): Shared = Shared.from(get("/v1/shared/$id").getJSONObject("song"))
    suspend fun cyphers(tab: String): List<Cypher> = get("/v1/cyphers?tab=$tab").list("cyphers", Cypher::from)
    suspend fun cypher(id: String): Cypher = Cypher.from(get("/v1/cyphers/$id").getJSONObject("cypher"))
    suspend fun battle(id: String) = Battle.from(get("/v1/battles/$id").getJSONObject("battle"))
    suspend fun beats(query: String, page: Int = 0): Pair<List<Beat>, Int?> {
        val r = get("/v1/beats?$query&page=$page")
        return r.list("beats", Beat::from) to if (r.isNull("next")) null else r.optInt("next")
    }
    suspend fun beat(id: String): Pair<Beat, List<Track>> = get("/v1/beats/$id").let { Beat.from(it.getJSONObject("beat")) to it.list("songs", Track::from) }
    suspend fun beatDay(): BeatDay? {
        val r = get("/v1/beatday")
        val today = r.optJSONObject("today") ?: return null
        val last = r.optJSONObject("yesterday")
        return BeatDay(
            Beat.from(today.getJSONObject("beat")), today.list("songs", Track::from), today.optLong("endsAt"),
            today.optJSONArray("crowns")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(),
            last?.optJSONObject("beat")?.let(Beat::from), last?.list("songs", Track::from) ?: emptyList(),
        )
    }
    suspend fun top(kind: String, span: String) = get("/v1/top/$kind?when=$span").let { Chart(kind, it.optLong("endsAt"), it.list("entries", Place::from)) }
    suspend fun contests(past: Boolean = false) = get("/v1/contests" + if (past) "?past=1" else "").list("contests", Contest::from)
    suspend fun contest(id: String) = get("/v1/contests/$id").let { ContestPage(Contest.from(it.getJSONObject("contest")), it.list("entries", Place::from), it.str("yours")) }

    // Crews, chat, the rest ----------------------------------------------------
    suspend fun myCrews() = get("/v1/crews").list("crews", CrewCard::from)
    suspend fun crews(query: String) = get("/v1/crew-list?q=${q(query)}").list("crews", CrewCard::from)
    suspend fun crew(slug: String) = Crew.from(get("/v1/crews/${q(slug)}"))
    suspend fun crewRequests(slug: String) = get("/v1/crews/${q(slug)}/requests").list("requests") { r -> Person.from(r.optJSONObject("who"))?.let { CrewRequest(it, r.optString("note"), r.optLong("at")) } }
    suspend fun chats(requests: Boolean = false) = get("/v1/chats" + if (requests) "?box=requests" else "").let { ChatList(it.list("chats") { c -> ChatRow.from(c) }, it.optInt("requests")) }
    suspend fun rooms(query: String = "") = get("/v1/rooms?q=${q(query)}").list("rooms", Room::from)
    suspend fun room(id: String) = get("/v1/rooms/$id").let { r ->
        RoomPage(Room.from(r.getJSONObject("room")), r.optInt("online"), r.list("people") { p -> Person.from(p)?.let { RoomPerson(it, p.optString("role")) } })
    }
    suspend fun talk(path: String, since: Long = 0, before: Long = 0) = Talk.from(get(path + if (since > 0) "?since=$since" else if (before > 0) "?before=$before" else ""))
    /** Songs that wait for a yes to being on them; a server from before that has none. */
    suspend fun tags(): List<Track> = runCatching { get("/v1/tags").list("asks") { Track.from(it.getJSONObject("track")) } }.getOrElse { if (it is ApiException) emptyList() else throw it }
    suspend fun collabs() = get("/v1/collabs").list("collabs", Collab::from)
    suspend fun collab(id: String) = Collab.from(get("/v1/collabs/$id").getJSONObject("collab"))
    suspend fun playlist(id: String): Pair<Playlist, List<Track>> = get("/v1/playlists/$id").let { Playlist.from(it.getJSONObject("playlist")) to it.list("tracks", Track::from) }
    suspend fun myPlaylists(track: String? = null) = get("/v1/me/playlists" + (track?.let { "?track=$it" } ?: "")).list("playlists", Playlist::from)
    suspend fun discover() = Discover.from(get("/v1/discover"))
    suspend fun news(next: Long? = null) = get("/v1/news" + (next?.let { "?before=$it" } ?: "")).list("news", News::from)
    suspend fun pinnedNews() = get("/v1/news?pinned=1").list("news", News::from).firstOrNull()
    suspend fun activity(next: Long? = null): Pair<List<Notice>, Long?> {
        val r = get("/v1/activity?barvis=1&cypher=1&shared=1&feedback=1&titles=1" + (next?.let { "&before=$it" } ?: ""))
        return r.list("items", Notice::from) to if (r.isNull("next")) null else r.optLong("next")
    }
    suspend fun career() = Career.from(get("/v1/career"))
    suspend fun devices() = get("/v1/me/devices").list("devices") { Device(it.optString("id"), it.optString("device"), it.optLong("since"), it.optLong("seen"), it.optBoolean("here")) }
    suspend fun blocks() = people(get("/v1/me/blocks"))
    suspend fun report(type: String, id: String, reason: String, note: String = "") = post("/v1/reports", "targetType" to type, "targetId" to id, "reason" to reason, "note" to note.ifBlank { null })
    suspend fun reportQueue() = get("/v1/admin/reports").list("items") {
        ReportItem(it.optString("targetType"), it.optString("targetId"), it.optInt("reports"), it.strings("reasons"), it.optString("note"), it.optString("status"),
            it.optString("ownerId"), it.str("ownerHandle"), it.optString("preview"), it.str("why"), it.optBoolean("safety"))
    }
    suspend fun teamCard(type: String, id: String) = TeamCard.from(get("/v1/team/$type/${q(id)}"))
    suspend fun teamLog(before: Long?): Pair<List<Deed>, Long?> { val r = get("/v1/admin/log" + (before?.let { "?before=$it" } ?: "")); return r.list("items", Deed::from) to if (r.isNull("next")) null else r.optLong("next") }
    suspend fun radio() = Station.from(get("/v1/radio"))
    /** A station: the line for [key] as it is for whoever asks, without the songs in [not], and with less like the ones in [skipped]. */
    suspend fun station(key: String, not: List<String> = emptyList(), skipped: List<String> = emptyList()) =
        Station.from(get("/v1/radio/station?key=${q(key)}" + (if (not.isEmpty()) "" else "&not=${not.joinToString(",")}") + if (skipped.isEmpty()) "" else "&skip=${skipped.joinToString(",")}"))
    suspend fun radioPicks() = get("/v1/radio/picks").list("picks") { Pick(it.optJSONObject("track")?.let(Track::from), Person.from(it.optJSONObject("by")), it.optString("note")) }
    suspend fun sessionDesk(track: String) = SessionDesk.from(get("/v1/tracks/$track/session"))
    /** Your playlists, and for the team Deivox's own. */
    suspend fun listsFor(track: String) = get("/v1/me/playlists?track=$track").let { r -> r.list("playlists", Playlist::from).filter { !it.official } to (r.list("playlists", Playlist::from).filter { it.official } + r.list("official", Playlist::from)) }
    suspend fun membership() = Membership.from(get("/v1/membership").getJSONObject("membership"))

    companion object {
        private const val STALLED_NS = 60_000_000_000L
        /** How long a piece of a song is at first. */
        private const val PIECE = 256L * 1024
        fun q(s: String): String = URLEncoder.encode(s, "UTF-8")

        /** Words for the codes the server sends, where it sends none of its own. */
        fun friendly(code: String, status: Int): String = when (code) {
            "signed_out" -> "Signed out. Sign in again"
            "banned" -> "This account is suspended"
            "no_track" -> "That song isn't there any more"
            "no_room" -> "That room isn't there any more"
            "no_user" -> "Nobody has that handle"
            "no_battle" -> "That battle isn't there any more"
            "no_beat" -> "That beat isn't there any more"
            "no_crew" -> "That crew isn't there any more"
            // The server doesn't have this yet: it is older than the app.
            "not_found" -> "This part of Deivox isn't ready yet. Try again later"
            "self" -> "That's you"
            "blocked" -> "You two have blocked each other"
            "owner_only" -> "Only the owner can do that"
            "not_yours" -> "That isn't yours to change"
            "too_big" -> "That file is too big"
            "age_restricted" -> "This account can't do that right now"
            "already_published" -> "That is already out"
            "storage_not_ready" -> "Uploads aren't set up yet"
            else -> if (status == 0) "Can't reach Deivox right now" else "Something went wrong ($status)"
        }
    }
}
