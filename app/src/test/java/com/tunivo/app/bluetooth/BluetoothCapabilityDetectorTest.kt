package com.tunivo.app.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakePlatform(
    override val sdkInt: Int = 34,
    var hardware: Boolean = true,
    var le: Boolean = true,
    var permission: Boolean = true,
    var enabled: Boolean? = true,
    var leAudio: FeatureSupport = FeatureSupport.NOT_SUPPORTED,
    var outputs: List<AudioOutput> = emptyList(),
    var enabledThrows: Boolean = false,
    var outputsThrow: Boolean = false,
) : BluetoothPlatform {
    override fun hasBluetoothHardware() = hardware
    override fun hasBluetoothLe() = le
    override fun hasConnectPermission() = permission
    override fun isEnabled(): Boolean? = if (enabledThrows) throw SecurityException("no permission") else enabled
    override fun leAudioSupport() = leAudio
    override fun audioOutputs(): List<AudioOutput> = if (outputsThrow) throw SecurityException() else outputs
}

class BluetoothCapabilityDetectorTest {
    private fun assess(p: FakePlatform) = BluetoothCapabilityDetector(p).assess()

    @Test fun noBluetoothHardwareIsLocalOnly() {
        val r = assess(FakePlatform(hardware = false, le = true))
        assertEquals(BluetoothStatus.BLUETOOTH_UNAVAILABLE, r.status)
        assertEquals(OperatingMode.LOCAL, r.mode)
        assertEquals(FeatureSupport.NOT_SUPPORTED, r.leAudio)
        assertFalse(r.hasBluetoothLe)
    }

    @Test fun disabledBluetoothFallsBackToLocalWithoutClaimingFeatureAbsence() {
        val r = assess(FakePlatform(enabled = false, leAudio = FeatureSupport.SUPPORTED))
        assertEquals(BluetoothStatus.BLUETOOTH_DISABLED, r.status)
        assertEquals(OperatingMode.LOCAL, r.mode)
        assertEquals(FeatureSupport.NOT_CHECKED, r.leAudio)
    }

    @Test fun missingAdapterReportsPlatformUnavailable() {
        val r = assess(FakePlatform(enabled = null))
        assertEquals(BluetoothStatus.PLATFORM_API_UNAVAILABLE, r.status)
        assertEquals(OperatingMode.LOCAL, r.mode)
    }

    @Test fun securityExceptionWhileReadingStateDoesNotCrash() {
        val r = assess(FakePlatform(enabledThrows = true))
        assertEquals(BluetoothStatus.PLATFORM_API_UNAVAILABLE, r.status)
    }

    @Test fun classicBluetoothOnly() {
        val r = assess(FakePlatform(leAudio = FeatureSupport.NOT_SUPPORTED))
        assertEquals(BluetoothStatus.CLASSIC_BLUETOOTH_AVAILABLE, r.status)
        assertEquals(OperatingMode.STANDARD_BLUETOOTH, r.mode)
    }

    @Test fun leAudioAvailableForSingleDevicePlayback() {
        val r = assess(FakePlatform(leAudio = FeatureSupport.SUPPORTED))
        assertEquals(BluetoothStatus.LE_AUDIO_AVAILABLE, r.status)
        assertEquals(OperatingMode.STANDARD_BLUETOOTH, r.mode)
    }

    @Test fun missingConnectPermissionIsReported() {
        val r = assess(FakePlatform(permission = false, leAudio = FeatureSupport.SUPPORTED))
        assertEquals(BluetoothStatus.PERMISSION_REQUIRED, r.status)
        assertEquals(OperatingMode.STANDARD_BLUETOOTH, r.mode)
    }

    @Test fun androidBeforeThirteenCannotAskAboutLeAudio() {
        val r = assess(FakePlatform(sdkInt = 30, leAudio = FeatureSupport.API_UNAVAILABLE))
        assertEquals(BluetoothStatus.CLASSIC_BLUETOOTH_AVAILABLE, r.status)
        assertEquals(FeatureSupport.API_UNAVAILABLE, r.leAudio)
        assertEquals(30, r.sdkInt)
    }

    @Test fun failedLeAudioQueryIsAnApiProblemNotAFeatureClaim() {
        val r = assess(FakePlatform(leAudio = FeatureSupport.ERROR))
        assertEquals(BluetoothStatus.PLATFORM_API_UNAVAILABLE, r.status)
    }

    @Test fun onlyBluetoothOutputsAreReported() {
        val outs = listOf(
            AudioOutput(1, "Speaker", OutputKind.SPEAKER),
            AudioOutput(2, "Buds", OutputKind.BLUETOOTH_CLASSIC),
            AudioOutput(3, "Cable", OutputKind.WIRED),
        )
        val r = assess(FakePlatform(outputs = outs))
        assertEquals(listOf("Buds"), r.bluetoothOutputs.map { it.name })
    }

    @Test fun outputQueryFailureStillProducesAReport() {
        val r = assess(FakePlatform(outputsThrow = true))
        assertTrue(r.bluetoothOutputs.isEmpty())
    }
}
