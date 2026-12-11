package app.amaan.family.parent

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import app.amaan.family.core.Hello
import app.amaan.family.core.Prefs
import app.amaan.family.core.Proto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.ArrayDeque

data class FoundChild(val name: String, val host: String, val port: Int, val id: String?)

/**
 * Finds children's phones on the same Wi-Fi, two ways at once:
 *  1. mDNS / DNS-SD (instant, but some routers block it)
 *  2. Asking every address of the home network "are you Amaan?" (works on any router)
 */
class Discovery(private val ctx: Context, private val onChange: (List<FoundChild>) -> Unit) {
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    private val found = LinkedHashMap<String, FoundChild>() // by host
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null
    private var multicast: WifiManager.MulticastLock? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start() {
        startNsd()
        scope.launch {
            while (isActive) {
                scanSubnet()
                delay(if (synchronized(found) { found.isEmpty() }) 8_000 else 30_000)
            }
        }
    }

    private fun add(c: FoundChild) {
        val changed = synchronized(found) {
            val old = found[c.host]
            found[c.host] = c
            old != c
        }
        if (changed) publish()
    }

    // ---------------- 1) mDNS

    private fun startNsd() {
        multicast = ctx.applicationContext.getSystemService(WifiManager::class.java)
            .createMulticastLock("amaan").apply { setReferenceCounted(false); runCatching { acquire() } }
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) = synchronized(queue) {
                queue.add(info); next()
            }
            override fun onServiceLost(info: NsdServiceInfo) {}
        }
        listener = l
        runCatching { nsd.discoverServices(Proto.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    /** Android can only resolve one service at a time, so resolve them in a queue. */
    private fun next() {
        val info = synchronized(queue) {
            if (resolving || queue.isEmpty()) return
            resolving = true
            queue.poll()
        } ?: return
        @Suppress("DEPRECATION")
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(i: NsdServiceInfo, e: Int) = done()
            override fun onServiceResolved(i: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                val addr = i.host
                if (addr is Inet4Address) {
                    val id = i.attributes["id"]?.let { String(it) }
                    add(FoundChild(i.serviceName.removePrefix("Amaan-"), addr.hostAddress!!, i.port, id))
                }
                done()
            }
        })
    }

    private fun done() {
        synchronized(queue) { resolving = false }
        next()
    }

    // ---------------- 2) Scan the home network

    private suspend fun scanSubnet() {
        val targets = subnetHosts()
        val gate = Semaphore(48)
        val jobs = targets.map { host ->
            scope.launch { gate.withPermit { hello(host)?.let { add(FoundChild(it.name, host, Proto.PORT, it.id)) } } }
        }
        jobs.forEach { it.join() }
    }

    private fun hello(host: String): Hello? = runCatching {
        val c = URL("http://$host:${Proto.PORT}/hello").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 600
            c.readTimeout = 1_500
            if (c.responseCode != 200) return null
            val h = Prefs.json.decodeFromString<Hello>(c.inputStream.bufferedReader().use { it.readText() })
            h.takeIf { it.app == "amaan" }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** Every address of this phone's Wi-Fi network (e.g. 192.168.1.1 - 192.168.1.254), except our own. */
    private fun subnetHosts(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.name.startsWith("tun") && !it.name.startsWith("rmnet") }
            .flatMap { it.interfaceAddresses }
            .filter { it.address is Inet4Address && it.address.isSiteLocalAddress }
            .flatMap { ia ->
                val prefix = ia.networkPrefixLength.toInt().coerceIn(22, 30) // at most 1024 addresses
                val me = ia.address.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
                val mask = (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
                val net = me and mask
                val count = 1L shl (32 - prefix)
                (1 until count - 1).map { net + it }.filter { it != me }.map { ip ->
                    "${(ip shr 24) and 0xFF}.${(ip shr 16) and 0xFF}.${(ip shr 8) and 0xFF}.${ip and 0xFF}"
                }
            }
            .distinct()
    }.getOrDefault(emptyList())

    private fun publish() = onChange(synchronized(found) { found.values.toList() })

    fun stop() {
        scope.cancel()
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        runCatching { multicast?.release() }
    }
}
