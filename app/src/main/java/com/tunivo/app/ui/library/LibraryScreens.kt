package com.tunivo.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.tunivo.app.library.LibrarySongFilter
import com.tunivo.app.library.LibrarySongSort
import com.tunivo.app.models.PlaylistItem
import com.tunivo.app.models.SongSource
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.MainViewModel
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.components.CollectionRow
import com.tunivo.app.ui.components.EmptyState
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.components.SongRowItem
import com.tunivo.app.ui.components.SquareArtwork
import com.tunivo.app.ui.components.TextInputDialog
import com.tunivo.app.ui.components.albumSubtitle
import com.tunivo.app.ui.components.genreSubtitle
import com.tunivo.app.ui.components.pluralSongs
import com.tunivo.app.ui.components.formatDuration
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.TunivoColor
import com.tunivo.app.ui.theme.TunivoDimens
import com.tunivo.app.ui.theme.TunivoFontFamily
import com.tunivo.app.ui.theme.TunivoShapes
import kotlinx.coroutines.launch

private val libraryTabs = listOf("Songs", "Albums", "Artists", "Playlists")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: MainViewModel, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val count by vm.songCount.collectAsState()
    val sort by container.prefs.librarySort.collectAsState()
    val filter by container.prefs.libraryFilter.collectAsState()
    var showSortSheet by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(top = contentPadding.calculateTopPadding())
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            Modifier.statusBarsPadding().padding(start = TunivoDimens.pagePadding, end = 8.dp, top = TunivoDimens.toolbarGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Library",
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = TunivoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                modifier = Modifier.weight(1f),
            )
            if (tab == 0) {
                IconButton(onClick = { showSortSheet = true }) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Sort,
                        contentDescription = "Sort songs",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = actions.openSearch) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = "Search",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.scan(force = true) }) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "Refresh library",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = TunivoDimens.pagePadding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(TunivoDimens.space8),
        ) {
            libraryTabs.forEachIndexed { i, label ->
                val on = tab == i
                Box(
                    Modifier
                        .clip(TunivoShapes.pill)
                        .background(
                            if (on) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surface,
                        )
                        .clickable { tab = i }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        label,
                        color = if (on) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = TunivoFontFamily,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 13.sp,
                    )
                }
            }
        }
        if (tab == 0) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = TunivoDimens.pagePadding, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(TunivoDimens.space8),
            ) {
                LibrarySongFilter.entries.forEach { option ->
                    val on = filter == option
                    Box(
                        Modifier
                            .clip(TunivoShapes.pill)
                            .background(if (on) TunivoColor.Cyan.copy(alpha = 0.22f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (on) TunivoColor.Cyan.copy(alpha = 0.55f) else TunivoColor.Divider,
                                TunivoShapes.pill,
                            )
                            .clickable { container.prefs.setLibraryFilter(option) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            option.label,
                            color = if (on) TunivoColor.Cyan else TunivoColor.TextMuted,
                            fontFamily = TunivoFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            Text(
                "Sorted by ${sort.label}",
                Modifier.padding(horizontal = TunivoDimens.pagePadding, vertical = 6.dp),
                color = TunivoColor.TextMuted,
                fontFamily = TunivoFontFamily,
                fontSize = 12.sp,
            )
        }
        val bottom = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 8.dp)
        if (count == 0 && tab != 3) {
            EmptyState(
                Icons.Rounded.LibraryMusic, "Nothing here yet",
                "Your library is empty. Grant music access, rescan, or choose a folder.",
                primaryAction = "Scan again", onPrimary = { vm.scan(force = true) },
                secondaryAction = "Choose a music folder", onSecondary = actions.pickFolder,
            )
            return@Column
        }
        when (tab) {
            0 -> PagedSongList(
                source = filter.toSongSource(),
                contentPadding = bottom,
                showHeader = true,
                sort = sort,
            )
            1 -> AlbumsTab(vm, bottom)
            2 -> ArtistsTab(vm, bottom)
            else -> PlaylistsTab(vm, bottom)
        }
    }

    if (showSortSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSortSheet = false },
            sheetState = sheetState,
            containerColor = TunivoColor.Elevated,
            shape = TunivoShapes.modal,
        ) {
            Text(
                "Sort by",
                Modifier.padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.space8),
                color = TunivoColor.TextPrimary,
                fontFamily = TunivoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
            LibrarySongSort.entries.forEach { option ->
                val selected = sort == option
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            container.prefs.setLibrarySort(option)
                            showSortSheet = false
                        }
                        .padding(horizontal = TunivoDimens.pagePadding, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        option.label,
                        Modifier.weight(1f),
                        color = if (selected) TunivoColor.PrimaryBright else TunivoColor.TextPrimary,
                        fontFamily = TunivoFontFamily,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 15.sp,
                    )
                    if (selected) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = TunivoColor.Cyan)
                    }
                }
            }
            Spacer(Modifier.height(TunivoDimens.space24))
        }
    }
}

