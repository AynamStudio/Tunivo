package com.tunivo.app.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunivo.app.library.ScanState
import com.tunivo.app.models.SongRow
import com.tunivo.app.models.SongSource
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.MainViewModel
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.components.EmptyState
import com.tunivo.app.ui.components.SquareArtwork
import com.tunivo.app.ui.components.TunivoBrandLockup
import com.tunivo.app.ui.components.TunivoWordmark
import com.tunivo.app.ui.components.greetingFor
import com.tunivo.app.ui.components.pluralSongs
import com.tunivo.app.ui.theme.TunivoColor
import com.tunivo.app.ui.theme.TunivoDimens
import com.tunivo.app.ui.theme.TunivoFontFamily
import com.tunivo.app.ui.theme.TunivoGradients
import com.tunivo.app.ui.theme.TunivoShapes
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun HomeScreen(vm: MainViewModel, hasMediaPermission: Boolean, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val playback by container.player.state.collectAsState()
    val count by vm.songCount.collectAsState()
    val scan by vm.scanState.collectAsState()
    val played by vm.recentlyPlayed.collectAsState()
    val added by vm.recentlyAdded.collectAsState()
    val forYou by vm.forYouSuggestions.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val playlistRows by vm.playlists.collectAsState()
    val playlists = playlistRows.size
    val shelf = if (played.isNotEmpty()) played else added

    if (!hasMediaPermission && (count ?: 0) == 0) {
        PermissionIntro(contentPadding)
        return
    }
    if (count == 0) {
        val scanning = scan as? ScanState.Scanning
        Column(Modifier.fillMaxSize().padding(contentPadding)) {
            if (scanning != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = TunivoColor.Primary)
                EmptyState(Icons.Rounded.LibraryMusic, "Looking for your music", "Found ${scanning.processed} so far…")
            } else {
                EmptyState(
                    Icons.Rounded.LibraryMusic,
                    "No music found",
                    (scan as? ScanState.Failed)?.message
                        ?: "Tunivo could not find any songs. Add music, rescan, or pick a folder.",
                    primaryAction = "Scan again",
                    onPrimary = { vm.scan(force = true) },
                    secondaryAction = "Choose a music folder",
                    onSecondary = actions.pickFolder,
                )
            }
        }
        return
    }

    val saved = remember { container.player.savedSession }
    var savedTitle by remember { mutableStateOf<String?>(null) }
    var savedArtist by remember { mutableStateOf<String?>(null) }
    var savedSongId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(saved) {
        val id = saved?.songIds?.getOrNull(saved.index) ?: return@LaunchedEffect
        container.library.song(id)?.let {
            savedTitle = it.title
            savedArtist = it.artist
            savedSongId = it.id
        }
    }

    val continueSong = when {
        playback.hasMedia && playback.songId != null -> Triple(playback.songId, playback.title, playback.artist)
        savedSongId != null -> Triple(savedSongId, savedTitle, savedArtist)
        shelf.isNotEmpty() -> Triple(shelf.first().id, shelf.first().title, shelf.first().artist)
        else -> null
    }

    fun playShelf(list: List<SongRow>, startId: Long) = scope.launch {
        container.player.playSource(SongSource.All, startId, ids = list.map { it.id })
    }

    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + TunivoDimens.space16,
        ),
    ) {
        item(key = "header") {
            Column(Modifier.statusBarsPadding().padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.toolbarGap)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TunivoWordmark(height = 26.dp)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { actions.navigate(Route.ReleaseNotes) }) {
                        Icon(
                            Icons.Rounded.NotificationsNone,
                            contentDescription = "Updates",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(TunivoDimens.space16))
                Text(
                    greetingFor(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)),
                    color = MaterialTheme.colorScheme.onBackground,
                    fontFamily = TunivoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 28.sp,
                )
                Text(
                    "Ready for some music?",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = TunivoFontFamily,
                    fontSize = 14.sp,
                )
                if (scan is ScanState.Scanning) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (continueSong != null) {
            item(key = "continue") {
                SectionTitle("Continue Listening")
                ContinueCard(
                    songId = continueSong.first,
                    title = continueSong.second.orEmpty(),
                    artist = continueSong.third ?: "Unknown artist",
                    onPlay = {
                        if (playback.hasMedia && playback.songId == continueSong.first) {
                            container.player.togglePlayPause()
                        } else if (saved != null && continueSong.first == savedSongId) {
                            container.player.resumeSavedSession()
                        } else {
                            scope.launch {
                                container.player.playSource(SongSource.All, continueSong.first!!)
                            }
                        }
                    },
                )
                Spacer(Modifier.height(TunivoDimens.space12))
            }
        }

        // Reference order: Continue → Recently Played → Your Library → discovery shelf
        if (shelf.isNotEmpty()) {
            item(key = "played") {
                SectionTitle(if (played.isNotEmpty()) "Recently Played" else "Recently Added") {
                    actions.navigate(
                        Route.SongList(
                            if (played.isNotEmpty()) "Recently played" else "Recently added",
                            null,
                            if (played.isNotEmpty()) SongSource.RecentlyPlayed else SongSource.RecentlyAdded,
                        ),
                    )
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = TunivoDimens.pagePadding),
                    horizontalArrangement = Arrangement.spacedBy(TunivoDimens.cardGap),
                ) {
                    items(shelf.take(12), key = { it.id }) { song ->
                        RecentCard(song) { playShelf(shelf, song.id) }
                    }
                }
                Spacer(Modifier.height(TunivoDimens.space12))
            }
        }

        item(key = "library") {
            SectionTitle("Your Library")
            Row(
                Modifier.padding(horizontal = TunivoDimens.pagePadding),
                horizontalArrangement = Arrangement.spacedBy(TunivoDimens.cardGap),
            ) {
                LibraryTile(
                    title = "Favorites",
                    subtitle = pluralSongs(favorites.size),
                    brush = TunivoGradients.Favorites,
                    icon = Icons.Rounded.Favorite,
                    modifier = Modifier.weight(1f),
                ) { actions.navigate(Route.SongList("Favorites", null, SongSource.Favorites)) }
                LibraryTile(
                    title = "Playlists",
                    subtitle = if (playlists == 1) "1 playlist" else "$playlists playlists",
                    brush = TunivoGradients.Playlists,
                    icon = Icons.Rounded.QueueMusic,
                    modifier = Modifier.weight(1f),
                ) { actions.openLibraryPlaylists() }
            }
            Spacer(Modifier.height(TunivoDimens.space16))
        }

        item(key = "for-you") {
            SectionHeaderBlock(
                title = "For You",
                subtitle = "Picked from your listening",
                action = if (forYou.isNotEmpty()) {
                    {
                        actions.navigate(
                            Route.SongList(
                                if (played.isNotEmpty()) "Recently played" else "Recently added",
                                null,
                                if (played.isNotEmpty()) SongSource.RecentlyPlayed else SongSource.RecentlyAdded,
                            ),
                        )
                    }
                } else {
                    null
                },
            )
            if (forYou.isEmpty()) {
                Text(
                    "Play a few tracks and Tunivo will suggest from your library here.",
                    Modifier.padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.space8),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = TunivoFontFamily,
                    fontSize = 13.sp,
                )
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = TunivoDimens.pagePadding),
                    horizontalArrangement = Arrangement.spacedBy(TunivoDimens.cardGap),
                ) {
                    items(forYou.take(12), key = { it.id }) { song ->
                        ForYouCard(
                            song = song,
                            onPlay = { playShelf(forYou, song.id) },
                            onOpen = {
                                val album = song.album
                                val artist = song.artist
                                when {
                                    !album.isNullOrBlank() -> actions.navigate(
                                        Route.SongList(album, artist, SongSource.Album(album, artist)),
                                    )
                                    !artist.isNullOrBlank() -> actions.navigate(
                                        Route.SongList(artist, null, SongSource.Artist(artist)),
                                    )
                                    else -> playShelf(forYou, song.id)
                                }
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(TunivoDimens.space20))
        }
    }
}

