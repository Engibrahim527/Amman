package app.amaan.family.parent

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import app.amaan.family.core.Proto
import java.net.Inet4Address
import java.util.ArrayDeque

data class FoundChild(val name: String, val host: String, val port: Int, val id: String?)

/** Finds children's phones on the same Wi-Fi (mDNS / DNS-SD), no setup needed. */
class Discovery(private val ctx: Context, private val onChange: (List<FoundChild>) -> Unit) {
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    private val found = LinkedHashMap<String, FoundChild>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null
    private var multicast: WifiManager.MulticastLock? = null

    fun start() {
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
            override fun onServiceLost(info: NsdServiceInfo) {
                synchronized(found) { found.remove(info.serviceName) }
                publish()
            }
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
                    val name = i.serviceName.removePrefix("Amaan-")
                    synchronized(found) { found[i.serviceName] = FoundChild(name, addr.hostAddress!!, i.port, id) }
                    publish()
                }
                done()
            }
        })
    }

    private fun done() {
        synchronized(queue) { resolving = false }
        next()
    }

    private fun publish() = onChange(synchronized(found) { found.values.toList() })

    fun stop() {
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        runCatching { multicast?.release() }
    }
}
