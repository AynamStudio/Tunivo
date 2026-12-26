package com.tunivo.app.ui.room

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import com.tunivo.app.library.SearchFilter
import com.tunivo.app.models.SongRow
import com.tunivo.app.models.SongSource
import com.tunivo.app.room.NearbyRoom
import com.tunivo.app.room.RoomLimits
import com.tunivo.app.room.RoomSessionManager
import com.tunivo.app.room.RoomPhase
import com.tunivo.app.room.RoomRole
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.components.SquareArtwork
import com.tunivo.app.ui.components.formatDuration
import com.tunivo.app.ui.components.songSubtitle
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.TunivoColor
import com.tunivo.app.ui.theme.TunivoShapes
import kotlinx.coroutines.launch

/** Room Session entry on the Home screen. Shows live room status when one is open. */
@Composable
fun RoomSessionCard() {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val state by container.room.state.collectAsState()
    SurfaceCard(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Rounded.Sensors)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Room Session", style = MaterialTheme.typography.titleMedium)
                Text("Listen together with your friends.", style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (state.active) {
            val others = (state.members.size - 1).coerceAtLeast(0)
            val line = when (state.role) {
                RoomRole.HOST -> "Hosting \"${state.roomName}\" · " + if (others == 0) "waiting for friends" else "$others connected"
                else -> when (state.phase) {
                    RoomPhase.RECONNECTING -> "Reconnecting to \"${state.roomName}\"…"
                    RoomPhase.OPEN -> "In \"${state.roomName}\" · hosted by ${state.hostName}"
                    else -> "Joining…"
                }
            }
            StatusPill(line, good = state.phase == RoomPhase.OPEN)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { actions.navigate(Route.RoomHub) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Text("Open room") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { actions.navigate(Route.RoomCreate) },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f),
                ) { Text("Create room") }
                OutlinedButton(
                    onClick = { actions.navigate(Route.RoomJoin) },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f),
                ) { Text("Join room") }
            }
        }
    }
}

/** Screen B: the Room Session dashboard — matches the UI reference Create/Join cards. */
@Composable
fun RoomDashboard(onBack: (() -> Unit)?, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val net by container.localNetwork.network.collectAsState()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Room", onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "Listen together in real-time on the same Wi-Fi.",
                style = MaterialTheme.typography.bodyLarge,
                color = LocalExtras.current.secondaryText,
            )
            NetworkStatusRow()
            com.tunivo.app.ui.components.GradientCard(
                brush = com.tunivo.app.ui.theme.TunivoGradients.CreateRoom,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(com.tunivo.app.ui.theme.TunivoDimens.roomCardHeight)
                    .clickable { actions.navigate(Route.RoomCreate) },
                contentPadding = 20.dp,
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Create a Room", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Start a listening session and invite friends.",
                            color = Color.White.copy(alpha = 0.88f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            com.tunivo.app.ui.components.GradientCard(
                brush = com.tunivo.app.ui.theme.TunivoGradients.JoinRoom,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(com.tunivo.app.ui.theme.TunivoDimens.roomCardHeight)
                    .clickable { actions.navigate(Route.RoomJoin) },
                contentPadding = 20.dp,
            ) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Join a Room", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Enter a code or scan QR to join a session.",
                            color = Color.White.copy(alpha = 0.88f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (!net.usable) Banner("Connect to Wi-Fi or start your hotspot before creating or joining a room.", isError = false)
        }
    }
}

