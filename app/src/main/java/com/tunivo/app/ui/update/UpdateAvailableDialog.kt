package com.tunivo.app.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tunivo.app.ui.components.formatBytes
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.update.UpdateManifest
import com.tunivo.app.update.UpdatePhase

const val OPTIONAL_TITLE = "A New Version of TUNIVO is Here!"
const val OPTIONAL_DESCRIPTION = "Update to the latest version for a smoother music experience."

/** The optional-update offer. Dismissable; playback and rooms continue underneath it. */
@Composable
fun UpdateAvailableDialog(
    manifest: UpdateManifest,
    installedVersionName: String,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
) {
    val secondary = LocalExtras.current.secondaryText
    AlertDialog(
        modifier = Modifier.testTag("optional_update"),
        onDismissRequest = onLater,
        title = { Text(OPTIONAL_TITLE) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(OPTIONAL_DESCRIPTION, style = MaterialTheme.typography.bodyMedium)
                Text("Current version: $installedVersionName", style = MaterialTheme.typography.bodySmall, color = secondary)
                Text("New version: ${manifest.latestVersion}", style = MaterialTheme.typography.bodySmall, color = secondary)
                if (manifest.fileSize > 0) Text("Download size: ${formatBytes(manifest.fileSize)}", style = MaterialTheme.typography.bodySmall, color = secondary)
                manifest.releaseNotes.forEach { Text("\u2022  $it", style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = { TextButton(onClick = onUpdate, modifier = Modifier.testTag("optional_update_now")) { Text("Update Now") } },
        dismissButton = { TextButton(onClick = onLater, modifier = Modifier.testTag("optional_later")) { Text("Later") } },
    )
}

/** Shown while an optional update downloads, verifies or waits for the installer. Hiding it does not stop it. */
@Composable
fun UpdateProgressDialog(
    phase: UpdatePhase,
    onAllowInstalls: () -> Unit,
    onHide: () -> Unit,
) {
    AlertDialog(
        modifier = Modifier.testTag("update_progress_dialog"),
        onDismissRequest = onHide,
        title = { Text("Updating TUNIVO") },
        text = { UpdateProgressContent(phase) },
        confirmButton = {
            if (phase == UpdatePhase.AwaitingInstallPermission) TextButton(onClick = onAllowInstalls) { Text("Allow installs") }
        },
        dismissButton = { TextButton(onClick = onHide) { Text("Hide") } },
    )
}
