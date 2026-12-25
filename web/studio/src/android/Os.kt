package android.os

object SystemClock { fun uptimeMillis(): Long = (js("performance.now()") as Double).toLong() }
object Environment {
    const val DIRECTORY_DOCUMENTS = "Documents"
    fun getExternalStoragePublicDirectory(what: String) = java.io.File("/$what")
}
