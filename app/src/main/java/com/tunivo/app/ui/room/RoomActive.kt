package com.tunivo.app.ui.room

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunivo.app.room.HotspotState
import com.tunivo.app.room.MemberUi
import com.tunivo.app.room.RoomPhase
import com.tunivo.app.room.RoomRole
import com.tunivo.app.room.RoomUiState
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.components.formatDuration
import com.tunivo.app.ui.theme.LocalExtras
import kotlinx.coroutines.delay

/** Single entry for the Room Session area: shows whichever screen the current room state calls for. */
@Composable
fun RoomHubScreen(onBack: (() -> Unit)? = null, contentPadding: PaddingValues = PaddingValues()) {
    val room = LocalContainer.current.room
    val state by room.state.collectAsState()
    var invite by rememberSaveable { mutableStateOf(false) }
    var seenFriend by rememberSaveable { mutableStateOf(false) }
    val friends = (state.members.size - 1).coerceAtLeast(0)
    LaunchedEffect(friends) { if (friends > 0) seenFriend = true }

    when {
        state.phase == RoomPhase.ENDED -> RoomEnded(state, onDone = { room.acknowledgeEnded(); onBack?.invoke() })
        !state.active -> RoomDashboard(onBack, contentPadding)
        state.role == RoomRole.HOST && (invite || !seenFriend) ->
            RoomCreated(state, contentPadding, onBack, onOpenPlayer = { invite = false; seenFriend = true })
        else -> ActiveRoom(state, contentPadding, onBack, onInvite = { invite = true })
    }
}

@Composable
private fun RoomEnded(state: RoomUiState, onDone: () -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Room closed", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))
        Text(state.endedReason ?: "The room has ended.", style = MaterialTheme.typography.bodyLarge, color = LocalExtras.current.secondaryText, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text("Songs received from the host were deleted from this phone. Your own music is untouched.", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onDone, shape = RoundedCornerShape(14.dp)) { Text("Done") }
    }
}

private fun groupCode(code: String) = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code

/** Screen D: room created with the real invitation. */
@Composable
private fun RoomCreated(state: RoomUiState, contentPadding: PaddingValues, onBack: (() -> Unit)?, onOpenPlayer: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val inv = state.invitation
    var confirmClose by remember { mutableStateOf(false) }
    val net by container.localNetwork.network.collectAsState()
    val friends = (state.members.size - 1).coerceAtLeast(0)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Room created", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(state.roomName, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text("Hosted by ${state.hostName}", style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText)
            SurfaceCard {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Room", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(state.roomName, style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText)
                    }
                    HorizontalDivider(color = LocalExtras.current.outline.copy(alpha = 0.35f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Max members", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            "${state.members.size} / ${state.maxMembers}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            state.notice?.let { Banner(it, isError = false, onDismiss = container.room::dismissNotice) }
            state.error?.let { Banner(it, isError = true, onDismiss = container.room::dismissError) }

            if (state.viaHotspot) {
                val hotspotState by container.hotspot.state.collectAsState()
                SurfaceCard {
                    val active = hotspotState as? HotspotState.Active
                    if (active != null) HotspotCredentials(active)
                    else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Step 1: friends join your hotspot", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "They connect to your phone's hotspot in Wi-Fi settings first. Keep your hotspot on until the room ends.",
                            style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText,
                        )
                    }
                }
            }
            state.qr?.let { qr ->
                Box(Modifier.clip(RoundedCornerShape(24.dp)).background(QrBackground).padding(16.dp)) {
                    Image(qr.asImageBitmap(), contentDescription = "Room invitation QR code", modifier = Modifier.size(220.dp))
                }
            }
            Text(if (state.viaHotspot) "Step 2: friends open Tunivo, tap Join Room and scan this." else "Friends open Tunivo, tap Join Room and scan this.", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, textAlign = TextAlign.Center)

            if (inv != null) {
                SurfaceCard {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Room code", style = MaterialTheme.typography.labelLarge, color = LocalExtras.current.secondaryText)
                        Text(groupCode(inv.code), fontSize = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp, color = MaterialTheme.colorScheme.primary)
                        Text(
                            if (state.codeLocked) "Code entry is locked after too many wrong tries. Make a new code to unlock it."
                            else "Friends who use the code must wait for your approval.",
                            style = MaterialTheme.typography.bodySmall, color = if (state.codeLocked) MaterialTheme.colorScheme.error else LocalExtras.current.secondaryText, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            val pad = PaddingValues(horizontal = 6.dp)
                            OutlinedButton(onClick = { copy(context, inv.code) }, shape = RoundedCornerShape(12.dp), contentPadding = pad, modifier = Modifier.weight(1f)) { Text("Copy", maxLines = 1) }
                            OutlinedButton(onClick = { share(context, state) }, shape = RoundedCornerShape(12.dp), contentPadding = pad, modifier = Modifier.weight(1f)) { Text("Share", maxLines = 1) }
                            OutlinedButton(onClick = container.room::newInvitation, shape = RoundedCornerShape(12.dp), contentPadding = pad, modifier = Modifier.weight(1.3f)) { Text("New code", maxLines = 1) }
                        }
                    }
                }
                Text(
                    (if (state.viaHotspot) "Hotspot" else "Network: ${describeNetwork(net)}") + " · ${inv.address}:${inv.port}",
                    style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText,
                )
            }

            PendingApprovals(state)

            if (friends == 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Waiting for friends to join…", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Text("$friends ${if (friends == 1) "friend has" else "friends have"} joined.", style = MaterialTheme.typography.bodyMedium)
            }
            Button(onClick = onOpenPlayer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Open player") }
            TextButton(onClick = { confirmClose = true }) { Text("Close room", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmClose) CloseDialog(host = true, onDismiss = { confirmClose = false }, onConfirm = { confirmClose = false; container.room.leave() })
}

@Composable
private fun PendingApprovals(state: RoomUiState) {
    val room = LocalContainer.current.room
    state.pending.forEach { p ->
        SurfaceCard {
            Text("${p.deviceName} wants to join", style = MaterialTheme.typography.titleSmall)
            Text("They entered your room code. Only allow people you know.", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { room.approve(p.requestId) }, shape = RoundedCornerShape(12.dp)) { Text("Allow") }
                OutlinedButton(onClick = { room.deny(p.requestId) }, shape = RoundedCornerShape(12.dp)) { Text("Decline") }
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("TUNIVO room code", text))
    Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
}

private fun share(context: Context, state: RoomUiState) {
    val inv = state.invitation ?: return
    val link = state.inviteLink ?: return
    val text = "Join my Tunivo room \"${state.roomName}\". Be on the same Wi-Fi, open Tunivo > Room Session > Join Room.\nCode: ${inv.code}\n$link"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share room invitation"))
}

@Composable
private fun CloseDialog(host: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (host) "Close this room?" else "Leave this room?") },
        text = { Text(if (host) "Everyone will be disconnected and music stops on their phones." else "Music stops on this phone. You can join again with the code or QR while the room is open.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text(if (host) "Close room" else "Leave", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Stay") } },
    )
}

