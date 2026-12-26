package com.tunivo.app.ui.settings

import androidx.core.net.toUri
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Slider
import com.tunivo.app.ui.components.TextInputDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tunivo.app.BuildConfig
import com.tunivo.app.performance.StorageReport
import com.tunivo.app.permissions.Permissions
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.MainViewModel
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.components.formatBytes
import com.tunivo.app.ui.components.pluralSongs
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.TunivoColor
import kotlinx.coroutines.launch

@Composable
internal fun GroupTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 6.dp))
}

@Composable
internal fun SettingRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconTint: androidx.compose.ui.graphics.Color = TunivoColor.Primary,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconTint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        } else if (onClick != null) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = LocalExtras.current.secondaryText)
        }
    }
}

fun folderLabel(uri: String): String {
    val id = runCatching { DocumentsContract.getTreeDocumentId(uri.toUri()) }.getOrNull() ?: return uri
    return Uri.decode(id).substringAfter(':', id).ifEmpty { "Internal storage" }
}

@Composable
fun SettingsScreen(vm: MainViewModel, hasMediaPermission: Boolean, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val prefs = container.prefs
    val noisy by prefs.pauseWhenNoisy.collectAsState()
    val folders by prefs.folders.collectAsState()
    val count by vm.songCount.collectAsState()
    val deep by vm.deepScan.collectAsState()
    val notEnriched by vm.notEnriched.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding() + 16.dp),
    ) {
        Text(
            "Settings",
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp),
        )

        SettingRow(
            "Appearance",
            "Themes, colors, effects",
            icon = Icons.Rounded.Palette,
            iconTint = TunivoColor.PrimaryBright,
            onClick = { actions.navigate(Route.Themes) },
        )

        GroupTitle("PLAYBACK")
        SettingRow(
            "Audio",
            "Pause when headphones disconnect, sound quality",
            icon = Icons.Rounded.VolumeUp,
            iconTint = TunivoColor.Cyan,
        )
        SettingRow("Pause when headphones disconnect", "Stops playback when wired or Bluetooth headphones disconnect.") {
            Switch(checked = noisy, onCheckedChange = prefs::setPauseWhenNoisy)
        }
        SettingRow("Sound quality", "Decoded and sent to the system as-is. Volume follows Android media volume.")

        GroupTitle("LYRICS")
        val appearance by container.appearance.settings.collectAsState(initial = com.tunivo.app.ui.theme.AppearanceSettings())
        val appearanceScope = rememberCoroutineScope()
        SettingRow(
            "Lyrics",
            "Offline lookup, synchronization, cache",
            icon = Icons.Rounded.Lyrics,
            iconTint = TunivoColor.Magenta,
        )
        SettingRow("Online lyrics lookup", "Ask lrclib.net when no local lyrics are found.") {
            Switch(checked = appearance.onlineLyricsEnabled, onCheckedChange = { on ->
                appearanceScope.launch { container.appearance.update { it.copy(onlineLyricsEnabled = on) } }
            })
        }
        SettingRow("Auto-scroll lyrics", "Keep the current line centered while a song plays.") {
            Switch(checked = appearance.lyricsAutoScroll, onCheckedChange = { on ->
                appearanceScope.launch { container.appearance.update { it.copy(lyricsAutoScroll = on) } }
            })
        }

        GroupTitle("ROOM SESSION")
        var renaming by remember { mutableStateOf(false) }
        val roomName by prefs.roomDisplayName.collectAsState()
        val offset by prefs.syncOffsetMs.collectAsState()
        SettingRow(
            "Room Session",
            "Connection and session settings",
            icon = Icons.Rounded.Groups,
            iconTint = TunivoColor.Primary,
        )
        SettingRow("Your name in rooms", roomName, onClick = { renaming = true })
        SettingRow(
            "Audio delay compensation",
            "If this phone sounds late next to others, raise this until it lines up. Currently ${if (offset > 0) "+" else ""}$offset ms.",
        )
        Slider(
            value = offset.toFloat(),
            onValueChange = { prefs.setSyncOffsetMs((it / 10).toInt() * 10) },
            valueRange = -500f..500f,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (renaming) {
            TextInputDialog("Your name in rooms", roomName, "Save", onDismiss = { renaming = false }, onConfirm = { prefs.setRoomDisplayName(it); renaming = false })
        }

        GroupTitle("LIBRARY")
        SettingRow(
            "Library",
            "Scan, folders, artwork",
            icon = Icons.Rounded.LibraryMusic,
            iconTint = TunivoColor.Success,
        )
        SettingRow(
            "Music access",
            if (hasMediaPermission) "Allowed. ${pluralSongs(count ?: 0)} indexed." else "Not allowed. Only chosen folders can be read.",
            trailing = if (hasMediaPermission) null else ({
                Button(onClick = actions.requestMediaAccess, shape = RoundedCornerShape(12.dp)) { Text("Allow") }
            }),
            onClick = if (hasMediaPermission) ({ context.startActivity(Permissions.appSettingsIntent(context)) }) else null,
        )
        SettingRow("Rescan library", "Re-checks every file. Normally Tunivo only reads what changed.", onClick = { vm.scan(force = true) })
        SettingRow(
            "Read tags from files",
            when {
                deep != null -> "Reading ${deep?.done} of ${deep?.total}…"
                notEnriched > 0 -> "$notEnriched songs have genre, bitrate or sample rate not read yet."
                else -> "All songs are up to date."
            },
            onClick = if (deep == null && notEnriched > 0) ({ vm.startDeepScan() }) else null,
        )
        deep?.let { LinearProgressIndicator(progress = { if (it.total == 0) 0f else it.done.toFloat() / it.total }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) }
        SettingRow("Music folders", "Add folders MediaStore does not index.", icon = Icons.Rounded.Folder, onClick = actions.pickFolder)
        folders.forEach { uri ->
            SettingRow(folderLabel(uri), trailing = {
                IconButton(onClick = { vm.removeFolder(uri) }) { Icon(Icons.Rounded.Close, contentDescription = "Remove folder") }
            })
        }

        GroupTitle("GENERAL")
        SettingRow(
            "Storage",
            "App size, database, artwork cache",
            icon = Icons.Rounded.Storage,
            iconTint = TunivoColor.TextSecondary,
            onClick = { actions.navigate(Route.Storage) },
        )
        com.tunivo.app.ui.update.UpdateSettingsSection()
        SettingRow("Diagnostics", "Timings measured on this phone", onClick = { actions.navigate(Route.Diagnostics) })
        SettingRow(
            "About Tunivo",
            "Version ${BuildConfig.VERSION_NAME}",
            icon = Icons.Rounded.Info,
            iconTint = TunivoColor.Cyan,
            onClick = { actions.navigate(Route.About) },
        )
    }
}

