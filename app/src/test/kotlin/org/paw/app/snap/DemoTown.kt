package org.paw.app.snap

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.MainScope
import org.json.JSONObject
import org.paw.app.social.Route
import org.paw.app.social.SocialSession
import org.paw.app.social.Tab

/**
 * The real social server on this machine with a small town in it
 * (social/worker/demo), run by Node. What the screens show in tests is what
 * the server really answers, pictures included. One for all tests.
 */
object DemoTown : Town()

/** The same on its first day: the owner's account from before the update, and nothing else. */
object FirstDay : Town("--first-day")

/** With titles on, and some given out. */
object TitledTown : Town("--titles")

/** With the safety desk and the quiet pages switched on, which they are nowhere else. */
object QuietTown : Town("--quiet")

/** Open to everybody, with mail set up: what joining looks like once codes go out by mail. */
object MailTown : Town() {
    /** Answers with the last mail. [full]: the day's mail is used up. */
    fun mail(full: Boolean = false): JSONObject {
        val c = URL("$url/demo/join").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.outputStream.use { it.write("{\"mail\":true${if (full) ",\"full\":true" else ""}}".toByteArray()) }
        return JSONObject(c.inputStream.bufferedReader().readText())
    }
}

/** With teens let in, which they are nowhere else, and one of them signed in: 14, with a parent's yes to posting and the chat. */
object YoungTown : Town() {
    private val token: String by lazy {
        val c = URL("$url/demo/young").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        JSONObject(c.inputStream.bufferedReader().readText()).getString("token")
    }
    fun session(): SocialSession {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences(SocialSession.FILE, Context.MODE_PRIVATE)
        prefs.edit().clear().putString("token", token).commit()
        return SocialSession(ctx, MainScope(), prefs, url)
    }
}

open class Town(private vararg val how: String) {
    private val world: JSONObject by lazy {
        val script = File("../social/worker/demo/serve.js").canonicalFile
        check(script.isFile) { "No demo server at $script" }
        val p = ProcessBuilder("node", "--no-warnings", script.path, *how).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        Runtime.getRuntime().addShutdownHook(Thread { p.destroy() })
        JSONObject(p.inputStream.bufferedReader().readLine() ?: error("The demo server didn't start. It needs Node 22.5 or newer"))
    }
    val url: String get() = "http://127.0.0.1:${world.getInt("port")}"

    fun id(name: String): String = world.getString(name)
    fun song(name: String): String = world.getJSONObject("songs").getString(name)
    fun beat(name: String): String = world.getJSONObject("beats").getString(name)
    fun list(name: String): String = world.getJSONObject("lists").getString(name)
    fun token(handle: String): String = world.getJSONObject("tokens").getString(handle)

    /** Signed in as [handle], or signed out, with [routes] open over [tab]. */
    fun session(tab: Tab = Tab.Feed, vararg routes: Route, handle: String? = "sots"): SocialSession {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences(SocialSession.FILE, Context.MODE_PRIVATE)
        prefs.edit().clear().apply { if (handle != null) putString("token", token(handle)) }.commit()
        return SocialSession(ctx, MainScope(), prefs, url).also { s ->
            s.tab = tab
            routes.forEach(s::open)
        }
    }

    /** What the server itself says to [handle]. */
    fun get(path: String, handle: String): String =
        (URL(url + path).openConnection() as HttpURLConnection).run { setRequestProperty("Authorization", "Bearer ${token(handle)}"); inputStream.bufferedReader().readText() }

    /** The last requests and how they were answered. */
    fun log(): String = URL("$url/demo/log").readText()

    /** The time on the server, which can be ahead of the one here. */
    fun now(): Long = URL("$url/demo/now").readText().trim().toLong()

    /** Lets time pass on the server. */
    fun later(ms: Long) {
        val c = URL("$url/demo/later").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.outputStream.use { it.write("""{"ms":$ms}""".toByteArray()) }
        check(c.responseCode == 200)
        c.inputStream.close()
    }
}