/** Screen C: create a room. */
@Composable
fun RoomCreateScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val net by container.localNetwork.network.collectAsState()
    val hostName by container.prefs.roomDisplayName.collectAsState()
    val songs by container.room.draftSongs.collectAsState()
    var name by rememberSaveable { mutableStateOf("") }
    var members by rememberSaveable { mutableIntStateOf(RoomLimits.DEFAULT_MEMBERS) }
    var relaxed by rememberSaveable { mutableStateOf(false) }
    var visible by rememberSaveable { mutableStateOf(true) }
    val viaHotspot by container.room.draftViaHotspot.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val roomName = name.ifBlank { "$hostName's room" }

    DisposableEffect(Unit) {
        container.localNetwork.startWatching()
        onDispose { container.localNetwork.stopWatching() }
    }
    val leave = {
        // A hotspot made for a room that was never opened should not keep running.
        if (!container.room.state.value.active) container.hotspot.stop()
        container.room.draftViaHotspot.value = false
        onBack()
    }
    BackHandler(onBack = leave)
    val ready = if (viaHotspot) net.hotspotAddress != null else net.usable

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Create Room", leave)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            NetworkStatusRow()
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(30) }, singleLine = true,
                label = { Text("Room name") }, placeholder = { Text(roomName) }, modifier = Modifier.fillMaxWidth(),
            )
            MaxMembersPicker(
                members = members,
                onChange = { members = RoomLimits.clamp(it) },
            )
            Column {
                Text("Connection", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !viaHotspot, onClick = { container.room.draftViaHotspot.value = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Same Wi-Fi") }
                    SegmentedButton(selected = viaHotspot, onClick = { container.room.draftViaHotspot.value = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("My hotspot") }
                }
                Text(
                    if (viaHotspot) "No router needed: friends join this phone's own hotspot."
                    else "Everyone is on the same Wi-Fi network.",
                    style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(top = 6.dp),
                )
                if (viaHotspot) {
                    Spacer(Modifier.height(10.dp))
                    HotspotPanel()
                }
            }
            Column {
                Text("Songs", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Chosen songs are sent to friends one at a time, when they play. Files over 250 MB can't be shared.",
                    style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText,
                )
                Spacer(Modifier.height(8.dp))
                songs.forEach { s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SquareArtwork(s.id, 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, maxLines = 1, style = MaterialTheme.typography.titleSmall)
                            Text(songSubtitle(s), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
                        }
                        IconButton(onClick = { container.room.draftSongs.value = songs - s }) { Icon(Icons.Rounded.Close, contentDescription = "Remove ${s.title}") }
                    }
                }
                OutlinedButton(onClick = { actions.navigate(Route.RoomPickSongs(false)) }, shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Rounded.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (songs.isEmpty()) "Choose songs" else "Add more songs")
                }
            }
            Column {
                Text("Sync mode", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !relaxed, onClick = { relaxed = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Tight") }
                    SegmentedButton(selected = relaxed, onClick = { relaxed = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Relaxed") }
                }
                Text(
                    if (relaxed) "Fewer corrections: phones may differ by up to about 60 ms before Tunivo nudges them. Gentler on weak Wi-Fi."
                    else "Phones are nudged back whenever they drift more than about 25 ms apart. Real results depend on each phone's audio output.",
                    style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show room to nearby phones", style = MaterialTheme.typography.titleSmall)
                    Text("Lets friends on this network see the room name when they tap Join. They still need the code or QR.", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
                }
                Switch(checked = visible, onCheckedChange = { visible = it })
            }
            error?.let { Banner(it, isError = true, onDismiss = { error = null }) }
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        val failure = container.room.createRoom(roomName.trim(), members, songs.map { it.id }, visible, relaxed, viaHotspot)
                        busy = false
                        if (failure == null) {
                            container.room.draftSongs.value = emptyList()
                            container.room.draftViaHotspot.value = false
                            actions.back()
                        } else {
                            error = failure
                        }
                    }
                },
                enabled = !busy && songs.isNotEmpty() && ready,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(10.dp))
                    Text("Preparing the first song…")
                } else {
                    Text("Create room")
                }
            }
            if (!ready) Text(if (viaHotspot) "Turn on a hotspot to create a room." else "Connect to Wi-Fi or start your hotspot to create a room.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Screen E: join by QR code or by code. */
@Composable
fun RoomJoinScreen(onBack: () -> Unit, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val state by container.room.state.collectAsState()
    val nearby by container.discovery.rooms.collectAsState()
    var code by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<NearbyRoom?>(null) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var hostAddress by rememberSaveable { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        container.localNetwork.startWatching()
        container.discovery.startDiscovery()
        onDispose {
            container.discovery.stopDiscovery()
            container.localNetwork.stopWatching()
        }
    }
    LaunchedEffect(state.phase, state.role) {
        if (state.role == RoomRole.RECEIVER && state.phase == RoomPhase.OPEN) actions.back()
    }

    fun scan() {
        container.room.dismissError()
        localError = null
        actions.navigate(Route.RoomScan)
    }

    fun connectWithCode() {
        localError = null
        val room = selected
        if (manual) {
            val parts = hostAddress.trim().split(":")
            val port = parts.getOrNull(1)?.toIntOrNull()
            if (parts.size != 2 || port == null || port !in 1..65535) {
                localError = "Enter the host's address as 192.168.1.20:45123."
                return
            }
            container.room.joinWithCode(parts[0], port, code)
        } else if (room != null) {
            container.room.joinWithCode(room.address, room.port, code, room.roomName, room.hostName)
        } else {
            // Joined a host's hotspot: the host phone is the network's gateway and uses a fixed port.
            val gateway = container.localNetwork.gatewayAddress()
            if (gateway == null) localError = "Pick the room you want to join from the list, or connect to the host's hotspot first."
            else container.room.joinWithCode(gateway, RoomSessionManager.HOTSPOT_PORT, code)
        }
    }

    val joining = state.role == RoomRole.RECEIVER && (state.phase == RoomPhase.CONNECTING || state.phase == RoomPhase.WAITING_APPROVAL)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar("Join Room", if (joining) null else onBack)
        if (joining) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CircularProgressIndicator()
                Spacer(Modifier.height(20.dp))
                Text(
                    if (state.phase == RoomPhase.WAITING_APPROVAL) "Waiting for the host to let you in…" else "Connecting to the host…",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (state.roomName.isNotBlank()) Text(state.roomName, style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText)
                Spacer(Modifier.height(20.dp))
                TextButton(onClick = { container.room.leave() }) { Text("Cancel") }
            }
            return@Column
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            NetworkStatusRow()
            (state.error ?: localError)?.let { msg ->
                Banner(msg, isError = true, onDismiss = { container.room.dismissError(); localError = null })
            }
            Button(onClick = ::scan, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text("Scan QR code")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f))
                Text("  or enter the code  ", style = MaterialTheme.typography.labelMedium, color = LocalExtras.current.secondaryText)
                HorizontalDivider(Modifier.weight(1f))
            }
            OutlinedTextField(
                value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) }, singleLine = true,
                label = { Text("6-digit room code") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(),
            )
            if (!manual) {
                Text("Rooms on this network", style = MaterialTheme.typography.titleSmall)
                if (nearby.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Looking for rooms nearby…", style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText)
                    }
                    Text("If the host hid their room, scan their QR code or enter their address below.", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
                    Text(
                        "Joined the host's hotspot? Rooms may not appear on a hotspot. Just enter the code and tap Connect.",
                        style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText,
                    )
                }
                nearby.forEach { room ->
                    val isSelected = selected?.serviceName == room.serviceName
                    SurfaceCard(Modifier.clickable { selected = room }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(room.roomName, style = MaterialTheme.typography.titleSmall)
                                Text("Hosted by ${room.hostName}", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
                            }
                            if (isSelected) Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = hostAddress, onValueChange = { hostAddress = it.trim() }, singleLine = true,
                    label = { Text("Host address, for example 192.168.1.20:45123") }, modifier = Modifier.fillMaxWidth(),
                )
            }
            TextButton(onClick = { manual = !manual; localError = null }) {
                Text(if (manual) "Pick from nearby rooms instead" else "Enter the host's address manually")
            }
            Button(
                onClick = ::connectWithCode,
                enabled = code.length == 6,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Connect") }
            Text("Joining with a code needs the host to approve you. A QR code joins right away.", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
        }
    }
}

