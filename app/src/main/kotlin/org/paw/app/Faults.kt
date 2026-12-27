package org.paw.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import java.io.File
import java.io.InputStream
import kotlin.math.abs

/** Deivox stopped by itself, or stopped answering, some time before this start. [details] says where, and holds nothing of a song. */
data class Fault(val at: Long, val kind: Kind, val details: String) {
    enum class Kind { App, Engine, Frozen }
}

/**
 * How the app ended the last time. Android keeps the reason for every end of
 * it; an exception in the app's own code is written down here as well, since
 * Android doesn't keep where that came from. It all stays on the phone until
 * someone chooses to send it.
 */
object Faults {
    private const val PREFS = "faults"
    private const val SEEN = "seen"
    /** The most of one that is kept; the server takes 12,000. */
    internal const val MOST = 10_000

    /** From now on, an exception nobody caught is written down before the app goes. */
    fun watch(context: Context) {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        if (before is Watch) return
        Thread.setDefaultUncaughtExceptionHandler(Watch(context.applicationContext, note(context), before))
    }

    private fun note(context: Context) = File(context.applicationContext.filesDir, "faults/last.txt")

    private class Watch(private val app: Context, private val note: File, private val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            try {
                note.parentFile?.mkdirs()
                note.writeText(say(t.name, e))
            } catch (_: Throwable) {
                // Nothing here may get in the way of the end itself.
            }
            // A phone must not stay silent because an app has gone.
            QuietTakes.clear(app)
            next?.uncaughtException(t, e)
        }
    }

    /** The last time it went wrong that nobody has been asked about yet. Reads the disk. */
    fun last(context: Context): Fault? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(SEEN)) {
            // The first start that looks: what happened to older versions is too long ago to ask about.
            seen(context)
            return null
        }
        val since = prefs.getLong(SEEN, 0L)
        val ends = context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 16)
        val end = ends.filter { it.timestamp > since && it.processName == context.packageName && kindOf(it.reason) != null }.maxByOrNull { it.timestamp } ?: return null
        val kind = kindOf(end.reason)!!
        val told = try {
            when (kind) {
                Fault.Kind.App -> note(context).takeIf { it.isFile && abs(it.lastModified() - end.timestamp) < 60_000 }?.readText()
                Fault.Kind.Engine -> end.traceInputStream?.use(Tombstone::read)
                Fault.Kind.Frozen -> end.traceInputStream?.use { frozen(it.bufferedReader().readText()) }
            }
        } catch (_: Exception) {
            null
        }
        return Fault(end.timestamp, kind, clean(told?.ifBlank { null } ?: end.description ?: "Android didn't say why"))
    }

    /** Asked and answered. */
    fun seen(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(SEEN, System.currentTimeMillis()).apply()
    }

    private fun kindOf(reason: Int): Fault.Kind? = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> Fault.Kind.App
        ApplicationExitInfo.REASON_CRASH_NATIVE -> Fault.Kind.Engine
        ApplicationExitInfo.REASON_ANR -> Fault.Kind.Frozen
        else -> null
    }

    /** An exception and what caused it, with the lines that matter of each. */
    internal fun say(thread: String, e: Throwable): String = buildString {
        append("In ").append(thread).append('\n')
        var x: Throwable? = e
        var deep = 0
        while (x != null && deep < 4) {
            append(if (deep > 0) "Caused by " else "").append(x.javaClass.name)
            x.message?.let { append(": ").append(it.take(300)) }
            append('\n')
            x.stackTrace.take(if (deep == 0) 40 else 15).forEach { append("  ").append(it).append('\n') }
            x = x.cause.takeIf { it !== x }
            deep++
        }
    }

    /** Of the long record Android makes when an app doesn't answer: why, and what the main thread was at. */
    internal fun frozen(record: String): String {
        val why = record.lineSequence().firstOrNull { it.startsWith("Subject:") }
        val main = record.substringAfter("\n\"main\"", "").substringBefore("\n\n").lineSequence().filter { it.trimStart().startsWith("at ") || it.trimStart().startsWith("native:") || it.trimStart().startsWith("- ") }.take(40)
        return listOfNotNull(why).plus(main.map { "  " + it.trim() }).joinToString("\n")
    }

    private val PLACES = Regex("/(?:storage|sdcard|data|mnt)/[^:\\n]*")

    /** Without the names of files, which are the names of songs, and no longer than it has to be. */
    internal fun clean(text: String): String = text.replace(PLACES, "(a file)").trim().take(MOST)

    /** "samsung SM-S911U, Android 16". */
    fun phone(): String = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"

    /** "0.1.0-alpha.23 (23)". */
    fun app(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.versionName} (${it.longVersionCode})" }
}

