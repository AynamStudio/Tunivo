package com.tunivo.app.library

import androidx.core.net.toUri
import android.net.Uri
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import com.tunivo.app.core.SearchText
import com.tunivo.app.database.TunivoDatabase
import com.tunivo.app.database.dao.SongQueries
import com.tunivo.app.database.entities.SongEntity
import com.tunivo.app.models.AlbumRow
import com.tunivo.app.models.ArtistRow
import com.tunivo.app.models.GenreRow
import com.tunivo.app.models.PlaylistRow
import com.tunivo.app.models.SongRow
import com.tunivo.app.models.SongSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

data class DeepScanProgress(val done: Int, val total: Int)

enum class SearchFilter { ALL, SONGS, ARTISTS, ALBUMS, PLAYLISTS, GENRES, RECENT }

data class SearchResults(
    val songs: List<SongRow> = emptyList(),
    val artists: List<ArtistRow> = emptyList(),
    val albums: List<AlbumRow> = emptyList(),
    val genres: List<GenreRow> = emptyList(),
    val playlists: List<PlaylistRow> = emptyList(),
)

/** Everything the UI reads from or changes in the song index. */
class LibraryRepository(
    private val db: TunivoDatabase,
    private val extractor: MetadataExtractor,
) {
    private val dao = db.songDao()

    val songCount: Flow<Int> = dao.observeCount()
    val recentlyPlayed: Flow<List<SongRow>> = dao.observeRecentlyPlayed(SHELF_SIZE)
    val recentlyAdded: Flow<List<SongRow>> = dao.observeRecentlyAdded(SHELF_SIZE)
    val frequentlyPlayed: Flow<List<SongRow>> = dao.observeFrequentlyPlayed(SHELF_SIZE)
    val favorites: Flow<List<SongRow>> = dao.observeFavorites(SHELF_SIZE)
    val artists: Flow<List<ArtistRow>> = dao.observeArtists()
    val albums: Flow<List<AlbumRow>> = dao.observeAlbums()
    val genres: Flow<List<GenreRow>> = dao.observeGenres()
    val notEnrichedCount: Flow<Int> = dao.observeNotEnrichedCount()

    /**
     * Local “You would like” shelf: frequently played first, then recently played, then recently
     * added — never fabricated tracks.
     */
    val forYouSuggestions: Flow<List<SongRow>> = combine(frequentlyPlayed, recentlyPlayed, recentlyAdded) { frequent, played, added ->
        val seen = LinkedHashSet<Long>()
        buildList {
            for (song in frequent + played + added) {
                if (seen.add(song.id)) add(song)
                if (size >= SHELF_SIZE) break
            }
        }
    }

    private val _deepScan = MutableStateFlow<DeepScanProgress?>(null)
    val deepScan: StateFlow<DeepScanProgress?> = _deepScan

    fun pagedSongs(source: SongSource, sort: LibrarySongSort? = null): Flow<PagingData<SongRow>> = Pager(
        config = PagingConfig(
            pageSize = PAGE_SIZE,
            prefetchDistance = PAGE_SIZE / 2,
            enablePlaceholders = false,
            initialLoadSize = PAGE_SIZE * 2,
            maxSize = PAGE_SIZE * 8,
        ),
        pagingSourceFactory = { dao.pagedRows(SongQueries.rows(source, sort)) },
    ).flow

    suspend fun songIds(source: SongSource, sort: LibrarySongSort? = null): List<Long> =
        dao.listIds(SongQueries.ids(source, sort))

    suspend fun song(id: Long): SongEntity? = dao.get(id)

    fun observeSong(id: Long): Flow<SongEntity?> = dao.observe(id)

    suspend fun songs(ids: List<Long>): List<SongEntity> {
        if (ids.isEmpty()) return emptyList()
        val byId = ids.distinct().chunked(SQLITE_VARIABLE_LIMIT).flatMap { dao.getAll(it) }.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    suspend fun setFavorite(id: Long, favorite: Boolean) = dao.setFavorite(id, favorite)

    suspend fun recordPlay(id: Long) = dao.recordPlay(id, System.currentTimeMillis())

    /** Edits are stored in TUNIVO's index only; the audio file and its tags are never rewritten. */
    suspend fun edit(id: Long, title: String, artist: String?, album: String?, albumArtist: String?, genre: String?) {
        val song = dao.get(id) ?: return
        val cleanTitle = title.trim().ifEmpty { song.title }
        val a = artist?.trim()?.ifEmpty { null }
        val al = album?.trim()?.ifEmpty { null }
        val aa = albumArtist?.trim()?.ifEmpty { null }
        val g = genre?.trim()?.ifEmpty { null }
        dao.saveUserEdit(id, cleanTitle, a, al, aa, g, SearchText.keyOf(cleanTitle, a, al, g, song.displayName))
    }

    /** Reads embedded tags for one song if that has not been done yet. */
    suspend fun enrich(id: Long): Boolean = withContext(Dispatchers.IO) {
        val song = dao.get(id) ?: return@withContext false
        if (song.enriched) return@withContext true
        val tags = extractor.read(song.uri.toUri())
        if (tags == null) {
            dao.applyTechnicalOnly(id, song.bitrate, song.sampleRate)
            return@withContext false
        }
        if (song.userEdited) {
            dao.applyTechnicalOnly(id, if (song.bitrate > 0) song.bitrate else tags.bitrate, tags.sampleRate)
        } else {
            val e = SongMapper.enrich(song, tags)
            dao.applyEnrichment(
                id, e.title, e.artist, e.album, e.albumArtist, e.genre, e.trackNumber,
                e.discNumber, e.year, e.bitrate, e.sampleRate, e.guessed, e.searchKey,
            )
        }
        true
    }

    /**
     * Reads embedded tags for every song that still lacks them, one file at a time. Optional and
     * user-started because it opens each file; useful on Android 8-10 where MediaStore omits genre.
     */
    suspend fun deepScan() = withContext(Dispatchers.IO) {
        try {
            var done = 0
            val total = dao.countNotEnriched()
            _deepScan.value = DeepScanProgress(0, total)
            while (true) {
                val ids = dao.idsNotEnriched(DEEP_SCAN_BATCH)
                if (ids.isEmpty()) break
                for (id in ids) {
                    currentCoroutineContext().ensureActive()
                    enrich(id)
                    done++
                    if (done % 10 == 0) _deepScan.value = DeepScanProgress(done, total)
                }
            }
        } finally {
            _deepScan.value = null
        }
    }

    suspend fun search(
        query: String,
        filter: SearchFilter,
        playlists: List<PlaylistRow> = emptyList(),
    ): SearchResults = withContext(Dispatchers.IO) {
        val tokens = SearchText.tokens(query)
        when (filter) {
            SearchFilter.ALL -> SearchResults(
                songs = if (tokens.isEmpty()) emptyList() else dao.listRows(SongQueries.searchSongs(tokens, null, SEARCH_LIMIT)),
                artists = if (tokens.isEmpty()) emptyList() else dao.listArtists(SongQueries.searchGroup("artist", emptyList(), ALL_GROUPS))
                    .filter { matches(it.artist, tokens) }.take(SEARCH_LIMIT),
                albums = if (tokens.isEmpty()) emptyList() else dao.listAlbums(SongQueries.searchGroup("album", emptyList(), ALL_GROUPS))
                    .filter { matches(it.album, tokens) }.take(SEARCH_LIMIT),
                playlists = filterPlaylists(playlists, tokens),
            )
            SearchFilter.SONGS -> SearchResults(songs = dao.listRows(SongQueries.searchSongs(tokens, null, SEARCH_LIMIT)))
            SearchFilter.RECENT -> {
                val since = System.currentTimeMillis() / 1000 - RECENT_WINDOW_SEC
                SearchResults(songs = dao.listRows(SongQueries.searchSongs(tokens, since, SEARCH_LIMIT)))
            }
            // Grouped results are filtered in Kotlin: SQLite's LIKE cannot ignore diacritics, and the
            // distinct artist / album / genre lists are far smaller than the song table.
            SearchFilter.ARTISTS -> SearchResults(
                artists = dao.listArtists(SongQueries.searchGroup("artist", emptyList(), ALL_GROUPS))
                    .filter { matches(it.artist, tokens) }.take(SEARCH_LIMIT),
            )
            SearchFilter.ALBUMS -> SearchResults(
                albums = dao.listAlbums(SongQueries.searchGroup("album", emptyList(), ALL_GROUPS))
                    .filter { matches(it.album, tokens) }.take(SEARCH_LIMIT),
            )
            SearchFilter.PLAYLISTS -> SearchResults(playlists = filterPlaylists(playlists, tokens))
            SearchFilter.GENRES -> SearchResults(
                genres = dao.listGenres(SongQueries.searchGroup("genre", emptyList(), ALL_GROUPS))
                    .filter { matches(it.genre, tokens) }.take(SEARCH_LIMIT),
            )
        }
    }

    private fun filterPlaylists(playlists: List<PlaylistRow>, tokens: List<String>): List<PlaylistRow> {
        if (tokens.isEmpty()) return emptyList()
        return playlists.filter { matches(it.name, tokens) }.take(SEARCH_LIMIT)
    }

    private fun matches(value: String, tokens: List<String>): Boolean {
        val normalized = SearchText.normalize(value)
        return tokens.all { it in normalized }
    }

    companion object {
        private const val ALL_GROUPS = 100_000
        const val SHELF_SIZE = 15
        const val PAGE_SIZE = 60
        const val SEARCH_LIMIT = 200
        private const val DEEP_SCAN_BATCH = 25
        private const val RECENT_WINDOW_SEC = 30L * 24 * 3600
        const val SQLITE_VARIABLE_LIMIT = 900
    }
}
