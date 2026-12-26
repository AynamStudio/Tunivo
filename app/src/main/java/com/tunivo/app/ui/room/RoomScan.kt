package com.tunivo.app.ui.room

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeoSize
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunivo.app.room.Invitation
import com.tunivo.app.room.QrDecoder
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.theme.LocalExtras
import kotlinx.coroutines.delay
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private fun hasCamera(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
private fun cameraGranted(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** What a scanned QR meant, so the scanner can say something useful about codes that are not rooms. */
internal fun classifyScan(text: String): ScanOutcome = when {
    Invitation.parseLink(text) != null -> ScanOutcome.Room
    text.startsWith("WIFI:", ignoreCase = true) -> ScanOutcome.WifiQr
    else -> ScanOutcome.Other
}

internal enum class ScanOutcome { Room, WifiQr, Other }

/** Scans a room QR with the phone's own camera (CameraX + ZXing). No Google Play services needed. */
@Composable
fun RoomScanScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val context = LocalContext.current
    var granted by remember { mutableStateOf(cameraGranted(context)) }
    var denied by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    var cameraProblem by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        denied = !ok
    }
    LaunchedEffect(Unit) { if (!granted && hasCamera(context)) permission.launch(Manifest.permission.CAMERA) }
    LaunchedEffect(hint) { if (hint != null) { delay(3_500); hint = null } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Scan room QR", onBack)
        when {
            !hasCamera(context) -> Problem(
                "This phone has no camera TUNIVO can use. Enter the 6-digit code from the host instead.",
                primary = "Enter the code" to onBack,
            )
            !granted -> Problem(
                if (denied) "Camera access is off. TUNIVO only uses it to read the room QR: nothing is recorded, saved or sent. Allow it in Settings, or enter the code instead."
                else "TUNIVO needs the camera to read the room QR. Nothing is recorded, saved or sent.",
                primary = if (denied) "Open app settings" to { openAppSettings(context) } else "Allow camera" to { permission.launch(Manifest.permission.CAMERA) },
                secondary = "Enter the code instead" to onBack,
            )
            cameraProblem != null -> Problem(
                cameraProblem.orEmpty(),
                primary = "Try again" to { cameraProblem = null; attempt++ },
                secondary = "Enter the code instead" to onBack,
            )
            else -> Box(Modifier.fillMaxSize().padding(bottom = contentPadding.calculateBottomPadding())) {
                CameraScanner(
                    key = attempt,
                    onText = { text ->
                        when (classifyScan(text)) {
                            ScanOutcome.Room -> {
                                actions.back()
                                container.room.joinFromLink(text)
                                true
                            }
                            ScanOutcome.WifiQr -> {
                                hint = "That is the Wi-Fi code. Join that network in Wi-Fi settings, then scan the room code."
                                false
                            }
                            ScanOutcome.Other -> {
                                hint = "That is not a TUNIVO room code."
                                false
                            }
                        }
                    },
                    onCameraError = { cameraProblem = it },
                )
                hint?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodyMedium, color = Color.White, textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp).fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(14.dp)).padding(14.dp),
                    )
                }
            }
        }
    }
}

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
private fun Problem(message: String, primary: Pair<String, () -> Unit>, secondary: Pair<String, () -> Unit>? = null) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Button(onClick = primary.second, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(primary.first) }
        secondary?.let {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = it.second, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(it.first) }
        }
    }
}

/**
 * Live preview plus frame analysis. [onText] is called on the main thread with each decoded code and
 * returns true when the code was accepted, which stops further scanning.
 */
@Composable
private fun CameraScanner(key: Int, onText: (String) -> Boolean, onCameraError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val accepted = remember { AtomicBoolean(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    val preview = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val latestOnText by rememberUpdatedState(onText)
    val latestOnError by rememberUpdatedState(onCameraError)

    DisposableEffect(lifecycleOwner, key) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        val main = ContextCompat.getMainExecutor(context)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val previewUse = Preview.Builder().build().also { it.surfaceProvider = preview.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                val decoder = QrDecoder()
                analysis.setAnalyzer(executor) { image ->
                    val text = if (accepted.get()) null else decodeFrame(decoder, image)
                    image.close()
                    if (text != null) {
                        main.execute { if (!accepted.get() && latestOnText(text)) accepted.set(true) }
                    }
                }
                p.unbindAll()
                val bound = p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, previewUse, analysis)
                camera = bound
                bound.cameraInfo.cameraState.observe(lifecycleOwner) { state ->
                    val error = state.error ?: return@observe
                    latestOnError(
                        when (error.code) {
                            CameraState.ERROR_CAMERA_DISABLED -> "The camera is switched off on this phone (a setting or a work or school policy). Enter the code instead."
                            CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> "Another app is using the camera. Close it and try again, or enter the code instead."
                            else -> "The camera could not be opened. Try again, or enter the code instead."
                        },
                    )
                }
            } catch (e: Exception) {
                latestOnError("The camera could not be opened. Close other apps using it, or enter the code instead.")
            }
        }, main)
        onDispose {
            camera?.cameraControl?.enableTorch(false)
            provider?.unbindAll()
            executor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
        Viewfinder()
        if (camera?.cameraInfo?.hasFlashUnit() == true) {
            IconButton(
                onClick = { torchOn = !torchOn; camera?.cameraControl?.enableTorch(torchOn) },
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
            ) {
                Icon(if (torchOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff, contentDescription = if (torchOn) "Turn flashlight off" else "Turn flashlight on", tint = Color.White)
            }
        }
        Text(
            "Point the camera at the QR code on the host's phone.",
            style = MaterialTheme.typography.bodyMedium, color = Color.White, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp, start = 24.dp, end = 24.dp),
        )
    }
}

private fun decodeFrame(decoder: QrDecoder, image: ImageProxy): String? {
    val plane = image.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    return runCatching { decoder.decode(bytes, image.width, image.height, plane.rowStride) }.getOrNull()
}

@Composable
private fun Viewfinder() {
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val side = size.minDimension * 0.68f
        val topLeft = Offset((size.width - side) / 2, (size.height - side) / 2)
        drawRect(Color.Black.copy(alpha = 0.45f))
        drawRoundRect(Color.Transparent, topLeft, GeoSize(side, side), CornerRadius(28.dp.toPx()), blendMode = BlendMode.Clear)
        drawRoundRect(Color.White, topLeft, GeoSize(side, side), CornerRadius(28.dp.toPx()), style = Stroke(3.dp.toPx()))
    }
}
