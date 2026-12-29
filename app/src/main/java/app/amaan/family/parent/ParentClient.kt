package app.amaan.family.parent

import app.amaan.family.core.ChildDevice
import app.amaan.family.core.Command
import app.amaan.family.core.Crypto
import app.amaan.family.core.PairReq
import app.amaan.family.core.PairResp
import app.amaan.family.core.Prefs
import app.amaan.family.core.Proto
import app.amaan.family.core.Relay
import app.amaan.family.core.Req
import app.amaan.family.core.Resp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Talks directly to the child's phone: no cloud, no account. */
object ParentClient {
    private val json = Prefs.json

    private fun post(host: String, port: Int, path: String, body: String, key: String? = null, quick: Boolean = false): String {
        val h = if (host.contains(':')) "[$host]" else host
        val c = URL("http://$h:$port$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = if (quick) 1_500 else 3_000
            c.readTimeout = if (quick) 5_000 else 8_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "text/plain")
            key?.let { c.setRequestProperty(Proto.HEADER_KEY, it) }
            c.outputStream.use { it.write(body.toByteArray()) }
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    suspend fun pair(host: String, port: Int, code: String, session: String = ""): PairResp = withContext(Dispatchers.IO) {
        val name = Prefs.parentName.ifBlank { android.os.Build.MODEL ?: "" }
        val r = post(host, port, "/pair", json.encodeToString(PairReq(Crypto.asciiDigits(code), name, session)))
        json.decodeFromString<PairResp>(r)
    }

    /** Children whose home Wi-Fi path failed recently: go straight to the relay for a while (no waiting). */
    private val lanDownUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** How the last answer from each child arrived: true = through the internet relay. */
    val viaRelay = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** Same Wi-Fi first (fast, nothing leaves the house), then the encrypted internet relay. */
    private suspend fun call(child: ChildDevice, req: Req): Resp = withContext(Dispatchers.IO) {
        val plain = json.encodeToString(req)
        if (System.currentTimeMillis() > (lanDownUntil[child.id] ?: 0L)) {
            runCatching { lan(child, plain) }.onSuccess { viaRelay[child.id] = false; return@withContext it }
            lanDownUntil[child.id] = System.currentTimeMillis() + 60_000
        }
        val r = relay(child, plain)
        viaRelay[child.id] = true
        r
    }.also { r -> r.status?.let { Prefs.cacheStatus(child.id, it) } }

    private fun lan(child: ChildDevice, plain: String): Resp {
        var last: Exception? = null
        for (host in child.hosts.take(3)) {
            try {
                val out = post(host, child.port, "/api", Crypto.encrypt(child.secret, plain), child.keyId, quick = true)
                val resp = json.decodeFromString<Resp>(Crypto.decrypt(child.secret, out))
                if (host != child.hosts.first()) // move the working address to the front
                    Prefs.saveChild(child.copy(hosts = listOf(host) + (child.hosts - host)))
                return resp
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("no address")
    }

    private fun relay(child: ChildDevice, plain: String): Resp {
        val id = Crypto.newId()
        val env = Relay.Envelope(id, child.keyId, Relay.seal(child.secret, plain))
        var answer: String? = null
        var sendError: Throwable? = null
        // Listen for the answer first, then send the request, so the answer can't be missed.
        Relay.listen(listOf(Relay.topic(child.secret, "reply")), since = "10s", readTimeoutMs = 20_000, timeoutMs = 20_000,
            onOpen = {
                Thread {
                    runCatching { Relay.publish(Relay.topic(child.secret, "cmd"), env) }.onFailure { sendError = it }
                }.start()
            }) { _, e ->
            if (e.i == id) { answer = e.d; false } else true
        }
        val a = answer ?: throw IOException("relay: no answer", sendError)
        return json.decodeFromString<Resp>(Relay.open(child.secret, a))
    }

    private fun req(op: String, cmd: Command? = null) =
        Req(System.currentTimeMillis(), Crypto.newId(), op, cmd)

    suspend fun status(child: ChildDevice) = call(child, req("status"))
    suspend fun apps(child: ChildDevice) = call(child, req("apps"))
    suspend fun command(child: ChildDevice, cmd: Command) = call(child, req("command", cmd))
}
