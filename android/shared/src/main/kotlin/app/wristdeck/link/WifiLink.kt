package app.wristdeck.link

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import app.wristdeck.core.Crypto.toHex
import app.wristdeck.core.Proto
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.net.SocketFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class FoundMac(val name: String, val id: String?, val address: InetSocketAddress)

/**
 * Gets the watch onto Wi-Fi directly and finds the Mac.
 *
 * Wear OS normally routes traffic through the phone over Bluetooth and keeps Wi-Fi off. That
 * path adds tens to hundreds of milliseconds and cannot reach the Mac on the LAN anyway, so we
 * explicitly request a Wi-Fi network and bind our sockets to it. While a control screen is open
 * we also hold a low-latency Wi-Fi lock, which stops Wi-Fi power-save from batching packets
 * (the main source of latency spikes on watches). Both are released when the app is not in use.
 */
class WifiLink(private val context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.getSystemService(WifiManager::class.java)
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile var network: Network? = null; private set
    private val _hasWifi = MutableStateFlow(false)
    val hasWifi: StateFlow<Boolean> = _hasWifi
    private val _found = MutableStateFlow<List<FoundMac>>(emptyList())
    val found: StateFlow<List<FoundMac>> = _found
    private val resolved = ConcurrentHashMap<String, FoundMac>()

    private var callback: ConnectivityManager.NetworkCallback? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var lowLatencyLock: WifiManager.WifiLock? = null

    val socketFactory: SocketFactory get() = network?.socketFactory ?: SocketFactory.getDefault()

    fun requestWifi() {
        if (callback != null) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) {
                network = n
                _hasWifi.value = true
                restartDiscovery()
            }
            override fun onLost(n: Network) {
                if (network == n) { network = null; _hasWifi.value = false }
            }
        }
        callback = cb
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) // a LAN without internet is fine
            .build()
        runCatching { cm.requestNetwork(req, cb) }.onFailure { Log.w(TAG, "requestNetwork", it) }
        startDiscovery()
    }

    fun releaseWifi() {
        stopDiscovery()
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        network = null
        _hasWifi.value = false
        setLowLatency(false)
    }

    fun setLowLatency(on: Boolean) {
        if (on) {
            if (lowLatencyLock == null) {
                lowLatencyLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "WristDeck:lowLatency").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } else {
            lowLatencyLock?.let { if (it.isHeld) it.release() }
            lowLatencyLock = null
        }
    }

    private fun restartDiscovery() { stopDiscovery(); startDiscovery() }

    private fun startDiscovery() {
        if (discovery != null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { Log.w(TAG, "discovery failed $errorCode"); discovery = null }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) = resolve(info)
            override fun onServiceLost(info: NsdServiceInfo) {
                resolved.remove(info.serviceName)
                _found.value = resolved.values.toList()
            }
        }
        discovery = l
        runCatching {
            val n = network
            if (n != null) nsd.discoverServices(Proto.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, n, executor, l)
            else nsd.discoverServices(Proto.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
        }.onFailure { Log.w(TAG, "discoverServices", it); discovery = null }
    }

    private fun stopDiscovery() {
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovery = null
    }

    @Suppress("DEPRECATION")
    private fun resolve(info: NsdServiceInfo) {
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "resolve failed $errorCode")
                if (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE) {
                    executor.execute { Thread.sleep(250); resolve(info) }
                }
            }
            override fun onServiceResolved(si: NsdServiceInfo) {
                val host = si.host ?: return
                val id = si.attributes["id"]?.let { String(it) }
                val name = si.attributes["name"]?.let { String(it) } ?: si.serviceName
                resolved[si.serviceName] = FoundMac(name, id, InetSocketAddress(host, si.port))
                _found.value = resolved.values.toList()
            }
        }
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 34) nsd.resolveService(info, executor, listener)
            else nsd.resolveService(info, listener)
        }.onFailure { Log.w(TAG, "resolveService", it) }
    }

    /** Fresh Bonjour address for this Mac first, then the address that last worked. */
    fun endpointsFor(macId: ByteArray, store: PairingStore): List<InetSocketAddress> {
        val id = macId.toHex()
        val out = ArrayList<InetSocketAddress>(2)
        resolved.values.firstOrNull { it.id == id }?.let { out += it.address }
        store.lastHost?.let { h -> InetSocketAddress(h, store.lastPort).let { if (it !in out) out += it } }
        return out
    }

    companion object { const val TAG = "WristDeckWifi" }
}
