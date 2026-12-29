package app.amaan.family.child

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.amaan.family.core.Command
import app.amaan.family.core.Prefs
import app.amaan.family.core.Proto
import app.amaan.family.core.Req
import app.amaan.family.core.Resp
import kotlinx.serialization.encodeToString
import kotlin.math.abs

/** Runs a parent's request, whether it came over Wi-Fi or through the relay. */
object ChildApi {
    private val main = Handler(Looper.getMainLooper())
    private val seenNonces = LinkedHashSet<String>()
    @Volatile var onRulesChanged: () -> Unit = {}

    /** Plain JSON answer, or null when the request is not genuine/fresh. */
    fun handle(ctx: Context, plainReq: String): String? {
        val req = Prefs.json.decodeFromString<Req>(plainReq)
        if (abs(System.currentTimeMillis() - req.ts) > Proto.MAX_SKEW_MS || !freshNonce(req.nonce)) return null
        val resp = when (req.op) {
            "status" -> Resp(true, status = ChildCore.status(ctx))
            "apps" -> Resp(true, apps = ChildCore.installedApps(ctx))
            "command" -> {
                ChildCore.apply(req.cmd ?: Command("none"))
                main.post { onRulesChanged() }
                Resp(true, status = ChildCore.status(ctx))
            }
            else -> Resp(false, "op")
        }
        return Prefs.json.encodeToString(resp)
    }

    @Synchronized
    private fun freshNonce(n: String): Boolean {
        if (!seenNonces.add(n)) return false
        while (seenNonces.size > 500) seenNonces.remove(seenNonces.first())
        return true
    }
}
