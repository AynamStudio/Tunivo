package com.tunivo.app.bluetooth

/**
 * Outcome of asking the platform about one Bluetooth feature.
 * Used only for single-device routing diagnostics; TUNIVO does not broadcast to multiple devices.
 */
enum class FeatureSupport {
    SUPPORTED,
    NOT_SUPPORTED,
    NOT_CONFIGURED,
    API_UNAVAILABLE,
    ERROR,
    NOT_CHECKED,
}

/** Primary status shown when listing connected outputs. Exactly one applies at a time. */
enum class BluetoothStatus {
    BLUETOOTH_UNAVAILABLE,
    BLUETOOTH_DISABLED,
    PERMISSION_REQUIRED,
    CLASSIC_BLUETOOTH_AVAILABLE,
    LE_AUDIO_AVAILABLE,
    PLATFORM_API_UNAVAILABLE,
}

enum class OperatingMode {
    /** Normal playback through the system's Bluetooth audio routing (one output at a time). */
    STANDARD_BLUETOOTH,

    /** Phone speaker or whatever output is currently selected. */
    LOCAL,
}

enum class OutputKind { SPEAKER, WIRED, USB, BLUETOOTH_CLASSIC, BLUETOOTH_LE_AUDIO, HEARING_AID, BLUETOOTH_CALL, OTHER }

data class AudioOutput(val id: Int, val name: String?, val kind: OutputKind) {
    val isBluetooth: Boolean
        get() = kind == OutputKind.BLUETOOTH_CLASSIC || kind == OutputKind.BLUETOOTH_LE_AUDIO ||
            kind == OutputKind.HEARING_AID
}

data class BluetoothCapabilityReport(
    val status: BluetoothStatus,
    val mode: OperatingMode,
    val sdkInt: Int,
    val hasHardware: Boolean,
    val hasBluetoothLe: Boolean,
    val isEnabled: Boolean,
    val hasConnectPermission: Boolean,
    val leAudio: FeatureSupport,
    /** Bluetooth audio outputs Android currently exposes (connected devices). */
    val bluetoothOutputs: List<AudioOutput>,
)
