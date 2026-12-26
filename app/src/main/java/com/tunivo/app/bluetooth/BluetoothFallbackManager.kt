package com.tunivo.app.bluetooth

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * Keeps single-device Bluetooth status current. The mode only changes what the output UI shows;
 * it never gates playback. If Bluetooth turns off mid-song, Android reroutes audio to the
 * speaker and the player keeps going. Group listening is Wi-Fi Room Session, not Bluetooth.
 */
class BluetoothFallbackManager(private val context: Context) {
    private val platform: BluetoothPlatform = AndroidBluetoothPlatform(context)
    private val detector = BluetoothCapabilityDetector(platform)
    val devices = BluetoothDeviceManager(context, platform)

    private val refreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun assess(): BluetoothCapabilityReport = detector.assess()

    /** Call after a permission result so collectors re-evaluate immediately. */
    fun refresh() {
        refreshRequests.tryEmit(Unit)
    }

    /**
     * Emits a fresh report on adapter on/off, on audio device connect/disconnect and on [refresh].
     * Listeners are registered only while this flow is being collected.
     */
    fun observe(): Flow<BluetoothCapabilityReport> = callbackFlow {
        trySend(assess())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                trySend(assess())
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val deviceJob = launch {
            devices.observeOutputs().collect { trySend(assess()) }
        }
        val refreshJob = launch {
            refreshRequests.collect { trySend(assess()) }
        }
        awaitClose {
            context.unregisterReceiver(receiver)
            deviceJob.cancel()
            refreshJob.cancel()
        }
    }.conflate().distinctUntilChanged().flowOn(Dispatchers.Default)
}
