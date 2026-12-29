package org.paw.app.social

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What goes to the server instead of the password. The phone does the slow
 * part, 600,000 rounds of PBKDF2, so a copy of the server's database is as
 * slow to guess from as today's advice asks for, and the password itself
 * never leaves the phone. The handle is the salt: it is known before signing
 * in and is different for everyone.
 */
object PasswordKey {
    const val ROUNDS = 600_000
    const val SHORTEST = 8

    suspend fun of(handle: String, password: String): String = withContext(Dispatchers.Default) { make(handle, password, ROUNDS) }

    suspend fun forEmail(email: String, password: String): String =
        of("email:" + email.trim().lowercase(java.util.Locale.ROOT), password)

    internal fun make(handle: String, password: String, rounds: Int): String {
        val salt = "deivox:" + handle.trim().removePrefix("@").lowercase(java.util.Locale.ROOT)
        // The same letters typed on another keyboard can come as other characters.
        val typed = java.text.Normalizer.normalize(password, java.text.Normalizer.Form.NFKC)
        val spec = PBEKeySpec(typed.toCharArray(), salt.toByteArray(), rounds, 256)
        try {
            val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(key)
        } finally {
            spec.clearPassword()
        }
    }
}
