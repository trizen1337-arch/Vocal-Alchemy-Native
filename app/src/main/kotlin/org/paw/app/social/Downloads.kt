package org.paw.app.social

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Saves a file someone sent (a contest beat, a collab stem) into the phone's
 * Downloads, where the studio's "Add beat" picker and every other app can
 * find it. No storage permission is needed for this on Android 10 and up.
 */
suspend fun saveToDownloads(context: Context, api: SocialApi, path: String, name: String, mime: String): String =
    withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "social-download")
        temp.delete()
        api.download(path, temp)
        val safe = name.replace(Regex("[^A-Za-z0-9 ._()-]"), "").ifBlank { "Deivox file" }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safe)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Deivox")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Can't save to Downloads")
        try {
            resolver.openOutputStream(uri)?.use { out -> temp.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("Can't save to Downloads")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        } finally {
            temp.delete()
        }
        "Download/Deivox/$safe"
    }
