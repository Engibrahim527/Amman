package app.amaan.family.child

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.amaan.family.core.Command
import app.amaan.family.core.Crypto
import app.amaan.family.core.Hello
import app.amaan.family.core.PairReq
import app.amaan.family.core.PairResp
import app.amaan.family.core.PairedParent
import app.amaan.family.core.Prefs
import app.amaan.family.core.Proto
import app.amaan.family.core.Req
import app.amaan.family.core.Resp
import fi.iki.elonen.NanoHTTPD
import kotlinx.serialization.encodeToString
import kotlin.math.abs

/**
 * Small server on the child's phone. The parent's phone talks to it directly
 * (same Wi-Fi, or over Tailscale) - no cloud server in between.
 *
 *  POST /pair  - plain JSON, needs the 6-digit linking code shown on the child's phone.
 *  POST /api   - AES-GCM encrypted with the secret created during linking.
 */
class ChildServer(
    private val ctx: Context,
    private val onRulesChanged: () -> Unit,
) : NanoHTTPD(Proto.PORT) {

    private val json = Prefs.json
    private val main = Handler(Looper.getMainLooper())
    private val seenNonces = LinkedHashSet<String>()
    private var failedPairs = 0
    private var pairBlockedUntil = 0L

    /** The last successful link, kept a few minutes so a retry (lost reply) gets the same answer. */
    private class LastPair(val session: String, val code: String, val resp: PairResp, val at: Long)
    private var lastPair: LastPair? = null

    override fun serve(session: IHTTPSession): Response = try {
        if (session.method == Method.GET && session.uri == "/hello")
            jsonResp(Hello(id = Prefs.childId, name = Prefs.deviceName))
        else if (session.method != Method.POST) text(Response.Status.NOT_FOUND, "")
        else {
            val files = HashMap<String, String>()
            session.parseBody(files)
            val body = files["postData"] ?: ""
            when (session.uri) {
                "/pair" -> pair(body)
                "/api" -> api(session.headers[Proto.HEADER_KEY.lowercase()] ?: "", body)
                else -> text(Response.Status.NOT_FOUND, "")
            }
        }
    } catch (t: Throwable) {
        text(Response.Status.BAD_REQUEST, "")
    }

    @Synchronized
    private fun pair(body: String): Response {
        val now = System.currentTimeMillis()
        if (now < pairBlockedUntil) return jsonResp(PairResp(false, "busy"))
        val req = json.decodeFromString<PairReq>(body)
        val code = Crypto.asciiDigits(req.code)
        lastPair?.takeIf { now - it.at < 5 * 60_000 && it.code == code }?.let { last ->
            return if (req.session.isNotEmpty() && req.session == last.session) jsonResp(last.resp)
            else jsonResp(PairResp(false, "used"))
        }
        if (code != Prefs.pairCode) {
            if (++failedPairs >= 5) { // stop brute force: new code + 1 minute pause
                failedPairs = 0
                pairBlockedUntil = now + 60_000
                Prefs.pairCode = Crypto.code6()
                main.post(onRulesChanged)
            }
            return jsonResp(PairResp(false, "code"))
        }
        failedPairs = 0
        val parent = PairedParent(Crypto.newId(), req.parentName.take(40), Crypto.newSecret())
        Prefs.parents = Prefs.parents + parent
        Prefs.pairCode = Crypto.code6() // one-time code
        main.post(onRulesChanged)
        val resp = PairResp(true, null, Prefs.childId, Prefs.deviceName, parent.keyId, parent.secret)
        lastPair = LastPair(req.session, code, resp, now)
        return jsonResp(resp)
    }

    private fun api(keyId: String, body: String): Response {
        val parent = Prefs.parents.firstOrNull { it.keyId == keyId }
            ?: return text(Response.Status.UNAUTHORIZED, "")
        val req = json.decodeFromString<Req>(Crypto.decrypt(parent.secret, body))
        if (abs(System.currentTimeMillis() - req.ts) > Proto.MAX_SKEW_MS || !freshNonce(req.nonce))
            return text(Response.Status.UNAUTHORIZED, "")

        val resp = when (req.op) {
            "status" -> Resp(true, status = ChildCore.status(ctx))
            "apps" -> Resp(true, apps = ChildCore.installedApps(ctx))
            "command" -> {
                ChildCore.apply(req.cmd ?: Command("none"))
                main.post(onRulesChanged)
                Resp(true, status = ChildCore.status(ctx))
            }
            else -> Resp(false, "op")
        }
        return text(Response.Status.OK, Crypto.encrypt(parent.secret, json.encodeToString(resp)))
    }

    @Synchronized
    private fun freshNonce(n: String): Boolean {
        if (!seenNonces.add(n)) return false
        while (seenNonces.size > 500) seenNonces.remove(seenNonces.first())
        return true
    }

    private fun text(s: Response.Status, t: String) = newFixedLengthResponse(s, "text/plain", t)
    private inline fun <reified T> jsonResp(v: T) =
        newFixedLengthResponse(Response.Status.OK, "application/json", json.encodeToString(v))
}
