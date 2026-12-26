// The little of Android that the studio's code asks for by name.
package android.content

import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/** What the app was built as, from its Gradle file (sync.mjs). */
open class Context {
    val applicationContext: Context get() = this
    val filesDir = File("/data")
    val cacheDir = File("/cache")
    val packageName = "com.sots.vocalalchemy"
    val assets = AssetManager()
    val contentResolver = ContentResolver()
    val packageManager = PackageManager()
    fun getExternalFilesDir(@Suppress("UNUSED_PARAMETER") type: String?) = File("/data/external")
    fun getSharedPreferences(name: String, @Suppress("UNUSED_PARAMETER") mode: Int) = SharedPreferences(name)

    fun getSystemService(@Suppress("UNUSED_PARAMETER") what: String): Any = android.media.AudioManager()

    companion object { const val MODE_PRIVATE = 0; const val AUDIO_SERVICE = "audio" }
}
class PackageInfo(val versionName: String?)
class PackageManager { fun getPackageInfo(@Suppress("UNUSED_PARAMETER") name: String, @Suppress("UNUSED_PARAMETER") flags: Int) = PackageInfo(web.APP_VERSION) }
class AssetManager { fun open(path: String): InputStream = FileInputStream(File("/assets/$path")) }

/** Kept in the browser's small storage, under the file's name. */
class SharedPreferences(private val file: String) {
    private fun key(k: String) = "deivox.studio.$file.$k"
    private fun raw(k: String): String? = kotlinx.browser.localStorage.getItem(key(k))
    fun contains(k: String) = raw(k) != null
    fun getString(k: String, or: String?): String? = raw(k) ?: or
    fun getInt(k: String, or: Int): Int = raw(k)?.toIntOrNull() ?: or
    fun getFloat(k: String, or: Float): Float = raw(k)?.toFloatOrNull() ?: or
    fun getBoolean(k: String, or: Boolean): Boolean = raw(k)?.let { it == "true" } ?: or
    fun getStringSet(k: String, or: Set<String>?): Set<String>? = raw(k)?.let { it.split('\n').filter(String::isNotEmpty).toSet() } ?: or
    fun edit() = Editor()
    inner class Editor {
        private fun put(k: String, v: String): Editor { try { kotlinx.browser.localStorage.setItem(key(k), v) } catch (_: Throwable) {}; return this }
        fun putString(k: String, v: String) = put(k, v)
        fun putInt(k: String, v: Int) = put(k, "$v")
        fun putFloat(k: String, v: Float) = put(k, "$v")
        fun putBoolean(k: String, v: Boolean) = put(k, "$v")
        fun putStringSet(k: String, v: Set<String>) = put(k, v.joinToString("\n"))
        fun apply() {}
    }
}

class Cursor(private val name: String) : AutoCloseable { fun moveToFirst() = true; fun getString(@Suppress("UNUSED_PARAMETER") i: Int): String? = name; override fun close() {} }

/** A file somebody picked is copied in first (web.pick), so it reads like any other. */
class ContentResolver {
    fun query(uri: Uri, @Suppress("UNUSED_PARAMETER") what: Array<String>, a: Any?, b: Any?, c: Any?): Cursor? = Cursor(uri.path.substringAfterLast('/'))
    fun getType(uri: Uri): String? = web.pickedTypes[uri.path]
    /** Each is read once. Then the copy goes, or every song brought in would take its room twice. */
    fun openInputStream(uri: Uri): InputStream? = object : InputStream() {
        private val file = File(uri.path)
        private val from = FileInputStream(file)
        override fun read(b: ByteArray, off: Int, len: Int): Int = from.read(b, off, len)
        override fun available(): Int = from.available()
        override fun skip(n: Long): Long = from.skip(n)
        override fun mark(limit: Int) = from.mark(limit)
        override fun reset() = from.reset()
        override fun close() { from.close(); if (file.path.startsWith("/cache/picked/")) { file.delete(); file.parentFile?.delete() } }
    }
}
