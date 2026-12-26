package com.tunivo.app.room

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class NearbyRoom(val serviceName: String, val roomName: String, val hostName: String, val address: String, val port: Int)

/**
 * Advertises an open room and finds rooms nearby using Android's network service discovery
 * (mDNS). Only non-secret facts are published: a room can be seen but not entered without
 * the invitation code or QR code.
 */
class NetworkDiscoveryManager(context: Context) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    private val _rooms = MutableStateFlow<List<NearbyRoom>>(emptyList())
    val rooms: StateFlow<List<NearbyRoom>> = _rooms.asStateFlow()

    fun advertise(roomId: String, roomName: String, hostName: String, port: Int) {
        stopAdvertising()
        val info = NsdServiceInfo().apply {
            serviceName = "TUNIVO-${roomId.take(6)}"
            serviceType = SERVICE_TYPE
            this.port = port
            setAttribute("room", roomName.take(40))
            setAttribute("host", hostName.take(40))
            setAttribute("v", Wire.VERSION.toString())
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) { registration = null }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        registration = listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stopAdvertising() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        registration = null
    }

    fun startDiscovery() {
        if (discovery != null) return
        _rooms.value = emptyList()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { discovery = null }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onServiceFound(service: NsdServiceInfo) {
                synchronized(resolveQueue) { resolveQueue.addLast(service) }
                resolveNext()
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                _rooms.update { list -> list.filterNot { it.serviceName == service.serviceName } }
            }
        }
        discovery = listener
        runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    fun stopDiscovery() {
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovery = null
        synchronized(resolveQueue) { resolveQueue.clear() }
        _rooms.value = emptyList()
    }

    // Older Android versions allow one resolve at a time, so they are queued.
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val next = synchronized(resolveQueue) {
            if (resolving || resolveQueue.isEmpty()) return
            resolving = true
            resolveQueue.removeFirst()
        }
        runCatching {
            nsd.resolveService(
                next,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = done()
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = (info.host as? java.net.Inet4Address)?.hostAddress
                        val room = info.attributes["room"]?.toString(Charsets.UTF_8)
                        if (host != null && room != null && info.port in 1..65535) {
                            val entry = NearbyRoom(
                                serviceName = info.serviceName,
                                roomName = room,
                                hostName = info.attributes["host"]?.toString(Charsets.UTF_8).orEmpty(),
                                address = host,
                                port = info.port,
                            )
                            _rooms.update { list -> list.filterNot { it.serviceName == entry.serviceName } + entry }
                        }
                        done()
                    }
                },
            )
        }.onFailure { done() }
    }

    private fun done() {
        synchronized(resolveQueue) { resolving = false }
        resolveNext()
    }

    companion object {
        const val SERVICE_TYPE = "_tunivo._tcp."
    }
}
