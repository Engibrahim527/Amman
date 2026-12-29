package app.amaan.family.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Reaches the child's phone from anywhere (other Wi-Fi, 4G), and whenever the home Wi-Fi path fails.
 *
 * It uses ntfy.sh, a free, open-source public message relay (no account, no Firebase).
 * Everything is end-to-end encrypted with the secret created when the phones were linked:
 * the relay only ever sees random topic names and unreadable data.
 *
 *  parent -> child : topic "cmd"   (the same encrypted request as on Wi-Fi)
 *  child -> parent : topic "reply" (the same encrypted answer, tagged with the request id)
 */
object Relay {
    @Volatile var base = "https://ntfy.sh"
    private val json = Prefs.json

    @Serializable
    data class Envelope(val i: String, val k: String = "", val d: String)

    @Serializable
    private data class NtfyEvent(val id: String = "", val event: String = "", val message: String = "", val time: Long = 0)

    /** Secret, unguessable topic names, known only to the two linked phones. */
    fun topic(secret: String, kind: String): String =
        "am" + Crypto.sha256("amaan-relay|$kind|$secret").filter { it.isLetterOrDigit() }.take(30)

    // Status and app lists are compressed so they fit in one relay message.
    fun seal(secret: String, plain: String): String {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(plain.toByteArray()) }
        return Crypto.encrypt(secret, "z:" + Base64.getEncoder().encodeToString(bos.toByteArray()))
    }

    fun open(secret: String, data: String): String {
        val p = Crypto.decrypt(secret, data)
        if (!p.startsWith("z:")) return p
        val raw = Base64.getDecoder().decode(p.substring(2))
        return GZIPInputStream(ByteArrayInputStream(raw)).use { String(it.readBytes()) }
    }

    fun publish(topic: String, env: Envelope) {
        val c = URL("$base/$topic").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 10_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "text/plain")
            c.outputStream.use { it.write(json.encodeToString(env).toByteArray()) }
            if (c.responseCode !in 200..299) throw IOException("relay HTTP ${c.responseCode}")
            c.inputStream.close()
        } finally {
            c.disconnect()
        }
    }

    /**
     * Streams messages of the given topics until [onMessage] returns false, the stream closes,
     * or [timeoutMs] passes. [since] is "all", "30s", a unix time or a message id.
     */
    fun listen(
        topics: List<String>, since: String, readTimeoutMs: Int, timeoutMs: Long = Long.MAX_VALUE,
        onOpen: () -> Unit = {}, onMessage: (id: String, Envelope) -> Boolean,
    ) {
        val c = URL("$base/${topics.joinToString(",")}/json?since=$since").openConnection() as HttpURLConnection
        val end = if (timeoutMs == Long.MAX_VALUE) Long.MAX_VALUE else System.currentTimeMillis() + timeoutMs
        try {
            c.connectTimeout = 8_000
            c.readTimeout = readTimeoutMs
            if (c.responseCode !in 200..299) throw IOException("relay HTTP ${c.responseCode}")
            onOpen()
            c.inputStream.bufferedReader().use { r ->
                while (System.currentTimeMillis() < end) {
                    val line = r.readLine() ?: break
                    if (line.isBlank()) continue
                    val e = runCatching { json.decodeFromString<NtfyEvent>(line) }.getOrNull() ?: continue
                    if (e.event != "message") continue
                    val env = runCatching { json.decodeFromString<Envelope>(e.message) }.getOrNull() ?: continue
                    if (!onMessage(e.id, env)) break
                }
            }
        } finally {
            c.disconnect()
        }
    }
}
