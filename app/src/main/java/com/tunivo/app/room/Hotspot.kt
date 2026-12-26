package com.tunivo.app.room

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Pure IPv4 and interface-name helpers, kept free of Android types so they can be unit tested. */
object Ipv4 {
    /** True when [remote] is inside the subnet of [local]/[prefixLength]. Both are 4-byte addresses. */
    fun sameSubnet(local: ByteArray, prefixLength: Int, remote: ByteArray): Boolean {
        if (local.size != 4 || remote.size != 4 || prefixLength !in 1..32) return false
        var bits = prefixLength
        for (i in 0 until 4) {
            val mask = if (bits >= 8) 0xFF else if (bits <= 0) 0 else (0xFF shl (8 - bits)) and 0xFF
            if ((local[i].toInt() and mask) != (remote[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }
}

object Interfaces {
    /**
     * Whether an interface that holds a private address is a phone's own hotspot. Vendors name the
     * access-point interface differently (ap0, swlan0, softap0, wlan1), and some phones run the
     * hotspot on wlan0 when they are not joined to any Wi-Fi network.
     */
    fun looksLikeHotspot(name: String, address: String, wifiClientAddress: String?): Boolean {
        if (address == wifiClientAddress) return false
        return name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") || name == "wlan1" ||
            (wifiClientAddress == null && name.startsWith("wlan"))
    }
}

/** The text a Wi-Fi QR code carries; Android's camera and Google Lens offer to join the network from it. */
fun wifiQrPayload(ssid: String, passphrase: String?): String {
    fun esc(v: String) = v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
    return if (passphrase.isNullOrEmpty()) "WIFI:T:nopass;S:${esc(ssid)};;" else "WIFI:T:WPA;S:${esc(ssid)};P:${esc(passphrase)};;"
}

sealed interface HotspotState {
    data object Off : HotspotState
    data object Starting : HotspotState
    data class Active(val ssid: String, val passphrase: String?) : HotspotState
    data class Failed(val message: String) : HotspotState
}

/**
 * Starts a temporary, local-only Wi-Fi hotspot through the public `WifiManager.startLocalOnlyHotspot`
 * API. It has no internet and lives only as long as TUNIVO holds it. It is reported as active only
 * after Android confirms it and an address for this phone is visible on it.
 */
class HotspotManager(private val context: Context, private val network: LocalNetworkManager) {
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null
    private var verifyJob: Job? = null

    private val _state = MutableStateFlow<HotspotState>(HotspotState.Off)
    val state: StateFlow<HotspotState> = _state.asStateFlow()

    val isSupported: Boolean get() = wifi != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    /** The runtime permission Android requires before it will start a local-only hotspot. */
    val requiredPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION

    /** What to ask for: Android 12 wants precise and approximate location requested together. */
    val permissionsToRequest: Array<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(context, requiredPermission) == PackageManager.PERMISSION_GRANTED

    /** Before Android 13 the system refuses to start the hotspot while the Location setting is off. */
    fun locationSettingBlocks(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return false
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return false
        return !LocationManagerCompat.isLocationEnabled(lm)
    }

    @SuppressLint("MissingPermission")
    fun start() {
        val manager = wifi
        if (!isSupported || manager == null) {
            _state.value = HotspotState.Failed("This phone cannot create a hotspot from an app.")
            return
        }
        if (_state.value is HotspotState.Starting || _state.value is HotspotState.Active) return
        if (!hasPermission()) {
            _state.value = HotspotState.Failed("TUNIVO needs permission to create a hotspot.")
            return
        }
        if (locationSettingBlocks()) {
            _state.value = HotspotState.Failed("Turn on Location in Android settings. Android 12 and older will not start a hotspot while it is off.")
            return
        }
        _state.value = HotspotState.Starting
        try {
            manager.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                    reservation = res
                    confirm(res)
                }

                override fun onStopped() {
                    verifyJob?.cancel()
                    reservation = null
                    val was = _state.value
                    _state.value = if (was is HotspotState.Active) HotspotState.Failed("Android stopped the hotspot.") else HotspotState.Off
                    network.refresh()
                }

                override fun onFailed(reason: Int) {
                    reservation = null
                    _state.value = HotspotState.Failed(describeFailure(reason))
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: SecurityException) {
            _state.value = HotspotState.Failed("Android did not allow TUNIVO to create a hotspot. Check the permission and try again.")
        } catch (e: IllegalStateException) {
            _state.value = HotspotState.Failed("Android could not start the hotspot right now: ${e.message ?: "unknown error"}")
        }
    }

    @Suppress("DEPRECATION")
    private fun confirm(res: WifiManager.LocalOnlyHotspotReservation) {
        val (ssid, pass) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val c = res.softApConfiguration
            c.ssid to c.passphrase
        } else {
            val c = res.wifiConfiguration
            c?.SSID?.trim('"') to c?.preSharedKey?.trim('"')
        }
        verifyJob?.cancel()
        verifyJob = scope.launch {
            // The interface can appear a moment after Android reports the hotspot as started.
            for (attempt in 1..12) {
                network.refresh()
                if (network.network.value.hotspotAddress != null && !ssid.isNullOrEmpty()) {
                    _state.value = HotspotState.Active(ssid, pass)
                    return@launch
                }
                delay(500)
            }
            res.close()
            reservation = null
            _state.value = HotspotState.Failed("Android started the hotspot but this phone has no address on it, so a room cannot be opened. Use your phone's own hotspot in Settings instead.")
        }
    }

    fun stop() {
        verifyJob?.cancel()
        val res = reservation
        reservation = null
        _state.value = HotspotState.Off
        runCatching { res?.close() }
        network.refresh()
    }

    fun permissionDenied() {
        _state.value = HotspotState.Failed("Without that permission Android will not let TUNIVO create a hotspot. You can still turn on your phone's own hotspot in Settings.")
    }

    fun dismissFailure() {
        if (_state.value is HotspotState.Failed) _state.value = HotspotState.Off
    }

    private fun describeFailure(reason: Int): String = when (reason) {
        WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL -> "This phone has no free Wi-Fi channel for a hotspot right now."
        WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE -> "Android cannot start a TUNIVO hotspot while Wi-Fi or tethering is in its current mode. Turn on your phone's own hotspot in Settings instead."
        WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED -> "Hotspots are not allowed on this phone (for example by a work or school policy)."
        else -> "Android could not start a hotspot (error $reason). Turn on your phone's own hotspot in Settings instead."
    }
}

object HotspotSettings {
    /** Opens Android's hotspot page where the phone allows it, otherwise the wireless settings list. */
    fun open(context: Context) {
        val attempts = listOf(
            Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in attempts) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
                // Not exported or missing on this phone: try the next, more general page.
            }
        }
    }
}
