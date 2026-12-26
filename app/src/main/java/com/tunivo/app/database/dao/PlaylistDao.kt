package com.tunivo.app.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.tunivo.app.database.entities.PlaylistEntity
import com.tunivo.app.database.entities.PlaylistEntryEntity
import com.tunivo.app.models.PlaylistItem
import com.tunivo.app.models.PlaylistRow
import kotlinx.coroutines.flow.Flow

@Dao
abstract class PlaylistDao {
    @Query(
        "SELECT p.id AS id, p.name AS name, COUNT(e.entryId) AS trackCount, " +
            "(SELECT s.id FROM playlist_entries e2 JOIN songs s ON s.id = e2.songId " +
            "WHERE e2.playlistId = p.id ORDER BY e2.position LIMIT 1) AS artSongId " +
            "FROM playlists p LEFT JOIN playlist_entries e ON e.playlistId = p.id " +
            "GROUP BY p.id ORDER BY p.name COLLATE NOCASE",
    )
    abstract fun observePlaylists(): Flow<List<PlaylistRow>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    abstract fun observePlaylist(id: Long): Flow<PlaylistEntity?>

    @Query(
        "SELECT e.entryId AS entryId, e.position AS position, e.songId AS songId, " +
            "s.id AS s_id, s.title AS s_title, s.artist AS s_artist, s.album AS s_album, " +
            "s.durationMs AS s_durationMs, s.metadataGuessed AS s_metadataGuessed, s.favorite AS s_favorite " +
            "FROM playlist_entries e LEFT JOIN songs s ON s.id = e.songId " +
            "WHERE e.playlistId = :playlistId ORDER BY e.position",
    )
    abstract fun observeItems(playlistId: Long): Flow<List<PlaylistItem>>

    @Query("SELECT songId FROM playlist_entries e WHERE playlistId = :playlistId ORDER BY position")
    abstract suspend fun songIds(playlistId: Long): List<Long>

    @Query(
        "SELECT e.songId FROM playlist_entries e JOIN songs s ON s.id = e.songId " +
            "WHERE e.playlistId = :playlistId ORDER BY e.position",
    )
    abstract suspend fun availableSongIds(playlistId: Long): List<Long>

    @Insert
    abstract suspend fun insert(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    abstract suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_entries WHERE playlistId = :playlistId")
    abstract suspend fun maxPosition(playlistId: Long): Int

    @Insert
    abstract suspend fun insertEntries(entries: List<PlaylistEntryEntity>)

    @Query("SELECT * FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position")
    abstract suspend fun entries(playlistId: Long): List<PlaylistEntryEntity>

    @Query("DELETE FROM playlist_entries WHERE entryId = :entryId")
    abstract suspend fun deleteEntry(entryId: Long)

    @Query("UPDATE playlist_entries SET position = :position WHERE entryId = :entryId")
    abstract suspend fun setPosition(entryId: Long, position: Int)

    @Transaction
    open suspend fun appendSongs(playlistId: Long, songIds: List<Long>) {
        var next = maxPosition(playlistId) + 1
        insertEntries(songIds.map { PlaylistEntryEntity(playlistId = playlistId, songId = it, position = next++) })
    }

    @Transaction
    open suspend fun removeEntry(playlistId: Long, entryId: Long) {
        deleteEntry(entryId)
        compact(playlistId)
    }

    @Transaction
    open suspend fun moveEntry(playlistId: Long, entryId: Long, delta: Int) {
        val list = entries(playlistId).toMutableList()
        val from = list.indexOfFirst { it.entryId == entryId }
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (from < 0 || from == to) return
        list.add(to, list.removeAt(from))
        list.forEachIndexed { index, entry -> if (entry.position != index) setPosition(entry.entryId, index) }
    }

    private suspend fun compact(playlistId: Long) {
        entries(playlistId).forEachIndexed { index, entry ->
            if (entry.position != index) setPosition(entry.entryId, index)
        }
    }
}