private fun connectionLabel(rttMs: Long, synced: Boolean): String = when {
    !synced -> "Measuring"
    rttMs < 25 -> "Excellent"
    rttMs < 60 -> "Good"
    rttMs < 150 -> "Fair"
    else -> "Poor"
}

/** Screen F: the active room, with host and receiver roles kept visibly apart. */
@Composable
private fun ActiveRoom(state: RoomUiState, contentPadding: PaddingValues, onBack: (() -> Unit)?, onInvite: () -> Unit) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val room = container.room
    val isHost = state.role == RoomRole.HOST
    var confirmLeave by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(state.track?.id) {
        while (true) {
            position = container.player.positionMs()
            delay(300)
        }
    }
    val track = state.track
    val duration = track?.durationMs ?: 0L

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar(state.roomName, onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(if (isHost) "You are the host" else "Listening with ${state.hostName}", good = state.phase == RoomPhase.OPEN)
                if (state.phase == RoomPhase.RECONNECTING) StatusPill("Reconnecting…", good = false)
            }
            state.notice?.let { Banner(it, isError = false, onDismiss = room::dismissNotice, modifier = Modifier.fillMaxWidth()) }
            state.error?.let { Banner(it, isError = true, onDismiss = room::dismissError, modifier = Modifier.fillMaxWidth()) }
            if (isHost) PendingApprovals(state)

            Box(
                Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                val art = track?.artwork
                if (art != null) Image(art.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(72.dp), tint = LocalExtras.current.secondaryText)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(track?.title ?: if (isHost) "No song yet" else "Waiting for the host to pick a song", style = MaterialTheme.typography.titleLarge, maxLines = 2, textAlign = TextAlign.Center)
                track?.let { Text(listOfNotNull(it.artist, it.album).joinToString(" · ").ifBlank { "Unknown artist" }, style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText, maxLines = 1) }
                if (isHost && state.queueSize > 1) Text("Song ${state.queueIndex + 1} of ${state.queueSize}", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
            }

            if (state.preparing || state.transferPercent != null || state.transferError != null) TransferStatus(state, isHost)

            if (track != null && duration > 0) {
                Column(Modifier.fillMaxWidth()) {
                    if (isHost) {
                        Slider(
                            value = dragging ?: (position.toFloat() / duration).coerceIn(0f, 1f),
                            onValueChange = { dragging = it },
                            onValueChangeFinished = { dragging?.let { room.hostSeek((it * duration).toLong()) }; dragging = null },
                        )
                    } else {
                        LinearProgressIndicator(progress = { (position.toFloat() / duration).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Text(formatDuration(position), style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
                        Spacer(Modifier.weight(1f))
                        Text(formatDuration(duration), style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
                    }
                }
            }

            if (isHost) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = room::hostPrevious, enabled = track != null, modifier = Modifier.size(52.dp)) { Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(34.dp)) }
                    FilledIconButton(onClick = room::hostTogglePlay, enabled = track != null, modifier = Modifier.size(68.dp), shape = CircleShape) {
                        Icon(if (state.hostPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (state.hostPlaying) "Pause" else "Play", modifier = Modifier.size(38.dp))
                    }
                    IconButton(onClick = room::hostNext, enabled = track != null && state.queueSize > 1, modifier = Modifier.size(52.dp)) { Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(34.dp)) }
                }
            } else {
                Text(
                    if (state.hostPlaying) "Playing from the host" else "Paused by the host",
                    style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText,
                )
                Text("Only the host can play, pause, seek or skip.", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
                if (state.sync.pausedLocally) {
                    Button(onClick = room::resumeFollowingHost, shape = RoundedCornerShape(14.dp)) { Text("Resume following the host") }
                }
            }

            SyncCard(state, isHost)
            ParticipantsCard(state, isHost)

            if (isHost) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { actions.navigate(Route.RoomPickSongs(true)) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) { Text("Add songs") }
                    OutlinedButton(onClick = onInvite, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) { Text("Invite") }
                }
            }
            OutlinedButton(
                onClick = { confirmLeave = true },
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
            ) { Text(if (isHost) "Close room" else "Leave room", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmLeave) CloseDialog(host = isHost, onDismiss = { confirmLeave = false }, onConfirm = { confirmLeave = false; room.leave() })
}

