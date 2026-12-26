package com.tunivo.app.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.media3.common.Player
import com.tunivo.app.bluetooth.AudioOutput
import com.tunivo.app.database.entities.SongEntity
import com.tunivo.app.library.ArtworkManager
import com.tunivo.app.models.SongRow
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.MainViewModel
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.components.ArtworkImage
import com.tunivo.app.ui.components.formatDuration
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.TunivoColor
import com.tunivo.app.ui.theme.TunivoDimens
import com.tunivo.app.ui.theme.TunivoShapes
import kotlinx.coroutines.delay

@Composable
fun NowPlayingScreen(vm: MainViewModel, onClose: () -> Unit) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val player = container.player
    val state by player.state.collectAsState()
    val song by remember(state.songId) {
        state.songId?.let { container.library.observeSong(it) } ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = null)
    var showQueue by remember { mutableStateOf(false) }
    var showOutputs by remember { mutableStateOf(false) }
    val extras = LocalExtras.current
    val backdrop = rememberPlayerBackdrop(state.songId)

    Box(Modifier.fillMaxSize()) {
        PlayerBackgroundLayer(backdrop)
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp),
        ) {
            val short = maxHeight < 700.dp
            val gapArtMeta = if (short) 10.dp else 16.dp
            val gapMetaSeek = if (short) 16.dp else 22.dp
            val gapSeekControls = if (short) 20.dp else 28.dp
            val gapControlsActions = if (short) 24.dp else 36.dp
            val playSize = if (short) 68.dp else 76.dp

            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Reference header: chevron · "Playing from Library" · more
                Row(
                    Modifier.fillMaxWidth().height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Close player",
                            tint = TunivoColor.TextPrimary,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Text(
                        "Playing from Library",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = TunivoColor.TextPrimary,
                        textAlign = TextAlign.Center,
                    )
                    IconButton(
                        onClick = { song?.toSongRow()?.let(actions.openSongMenu) },
                        enabled = song != null,
                    ) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = TunivoColor.TextPrimary)
                    }
                }

                Spacer(Modifier.height(if (short) 2.dp else 4.dp))

                Box(
                    Modifier
                        .weight(1f, fill = true)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    // Near edge-to-edge hero art within the content column.
                    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        val artSize = min(maxWidth, maxHeight)
                        ArtworkImage(
                            state.songId,
                            Modifier.size(artSize).aspectRatio(1f),
                            size = ArtworkManager.Size.LARGE,
                            corner = TunivoDimens.artworkCornerHero,
                        )
                    }
                }

                Spacer(Modifier.height(gapArtMeta))

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.title.orEmpty(),
                            style = MaterialTheme.typography.headlineSmall,
                            color = TunivoColor.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            state.artist ?: "Unknown artist",
                            style = MaterialTheme.typography.bodyLarge,
                            color = extras.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val fav = song?.favorite == true
                    // Like + more with a clear but compact gap between soft wells.
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SoftCircleButton(
                            onClick = { state.songId?.let { vm.toggleFavorite(it, !fav) } },
                            size = 34.dp,
                        ) {
                            Icon(
                                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (fav) "Remove from favorites" else "Add to favorites",
                                tint = if (fav) TunivoColor.Favorite else TunivoColor.TextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        SoftCircleButton(
                            onClick = { song?.toSongRow()?.let(actions.openSongMenu) },
                            enabled = song != null,
                            size = 34.dp,
                        ) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = "More",
                                tint = TunivoColor.TextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(gapMetaSeek))
                PremiumSeekBar(state.durationMs, state.isPlaying, state.songId)

                Spacer(Modifier.height(gapSeekControls))
                // Reference transport: flat icons + solid white play — no wells, no volume
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = player::toggleShuffle) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            contentDescription = if (state.shuffle) "Shuffle on" else "Shuffle off",
                            tint = if (state.shuffle) TunivoColor.PrimaryBright else TunivoColor.TextPrimary,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    IconButton(onClick = { player.previous() }) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = TunivoColor.TextPrimary, modifier = Modifier.size(36.dp))
                    }
                    PlayPauseButton(
                        isPlaying = state.isPlaying,
                        isBuffering = state.isBuffering && !state.isPlaying,
                        size = playSize,
                        onClick = player::togglePlayPause,
                    )
                    IconButton(onClick = { player.next() }) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = TunivoColor.TextPrimary, modifier = Modifier.size(36.dp))
                    }
                    val repeatOn = state.repeatMode != Player.REPEAT_MODE_OFF
                    IconButton(onClick = player::cycleRepeat) {
                        Icon(
                            if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = when (state.repeatMode) {
                                Player.REPEAT_MODE_ONE -> "Repeat one song"
                                Player.REPEAT_MODE_ALL -> "Repeat all"
                                else -> "Repeat off"
                            },
                            tint = if (repeatOn) TunivoColor.PrimaryBright else TunivoColor.TextPrimary,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                Spacer(Modifier.height(gapControlsActions))
                // Reference footer: three soft circular actions — Lyrics · Output · Queue
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SoftCircleButton(
                        onClick = {
                            onClose()
                            actions.navigate(Route.Lyrics)
                        },
                        enabled = state.hasMedia,
                        size = 52.dp,
                    ) {
                        Icon(Icons.Rounded.Lyrics, contentDescription = "Lyrics", tint = TunivoColor.TextPrimary)
                    }
                    SoftCircleButton(onClick = { showOutputs = true }, size = 52.dp) {
                        Icon(Icons.Rounded.Speaker, contentDescription = "Output", tint = TunivoColor.TextPrimary)
                    }
                    SoftCircleButton(onClick = { showQueue = true }, size = 52.dp) {
                        Icon(Icons.Rounded.QueueMusic, contentDescription = "Queue", tint = TunivoColor.TextPrimary)
                    }
                }
            }
        }
        if (showQueue) QueueSheet(onDismiss = { showQueue = false })
        if (showOutputs) OutputSheet(onDismiss = { showOutputs = false })
    }
}

