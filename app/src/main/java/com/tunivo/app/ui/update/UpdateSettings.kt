package com.tunivo.app.ui.update

import android.Manifest
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.settings.GroupTitle
import com.tunivo.app.ui.settings.SettingRow
import com.tunivo.app.update.CheckFailure
import com.tunivo.app.update.CheckTrigger
import com.tunivo.app.update.UpdateResult
import kotlinx.coroutines.launch

/** The Update section of Settings. A mandatory result flips the whole app to the blocking screen by itself. */
@Composable
fun UpdateSettingsSection() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val manager = container.updateManager
    val ui by manager.ui.collectAsState()
    val scope = rememberCoroutineScope()
    var notificationsOn by remember { mutableStateOf(manager.notificationsEnabled) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    GroupTitle("UPDATES")
    SettingRow("Current version", "${container.packageInspector.installedVersionName()} (build ${container.packageInspector.installedVersionCode()})")
    SettingRow("Release channel", container.updateConfig.channel)
    val last = ui.lastSuccessfulCheckAt
    SettingRow("Last update check", if (last == 0L) "Never" else DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString())
    SettingRow(
        "Check for updates",
        statusText(ui.lastResult),
        onClick = if (ui.checking) null else ({ scope.launch { manager.check(CheckTrigger.MANUAL) } }),
        trailing = if (ui.checking) ({ CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) }) else null,
    )
    ui.knownRelease?.let { release ->
        SettingRow("Version ${release.latestVersion} is available", "Tap to update", onClick = manager::showOptionalPrompt)
        SettingRow("Release notes", release.releaseTitle, onClick = { actions.navigate(Route.ReleaseNotes) })
    }
    SettingRow("Update notifications", "Tell me when a new version is available. A required update is always enforced, with or without notifications.") {
        Switch(checked = notificationsOn, onCheckedChange = { on ->
            notificationsOn = on
            manager.setNotificationsEnabled(on)
            if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        })
    }
}

private fun statusText(result: UpdateResult?): String = when (result) {
    null -> "Look for a newer version of TUNIVO."
    is UpdateResult.UpToDate -> "TUNIVO is up to date."
    is UpdateResult.OptionalAvailable -> "Version ${result.manifest.latestVersion} is available."
    is UpdateResult.MandatoryRequired -> "An update is required."
    is UpdateResult.Failed -> when (result.reason) {
        CheckFailure.OFFLINE, CheckFailure.TIMEOUT -> "Could not check. Connect to the internet and try again."
        CheckFailure.DISABLED -> "Update checks are turned off in this build."
        else -> "Could not check right now. Try again later."
    }
}
