package org.paw.app.social

import android.content.Context
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.paw.app.Fault
import org.paw.app.Faults

/**
 * Reports on their way to whoever runs Deivox. Each is written down before it
 * is sent, so one that can't go out now goes the next time the app is opened
 * with a connection. The studio asks nothing of the network until someone has
 * pressed Send.
 */
class Problems(context: Context, private val api: SocialApi) {
    private val app = context.applicationContext
    private val box = File(app.filesDir, "problems")
    private val turn = Mutex()

    /** What goes along with the words, in the words the person is shown. */
    fun details(fault: Fault?, more: String?): String = listOfNotNull(
        fault?.let { "${titleOf(it)} ${day(it.at, "d MMM, HH:mm")}\n${it.details}" },
        more?.ifBlank { null },
    ).joinToString("\n\n")

    /** True once it has arrived; false when it is kept for later. */
    suspend fun send(what: String, fault: Fault?, details: String): Boolean {
        val id = "p_" + java.util.UUID.randomUUID().toString().replace("-", "")
        val report = JSONObject().put("id", id).put("kind", if (fault != null) "crash" else "told").put("what", what.trim()).put("details", details).put("app", Faults.app(app)).put("phone", Faults.phone())
        val file = File(box, "$id.json")
        withContext(Dispatchers.IO) { box.mkdirs(); file.writeText(report.toString()) }
        sendAll()
        return !withContext(Dispatchers.IO) { file.exists() }
    }

    /** Whatever still waits. Without anything waiting it does nothing at all. */
    suspend fun sendAll() = turn.withLock {
        val waiting = withContext(Dispatchers.IO) { box.listFiles { f -> f.extension == "json" }?.sortedBy { it.lastModified() }.orEmpty() }
        for (f in waiting) {
            val report = withContext(Dispatchers.IO) { runCatching { JSONObject(f.readText()) }.getOrNull() }
            // Half written, or nobody could use it any more.
            if (report == null || System.currentTimeMillis() - f.lastModified() > KEEP_MS) { withContext(Dispatchers.IO) { f.delete() }; continue }
            try {
                api.post("/v1/problems", report)
                withContext(Dispatchers.IO) { f.delete() }
            } catch (e: ApiException) {
                // It won't have this one however often it is asked; anything else may pass.
                if (e.status == 400) withContext(Dispatchers.IO) { f.delete() } else return@withLock
            } catch (e: IOException) {
                return@withLock
            }
        }
    }

    companion object {
        private const val KEEP_MS = 30 * 86400_000L

        fun titleOf(f: Fault) = when (f.kind) {
            Fault.Kind.App -> "Deivox stopped by itself"
            Fault.Kind.Engine -> "The sound engine stopped"
            Fault.Kind.Frozen -> "Deivox stopped answering"
        }
    }
}

/** A version people can get. */
data class Release(val code: Long, val name: String, val notes: String, val url: String) {
    companion object {
        /** Null for anything that isn't a version with a safe link. */
        fun from(o: JSONObject?): Release? {
            val r = Release(o?.optLong("code") ?: return null, o.optString("name"), o.optString("notes"), o.optString("url"))
            return r.takeIf { it.code > 0 && it.name.isNotBlank() && it.url.startsWith("https://") }
        }
    }
}

/** A report as the team reads it. */
data class ProblemItem(val id: String, val crash: Boolean, val what: String, val details: String, val app: String, val phone: String, val at: Long, val by: String?) {
    /** Everything in it, to hand to whoever fixes it. */
    fun all(): String = listOf("$app on $phone, ${day(at, "d MMM yyyy, HH:mm")}", what, details).filter { it.isNotBlank() }.joinToString("\n\n")

    companion object {
        fun from(o: JSONObject) = ProblemItem(o.optString("id"), o.optString("kind") == "crash", o.optString("what"), o.optString("details"), o.optString("app"), o.optString("phone"), o.optLong("at"), o.str("by"))
    }
}