private fun LibrarySongFilter.toSongSource(): SongSource = when (this) {
    LibrarySongFilter.ALL -> SongSource.All
    LibrarySongFilter.FAVORITES -> SongSource.Favorites
    LibrarySongFilter.RECENTLY_ADDED -> SongSource.RecentlyAdded
    LibrarySongFilter.RECENTLY_PLAYED -> SongSource.RecentlyPlayed
}

/** Paged, windowed song list: only a few hundred rows are ever in memory, however large the library. */
@Composable
fun PagedSongList(
    source: SongSource,
    contentPadding: PaddingValues,
    showHeader: Boolean,
    sort: LibrarySongSort? = null,
) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val pagingScope = rememberCoroutineScope()
    val effectiveSort = when (source) {
        is SongSource.Album, is SongSource.Artist, is SongSource.Genre, is SongSource.Playlist -> null
        else -> sort
    }
    val flow = remember(source, effectiveSort) {
        container.library.pagedSongs(source, effectiveSort).cachedIn(pagingScope)
    }
    val items = flow.collectAsLazyPagingItems()
    val playback by container.player.state.collectAsState()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        if (showHeader) {
            item(key = "shuffle") {
                com.tunivo.app.ui.components.TunivoPrimaryButton(
                    onClick = {
                        scope.launch {
                            val ids = container.library.songIds(source, effectiveSort)
                            container.player.playSource(source, shuffle = true, ids = ids)
                        }
                    },
                    modifier = Modifier
                        .padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.space8)
                        .fillMaxWidth(),
                ) {
                    Icon(
                        Icons.Rounded.Shuffle,
                        contentDescription = null,
                        tint = TunivoColor.White,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Shuffle All",
                        color = TunivoColor.White,
                        fontFamily = TunivoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(TunivoColor.White.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Shuffle all",
                            tint = TunivoColor.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
        items(count = items.itemCount, key = items.itemKey { it.id }, contentType = { "song" }) { index ->
            val song = items[index] ?: return@items
            SongRowItem(
                song = song,
                isCurrent = song.id == playback.songId,
                onClick = {
                    scope.launch {
                        val ids = container.library.songIds(source, effectiveSort)
                        container.player.playSource(source, startId = song.id, ids = ids)
                    }
                },
                onMore = { actions.openSongMenu(song) },
                onFavorite = { fav -> scope.launch { container.library.setFavorite(song.id, fav) } },
            )
        }
    }
}

@Composable
private fun AlbumsTab(vm: MainViewModel, padding: PaddingValues) {
    val albums by vm.albums.collectAsState()
    val actions = LocalActions.current
    if (albums.isEmpty()) {
        EmptyState(Icons.Rounded.LibraryMusic, "No albums", "Songs without an album name only appear under Songs.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        items(albums, key = { "${it.album}|${it.artist}" }, contentType = { "album" }) { a ->
            CollectionRow(a.artSongId, a.album, albumSubtitle(a), onClick = {
                actions.navigate(Route.SongList(a.album, a.artist, SongSource.Album(a.album, a.artist)))
            })
        }
    }
}

@Composable
private fun ArtistsTab(vm: MainViewModel, padding: PaddingValues) {
    val artists by vm.artists.collectAsState()
    val actions = LocalActions.current
    if (artists.isEmpty()) {
        EmptyState(Icons.Rounded.LibraryMusic, "No artists", "Songs without artist information only appear under Songs.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        items(artists, key = { it.artist }, contentType = { "artist" }) { a ->
            CollectionRow(a.artSongId, a.artist, "${pluralSongs(a.trackCount)} · ${a.albumCount} albums", circular = true, onClick = {
                actions.navigate(Route.SongList(a.artist, "${a.albumCount} albums", SongSource.Artist(a.artist)))
            })
        }
    }
}

@Composable
private fun GenresTab(vm: MainViewModel, padding: PaddingValues) {
    val genres by vm.genres.collectAsState()
    val notEnriched by vm.notEnriched.collectAsState()
    val deep by vm.deepScan.collectAsState()
    val actions = LocalActions.current
    if (genres.isEmpty()) {
        EmptyState(
            Icons.Rounded.LibraryMusic, "No genres yet",
            if (notEnriched > 0) {
                "Genres come from each file's tags. On many phones Android does not index them, so Tunivo can read them from the files on request."
            } else {
                "None of your songs carry a genre tag."
            },
            primaryAction = if (notEnriched > 0 && deep == null) "Read tags from files" else null,
            onPrimary = vm::startDeepScan,
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        items(genres, key = { it.genre }, contentType = { "genre" }) { g ->
            CollectionRow(g.artSongId, g.genre, genreSubtitle(g), onClick = {
                actions.navigate(Route.SongList(g.genre, null, SongSource.Genre(g.genre)))
            })
        }
    }
}

@Composable
private fun PlaylistsTab(vm: MainViewModel, padding: PaddingValues) {
    val playlists by vm.playlists.collectAsState()
    val actions = LocalActions.current
    var creating by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item(key = "smart-favorites") {
            SmartRow(Icons.Rounded.Favorite, "Favorites") { actions.navigate(Route.SongList("Favorites", null, SongSource.Favorites)) }
        }
        item(key = "smart-played") {
            SmartRow(Icons.Rounded.History, "Recently played") { actions.navigate(Route.SongList("Recently played", null, SongSource.RecentlyPlayed)) }
        }
        item(key = "smart-added") {
            SmartRow(Icons.Rounded.NewReleases, "Recently added") { actions.navigate(Route.SongList("Recently added", null, SongSource.RecentlyAdded)) }
        }
        item(key = "new") {
            SmartRow(Icons.Rounded.PlaylistAdd, "New playlist", accent = true) { creating = true }
        }
        items(playlists, key = { it.id }, contentType = { "playlist" }) { p ->
            CollectionRow(p.artSongId, p.name, pluralSongs(p.trackCount), onClick = { actions.navigate(Route.Playlist(p.id)) })
        }
    }
    if (creating) {
        TextInputDialog("New playlist", "", "Create", onDismiss = { creating = false }, onConfirm = {
            vm.createPlaylist(it) { id -> actions.navigate(Route.Playlist(id)) }
            creating = false
        })
    }
}

@Composable
private fun SmartRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, accent: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun SongListScreen(route: Route.SongList, onBack: () -> Unit, contentPadding: PaddingValues) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar(route.title, onBack)
        if (route.subtitle != null) {
            Text(route.subtitle, style = MaterialTheme.typography.bodyMedium, color = LocalExtras.current.secondaryText, modifier = Modifier.padding(start = 64.dp, bottom = 4.dp))
        }
        PagedSongList(route.source, PaddingValues(bottom = contentPadding.calculateBottomPadding() + 8.dp), showHeader = true)
    }
}

