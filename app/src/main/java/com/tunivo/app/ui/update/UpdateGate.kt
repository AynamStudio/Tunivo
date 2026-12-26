package com.tunivo.app.ui.update

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.tunivo.app.AppContainer
import com.tunivo.app.about.DeveloperLinks
import com.tunivo.app.about.ExternalLinks
import com.tunivo.app.update.GateState
import com.tunivo.app.update.UpdatePhase

/**
 * The root of the UI. While the gate is locked, the normal app is not composed at all: there are no routes to
 * navigate, no tabs and no player to reach, whether the app was opened from the launcher, a notification, a deep
 * link or after the process was recreated. The lock state comes from persistent storage, not from this screen.
 */
@Composable
fun UpdateGate(container: AppContainer, content: @Composable () -> Unit) {
    val gate by container.updateGate.state.collectAsState()
    when (val state = gate) {
        is GateState.Locked -> MandatoryUpdateHost(container, state)
        GateState.Open -> {
            content()
            OptionalUpdateHost(container)
        }
    }
}

@Composable
private fun MandatoryUpdateHost(container: AppContainer, state: GateState.Locked) {
    val context = LocalContext.current
    val manager = container.updateManager
    val ui by manager.ui.collectAsState()
    BackHandler(enabled = true) { (context as? Activity)?.moveTaskToBack(true) }
    LaunchedEffect(state.lock.requiredVersionCode) { manager.optionalPromptShown(state.lock.manifest) }
    MandatoryUpdateScreen(
        lock = state.lock,
        installedVersionName = container.packageInspector.installedVersionName(),
        installedVersionCode = container.packageInspector.installedVersionCode(),
        phase = ui.phase,
        onUpdate = manager::startUpdate,
        onAllowInstalls = { runCatching { context.startActivity(manager.permissionIntent()) } },
        onOpenSupport = { ExternalLinks.open(context, DeveloperLinks.WEBSITE) },
        onOpenPrivacy = { ExternalLinks.open(context, DeveloperLinks.PRIVACY_POLICY_URL) },
    )
}

@Composable
private fun OptionalUpdateHost(container: AppContainer) {
    val context = LocalContext.current
    val manager = container.updateManager
    val ui by manager.ui.collectAsState()
    val prompt = ui.optionalPrompt ?: return
    var hidden by remember(prompt.latestVersionCode) { mutableStateOf(false) }
    val installedName = container.packageInspector.installedVersionName()
    when (val phase = ui.phase) {
        UpdatePhase.Idle -> {
            LaunchedEffect(prompt.latestVersionCode) { manager.optionalPromptShown(prompt) }
            UpdateAvailableDialog(prompt, installedName, onUpdate = manager::startUpdate, onLater = manager::dismissOptional)
        }
        is UpdatePhase.Failed -> UpdateErrorDialog(phase.error, onRetry = manager::startUpdate, onClose = manager::dismissOptional)
        else -> if (!hidden) {
            UpdateProgressDialog(
                phase,
                onAllowInstalls = { runCatching { context.startActivity(manager.permissionIntent()) } },
                onHide = { hidden = true },
            )
        }
    }
}
