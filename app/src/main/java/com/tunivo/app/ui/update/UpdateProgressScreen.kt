package com.tunivo.app.ui.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tunivo.app.ui.components.formatBytes
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.update.UpdatePhase

/** Progress and verification status shared by the optional dialog and the mandatory screen. Shows nothing when idle. */
@Composable
fun UpdateProgressContent(phase: UpdatePhase, modifier: Modifier = Modifier) {
    val secondary = LocalExtras.current.secondaryText
    Column(modifier.fillMaxWidth().testTag("update_progress"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (phase) {
            UpdatePhase.Idle -> Unit
            is UpdatePhase.Downloading -> {
                Text("Downloading the update", style = MaterialTheme.typography.labelLarge)
                if (phase.total > 0) {
                    LinearProgressIndicator(progress = { (phase.bytes.toFloat() / phase.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("${formatBytes(phase.bytes)} of ${formatBytes(phase.total)}", style = MaterialTheme.typography.bodySmall, color = secondary)
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(formatBytes(phase.bytes), style = MaterialTheme.typography.bodySmall, color = secondary)
                }
            }
            UpdatePhase.Verifying -> {
                Text("Verifying the update", style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("Checking the checksum, the package and the signing certificate before anything is installed.", style = MaterialTheme.typography.bodySmall, color = secondary)
            }
            UpdatePhase.AwaitingInstallPermission -> {
                Text("Permission needed", style = MaterialTheme.typography.labelLarge)
                Text("The update is downloaded and verified. Android needs your permission to let TUNIVO hand it to the installer.", style = MaterialTheme.typography.bodySmall, color = secondary)
            }
            UpdatePhase.AwaitingInstaller -> {
                Text("Waiting for the installer", style = MaterialTheme.typography.labelLarge)
                Text("Confirm the installation in the Android screen. TUNIVO will be ready to open again once it finishes.", style = MaterialTheme.typography.bodySmall, color = secondary)
            }
            is UpdatePhase.Failed -> {
                Text(phase.error.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 2.dp).testTag("update_error"))
            }
        }
    }
}