@Composable
fun PlaylistScreen(id: Long, vm: MainViewModel, onBack: () -> Unit, contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val playlist by container.playlists.observePlaylist(id).collectAsState(initial = null)
    val items by container.playlists.observeItems(id).collectAsState(initial = emptyList())
    val playback by container.player.state.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTopBar(playlist?.name ?: "Playlist", onBack) {
            IconButton(onClick = { renaming = true }) { Icon(Icons.Rounded.Edit, contentDescription = "Rename playlist") }
            IconButton(onClick = { deleting = true }) { Icon(Icons.Rounded.Delete, contentDescription = "Delete playlist") }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { scope.launch { container.player.playSource(SongSource.Playlist(id), ids = container.playlists.playableSongIds(id)) } },
                enabled = items.any { it.song != null },
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp)); Text("Play")
            }
            OutlinedButton(
                onClick = { scope.launch { container.player.addToQueue(container.playlists.playableSongIds(id)) } },
                enabled = items.any { it.song != null },
                shape = RoundedCornerShape(14.dp),
            ) { Text("Add to queue") }
            Text(pluralSongs(items.size), style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
        }
        if (items.isEmpty()) {
            EmptyState(
                Icons.Rounded.PlaylistAdd, "This playlist is empty",
                "Open the ⋮ menu on any song and choose “Add to playlist”.",
            )
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 8.dp)) {
                items(items, key = { it.entryId }, contentType = { "entry" }) { item ->
                    PlaylistEntryRow(
                        item = item,
                        isFirst = item.position == 0,
                        isLast = item.position == items.lastIndex,
                        isCurrent = item.song?.id == playback.songId,
                        onPlay = {
                            val song = item.song ?: return@PlaylistEntryRow
                            scope.launch { container.player.playSource(SongSource.Playlist(id), startId = song.id, ids = container.playlists.playableSongIds(id)) }
                        },
                        onUp = { vm.moveInPlaylist(id, item.entryId, -1) },
                        onDown = { vm.moveInPlaylist(id, item.entryId, 1) },
                        onRemove = { vm.removeFromPlaylist(id, item.entryId) },
                    )
                }
            }
        }
    }
    if (renaming) {
        TextInputDialog("Rename playlist", playlist?.name.orEmpty(), "Save", onDismiss = { renaming = false }, onConfirm = {
            vm.renamePlaylist(id, it); renaming = false
        })
    }
    if (deleting) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete playlist?") },
            text = { Text("The playlist is removed. Your songs stay on your phone.") },
            confirmButton = { TextButton(onClick = { vm.deletePlaylist(id); deleting = false; onBack() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PlaylistEntryRow(
    item: PlaylistItem,
    isFirst: Boolean,
    isLast: Boolean,
    isCurrent: Boolean,
    onPlay: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val song = item.song
    Row(
        Modifier.fillMaxWidth().clickable(enabled = song != null, onClick = onPlay).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SquareArtwork(song?.id, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (song != null) {
                Text(
                    song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Text("${song.artist ?: "Unknown artist"} · ${formatDuration(song.durationMs)}", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Song unavailable", style = MaterialTheme.typography.titleSmall, color = LocalExtras.current.secondaryText)
                }
                Text("The file was moved, deleted or its storage is not connected.", style = MaterialTheme.typography.bodySmall, color = LocalExtras.current.secondaryText)
            }
        }
        IconButton(onClick = onUp, enabled = !isFirst) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up") }
        IconButton(onClick = onDown, enabled = !isLast) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down") }
        IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, contentDescription = "Remove from playlist") }
    }
}
