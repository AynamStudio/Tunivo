package com.tunivo.app.ui.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.components.formatBytes
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.update.UpdateManifest

@Composable
fun ReleaseNotesScreen(manifest: UpdateManifest?, onBack: () -> Unit) {
    val secondary = LocalExtras.current.secondaryText
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Release notes", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp)) {
            if (manifest == null) {
                Text("No newer release is known. Use Check for updates in Settings.", color = secondary)
            } else {
                Text(manifest.releaseTitle, style = MaterialTheme.typography.titleLarge)
                Text("Version ${manifest.latestVersion} (build ${manifest.latestVersionCode})", style = MaterialTheme.typography.bodyMedium, color = secondary, modifier = Modifier.padding(top = 4.dp))
                if (manifest.fileSize > 0) Text("Download size ${formatBytes(manifest.fileSize)}", style = MaterialTheme.typography.bodyMedium, color = secondary)
                manifest.publishedAt?.let { Text("Published $it", style = MaterialTheme.typography.bodySmall, color = secondary) }
                if (manifest.releaseNotes.isEmpty()) {
                    Text("The publisher did not include release notes.", color = secondary, modifier = Modifier.padding(top = 16.dp))
                } else {
                    Column(Modifier.padding(top = 16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        manifest.releaseNotes.forEach { Text("\u2022  $it", style = MaterialTheme.typography.bodyLarge) }
                    }
                }
            }
        }
    }
}
