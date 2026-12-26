package com.tunivo.app.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tunivo.app.ui.components.TunivoLogo
import com.tunivo.app.ui.components.formatBytes
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.update.MandatoryLock
import com.tunivo.app.update.UpdateErrorKind
import com.tunivo.app.update.UpdatePhase

const val MANDATORY_TITLE = "Update Required"
const val MANDATORY_DESCRIPTION = "This version of TUNIVO is no longer supported. Please install the latest version to continue using TUNIVO."

/**
 * Full-screen blocker. It deliberately has no Later, Skip, Close or Continue Offline control: the only ways out are
 * installing the update or leaving the app. Everything the person can press is about the update or about help.
 */
@Composable
fun MandatoryUpdateScreen(
    lock: MandatoryLock,
    installedVersionName: String,
    installedVersionCode: Long,
    phase: UpdatePhase,
    onUpdate: () -> Unit,
    onAllowInstalls: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    val manifest = lock.manifest
    val secondary = LocalExtras.current.secondaryText
    Surface(Modifier.fillMaxSize().testTag("mandatory_update"), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TunivoLogo(height = 40.dp)
            Spacer(Modifier.height(8.dp))
            Text(MANDATORY_TITLE, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(MANDATORY_DESCRIPTION, style = MaterialTheme.typography.bodyLarge)

            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Installed version: $installedVersionName (build $installedVersionCode)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("installed_version"))
                Text("Required version: ${manifest.latestVersion} (build ${manifest.latestVersionCode})", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("required_version"))
                if (manifest.fileSize > 0) Text("Download size: ${formatBytes(manifest.fileSize)}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("apk_size"))
            }

            if (manifest.releaseNotes.isNotEmpty()) {
                Text("What is new", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
                manifest.releaseNotes.forEach { Text("\u2022  $it", style = MaterialTheme.typography.bodyMedium, color = secondary) }
            }

            UpdateProgressContent(phase, Modifier.padding(top = 4.dp))

            val offline = (phase as? UpdatePhase.Failed)?.error?.kind == UpdateErrorKind.OFFLINE
            if (phase == UpdatePhase.Idle || offline) {
                Text(
                    "Downloading the update needs an internet connection. TUNIVO cannot be used offline until it is installed.",
                    style = MaterialTheme.typography.bodySmall, color = secondary, modifier = Modifier.testTag("needs_internet"),
                )
            }

            when (phase) {
                UpdatePhase.Idle -> UpdateButton("Update Now", "update_now", onUpdate)
                is UpdatePhase.Failed -> UpdateButton("Retry", "retry", onUpdate)
                UpdatePhase.AwaitingInstallPermission -> UpdateButton("Allow installs", "allow_installs", onAllowInstalls)
                is UpdatePhase.Downloading, UpdatePhase.Verifying, UpdatePhase.AwaitingInstaller -> Unit
            }

            Spacer(Modifier.height(6.dp))
            Text("Need help?", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = onOpenSupport, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("support_link")) { Text("tunivo.aynam.in") }
            OutlinedButton(onClick = onOpenPrivacy, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("privacy_link")) { Text("Privacy Policy") }
        }
    }
}

@Composable
private fun UpdateButton(label: String, tag: String, onClick: () -> Unit) {
    Button(onClick = onClick, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(52.dp).testTag(tag)) { Text(label) }
}
