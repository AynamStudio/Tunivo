package com.tunivo.app.library

import com.tunivo.app.database.TunivoDatabase
import com.tunivo.app.database.entities.PlaylistEntity
import com.tunivo.app.models.PlaylistItem
import com.tunivo.app.models.PlaylistRow
import kotlinx.coroutines.flow.Flow

/** Playlists store references to song ids, never copies of audio files. */
class PlaylistRepository(db: TunivoDatabase) {
    private val dao = db.playlistDao()

    val playlists: Flow<List<PlaylistRow>> = dao.observePlaylists()

    fun observePlaylist(id: Long): Flow<PlaylistEntity?> = dao.observePlaylist(id)

    fun observeItems(id: Long): Flow<List<PlaylistItem>> = dao.observeItems(id)

    suspend fun create(name: String, initialSongIds: List<Long> = emptyList()): Long {
        val id = dao.insert(PlaylistEntity(name = name.trim().ifEmpty { DEFAULT_NAME }, createdAt = System.currentTimeMillis()))
        if (initialSongIds.isNotEmpty()) dao.appendSongs(id, initialSongIds)
        return id
    }

    suspend fun rename(id: Long, name: String) {
        val clean = name.trim()
        if (clean.isNotEmpty()) dao.rename(id, clean)
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun addSongs(playlistId: Long, songIds: List<Long>) {
        if (songIds.isNotEmpty()) dao.appendSongs(playlistId, songIds)
    }

    suspend fun removeEntry(playlistId: Long, entryId: Long) = dao.removeEntry(playlistId, entryId)

    suspend fun move(playlistId: Long, entryId: Long, delta: Int) = dao.moveEntry(playlistId, entryId, delta)

    /** Ids of the songs that are still in the library, in playlist order. */
    suspend fun playableSongIds(playlistId: Long): List<Long> = dao.availableSongIds(playlistId)

    companion object {
        const val DEFAULT_NAME = "New playlist"
    }
}
