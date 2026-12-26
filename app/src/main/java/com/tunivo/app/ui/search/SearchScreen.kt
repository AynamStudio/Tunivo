package com.tunivo.app.ui.search

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tunivo.app.AppContainer
import com.tunivo.app.R
import com.tunivo.app.library.SearchFilter
import com.tunivo.app.library.SearchResults
import com.tunivo.app.models.SongRow
import com.tunivo.app.models.SongSource
import com.tunivo.app.ui.LocalActions
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.Route
import com.tunivo.app.ui.components.CollectionRow
import com.tunivo.app.ui.components.EmptyState
import com.tunivo.app.ui.components.GlassSurface
import com.tunivo.app.ui.components.SongRowItem
import com.tunivo.app.ui.components.SquareArtwork
import com.tunivo.app.ui.components.albumSubtitle
import com.tunivo.app.ui.components.pluralSongs
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.TunivoColor
import com.tunivo.app.ui.theme.TunivoDimens
import com.tunivo.app.ui.theme.TunivoFontFamily
import com.tunivo.app.ui.theme.TunivoShapes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SearchUiState(val query: String = "", val filter: SearchFilter = SearchFilter.ALL)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(SearchUiState())
    val ui: StateFlow<SearchUiState> = _ui

    val results: StateFlow<SearchResults> = combine(_ui, c.playlists.playlists) { state, playlists ->
        state to playlists
    }
        .debounce { (state, _) -> if (state.query.isBlank()) 0L else 220L }
        .distinctUntilChanged()
        .flatMapLatest { (state, playlists) ->
            flow {
                val blank = state.query.isBlank() && state.filter != SearchFilter.RECENT
                if (blank) {
                    emit(SearchResults())
                } else {
                    val start = System.nanoTime()
                    emit(c.library.search(state.query, state.filter, playlists))
                    c.perf.onSearch((System.nanoTime() - start) / 1_000_000)
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchResults())

    fun setQuery(q: String) = _ui.value.let { _ui.value = it.copy(query = q) }

    fun setFilter(f: SearchFilter) = _ui.value.let { _ui.value = it.copy(filter = f) }

    fun clear() = _ui.value.let { _ui.value = it.copy(query = "") }

    class Factory(private val c: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SearchViewModel(c) as T
    }
}

private val filterLabels = listOf(
    SearchFilter.ALL to "All",
    SearchFilter.SONGS to "Songs",
    SearchFilter.ALBUMS to "Albums",
    SearchFilter.ARTISTS to "Artists",
    SearchFilter.PLAYLISTS to "Playlists",
)

@Composable
fun SearchScreen(contentPadding: PaddingValues) {
    val container = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    val vm: SearchViewModel = viewModel(factory = SearchViewModel.Factory(container))
    val ui by vm.ui.collectAsState()
    val results by vm.results.collectAsState()
    val playback by container.player.state.collectAsState()
    val recentlyPlayed by container.library.recentlyPlayed.collectAsState(initial = emptyList())
    val recentlyAdded by container.library.recentlyAdded.collectAsState(initial = emptyList())
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    val empty = results.songs.isEmpty() &&
        results.artists.isEmpty() &&
        results.albums.isEmpty() &&
        results.genres.isEmpty() &&
        results.playlists.isEmpty()
    val discovery = ui.query.isBlank() && ui.filter != SearchFilter.RECENT

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = contentPadding.calculateTopPadding())
                .imePadding(),
        ) {
            Text(
                "Search",
                Modifier.padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.space8),
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = TunivoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
            )

            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = TunivoDimens.pagePadding),
                shape = TunivoShapes.input,
                contentPadding = 0.dp,
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = LocalExtras.current.secondaryText,
                        modifier = Modifier.size(22.dp),
                    )
                    BasicTextField(
                        value = ui.query,
                        onValueChange = vm::setQuery,
                        singleLine = true,
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        textStyle = TextStyle(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontFamily = TunivoFontFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboard?.hide()
                                focusManager.clearFocus()
                            },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp)
                            .focusRequester(focusRequester),
                        decorationBox = { inner ->
                            if (ui.query.isEmpty()) {
                                Text(
                                    "Songs, artists, albums...",
                                    color = LocalExtras.current.secondaryText,
                                    fontFamily = TunivoFontFamily,
                                    fontSize = 15.sp,
                                )
                            }
                            inner()
                        },
                    )
                    if (ui.query.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                vm.clear()
                                focusRequester.requestFocus()
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = LocalExtras.current.secondaryText,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(TunivoDimens.space12))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = TunivoDimens.pagePadding),
                horizontalArrangement = Arrangement.spacedBy(TunivoDimens.space8),
            ) {
                filterLabels.forEach { (filter, label) ->
                    SearchFilterChip(
                        label = label,
                        selected = ui.filter == filter,
                        onClick = { vm.setFilter(filter) },
                    )
                }
            }

            val bottom = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 8.dp, top = 12.dp)
            when {
                discovery -> {
                    SearchDiscovery(
                        recentlyPlayed = recentlyPlayed,
                        recentlyAdded = recentlyAdded,
                        contentPadding = bottom,
                        onPlay = { list, id ->
                            scope.launch {
                                container.player.playSource(SongSource.All, startId = id, ids = list.map { it.id })
                            }
                        },
                        onMore = { actions.openSongMenu(it) },
                        currentId = playback.songId,
                    )
                }
                empty -> {
                    EmptyState(
                        Icons.Rounded.Search,
                        "No matches",
                        "Nothing matches “${ui.query}”. Try a shorter word or another category.",
                        primaryAction = "Clear search",
                        onPrimary = vm::clear,
                    )
                }
                else -> {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottom) {
                        if (results.songs.isNotEmpty()) {
                            item(key = "songs-header") { ResultSectionLabel("Songs") }
                            items(results.songs, key = { "s${it.id}" }, contentType = { "song" }) { song ->
                                SongRowItem(
                                    song = song,
                                    isCurrent = song.id == playback.songId,
                                    onClick = {
                                        scope.launch {
                                            container.player.playSource(
                                                SongSource.All,
                                                startId = song.id,
                                                ids = results.songs.map { it.id },
                                            )
                                        }
                                    },
                                    onMore = { actions.openSongMenu(song) },
                                )
                            }
                        }
                        if (results.artists.isNotEmpty()) {
                            item(key = "artists-header") { ResultSectionLabel("Artists") }
                            items(results.artists, key = { "a${it.artist}" }, contentType = { "artist" }) { a ->
                                CollectionRow(
                                    a.artSongId,
                                    a.artist,
                                    "${pluralSongs(a.trackCount)} · ${a.albumCount} albums",
                                    circular = true,
                                    onClick = {
                                        actions.navigate(
                                            Route.SongList(a.artist, "${a.albumCount} albums", SongSource.Artist(a.artist)),
                                        )
                                    },
                                )
                            }
                        }
                        if (results.albums.isNotEmpty()) {
                            item(key = "albums-header") { ResultSectionLabel("Albums") }
                            items(results.albums, key = { "b${it.album}|${it.artist}" }, contentType = { "album" }) { a ->
                                CollectionRow(a.artSongId, a.album, albumSubtitle(a), onClick = {
                                    actions.navigate(Route.SongList(a.album, a.artist, SongSource.Album(a.album, a.artist)))
                                })
                            }
                        }
                        if (results.playlists.isNotEmpty()) {
                            item(key = "playlists-header") { ResultSectionLabel("Playlists") }
                            items(results.playlists, key = { "p${it.id}" }, contentType = { "playlist" }) { p ->
                                CollectionRow(p.artSongId, p.name, pluralSongs(p.trackCount), onClick = {
                                    actions.navigate(Route.Playlist(p.id))
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val extras = LocalExtras.current
    val shape = TunivoShapes.pill
    val modifier = Modifier
        .clip(shape)
        .then(
            if (selected) {
                Modifier.background(MaterialTheme.colorScheme.primary)
            } else {
                Modifier
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, extras.outline.copy(alpha = 0.4f), shape)
            },
        )
        .clickable(onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 8.dp)

    Box(modifier) {
        Text(
            label,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else LocalExtras.current.secondaryText,
            fontFamily = TunivoFontFamily,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun ResultSectionLabel(title: String) {
    Text(
        title,
        Modifier.padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.space8),
        color = LocalExtras.current.secondaryText,
        fontFamily = TunivoFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
    )
}

@Composable
private fun SearchDiscovery(
    recentlyPlayed: List<SongRow>,
    recentlyAdded: List<SongRow>,
    contentPadding: PaddingValues,
    onPlay: (List<SongRow>, Long) -> Unit,
    onMore: (SongRow) -> Unit,
    currentId: Long?,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        if (recentlyPlayed.isEmpty() && recentlyAdded.isEmpty()) {
            item(key = "empty-art") {
                SearchEmptyHero()
            }
        } else {
            item(key = "hint") {
                Text(
                    "Find anything in your library",
                    Modifier.padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.space8),
                    color = LocalExtras.current.secondaryText,
                    fontFamily = TunivoFontFamily,
                    fontSize = 14.sp,
                )
            }
        }
        if (recentlyPlayed.isNotEmpty()) {
            item(key = "rp-label") { ResultSectionLabel("Recently Played") }
            item(key = "rp-row") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = TunivoDimens.pagePadding),
                    horizontalArrangement = Arrangement.spacedBy(TunivoDimens.cardGap),
                ) {
                    items(recentlyPlayed.take(10), key = { it.id }) { song ->
                        DiscoveryCard(song) { onPlay(recentlyPlayed, song.id) }
                    }
                }
            }
            item { Spacer(Modifier.height(TunivoDimens.space16)) }
        }
        if (recentlyAdded.isNotEmpty()) {
            item(key = "ra-label") { ResultSectionLabel("Recently Added") }
            items(recentlyAdded.take(8), key = { "ra${it.id}" }) { song ->
                SongRowItem(
                    song = song,
                    isCurrent = song.id == currentId,
                    onClick = { onPlay(recentlyAdded, song.id) },
                    onMore = { onMore(song) },
                )
            }
        }
    }
}

@Composable
private fun SearchEmptyHero() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = TunivoDimens.pagePadding, vertical = TunivoDimens.space24),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GlassSurface(
            modifier = Modifier.size(168.dp),
            shape = TunivoShapes.featureCard,
            contentPadding = 0.dp,
        ) {
            Image(
                painter = painterResource(R.drawable.search_empty_illustration),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(TunivoDimens.space20))
        Text(
            "Search your music",
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = TunivoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Results appear as you type. Everything is searched on your phone.",
            color = LocalExtras.current.secondaryText,
            fontFamily = TunivoFontFamily,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

@Composable
private fun DiscoveryCard(song: SongRow, onPlay: () -> Unit) {
    Column(
        Modifier
            .size(width = 112.dp, height = 148.dp)
            .clickable(onClick = onPlay),
    ) {
        SquareArtwork(song.id, 112.dp, corner = TunivoDimens.artworkCornerShelf)
        Spacer(Modifier.height(6.dp))
        Text(
            song.title,
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = TunivoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1,
        )
        Text(
            song.artist ?: "Unknown",
            color = LocalExtras.current.secondaryText,
            fontFamily = TunivoFontFamily,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}