@Composable
private fun PlayPauseButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    size: Dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "playScale")
    // Reference: solid white circle, black icon — no glass / neon ring.
    Box(
        Modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .background(TunivoColor.White)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (isBuffering) {
            CircularProgressIndicator(
                Modifier.size(size * 0.42f),
                color = TunivoColor.Background,
                strokeWidth = 3.dp,
            )
        } else {
            AnimatedContent(
                targetState = isPlaying,
                transitionSpec = {
                    (fadeIn(tween(160)) + scaleIn(initialScale = 0.85f, animationSpec = tween(160))) togetherWith
                        (fadeOut(tween(120)) + scaleOut(targetScale = 0.85f, animationSpec = tween(120)))
                },
                label = "playPauseIcon",
            ) { playing ->
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = TunivoColor.Background,
                    modifier = Modifier.size(size * 0.48f),
                )
            }
        }
    }
}

/** Soft circular control used for heart / more / footer actions (solid, not glass). */
@Composable
private fun SoftCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 42.dp,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.94f else 1f, label = "soft-circle")
    Box(
        modifier
            .requiredSize(size)
            .scale(scale)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = { content() },
    )
}

@Composable
private fun PremiumSeekBar(durationMs: Long, isPlaying: Boolean, songId: Long?) {
    val player = LocalContainer.current.player
    var position by remember(songId) { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(songId, isPlaying, durationMs, dragging) {
        if (dragging) return@LaunchedEffect
        do {
            position = player.positionMs().toFloat()
            if (isPlaying) delay(250)
        } while (isPlaying && !dragging)
        if (!dragging) position = player.positionMs().toFloat()
    }
    val max = durationMs.coerceAtLeast(1L).toFloat()
    val fraction = (position / max).coerceIn(0f, 1f)

    Column(Modifier.fillMaxWidth().semantics { contentDescription = "Seek" }) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(durationMs, songId) {
                    if (durationMs <= 0) return@pointerInput
                    detectTapGestures { offset ->
                        val f = (offset.x / size.width).coerceIn(0f, 1f)
                        position = f * max
                        player.seekTo(position.toLong())
                    }
                }
                .pointerInput(durationMs, songId) {
                    if (durationMs <= 0) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            player.seekTo(position.toLong())
                            dragging = false
                        },
                        onDragCancel = { dragging = false },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val delta = dragAmount / size.width.toFloat()
                            position = ((position / max) + delta).coerceIn(0f, 1f) * max
                        },
                    )
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            // Reference: white played track, dim remaining, small white thumb.
            val trackH = 3.dp
            val thumbR = 6.dp
            Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                val trackHeight = trackH.toPx()
                val cy = size.height / 2f
                val trackTop = cy - trackHeight / 2f
                val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(0f, trackTop),
                    size = Size(size.width, trackHeight),
                    cornerRadius = radius,
                )
                val playedW = (size.width * fraction).coerceAtLeast(trackHeight)
                drawRoundRect(
                    color = TunivoColor.White,
                    topLeft = Offset(0f, trackTop),
                    size = Size(playedW, trackHeight),
                    cornerRadius = radius,
                )
                val thumbCx = (size.width * fraction).coerceIn(thumbR.toPx(), size.width - thumbR.toPx())
                drawCircle(
                    color = TunivoColor.White,
                    radius = thumbR.toPx(),
                    center = Offset(thumbCx, cy),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(position.toLong()), style = MaterialTheme.typography.labelMedium, color = LocalExtras.current.secondaryText)
            Text(formatDuration(durationMs), style = MaterialTheme.typography.labelMedium, color = LocalExtras.current.secondaryText)
        }
    }
}

