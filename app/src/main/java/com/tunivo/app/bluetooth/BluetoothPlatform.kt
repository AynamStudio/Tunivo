package com.tunivo.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.tunivo.app.permissions.Permissions

/**
 * Everything the capability detector needs from Android, behind an interface so the decision
 * logic can be unit-tested with fakes. Used for single-device output listing only — TUNIVO does
 * not start LE Audio broadcasts; group listening is Wi-Fi Room Session.
 */
interface BluetoothPlatform {
    val sdkInt: Int
    fun hasBluetoothHardware(): Boolean
    fun hasBluetoothLe(): Boolean
    fun hasConnectPermission(): Boolean

    /** Null when the platform exposes no adapter. May throw [SecurityException]. */
    fun isEnabled(): Boolean?
    fun leAudioSupport(): FeatureSupport
    fun audioOutputs(): List<AudioOutput>
}

class AndroidBluetoothPlatform(private val context: Context) : BluetoothPlatform {
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    override val sdkInt: Int = Build.VERSION.SDK_INT

    override fun hasBluetoothHardware(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) && adapter != null

    override fun hasBluetoothLe(): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    override fun hasConnectPermission(): Boolean = Permissions.hasBluetoothConnect(context)

    override fun isEnabled(): Boolean? = adapter?.isEnabled

    @SuppressLint("NewApi")
    override fun leAudioSupport(): FeatureSupport {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return FeatureSupport.API_UNAVAILABLE
        val a = adapter ?: return FeatureSupport.ERROR
        return try {
            when (a.isLeAudioSupported) {
                BluetoothStatusCodes.FEATURE_SUPPORTED -> FeatureSupport.SUPPORTED
                BluetoothStatusCodes.FEATURE_NOT_SUPPORTED -> FeatureSupport.NOT_SUPPORTED
                BluetoothStatusCodes.FEATURE_NOT_CONFIGURED -> FeatureSupport.NOT_CONFIGURED
                else -> FeatureSupport.ERROR
            }
        } catch (_: SecurityException) {
            FeatureSupport.ERROR
        } catch (_: RuntimeException) {
            FeatureSupport.ERROR
        }
    }

    override fun audioOutputs(): List<AudioOutput> =
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { device ->
            val kind = kindOf(device.type) ?: return@mapNotNull null
            val name = device.productName?.toString()?.takeIf { it.isNotBlank() }
            AudioOutput(device.id, name, kind)
        }

    private fun kindOf(type: Int): OutputKind? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputKind.SPEAKER
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG -> OutputKind.WIRED
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> OutputKind.USB
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> OutputKind.BLUETOOTH_CLASSIC
        AudioDeviceInfo.TYPE_HEARING_AID -> OutputKind.HEARING_AID
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> OutputKind.BLUETOOTH_CALL
        else -> when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (
                type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                ) -> OutputKind.BLUETOOTH_LE_AUDIO
            else -> null
        }
    }
}
