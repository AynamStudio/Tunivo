package com.tunivo.app.database.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One indexed audio file. Only metadata is stored; the audio itself always stays where the
 * user keeps it and is played through [uri].
 *
 * Columns are split in three groups: scanner-owned (re-written when the file changes),
 * user-owned (never touched by the scanner) and lazily-enriched (filled by [com.tunivo.app.library.MetadataExtractor]).
 */
@Entity(
    tableName = "songs",
    indices = [
        Index(value = ["title"]),
        Index(value = ["dateAddedSec"]),
        Index(value = ["lastPlayedAt"]),
    ],
)
data class SongEntity(
    @PrimaryKey val id: Long,
    val uri: String,
    /** [SOURCE_MEDIASTORE] or [SOURCE_SAF]. */
    val source: Int,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val title: String,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val genre: String?,
    val durationMs: Long,
    val trackNumber: Int,
    val discNumber: Int,
    val year: Int,
    val mimeType: String?,
    val sizeBytes: Long,
    val bitrate: Int,
    val sampleRate: Int,
    val displayName: String,
    val folder: String?,
    val albumId: Long,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    /** True when title/artist were inferred from the file name rather than read from tags. */
    val metadataGuessed: Boolean,
    /** True once the user changed title/artist/album/genre; the scanner then keeps those fields. */
    val userEdited: Boolean,
    /** True once embedded tags were read with MediaMetadataRetriever. */
    val enriched: Boolean,
    /** Lower-cased, diacritic-free concatenation used by search. */
    val searchKey: String,
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0,
    val favorite: Boolean = false,
) {
    companion object {
        const val SOURCE_MEDIASTORE = 0
        const val SOURCE_SAF = 1
    }
}
