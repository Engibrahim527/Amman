package app.amaan.family.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Every message between the two phones (after linking) is encrypted and authenticated
 * with AES-256-GCM using a random key that only the two linked phones know.
 */
object Crypto {
    private val rnd = SecureRandom()

    fun randomBytes(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }
    fun b64(b: ByteArray): String = java.util.Base64.getEncoder().encodeToString(b)
    fun unb64(s: String): ByteArray = java.util.Base64.getDecoder().decode(s)
    fun newSecret(): String = b64(randomBytes(32))
    fun newId(): String = b64(randomBytes(9)).replace('/', '_').replace('+', '-')
    /** Converts Arabic-Indic (٠-٩) and Persian (۰-۹) digits to 0-9 and drops everything else. */
    fun asciiDigits(s: String): String = buildString {
        for (c in s) when (c) {
            in '0'..'9' -> append(c)
            in '\u0660'..'\u0669' -> append('0' + (c - '\u0660'))
            in '\u06F0'..'\u06F9' -> append('0' + (c - '\u06F0'))
        }
    }

    fun code6(): String = (rnd.nextInt(900_000) + 100_000).toString()

    fun sha256(s: String): String =
        b64(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))

    fun encrypt(secret: String, plain: String): String {
        val iv = randomBytes(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(unb64(secret), "AES"), GCMParameterSpec(128, iv))
        return b64(iv + c.doFinal(plain.toByteArray()))
    }

    /** Throws if the data was not produced with the same secret (or was tampered with). */
    fun decrypt(secret: String, data: String): String {
        val raw = unb64(data)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(
            Cipher.DECRYPT_MODE, SecretKeySpec(unb64(secret), "AES"),
            GCMParameterSpec(128, raw, 0, 12)
        )
        return String(c.doFinal(raw, 12, raw.size - 12))
    }
}