@Composable
private fun SectionHeaderBlock(title: String, subtitle: String, action: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = TunivoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
            Text(
                subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = TunivoFontFamily,
                fontSize = 13.sp,
            )
        }
        if (action != null) {
            Text(
                "See all",
                Modifier.clickable(onClick = action),
                color = MaterialTheme.colorScheme.primary,
                fontFamily = TunivoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun SectionTitle(title: String, action: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = TunivoDimens.pagePadding, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = TunivoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
            modifier = Modifier.weight(1f),
        )
        if (action != null) {
            Text(
                "See all",
                Modifier.clickable(onClick = action),
                color = MaterialTheme.colorScheme.primary,
                fontFamily = TunivoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun ContinueCard(songId: Long?, title: String, artist: String, onPlay: () -> Unit) {
    Box(
        Modifier
            .padding(horizontal = TunivoDimens.pagePadding)
            .fillMaxWidth()
            .height(TunivoDimens.continueCardHeight)
            .clip(TunivoShapes.continueCard)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onPlay),
    ) {
        Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Text(
                    title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = TunivoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    artist,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = TunivoFontFamily,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(TunivoColor.White)
                        .clickable(onClick = onPlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = "Play",
                        tint = TunivoColor.Background,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            SquareArtwork(songId, 96.dp, corner = TunivoDimens.artworkCornerShelf)
        }
    }
}

@Composable
private fun ForYouCard(song: SongRow, onPlay: () -> Unit, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(120),
        label = "for-you-press",
    )
    Column(
        Modifier
            .width(TunivoDimens.artworkShelf)
            .scale(scale),
    ) {
        Box(
            Modifier
                .size(TunivoDimens.artworkShelf)
                .clip(TunivoShapes.shelfCard)
                .clickable(interactionSource = interaction, indication = null, onClick = onPlay),
        ) {
            SquareArtwork(song.id, TunivoDimens.artworkShelf, corner = TunivoDimens.artworkCornerShelf)
        }
        Spacer(Modifier.height(TunivoDimens.space8))
        Text(
            song.title,
            Modifier.clickable(onClick = onOpen),
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = TunivoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            song.artist ?: "Unknown artist",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = TunivoFontFamily,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RecentCard(song: SongRow, onPlay: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(120),
        label = "recent-press",
    )
    Column(
        Modifier
            .width(TunivoDimens.artworkRecent)
            .scale(scale)
            .clickable(interactionSource = interaction, indication = null, onClick = onPlay),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SquareArtwork(song.id, TunivoDimens.artworkRecent, corner = TunivoDimens.artworkCornerShelf)
        Spacer(Modifier.height(8.dp))
        Text(
            song.title,
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = TunivoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            song.artist ?: "Unknown",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = TunivoFontFamily,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LibraryTile(
    title: String,
    subtitle: String,
    brush: androidx.compose.ui.graphics.Brush,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // Reference: full-bleed gradient tiles with white type (solid fill, no glass).
    Column(
        modifier
            .height(TunivoDimens.libraryTileHeight)
            .clip(TunivoShapes.featureCard)
            .background(brush)
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(TunivoColor.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = TunivoColor.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.weight(1f))
        Text(title, color = TunivoColor.White, fontFamily = TunivoFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(subtitle, color = TunivoColor.White.copy(alpha = 0.82f), fontFamily = TunivoFontFamily, fontSize = 12.sp)
    }
}

@Composable
private fun PermissionIntro(contentPadding: PaddingValues) {
    val actions = LocalActions.current
    Column(
        Modifier.fillMaxSize().padding(contentPadding).padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        TunivoBrandLockup(iconSize = 48.dp, wordmarkHeight = 32.dp, horizontal = false, showTagline = true)
        Spacer(Modifier.height(20.dp))
        Text("Your music, nothing else.", color = TunivoColor.TextPrimary, fontFamily = TunivoFontFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Spacer(Modifier.height(16.dp))
        Text(
            "To list the songs on your phone Tunivo needs permission to read audio files. Your music stays where it is.",
            color = TunivoColor.TextSecondary,
            fontFamily = TunivoFontFamily,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = actions.requestMediaAccess, shape = TunivoShapes.button, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Allow access to music")
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = actions.pickFolder, shape = TunivoShapes.button, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Pick a folder instead")
        }
    }
}
