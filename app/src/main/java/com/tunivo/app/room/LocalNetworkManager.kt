package com.tunivo.app.room

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket

enum class NetKind { WIFI, HOTSPOT, NONE }

data class LocalNetwork(
    val kind: NetKind = NetKind.NONE,
    /** This phone's IPv4 address on the local network, null when there is none. */
    val address: String? = null,
    /**
     * This phone's address on its own hotspot (Android's Personal Hotspot or a local-only hotspot),
     * or null when no hotspot is running. Can be set at the same time as a Wi-Fi [address].
     */
    val hotspotAddress: String? = null,
) {
    val usable: Boolean get() = address != null
}

/**
 * Finds out whether this phone is on a local network and what its address there is. Only the two
 * situations that can carry a room are accepted: joined to a Wi-Fi network, or sharing its own
 * hotspot. Mobile data is never used, so a room cannot leak onto it.
 */
class LocalNetworkManager(context: Context) {
    private val app = context.applicationContext
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val wifi = app.getSystemService(WifiManager::class.java)
    private var wifiLock: WifiManager.WifiLock? = null
    private var registered = false
    private var watchers = 0

    private val _network = MutableStateFlow(LocalNetwork())
    val network: StateFlow<LocalNetwork> = _network.asStateFlow()

    /** Whether the hardware can do Wi-Fi Direct. Not used for rooms yet; shown as guidance only. */
    val wifiDirectSupported: Boolean = app.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) = refresh()
    }

    /** Starts watching; call [stopWatching] when no screen or room needs the answer. */
    @Synchronized
    fun startWatching() {
        watchers++
        if (registered) return
        registered = true
        refresh()
        runCatching {
            connectivity.registerNetworkCallback(NetworkRequest.Builder().build(), callback)
        }
    }

    @Synchronized
    fun stopWatching() {
        if (watchers > 0) watchers--
        if (watchers > 0 || !registered) return
        registered = false
        runCatching { connectivity.unregisterNetworkCallback(callback) }
    }

    fun refresh() {
        _network.value = detect()
    }

    private fun detect(): LocalNetwork {
        // LinkProperties is the supported way to read the Wi-Fi address; listing interfaces can be
        // restricted on newer Android versions, so it is only used for the hotspot case below.
        val wifiAddress = connectivity.allNetworks.firstNotNullOfOrNull { network ->
            val caps = connectivity.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
            if (!caps.isLan()) return@firstNotNullOfOrNull null
            connectivity.getLinkProperties(network)?.linkAddresses
                ?.map { it.address }?.filterIsInstance<Inet4Address>()?.firstOrNull { it.isSiteLocalAddress }?.hostAddress
        }
        val candidates = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }.getOrDefault(emptyList())
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .mapNotNull { nif ->
                val v4 = nif.inetAddresses.toList().filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }
                if (v4 == null) null else nif.name to v4.hostAddress
            }
        val hotspot = candidates.firstOrNull { (name, address) -> Interfaces.looksLikeHotspot(name, address, wifiAddress) }?.second
        return when {
            wifiAddress != null -> LocalNetwork(NetKind.WIFI, wifiAddress, hotspot)
            hotspot != null -> LocalNetwork(NetKind.HOTSPOT, hotspot, hotspot)
            else -> LocalNetwork()
        }
    }

    private fun NetworkCapabilities.isLan() = hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

    /**
     * The Wi-Fi or Ethernet network that [address] lives on. A connected phone has to send its
     * sockets through that network explicitly: when the Wi-Fi has no internet (a phone hotspot with
     * no data, a local-only hotspot) Android otherwise sends new connections over mobile data, and a
     * private address is unreachable from there.
     */
    private fun lanNetworkFor(address: String): Network? {
        val remote = runCatching { InetAddress.getByName(address) }.getOrNull() as? Inet4Address ?: return null
        return connectivity.allNetworks.firstOrNull { network ->
            val caps = connectivity.getNetworkCapabilities(network) ?: return@firstOrNull false
            caps.isLan() && connectivity.getLinkProperties(network)?.linkAddresses.orEmpty().any {
                val local = it.address as? Inet4Address
                local != null && Ipv4.sameSubnet(local.address, it.prefixLength, remote.address)
            }
        }
    }

    /** An unconnected socket that will leave through the local network [address] is on, when there is one. */
    fun socketTo(address: String): Socket {
        val network = lanNetworkFor(address) ?: return Socket()
        return runCatching { network.socketFactory.createSocket() }.getOrElse { Socket() }
    }

    /** The router (a phone hotspot's own address, when this phone joined one) of the current Wi-Fi network. */
    fun gatewayAddress(): String? = connectivity.allNetworks.firstNotNullOfOrNull { network ->
        val caps = connectivity.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
        if (!caps.isLan()) return@firstNotNullOfOrNull null
        connectivity.getLinkProperties(network)?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
    }

    /** Keeps the Wi-Fi radio out of power-save while a room is open. Released as soon as the room ends. */
    @SuppressLint("WakelockTimeout")
    fun holdWifi() {
        if (wifiLock?.isHeld == true) return
        val mode = WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        wifiLock = wifi?.createWifiLock(mode, "tunivo:room")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    fun releaseWifi() {
        wifiLock?.let { if (it.isHeld) runCatching { it.release() } }
        wifiLock = null
    }
}
