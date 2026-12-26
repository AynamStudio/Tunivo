package com.tunivo.app.models

import androidx.room.ColumnInfo
import androidx.room.Embedded

/** Lightweight projection used by every list so rows never carry columns they do not draw. */
data class SongRow(
    val id: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val metadataGuessed: Boolean,
    val favorite: Boolean,
)

data class AlbumRow(
    val album: String,
    val artist: String?,
    /** A song of this album, used to look up artwork. */
    val artSongId: Long,
    val trackCount: Int,
)

data class ArtistRow(
    val artist: String,
    val artSongId: Long,
    val trackCount: Int,
    val albumCount: Int,
)

data class GenreRow(
    val genre: String,
    val artSongId: Long,
    val trackCount: Int,
)

data class PlaylistRow(
    val id: Long,
    val name: String,
    val trackCount: Int,
    /** Any available song of the playlist, for artwork. */
    val artSongId: Long?,
)

/** A playlist slot; [song] is null when the referenced file is no longer indexed. */
data class PlaylistItem(
    val entryId: Long,
    val position: Int,
    val songId: Long,
    @Embedded(prefix = "s_") val song: SongRow?,
)

/** Stamp used to detect added / modified / removed files without reading the files. */
data class ScanStamp(
    val id: Long,
    @ColumnInfo(name = "dateModifiedSec") val dateModifiedSec: Long,
    @ColumnInfo(name = "sizeBytes") val sizeBytes: Long,
    @ColumnInfo(name = "displayName") val displayName: String,
    @ColumnInfo(name = "folder") val folder: String?,
)

/** The queue and position persisted between process lifetimes. */
data class SavedSession(val songIds: List<Long>, val index: Int, val positionMs: Long)
