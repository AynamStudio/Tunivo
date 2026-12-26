package com.tunivo.app

import android.content.Intent
import android.database.ContentObserver
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.WindowCompat
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.tunivo.app.update.GateState
import com.tunivo.app.update.PushMessage
import com.tunivo.app.permissions.Permissions
import com.tunivo.app.ui.AppCallbacks
import com.tunivo.app.ui.MainViewModel
import com.tunivo.app.ui.TunivoApp
import com.tunivo.app.ui.theme.AppearanceSettings
import com.tunivo.app.ui.theme.TunivoTheme
import com.tunivo.app.ui.theme.resolve
import com.tunivo.app.ui.update.UpdateGate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val container: AppContainer get() = (application as TunivoApplication).container
    private lateinit var vm: MainViewModel
    private var hasMedia by mutableStateOf(false)
    private val handler = Handler(Looper.getMainLooper())
    private val rescan = Runnable { if (!container.updateGate.isLocked) vm.scan() }
    private var coldStart = true
    /** Keeps the system splash until Compose hands off to the branded animated splash. */
    private var keepSystemSplash by mutableStateOf(true)

    private val mediaObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            // Several changes arrive in a burst (a download, a bulk delete); scan once after it settles.
            handler.removeCallbacks(rescan)
            handler.postDelayed(rescan, RESCAN_DEBOUNCE_MS)
        }
    }

    private val mediaPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMedia = granted
        if (granted) vm.scan(force = true)
    }

    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        container.bluetooth.refresh()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            vm.addFolder(uri.toString())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        splash.setKeepOnScreenCondition { keepSystemSplash }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        vm = ViewModelProvider(this, MainViewModel.Factory(container))[MainViewModel::class.java]
        hasMedia = Permissions.hasMediaAudio(this)

        val callbacks = AppCallbacks(
            requestMediaAccess = {
                if (hasMedia) vm.scan(force = true) else mediaPermission.launch(Permissions.mediaAudio)
            },
            pickFolder = { folderPicker.launch(null) },
            requestBluetoothPermission = { Permissions.bluetoothConnect?.let(bluetoothPermission::launch) },
        )
        setContent {
            val appearance by container.appearance.settings.collectAsState(initial = AppearanceSettings())
            LaunchedEffect(Unit) {
                keepSystemSplash = false
                withFrameNanos { }
                container.perf.onFirstFrame()
                reportFullyDrawn()
            }
            val dark = appearance.resolve().isDark
            DisposableEffect(dark) {
                val transparent = Color.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent),
                )
                WindowCompat.getInsetsController(window, window.decorView).run {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
                onDispose { }
            }
            TunivoTheme(appearance) {
                UpdateGate(container) { TunivoApp(container, vm, hasMedia, callbacks) }
            }
        }
        askForNotificationsOnFirstPlayback()
        handleInvite(intent)
        handleUpdateIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.updateGate.state.collect { if (it is GateState.Open) startNormalOperation() else stopNormalOperation() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInvite(intent)
        handleUpdateIntent(intent)
    }

    /** An update notification tapped while the app is running: ask the backend and show its answer. */
    private fun handleUpdateIntent(intent: Intent?) {
        if (intent?.action != PushMessage.OPEN_UPDATE_ACTION) return
        intent.action = null
        container.updateManager.onOpenUpdateRequested()
    }

    private fun handleInvite(intent: Intent?) {
        val data = intent?.data ?: return
        if (container.updateGate.isLocked) {
            // A deep link must not reach the room screens while a mandatory update is pending.
            intent.data = null
            return
        }
        if (intent.action == Intent.ACTION_VIEW && data.scheme == "tunivo" && data.host == "join") {
            container.room.pendingInvite.value = data.toString()
            intent.data = null
        }
    }

    /** The notification permission is requested once, at the moment playback first starts. */
    private fun askForNotificationsOnFirstPlayback() {
        val permission = Permissions.notifications ?: return
        if (container.prefs.notificationPermissionAsked || Permissions.has(this, permission)) return
        lifecycleScope.launch {
            container.player.state.first { it.isPlaying }
            container.prefs.notificationPermissionAsked = true
            notificationPermission.launch(permission)
        }
    }

    override fun onStart() {
        super.onStart()
        hasMedia = Permissions.hasMediaAudio(this)
        container.uiVisible = true
        container.updateManager.onForeground(cold = coldStart)
        coldStart = false
    }

    /** Library watching and the player connection run only while the app is usable (see [UpdateGate]). */
    private var running = false

    private fun startNormalOperation() {
        if (running) return
        running = true
        container.player.connect()
        if (hasMedia || container.prefs.folders.value.isNotEmpty()) {
            contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
            vm.scan()
        }
    }

    private fun stopNormalOperation() {
        if (!running) return
        running = false
        contentResolver.unregisterContentObserver(mediaObserver)
        handler.removeCallbacks(rescan)
        container.player.disconnect()
    }

    override fun onStop() {
        container.uiVisible = false
        stopNormalOperation()
        super.onStop()
    }

    private companion object {
        const val RESCAN_DEBOUNCE_MS = 1_500L
    }
}
