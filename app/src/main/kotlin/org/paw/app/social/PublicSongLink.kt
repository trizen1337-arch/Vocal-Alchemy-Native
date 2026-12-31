package org.paw.app.social

import java.net.URI

internal const val WEBSITE = "https://deivox.risingsunresell.workers.dev"
private val songId = Regex("[A-Za-z0-9_-]+")

/** Older social Workers return just /s/:id. Share it on the website as well. */
internal fun publicSongLink(id: String, canonical: String?, legacy: String?): String? {
    if (!songId.matches(id)) return null
    val path = "/s/$id"
    val verified = canonical?.let { runCatching { URI(it) }.getOrNull() }
    if (verified?.scheme == "https" && verified.host != null && verified.userInfo == null
        && verified.rawPath == path && verified.rawQuery == null && verified.rawFragment == null) {
        return verified.toASCIIString()
    }
    return if (legacy == path) WEBSITE + path else null
}
