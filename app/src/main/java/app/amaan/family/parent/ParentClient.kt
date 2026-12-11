package app.amaan.family.parent

import app.amaan.family.core.ChildDevice
import app.amaan.family.core.Command
import app.amaan.family.core.Crypto
import app.amaan.family.core.PairReq
import app.amaan.family.core.PairResp
import app.amaan.family.core.Prefs
import app.amaan.family.core.Proto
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

    private fun post(host: String, port: Int, path: String, body: String, key: String? = null): String {
        val h = if (host.contains(':')) "[$host]" else host
        val c = URL("http://$h:$port$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 3_000
            c.readTimeout = 8_000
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

    /** Tries each saved address (Wi-Fi, then Tailscale...) and remembers the one that worked. */
    private suspend fun call(child: ChildDevice, req: Req): Resp = withContext(Dispatchers.IO) {
        var last: Exception? = null
        for (host in child.hosts) {
            try {
                val enc = Crypto.encrypt(child.secret, json.encodeToString(req))
                val out = post(host, child.port, "/api", enc, child.keyId)
                val resp = json.decodeFromString<Resp>(Crypto.decrypt(child.secret, out))
                if (host != child.hosts.first()) // move the working address to the front
                    Prefs.saveChild(child.copy(hosts = listOf(host) + (child.hosts - host)))
                return@withContext resp
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("no address")
    }

    private fun req(op: String, cmd: Command? = null) =
        Req(System.currentTimeMillis(), Crypto.newId(), op, cmd)

    suspend fun status(child: ChildDevice) = call(child, req("status"))
    suspend fun apps(child: ChildDevice) = call(child, req("apps"))
    suspend fun command(child: ChildDevice, cmd: Command) = call(child, req("command", cmd))
}