/** Song picker used by Create Room and by a host adding songs to a running room. */
@Composable
fun SongPickerScreen(forActiveRoom: Boolean, onBack: () -> Unit, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val chosen = remember { mutableStateMapOf<Long, SongRow>() }
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember { container.library.pagedSongs(SongSource.All) }.collectAsLazyPagingItems()
    val found by produceState(emptyList<SongRow>(), query) {
        value = if (query.isBlank()) emptyList() else container.library.search(query, SearchFilter.SONGS).songs
    }
    val context = LocalContext.current

    fun toggle(song: SongRow) {
        if (chosen.remove(song.id) == null) chosen[song.id] = song
    }

    @Composable
    fun PickRow(song: SongRow) {
        Row(
            Modifier.fillMaxWidth().clickable { toggle(song) }.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = chosen.containsKey(song.id), onCheckedChange = { toggle(song) })
            SquareArtwork(song.id, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, maxLines = 1, style = MaterialTheme.typography.titleSmall)
                Text(songSubtitle(song), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
            }
            Text(formatDuration(song.durationMs), style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar(if (forActiveRoom) "Add songs to the room" else "Choose songs", onBack)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, placeholder = { Text("Search your songs") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp)) {
            if (query.isBlank()) {
                items(all.itemCount) { index -> all[index]?.let { PickRow(it) } }
            } else {
                items(found, key = { it.id }) { PickRow(it) }
            }
        }
        Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp).padding(bottom = contentPadding.calculateBottomPadding())) {
            Button(
                onClick = {
                    val picked = chosen.values.toList()
                    if (forActiveRoom) {
                        container.room.hostAddSongs(picked.map { it.id })
                        Toast.makeText(context, "Added ${picked.size} to the room queue", Toast.LENGTH_SHORT).show()
                    } else {
                        val existing = container.room.draftSongs.value
                        container.room.draftSongs.value = existing + picked.filter { p -> existing.none { it.id == p.id } }
                    }
                    onBack()
                },
                enabled = chosen.isNotEmpty(),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp),
            ) { Text(if (chosen.isEmpty()) "Select songs" else "Add ${chosen.size} ${if (chosen.size == 1) "song" else "songs"}") }
        }
    }
}

/** Max phones in the room (host included). Supports more than 5 / more than 10, up to [RoomLimits.MAX_MEMBERS]. */
@Composable
private fun MaxMembersPicker(members: Int, onChange: (Int) -> Unit) {
    val presets = listOf(2, 4, 6, 8, 10, 12, 16, RoomLimits.MAX_MEMBERS)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Max members", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Including yours · up to ${RoomLimits.MAX_MEMBERS} phones",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalExtras.current.secondaryText,
                )
            }
            Text(
                "$members",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
        }
        Slider(
            value = members.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = RoomLimits.MIN_MEMBERS.toFloat()..RoomLimits.MAX_MEMBERS.toFloat(),
            steps = RoomLimits.MAX_MEMBERS - RoomLimits.MIN_MEMBERS - 1,
            colors = SliderDefaults.colors(
                thumbColor = TunivoColor.White,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            ),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { n ->
                FilterChip(
                    selected = members == n,
                    onClick = { onChange(n) },
                    label = { Text("$n") },
                    shape = TunivoShapes.pill,
                )
            }
        }
    }
}
