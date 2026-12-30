package app.amaan.family

import androidx.test.core.app.ApplicationProvider
import app.amaan.family.child.RelayListener
import app.amaan.family.core.ChildDevice
import app.amaan.family.core.Command
import app.amaan.family.core.Crypto
import app.amaan.family.core.PairedParent
import app.amaan.family.core.Prefs
import app.amaan.family.core.Relay
import app.amaan.family.parent.ParentClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** A tiny stand-in for ntfy.sh: publish (POST /topic) and stream (GET /t1,t2/json). */
class FakeNtfy : AutoCloseable {
    private data class Msg(val id: String, val topic: String, val text: String)
    private val server = ServerSocket(0)
    private val msgs = CopyOnWriteArrayList<Msg>()
    private val streams = CopyOnWriteArrayList<Pair<Set<String>, OutputStream>>()
    val url get() = "http://127.0.0.1:${server.localPort}"
    var published = 0

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { handle(s) } }
            }
        }
    }

    private fun line(m: Msg) =
        """{"id":"${m.id}","time":1,"event":"message","topic":"${m.topic}","message":${Prefs.json.encodeToString(kotlinx.serialization.serializer<String>(), m.text)}}""" + "\n"

    private fun handle(s: Socket) {
        val inp = s.getInputStream().bufferedReader()
        val req = inp.readLine() ?: return
        var len = 0
        while (true) {
            val h = inp.readLine() ?: return
            if (h.isEmpty()) break
            if (h.lowercase().startsWith("content-length:")) len = h.substringAfter(':').trim().toInt()
        }
        val (method, path) = req.split(' ').let { it[0] to it[1] }
        val out = s.getOutputStream()
        if (method == "POST") {
            val buf = CharArray(len); var n = 0
            while (n < len) { val r = inp.read(buf, n, len - n); if (r < 0) break; n += r }
            var text = String(buf, 0, n)
            if (text.toByteArray().size > 4096) text = "You received a file: attachment.txt" // like the real ntfy.sh
            val m = Msg(Crypto.newId(), path.trim('/'), text)
            msgs += m; published++
            for ((topics, o) in streams) if (m.topic in topics) runCatching { synchronized(o) { o.write(line(m).toByteArray()); o.flush() } }
            out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray()); out.flush(); s.close()
        } else {
            val topics = path.trim('/').substringBefore("/json").split(',').toSet()
            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nConnection: close\r\n\r\n".toByteArray())
            out.write("""{"id":"open","event":"open"}""".toByteArray()); out.write("\n".toByteArray())
            for (m in msgs) if (m.topic in topics) out.write(line(m).toByteArray()) // "since" = everything we have
            out.flush()
            streams += topics to out
        }
    }

    override fun close() { server.close(); streams.forEach { runCatching { it.second.close() } } }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RelayTest {
    private lateinit var ntfy: FakeNtfy
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs.init(ctx)
        Prefs.role = Prefs.ROLE_CHILD
        Prefs.deviceName = "مرتضى"
        Prefs.setPin("1234")
        ntfy = FakeNtfy()
        Relay.base = ntfy.url
    }

    @After fun tearDown() { scope.cancel(); ntfy.close() }

    /** The home Wi-Fi path is dead (nothing listens there): commands must still arrive through the relay. */
    @Test fun commandsWorkThroughRelayWhenWifiFails() = runBlocking {
        val secret = Crypto.newSecret()
        Prefs.parents = listOf(PairedParent("key1", "Dad", secret))
        RelayListener(ApplicationProvider.getApplicationContext(), scope).start()
        Thread.sleep(500) // child subscribes

        val child = ChildDevice("c1", "مرتضى", listOf("127.0.0.1"), 1, "key1", secret)
        val locked = ParentClient.command(child, Command(Command.LOCK))
        assertTrue(locked.status!!.locked)
        assertEquals(true, ParentClient.viaRelay["c1"])

        val apps = ParentClient.apps(child) // big answer, compressed
        assertTrue(apps.ok)

        val unlocked = ParentClient.command(child, Command(Command.UNLOCK))
        assertTrue(!unlocked.status!!.locked)
        assertEquals("مرتضى", unlocked.status!!.deviceName)
    }

    @Test fun wrongSecretGetsNoAnswer() {
        val p = PairedParent("key2", "Dad", Crypto.newSecret())
        Prefs.parents = listOf(p)
        RelayListener(ApplicationProvider.getApplicationContext(), scope).start()
        Thread.sleep(500)
        // An attacker who somehow learns the topic but not the secret
        val r = runCatching {
            runBlocking { ParentClient.status(ChildDevice("c2", "x", listOf("127.0.0.1"), 1, "key2", Crypto.newSecret())) }
        }
        assertTrue(r.isFailure)
    }

    /** Answers bigger than one relay message (a long app list) arrive in parts and are put back together. */
    @Test fun bigMessagesArriveInParts() {
        val s = Crypto.newSecret()
        val random = (1..400).joinToString(",") { Crypto.newId() } // does not compress
        val sealed = Relay.seal(s, random)
        assertTrue(sealed.length > 4096)
        val topic = Relay.topic(s, "reply")
        var got: String? = null
        val parts = Relay.Assembler()
        Relay.listen(listOf(topic), "10s", 10_000, 10_000,
            onOpen = { Thread { Relay.publishAll(topic, Relay.Envelope("id1", d = sealed)) }.start() }) { _, e ->
            val whole = parts.add(e) ?: return@listen true
            got = whole.d; false
        }
        assertEquals(random, Relay.open(s, got!!))
    }

    @Test fun sealedDataRoundTrips() {
        val s = Crypto.newSecret()
        val big = "x".repeat(20_000)
        assertEquals(big, Relay.open(s, Relay.seal(s, big)))
        assertTrue(Relay.seal(s, big).length < 1_000)
    }
}
