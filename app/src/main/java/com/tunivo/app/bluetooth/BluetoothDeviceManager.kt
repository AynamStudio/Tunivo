package com.tunivo.app.bluetooth

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Lists the audio outputs Android currently exposes. Updates arrive through a platform callback
 * that is only registered while the UI is collecting, so there is no scanning and no polling.
 */
class BluetoothDeviceManager(context: Context, private val platform: BluetoothPlatform) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun outputs(): List<AudioOutput> = try {
        platform.audioOutputs().filter { it.kind != OutputKind.BLUETOOTH_CALL }
    } catch (_: SecurityException) {
        emptyList()
    }

    /** Emits the output list now and whenever a device connects or disconnects. */
    fun observeOutputs(): Flow<List<AudioOutput>> = callbackFlow {
        trySend(outputs())
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                trySend(outputs())
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                trySend(outputs())
            }
        }
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        awaitClose { audioManager.unregisterAudioDeviceCallback(callback) }
    }

    /** The output Android would use for music right now; only answerable on Android 13+. */
    fun activeOutputId(): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        return audioManager.getAudioDevicesForAttributes(attrs).firstOrNull()?.id
    }
}
