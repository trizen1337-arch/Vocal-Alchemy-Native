package android.net

import java.io.File

class Uri(val path: String) {
    val lastPathSegment: String? get() = path.substringAfterLast('/')
    override fun equals(other: Any?) = other is Uri && other.path == path
    override fun hashCode() = path.hashCode()
    companion object { fun fromFile(f: File) = Uri(f.path); fun parse(s: String) = Uri(s) }
}
