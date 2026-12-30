package app.amaan.family.child

import android.content.Context
import app.amaan.family.core.Crypto
import app.amaan.family.core.Prefs
import app.amaan.family.core.Relay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Child side of the relay: waits for the parents' requests and answers them. */
class RelayListener(private val ctx: Context, private val scope: CoroutineScope) {
    private var job: Job? = null
    @Volatile var connected = false
        private set

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            var backoff = 3_000L
            // Continue after the last request handled (so none is applied twice), or pick up the last 2 minutes.
            val sp = ctx.getSharedPreferences("amaan_relay", Context.MODE_PRIVATE)
            var since = sp.getString("since", null) ?: "2m"
            while (isActive) {
                val parents = Prefs.parents
                if (parents.isEmpty()) { delay(10_000); continue }
                val byTopic = parents.associateBy { Relay.topic(it.secret, "cmd") }
                val parts = Relay.Assembler()
                val ok = runCatching {
                    // ntfy sends a keep-alive every ~45 s; no data for 2 minutes means the line is dead.
                    Relay.listen(byTopic.keys.toList(), since, readTimeoutMs = 120_000,
                        onOpen = { connected = true; backoff = 3_000 }) { id, env ->
                        since = id
                        sp.edit().putString("since", id).apply()
                        val p = parents.firstOrNull { it.keyId == env.k } ?: return@listen true
                        val whole = parts.add(env) ?: return@listen true
                        launch { answer(p.secret, whole) }
                        Prefs.parents.size == parents.size // re-subscribe when a parent is added or removed
                    }
                }.isSuccess
                connected = false
                if (!ok) { delay(backoff); backoff = (backoff * 2).coerceAtMost(60_000) }
            }
        }
    }

    private fun answer(secret: String, env: Relay.Envelope) {
        val plain = runCatching { Relay.open(secret, env.d) }.getOrNull() ?: return
        val out = runCatching { ChildApi.handle(ctx, plain) }.getOrNull() ?: return
        runCatching { Relay.publishAll(Relay.topic(secret, "reply"), Relay.Envelope(env.i, d = Relay.seal(secret, out))) }
    }

    private var lastPushAt = 0L

    /** Tell the parents about a change that happened on this phone (no request needed). */
    fun pushStatus() {
        val now = System.currentTimeMillis()
        if (now - lastPushAt < 20_000) return
        lastPushAt = now
        scope.launch(Dispatchers.IO) {
            val out = runCatching {
                Prefs.json.encodeToString(app.amaan.family.core.Resp.serializer(),
                    app.amaan.family.core.Resp(true, status = ChildCore.status(ctx)))
            }.getOrNull() ?: return@launch
            for (p in Prefs.parents) runCatching {
                Relay.publishAll(Relay.topic(p.secret, "reply"), Relay.Envelope("push", d = Relay.seal(p.secret, out)))
            }
        }
    }

    fun stop() { job?.cancel(); connected = false }

    @Suppress("unused") private val keep = Crypto
}
