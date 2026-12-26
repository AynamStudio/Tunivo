package com.tunivo.app.bluetooth

/**
 * Decides what this phone can do with Bluetooth audio for single-device playback.
 * Multi-device broadcast is not a product feature; group listening uses Wi-Fi Room Session.
 */
class BluetoothCapabilityDetector(private val platform: BluetoothPlatform) {

    fun assess(): BluetoothCapabilityReport {
        val hardware = platform.hasBluetoothHardware()
        val le = hardware && platform.hasBluetoothLe()
        val permission = platform.hasConnectPermission()

        if (!hardware) return report(BluetoothStatus.BLUETOOTH_UNAVAILABLE, OperatingMode.LOCAL, hardware, le, false, permission)

        val enabled = try {
            platform.isEnabled()
        } catch (_: SecurityException) {
            null
        }
        if (enabled == null) {
            return report(BluetoothStatus.PLATFORM_API_UNAVAILABLE, OperatingMode.LOCAL, hardware, le, false, permission)
        }
        if (!enabled) return report(BluetoothStatus.BLUETOOTH_DISABLED, OperatingMode.LOCAL, hardware, le, false, permission)

        val leAudio = platform.leAudioSupport()
        val status = when {
            !permission -> BluetoothStatus.PERMISSION_REQUIRED
            leAudio == FeatureSupport.ERROR -> BluetoothStatus.PLATFORM_API_UNAVAILABLE
            leAudio == FeatureSupport.SUPPORTED -> BluetoothStatus.LE_AUDIO_AVAILABLE
            else -> BluetoothStatus.CLASSIC_BLUETOOTH_AVAILABLE
        }
        val outputs = try {
            platform.audioOutputs().filter { it.isBluetooth }
        } catch (_: SecurityException) {
            emptyList()
        }
        return BluetoothCapabilityReport(
            status = status,
            mode = OperatingMode.STANDARD_BLUETOOTH,
            sdkInt = platform.sdkInt,
            hasHardware = hardware,
            hasBluetoothLe = le,
            isEnabled = true,
            hasConnectPermission = permission,
            leAudio = leAudio,
            bluetoothOutputs = outputs,
        )
    }

    private fun unchecked(hardware: Boolean) = if (hardware) FeatureSupport.NOT_CHECKED else FeatureSupport.NOT_SUPPORTED

    private fun report(
        status: BluetoothStatus,
        mode: OperatingMode,
        hardware: Boolean,
        le: Boolean,
        enabled: Boolean,
        permission: Boolean,
    ) = BluetoothCapabilityReport(
        status = status,
        mode = mode,
        sdkInt = platform.sdkInt,
        hasHardware = hardware,
        hasBluetoothLe = le,
        isEnabled = enabled,
        hasConnectPermission = permission,
        leAudio = unchecked(hardware),
        bluetoothOutputs = emptyList(),
    )
}
