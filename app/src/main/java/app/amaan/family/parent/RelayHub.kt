package app.amaan.family.parent

import app.amaan.family.core.ChildDevice
import app.amaan.family.core.ChildStatus
import app.amaan.family.core.Prefs
import app.amaan.family.core.Relay
import app.amaan.family.core.Resp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Parent side of the relay. Keeps ONE open line per child (instead of a new request every few
 * seconds), so the free relay's limits are never reached. Answers to our requests arrive on it,
 * and so do the child's own updates (locked by the daily limit, bedtime...), live.
 */
object RelayHub {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lines = ConcurrentHashMap<String, Job>()
    private val open = ConcurrentHashMap<String, Boolean>()
    private val waiters = ConcurrentHashMap<String, CompletableDeferred<String>>()

    private val _updates = MutableSharedFlow<Pair<String, ChildStatus>>(extraBufferCapacity = 16)
    /** (child id, new status) pushed by the child itself. */
    val updates: SharedFlow<Pair<String, ChildStatus>> = _updates

    private fun ensure(child: ChildDevice) {
        if (lines[child.id]?.isActive == true) return
        lines[child.id] = scope.launch {
            var since = "1m"
            var backoff = 2_000L
            val parts = Relay.Assembler()
            while (isActive) {
                val c = Prefs.children.firstOrNull { it.id == child.id } ?: child
                runCatching {
                    Relay.listen(listOf(Relay.topic(c.secret, "reply")), since, readTimeoutMs = 120_000,
                        onOpen = { open[c.id] = true; backoff = 2_000 }) { id, env ->
                        since = id
                        val whole = parts.add(env) ?: return@listen true
                        val w = waiters.remove(whole.i)
                        if (w != null) w.complete(whole.d)
                        else if (whole.i == "push") runCatching {
                            val r = Prefs.json.decodeFromString<Resp>(Relay.open(c.secret, whole.d))
                            r.status?.let { Prefs.cacheStatus(c.id, it); _updates.tryEmit(c.id to it) }
                        }
                        true
                    }
                }
                open[c.id] = false
                delay(backoff); backoff = (backoff * 2).coerceAtMost(60_000)
            }
        }
    }

    /** Sends a request and waits for its answer on the open line. */
    suspend fun request(child: ChildDevice, env: Relay.Envelope, timeoutMs: Long = 20_000): String {
        ensure(child)
        val w = CompletableDeferred<String>()
        waiters[env.i] = w
        try {
            return withTimeout(timeoutMs) {
                while (open[child.id] != true) delay(100) // the line must be open before we send
                Relay.publishAll(Relay.topic(child.secret, "cmd"), env)
                w.await()
            }
        } catch (e: Exception) {
            throw IOException("relay: no answer", e)
        } finally {
            waiters.remove(env.i)
        }
    }

    /** Start listening early (the parent app opened), so the first command is instant. */
    fun warmUp() = Prefs.children.forEach { ensure(it) }
}