/**
 * The little that is wanted from the record Android makes of a crash in C++
 * (its tombstone.proto): what kind it was, and where the thread was that
 * caused it. Everything else in there, the memory and the log included, is
 * passed over.
 */
internal object Tombstone {
    fun read(input: InputStream): String? = read(input.readBytes())

    fun read(bytes: ByteArray): String? {
        var tid = 0L
        var signal = ""
        var abort = ""
        val threads = HashMap<Long, ByteArray>()
        fields(bytes) { n, number, data ->
            when (n) {
                6 -> tid = number
                10 -> if (data != null) { val said = HashMap<Int, String>(); fields(data) { f, _, d -> if (d != null && (f == 2 || f == 4)) said[f] = String(d) }; signal = listOfNotNull(said[2], said[4]).joinToString(" ") }
                14 -> if (data != null) abort = String(data)
                16 -> if (data != null) {
                    var id = 0L
                    var thread: ByteArray? = null
                    fields(data) { f, v, d -> if (f == 1) id = v else if (f == 2) thread = d }
                    thread?.let { threads[id] = it }
                }
            }
        }
        val thread = threads[tid] ?: return signal.ifBlank { null }
        var name = ""
        val frames = ArrayList<String>()
        fields(thread) { n, _, data ->
            if (n == 2 && data != null) name = String(data)
            if (n == 4 && data != null && frames.size < 40) frames += frame(data)
        }
        return buildString {
            append(signal).append(" in ").append(name).append('\n')
            if (abort.isNotBlank()) append(abort.take(300)).append('\n')
            frames.forEach { append("  ").append(it).append('\n') }
        }
    }

    /** "libpaw-engine.so 1a2b4 AudioEngine::render+120 (build 0f3c...)": enough to find the line. */
    private fun frame(data: ByteArray): String {
        var pc = 0L
        var offset = 0L
        val said = HashMap<Int, String>()
        fields(data) { n, v, d -> if (n == 1) pc = v else if (n == 5) offset = v else if (d != null) said[n] = String(d) }
        val file = said[6].orEmpty().substringAfterLast('/')
        return file + " " + java.lang.Long.toHexString(pc) + (said[4]?.ifBlank { null }?.let { " $it+$offset" } ?: "") + (if (file.contains("paw")) said[8]?.let { " (build $it)" } ?: "" else "")
    }

    /** Goes through a protobuf message: each field's number with its number or its bytes. Stops where it can't be read. */
    private fun fields(bytes: ByteArray, each: (field: Int, number: Long, data: ByteArray?) -> Unit) {
        var at = 0
        fun varint(): Long {
            var v = 0L
            var shift = 0
            while (at < bytes.size && shift < 64) {
                val b = bytes[at++].toLong()
                v = v or ((b and 127) shl shift)
                if (b and 128 == 0L) break
                shift += 7
            }
            return v
        }
        while (at < bytes.size) {
            val key = varint()
            val field = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> each(field, varint(), null)
                1 -> at += 8
                2 -> {
                    val size = varint()
                    if (size < 0 || size > bytes.size - at) return
                    val from = at
                    at += size.toInt()
                    each(field, 0L, bytes.copyOfRange(from, at))
                }
                5 -> at += 4
                else -> return
            }
        }
    }
}
