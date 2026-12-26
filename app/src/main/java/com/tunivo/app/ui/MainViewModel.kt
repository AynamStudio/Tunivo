package com.tunivo.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tunivo.app.AppContainer
import com.tunivo.app.models.AlbumRow
import com.tunivo.app.models.ArtistRow
import com.tunivo.app.models.GenreRow
import com.tunivo.app.models.PlaylistRow
import com.tunivo.app.models.SongRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(private val c: AppContainer) : ViewModel() {
    private fun <T> Flow<T>.share(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    /** Null until the first count is read, so screens can tell "loading" from "empty". */
    val songCount: StateFlow<Int?> = c.library.songCount.share(null as Int?)
    val recentlyPlayed: StateFlow<List<SongRow>> = c.library.recentlyPlayed.share(emptyList())
    val recentlyAdded: StateFlow<List<SongRow>> = c.library.recentlyAdded.share(emptyList())
    val forYouSuggestions: StateFlow<List<SongRow>> = c.library.forYouSuggestions.share(emptyList())
    val favorites: StateFlow<List<SongRow>> = c.library.favorites.share(emptyList())
    val artists: StateFlow<List<ArtistRow>> = c.library.artists.share(emptyList())
    val albums: StateFlow<List<AlbumRow>> = c.library.albums.share(emptyList())
    val genres: StateFlow<List<GenreRow>> = c.library.genres.share(emptyList())
    val playlists: StateFlow<List<PlaylistRow>> = c.playlists.playlists.share(emptyList())
    val scanState = c.scanner.state
    val deepScan = c.library.deepScan
    val notEnriched: StateFlow<Int> = c.library.notEnrichedCount.share(0)

    fun scan(force: Boolean = false) {
        viewModelScope.launch { c.scanner.scan(force) }
    }

    fun toggleFavorite(id: Long, favorite: Boolean) {
        viewModelScope.launch { c.library.setFavorite(id, favorite) }
    }

    fun createPlaylist(name: String, songIds: List<Long> = emptyList(), onCreated: (Long) -> Unit = {}) {
        viewModelScope.launch { onCreated(c.playlists.create(name, songIds)) }
    }

    fun addToPlaylist(playlistId: Long, songIds: List<Long>) {
        viewModelScope.launch { c.playlists.addSongs(playlistId, songIds) }
    }

    fun renamePlaylist(id: Long, name: String) {
        viewModelScope.launch { c.playlists.rename(id, name) }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch { c.playlists.delete(id) }
    }

    fun removeFromPlaylist(playlistId: Long, entryId: Long) {
        viewModelScope.launch { c.playlists.removeEntry(playlistId, entryId) }
    }

    fun moveInPlaylist(playlistId: Long, entryId: Long, delta: Int) {
        viewModelScope.launch { c.playlists.move(playlistId, entryId, delta) }
    }

    fun editSong(id: Long, title: String, artist: String?, album: String?, albumArtist: String?, genre: String?) {
        viewModelScope.launch { c.library.edit(id, title, artist, album, albumArtist, genre) }
    }

    fun enrich(id: Long) {
        viewModelScope.launch { c.library.enrich(id) }
    }

    fun startDeepScan() {
        viewModelScope.launch { c.library.deepScan() }
    }

    fun addFolder(uri: String) {
        c.prefs.addFolder(uri)
        scan(force = true)
    }

    fun removeFolder(uri: String) {
        c.prefs.removeFolder(uri)
        viewModelScope.launch { c.scanner.forgetFolder(uri) }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(container) as T
    }
}