@Composable
private fun TransferStatus(state: RoomUiState, isHost: Boolean) {
    val room = LocalContainer.current.room
    SurfaceCard {
        when {
            state.transferError != null -> {
                Text(state.transferError, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                if (!isHost) TextButton(onClick = room::retryTransfer) { Text("Try again") }
            }
            state.preparing && state.transferPercent == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(if (isHost) "Preparing the song for sharing…" else "Getting the song from the host…", style = MaterialTheme.typography.bodyMedium)
            }
            else -> {
                val pct = state.transferPercent ?: 0
                Text("Receiving the song from the host: $pct%", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun SyncCard(state: RoomUiState, isHost: Boolean) {
    val s = state.sync
    SurfaceCard {
        Text("Sync", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        if (isHost) {
            val others = (state.members.size - 1).coerceAtLeast(0)
            Text("$others ${if (others == 1) "friend" else "friends"} connected · ${state.readyCount} ready with the song", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Each friend's phone reports its own drift below once they are playing. Tunivo only shows a phone as in sync when that measurement says so.",
                style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(top = 4.dp),
            )
        } else {
            val (text, good) = when {
                state.phase == RoomPhase.RECONNECTING -> "Connection lost. Reconnecting…" to false
                s.buffering -> "Buffering" to false
                !s.clockSynced -> "Measuring the connection to the host…" to null
                !state.hostPlaying -> "Waiting for the host to play" to null
                s.verified -> "In sync · measured ${s.driftMs?.let { "${if (it > 0) "+" else ""}$it ms" } ?: ""} from the host" to true
                s.driftMs != null -> "Catching up · ${s.driftMs} ms off" to false
                else -> "Not verified yet" to null
            }
            StatusPill(text, good)
            Spacer(Modifier.height(8.dp))
            Text(
                "Connection: ${connectionLabel(s.rttMs, s.clockSynced)}" + if (s.clockSynced) " · ${s.rttMs} ms round trip" else "",
                style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText,
            )
            Text(
                "Drift is estimated from this phone's player position. Bluetooth headphones add a delay Tunivo cannot see. Use Settings > Audio delay compensation if this phone sounds early or late.",
                style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun ParticipantsCard(state: RoomUiState, isHost: Boolean) {
    val room = LocalContainer.current.room
    SurfaceCard {
        Text("In this room · ${state.members.size} of ${state.maxMembers}", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        state.members.forEach { m: MemberUi ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Text(m.name.firstOrNull()?.uppercase() ?: "?", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.name + if (m.isHost) " · Host" else "", style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    Text(
                        m.status + (m.driftMs?.let { " · ${if (it > 0) "+" else ""}$it ms" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, maxLines = 1,
                    )
                }
                if (isHost && !m.isHost) TextButton(onClick = { room.kick(m.memberId) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
