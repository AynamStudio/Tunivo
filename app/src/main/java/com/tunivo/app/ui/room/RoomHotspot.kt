package com.tunivo.app.ui.room

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunivo.app.room.HotspotSettings
import com.tunivo.app.room.HotspotState
import com.tunivo.app.room.QrCode
import com.tunivo.app.room.wifiQrPayload
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.theme.LocalExtras
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Network name, password and a Wi-Fi QR for a hotspot TUNIVO created, so friends can join it first. */
@Composable
fun HotspotCredentials(active: HotspotState.Active, modifier: Modifier = Modifier) {
    val qr = remember(active) { QrCode.render(wifiQrPayload(active.ssid, active.passphrase), 512) }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Step 1: friends join this Wi-Fi", style = MaterialTheme.typography.titleSmall)
        Box(Modifier.clip(RoundedCornerShape(16.dp)).background(QrBackground).padding(10.dp)) {
            Image(qr.asImageBitmap(), contentDescription = "Wi-Fi QR code for the TUNIVO hotspot", modifier = Modifier.size(150.dp))
        }
        SelectionContainer {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(active.ssid, style = MaterialTheme.typography.titleMedium)
                if (!active.passphrase.isNullOrEmpty()) Text("Password: ${active.passphrase}", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(
            "Scan this with the phone's camera or Google Lens, or pick the network in Wi-Fi settings. It has no internet.",
            style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText,
        )
    }
}

/** Create Room: use this phone's own hotspot, with a TUNIVO-made local-only hotspot as the alternative. */
@Composable
fun HotspotPanel() {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val net by container.localNetwork.network.collectAsState()
    val hs by container.hotspot.state.collectAsState()
    val hotspot = container.hotspot

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Coming back from Android's hotspot page: the interface can take a few seconds to appear.
                scope.launch { repeat(4) { container.localNetwork.refresh(); delay(1_500) } }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        if (hotspot.hasPermission()) hotspot.start() else hotspot.permissionDenied()
    }

    SurfaceCard {
        val address = net.hotspotAddress
        if (address != null) {
            StatusPill("Hotspot is on · $address", good = true)
            Spacer(Modifier.height(8.dp))
            val active = hs as? HotspotState.Active
            if (active != null) {
                HotspotCredentials(active)
            } else {
                Text(
                    "Friends connect to your phone's hotspot, then join with the room QR code or code. No internet is needed.",
                    style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText,
                )
            }
        } else {
            StatusPill("Hotspot is off", good = false)
            Spacer(Modifier.height(8.dp))
            Text(
                "Turn on your phone's Personal Hotspot in Android settings, then come back. No internet or SIM data is needed for TUNIVO.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { HotspotSettings.open(context) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f)) { Text("Hotspot settings", maxLines = 1) }
                OutlinedButton(onClick = { container.localNetwork.refresh() }, shape = RoundedCornerShape(12.dp)) { Text("Check again") }
            }
            if (hotspot.isSupported) {
                Spacer(Modifier.height(14.dp))
                Text("Or let TUNIVO make a temporary hotspot", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Uses Android's local-only hotspot. It has no internet and ends when the room closes. On some phones it switches off this phone's own Wi-Fi connection while it runs." +
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) " Android asks for the Nearby devices permission."
                        else " Android 12 and older ask for the Location permission and need Location switched on for this; TUNIVO does not read or store your location.",
                    style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                when (val state = hs) {
                    HotspotState.Starting -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Waiting for Android to start the hotspot…", style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> {
                        if (state is HotspotState.Failed) {
                            Banner(state.message, isError = true, onDismiss = hotspot::dismissFailure)
                            Spacer(Modifier.height(8.dp))
                        }
                        OutlinedButton(
                            onClick = { if (hotspot.hasPermission()) hotspot.start() else permission.launch(hotspot.permissionsToRequest) },
                            shape = RoundedCornerShape(12.dp),
                        ) { Text("Create TUNIVO hotspot") }
                    }
                }
            }
        }
    }
}
