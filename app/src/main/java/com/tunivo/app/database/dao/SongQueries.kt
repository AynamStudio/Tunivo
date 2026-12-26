package com.tunivo.app.database.dao

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.tunivo.app.library.LibrarySongSort
import com.tunivo.app.models.SongSource

/** Builds the SQL for every [SongSource] in one place so the list, the queue and tests agree. */
object SongQueries {
    const val ROW_COLUMNS = "id, title, artist, album, durationMs, metadataGuessed, favorite"

    private const val ALBUM_ORDER = "discNumber, trackNumber, title"
    private const val ARTIST_ORDER = "album COLLATE NOCASE, discNumber, trackNumber, title"

    fun rows(source: SongSource, sort: LibrarySongSort? = null): SupportSQLiteQuery =
        build("SELECT $ROW_COLUMNS", source, sort)

    fun ids(source: SongSource, sort: LibrarySongSort? = null): SupportSQLiteQuery =
        build("SELECT id", source, sort)

    /** Resolves the ORDER BY clause for sortable library sources. */
    fun orderFor(source: SongSource, sort: LibrarySongSort?): String {
        val defaultOrder = when (source) {
            SongSource.All -> LibrarySongSort.DEFAULT.sqlOrder
            SongSource.Favorites -> LibrarySongSort.NAME_AZ.sqlOrder
            SongSource.RecentlyAdded -> LibrarySongSort.RECENTLY_ADDED.sqlOrder
            SongSource.RecentlyPlayed -> LibrarySongSort.RECENTLY_PLAYED.sqlOrder
            is SongSource.Album -> ALBUM_ORDER
            is SongSource.Artist -> ARTIST_ORDER
            is SongSource.Genre -> LibrarySongSort.NAME_AZ.sqlOrder
            is SongSource.Playlist -> error("Playlists are ordered by their entries; use PlaylistDao")
        }
        return when (source) {
            is SongSource.Album, is SongSource.Artist, is SongSource.Genre, is SongSource.Playlist -> defaultOrder
            else -> sort?.sqlOrder ?: defaultOrder
        }
    }

    private fun build(select: String, source: SongSource, sort: LibrarySongSort?): SupportSQLiteQuery {
        val args = ArrayList<Any>(2)
        val where = when (source) {
            SongSource.All -> null
            SongSource.Favorites -> "favorite = 1"
            SongSource.RecentlyAdded -> null
            SongSource.RecentlyPlayed -> "lastPlayedAt > 0"
            is SongSource.Album -> {
                args += source.album
                args += source.artist.orEmpty()
                "album = ? COLLATE NOCASE AND COALESCE(albumArtist, artist, '') = ? COLLATE NOCASE"
            }
            is SongSource.Artist -> {
                args += source.artist
                "artist = ? COLLATE NOCASE"
            }
            is SongSource.Genre -> {
                args += source.genre
                "genre = ? COLLATE NOCASE"
            }
            is SongSource.Playlist -> error("Playlists are ordered by their entries; use PlaylistDao")
        }
        val order = orderFor(source, sort)
        val sql = buildString {
            append(select).append(" FROM songs")
            if (where != null) append(" WHERE ").append(where)
            append(" ORDER BY ").append(order)
        }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    /**
     * Builds a search over `searchKey`, which already contains title, artist, album, genre and
     * file name. Every whitespace separated token must match (AND), partial matches allowed.
     */
    fun searchSongs(tokens: List<String>, recentSinceSec: Long?, limit: Int): SupportSQLiteQuery {
        val args = ArrayList<Any>()
        val where = StringBuilder()
        tokens.forEach { token ->
            if (where.isNotEmpty()) where.append(" AND ")
            where.append("searchKey LIKE ? ESCAPE '\\'")
            args += "%${escapeLike(token)}%"
        }
        if (recentSinceSec != null) {
            if (where.isNotEmpty()) where.append(" AND ")
            where.append("dateAddedSec >= ?")
            args += recentSinceSec
        }
        val order = if (recentSinceSec != null) "dateAddedSec DESC" else "title COLLATE NOCASE"
        val sql = "SELECT $ROW_COLUMNS FROM songs" +
            (if (where.isNotEmpty()) " WHERE $where" else "") +
            " ORDER BY $order LIMIT $limit"
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun searchGroup(column: String, tokens: List<String>, limit: Int): SupportSQLiteQuery {
        require(column in setOf("artist", "album", "genre"))
        val args = ArrayList<Any>()
        val where = StringBuilder("$column IS NOT NULL AND $column != ''")
        tokens.forEach { token ->
            where.append(" AND $column LIKE ? ESCAPE '\\'")
            args += "%${escapeLike(token)}%"
        }
        val sql = when (column) {
            "artist" -> "SELECT artist AS artist, MIN(id) AS artSongId, COUNT(*) AS trackCount, " +
                "COUNT(DISTINCT album) AS albumCount FROM songs WHERE $where GROUP BY artist COLLATE NOCASE " +
                "ORDER BY artist COLLATE NOCASE LIMIT $limit"
            "album" -> "SELECT MIN(album) AS album, MIN(COALESCE(albumArtist, artist)) AS artist, " +
                "MIN(id) AS artSongId, COUNT(*) AS trackCount FROM songs WHERE $where " +
                "GROUP BY album COLLATE NOCASE, COALESCE(albumArtist, artist, '') COLLATE NOCASE " +
                "ORDER BY album COLLATE NOCASE LIMIT $limit"
            else -> "SELECT MIN(genre) AS genre, MIN(id) AS artSongId, COUNT(*) AS trackCount " +
                "FROM songs WHERE $where GROUP BY genre COLLATE NOCASE ORDER BY genre COLLATE NOCASE LIMIT $limit"
        }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
