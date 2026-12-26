package com.tunivo.app.database.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery
import com.tunivo.app.database.entities.SongEntity
import com.tunivo.app.models.AlbumRow
import com.tunivo.app.models.ArtistRow
import com.tunivo.app.models.GenreRow
import com.tunivo.app.models.ScanStamp
import com.tunivo.app.models.SongRow
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    // ---- paged / raw lists -------------------------------------------------------------

    @RawQuery(observedEntities = [SongEntity::class])
    fun pagedRows(query: SupportSQLiteQuery): PagingSource<Int, SongRow>

    @RawQuery(observedEntities = [SongEntity::class])
    suspend fun listRows(query: SupportSQLiteQuery): List<SongRow>

    @RawQuery(observedEntities = [SongEntity::class])
    suspend fun listIds(query: SupportSQLiteQuery): List<Long>

    @RawQuery
    suspend fun listArtists(query: SupportSQLiteQuery): List<ArtistRow>

    @RawQuery
    suspend fun listAlbums(query: SupportSQLiteQuery): List<AlbumRow>

    @RawQuery
    suspend fun listGenres(query: SupportSQLiteQuery): List<GenreRow>

    // ---- home shelves -----------------------------------------------------------------

    @Query(
        "SELECT ${SongQueries.ROW_COLUMNS} FROM songs WHERE lastPlayedAt > 0 " +
            "ORDER BY lastPlayedAt DESC LIMIT :limit",
    )
    fun observeRecentlyPlayed(limit: Int): Flow<List<SongRow>>

    @Query("SELECT ${SongQueries.ROW_COLUMNS} FROM songs ORDER BY dateAddedSec DESC, id DESC LIMIT :limit")
    fun observeRecentlyAdded(limit: Int): Flow<List<SongRow>>

    @Query(
        "SELECT ${SongQueries.ROW_COLUMNS} FROM songs WHERE playCount > 0 " +
            "ORDER BY playCount DESC, lastPlayedAt DESC LIMIT :limit",
    )
    fun observeFrequentlyPlayed(limit: Int): Flow<List<SongRow>>

    @Query("SELECT ${SongQueries.ROW_COLUMNS} FROM songs WHERE favorite = 1 ORDER BY title LIMIT :limit")
    fun observeFavorites(limit: Int): Flow<List<SongRow>>

    @Query(
        "SELECT artist AS artist, MIN(id) AS artSongId, COUNT(*) AS trackCount, " +
            "COUNT(DISTINCT album) AS albumCount FROM songs WHERE artist IS NOT NULL AND artist != '' " +
            "GROUP BY artist COLLATE NOCASE ORDER BY artist COLLATE NOCASE",
    )
    fun observeArtists(): Flow<List<ArtistRow>>

    @Query(
        "SELECT MIN(album) AS album, MIN(COALESCE(albumArtist, artist)) AS artist, MIN(id) AS artSongId, " +
            "COUNT(*) AS trackCount FROM songs WHERE album IS NOT NULL AND album != '' " +
            "GROUP BY album COLLATE NOCASE, COALESCE(albumArtist, artist, '') COLLATE NOCASE " +
            "ORDER BY album COLLATE NOCASE",
    )
    fun observeAlbums(): Flow<List<AlbumRow>>

    @Query(
        "SELECT MIN(genre) AS genre, MIN(id) AS artSongId, COUNT(*) AS trackCount FROM songs " +
            "WHERE genre IS NOT NULL AND genre != '' GROUP BY genre COLLATE NOCASE ORDER BY genre COLLATE NOCASE",
    )
    fun observeGenres(): Flow<List<GenreRow>>

    @Query("SELECT COUNT(*) FROM songs")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM songs WHERE enriched = 0")
    suspend fun countNotEnriched(): Int

    @Query("SELECT COUNT(*) FROM songs WHERE enriched = 0")
    fun observeNotEnrichedCount(): Flow<Int>

    // ---- point lookups ----------------------------------------------------------------

    @Query("SELECT * FROM songs WHERE id = :id")
    suspend fun get(id: Long): SongEntity?

    @Query("SELECT * FROM songs WHERE id = :id")
    fun observe(id: Long): Flow<SongEntity?>

    @Query("SELECT * FROM songs WHERE id IN (:ids)")
    suspend fun getAll(ids: List<Long>): List<SongEntity>

    @Query("SELECT id FROM songs WHERE enriched = 0 ORDER BY id LIMIT :limit")
    suspend fun idsNotEnriched(limit: Int): List<Long>

    // ---- scanning ---------------------------------------------------------------------

    @Query("SELECT id, dateModifiedSec, sizeBytes, displayName, folder FROM songs WHERE source = :source")
    suspend fun stamps(source: Int): List<ScanStamp>

    @Query("SELECT * FROM songs WHERE id IN (:ids)")
    suspend fun existing(ids: List<Long>): List<SongEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(songs: List<SongEntity>)

    @Query("DELETE FROM songs WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM songs WHERE source = :source")
    suspend fun deleteBySource(source: Int)

    @Query("SELECT displayName || '|' || sizeBytes FROM songs WHERE source = 0")
    suspend fun mediaStoreFingerprints(): List<String>

    @Query("SELECT id FROM songs WHERE source = 1 AND uri LIKE :prefix || '%'")
    suspend fun idsForUriPrefix(prefix: String): List<Long>

    // ---- user state -------------------------------------------------------------------

    @Query("UPDATE songs SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE songs SET lastPlayedAt = :now, playCount = playCount + 1 WHERE id = :id")
    suspend fun recordPlay(id: Long, now: Long)

    @Query(
        "UPDATE songs SET title = :title, artist = :artist, album = :album, genre = :genre, " +
            "albumArtist = :albumArtist, metadataGuessed = 0, userEdited = 1, searchKey = :searchKey WHERE id = :id",
    )
    suspend fun saveUserEdit(
        id: Long,
        title: String,
        artist: String?,
        album: String?,
        albumArtist: String?,
        genre: String?,
        searchKey: String,
    )

    @Query(
        "UPDATE songs SET title = :title, artist = :artist, album = :album, albumArtist = :albumArtist, " +
            "genre = :genre, trackNumber = :trackNumber, discNumber = :discNumber, year = :year, " +
            "bitrate = :bitrate, sampleRate = :sampleRate, metadataGuessed = :guessed, enriched = 1, " +
            "searchKey = :searchKey WHERE id = :id AND userEdited = 0",
    )
    suspend fun applyEnrichment(
        id: Long,
        title: String,
        artist: String?,
        album: String?,
        albumArtist: String?,
        genre: String?,
        trackNumber: Int,
        discNumber: Int,
        year: Int,
        bitrate: Int,
        sampleRate: Int,
        guessed: Boolean,
        searchKey: String,
    )

    @Query("UPDATE songs SET bitrate = :bitrate, sampleRate = :sampleRate, enriched = 1 WHERE id = :id")
    suspend fun applyTechnicalOnly(id: Long, bitrate: Int, sampleRate: Int)

    @Transaction
    suspend fun replaceChunked(deleteIds: List<Long>, songs: List<SongEntity>) {
        deleteIds.chunked(500).forEach { deleteByIds(it) }
        if (songs.isNotEmpty()) upsert(songs)
    }
}
