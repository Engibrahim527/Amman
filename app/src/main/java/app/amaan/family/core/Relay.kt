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
    /** For tests: what the relay is doing. */
    @Volatile var debug: ((String) -> Unit)? = null
    private val json = Prefs.json

    @Serializable
    data class Envelope(val i: String, val k: String = "", val d: String, val p: Int = 0, val n: Int = 1)

    /** ntfy turns a message bigger than 4 KB into a file attachment, so big data goes in several parts. */
    private const val PART = 3_800

    fun publishAll(topic: String, env: Envelope) {
        if (env.d.length <= PART) { publish(topic, env); return }
        val parts = env.d.chunked(PART)
        parts.forEachIndexed { idx, d -> publish(topic, env.copy(d = d, p = idx, n = parts.size)) }
    }

    /** Puts the parts of each message back together; returns the whole message when complete. */
    class Assembler {
        private val pending = HashMap<String, Array<String?>>()
        @Synchronized fun add(e: Envelope): Envelope? {
            if (e.n <= 1) return e
            if (e.n > 50 || e.p !in 0 until e.n) return null
            val arr = pending.getOrPut(e.i) { arrayOfNulls(e.n) }
            if (arr.size != e.n) return null
            arr[e.p] = e.d
            if (arr.any { it == null }) return null
            pending.remove(e.i)
            while (pending.size > 20) pending.remove(pending.keys.first())
            return e.copy(d = arr.joinToString(""), p = 0, n = 1)
        }
    }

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

    /** Sends one message; if the relay says "too many requests", waits a little and tries again. */
    fun publish(topic: String, env: Envelope) {
        var wait = 1_500L
        repeat(4) { attempt ->
            try { publishOnce(topic, env); return }
            catch (e: TooMany) { if (attempt == 3) throw IOException("relay busy"); Thread.sleep(wait); wait *= 2 }
        }
    }

    private class TooMany : IOException("429")

    private fun publishOnce(topic: String, env: Envelope) {
        val c = URL("$base/$topic").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 10_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "text/plain")
            c.outputStream.use { it.write(json.encodeToString(env).toByteArray()) }
            debug?.invoke("publish $topic id=${env.i} part=${env.p}/${env.n} -> ${c.responseCode}")
            if (c.responseCode == 429) throw TooMany()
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
                    debug?.invoke("event ${e.event} on ${topics.first().take(8)} ${e.message.take(40)}")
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