@Composable
private fun OutputChip(onClick: () -> Unit) {
    val container = LocalContainer.current
    var outputs by remember { mutableStateOf<List<AudioOutput>>(emptyList()) }
    var activeId by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        container.bluetooth.devices.observeOutputs().collect {
            outputs = it
            activeId = container.bluetooth.devices.activeOutputId()
        }
    }
    val active = outputs.firstOrNull { it.id == activeId } ?: outputs.firstOrNull { it.isBluetooth }
    val label = when {
        active?.isBluetooth == true -> active.name?.takeIf { it.isNotBlank() } ?: "Bluetooth"
        active?.name?.isNotBlank() == true -> active.name!!
        else -> "Phone speaker"
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "outScale")
    Row(
        Modifier
            .height(50.dp)
            .widthIn(max = 168.dp)
            .scale(scale)
            .clip(TunivoShapes.pill)
            .background(TunivoColor.Elevated)
            .border(1.dp, TunivoColor.Primary.copy(alpha = 0.45f), TunivoShapes.pill)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (active?.isBluetooth == true) Icons.Rounded.Bluetooth else Icons.Rounded.Speaker,
            contentDescription = null,
            tint = TunivoColor.PrimaryBright,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = TunivoColor.TextPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = TunivoColor.TextSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(onDismiss: () -> Unit) {
    val player = LocalContainer.current.player
    val state by player.state.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Up next", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        if (state.queue.isEmpty()) {
            Text("The queue is empty.", modifier = Modifier.padding(24.dp), color = LocalExtras.current.secondaryText)
            return@ModalBottomSheet
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.navigationBarsPadding()) {
            itemsIndexed(state.queue, key = { i, e -> "$i-${e.songId}" }) { index, entry ->
                val current = index == state.queueIndex
                Row(
                    Modifier.fillMaxWidth().clickable { player.skipTo(index) }.padding(start = 20.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.tunivo.app.ui.components.SquareArtwork(entry.songId, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            entry.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            entry.artist ?: "Unknown artist",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalExtras.current.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { player.moveInQueue(index, index - 1) }, enabled = index > 0) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up")
                    }
                    IconButton(onClick = { player.moveInQueue(index, index + 1) }, enabled = index < state.queue.lastIndex) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down")
                    }
                    IconButton(onClick = { player.removeFromQueue(index) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Remove from queue")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutputSheet(onDismiss: () -> Unit) {
    val container = LocalContainer.current
    var outputs by remember { mutableStateOf<List<AudioOutput>>(emptyList()) }
    LaunchedEffect(Unit) {
        container.bluetooth.devices.observeOutputs().collect { outputs = it }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Play on", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            OutputItem("Automatic (system default)", "Let Android pick the best output") {
                container.player.setPreferredOutput(null); onDismiss()
            }
            outputs.forEach { o ->
                OutputItem(o.name ?: o.kind.label(), o.kind.label()) { container.player.setPreferredOutput(o.id); onDismiss() }
            }
            Text(
                "Audio plays on one output at a time — your speaker or a single pair of headphones. For friends listening together, use Room Session over Wi‑Fi.",
                style = MaterialTheme.typography.bodySmall,
                color = LocalExtras.current.secondaryText,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun OutputItem(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
    }
}

fun com.tunivo.app.bluetooth.OutputKind.label(): String = when (this) {
    com.tunivo.app.bluetooth.OutputKind.SPEAKER -> "Phone speaker"
    com.tunivo.app.bluetooth.OutputKind.WIRED -> "Wired headphones"
    com.tunivo.app.bluetooth.OutputKind.USB -> "USB audio"
    com.tunivo.app.bluetooth.OutputKind.BLUETOOTH_CLASSIC -> "Bluetooth (A2DP)"
    com.tunivo.app.bluetooth.OutputKind.BLUETOOTH_LE_AUDIO -> "Bluetooth LE Audio"
    com.tunivo.app.bluetooth.OutputKind.HEARING_AID -> "Hearing aid"
    com.tunivo.app.bluetooth.OutputKind.BLUETOOTH_CALL -> "Bluetooth (calls)"
    com.tunivo.app.bluetooth.OutputKind.OTHER -> "Other output"
}

private fun SongEntity.toSongRow(): SongRow = SongRow(
    id = id,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    metadataGuessed = metadataGuessed,
    favorite = favorite,
)