@Composable
fun StorageScreen(onBack: () -> Unit, onMessage: (String) -> Unit, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<StorageReport?>(null) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(refresh) { report = container.cache.report() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Storage and cache", onBack)
        val r = report
        if (r == null) {
            Text("Measuring…", modifier = Modifier.padding(24.dp), color = LocalExtras.current.secondaryText)
            return@Column
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
            SettingRow("App size", formatBytes(r.appBytes))
            SettingRow("Library database", formatBytes(r.databaseBytes))
            SettingRow("Artwork cache", "${formatBytes(r.artworkCacheBytes)} of 12 MB limit")
            SettingRow("Total cache", formatBytes(r.totalCacheBytes))
            SettingRow("Indexed songs", r.indexedSongs.toString())
            Text(
                "Tunivo never copies your music. The database stores only the song list and your playlists, favorites and edits. Clearing the cache keeps all of that.",
                style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            OutlinedButton(
                onClick = { scope.launch { container.cache.clearCaches(); refresh++; onMessage("Cache cleared") } },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
            ) { Text("Clear cache") }
        }
    }
}

@Composable
fun DiagnosticsScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val perf = LocalContainer.current.perf
    val snap by perf.snapshot.collectAsState()
    var pss by remember { mutableStateOf(perf.currentPssKb()) }
    var heap by remember { mutableStateOf(perf.javaHeapUsedKb()) }
    LaunchedEffect(Unit) { pss = perf.currentPssKb(); heap = perf.javaHeapUsedKb() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Diagnostics", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
            fun ms(v: Long?) = v?.let { "$it ms" } ?: "Not measured yet"
            SettingRow("Cold start to first frame", ms(snap.coldStartMs))
            SettingRow("Last search", ms(snap.lastSearchMs))
            SettingRow("Last playback start", ms(snap.lastPlaybackStartMs))
            val s = snap.lastScan
            SettingRow(
                "Last library scan",
                if (s == null) "No scan has run in this session" else
                    "${s.durationMs} ms · ${s.songsSeen} files seen · ${s.added} added · ${s.updated} updated · ${s.removed} removed" +
                        if (s.skippedByFastPath) " · nothing changed, skipped" else "",
            )
            SettingRow("Memory (PSS)", "${pss / 1024} MB")
            SettingRow("Java heap in use", "${heap / 1024} MB")
            Text(
                "These are real timings taken on this phone during this session. Nothing is sent anywhere.",
                style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}
