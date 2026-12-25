package java.nio.file

import java.io.File
import java.io.IOException

class Path(val file: File)
enum class StandardCopyOption { REPLACE_EXISTING }
object Files {
    fun move(from: Path, to: Path, @Suppress("UNUSED_PARAMETER") how: StandardCopyOption) { if (!from.file.renameTo(to.file)) throw IOException("Can't replace ${to.file.name}") }
}
