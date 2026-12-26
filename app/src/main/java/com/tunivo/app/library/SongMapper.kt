package com.tunivo.app.library

import com.tunivo.app.core.SearchText
import com.tunivo.app.database.entities.SongEntity

/** Pure functions that build and merge [SongEntity] values; kept free of Android types for testing. */
object SongMapper {

    /**
     * Builds the entity for a MediaStore row. [existing] carries over everything the scanner does
     * not own: play statistics, favourites, user edits and already-enriched metadata.
     */
    fun fromMediaStore(row: MediaStoreAudio, existing: SongEntity?): SongEntity {
        val contentUnchanged = existing != null &&
            existing.dateModifiedSec == row.dateModifiedSec && existing.sizeBytes == row.sizeBytes
        if (existing != null && contentUnchanged && (existing.enriched || existing.userEdited)) {
            return existing.copy(
                uri = row.uri.toString(),
                displayName = row.displayName,
                folder = row.folder,
                albumId = row.albumId,
                dateAddedSec = row.dateAddedSec,
            )
        }
        val resolved = MetadataResolver.resolve(row.title, row.artist, row.displayName)
        val album = MetadataResolver.clean(row.album)
        val albumArtist = MetadataResolver.clean(row.albumArtist)
        val genre = MetadataResolver.clean(row.genre)
        val edited = existing?.takeIf { it.userEdited }
        val title = edited?.title ?: resolved.title
        val artist = if (edited != null) edited.artist else resolved.artist
        val finalAlbum = if (edited != null) edited.album else album
        val finalAlbumArtist = if (edited != null) edited.albumArtist else albumArtist
        val finalGenre = if (edited != null) edited.genre else genre
        return SongEntity(
            id = row.id,
            uri = row.uri.toString(),
            source = SongEntity.SOURCE_MEDIASTORE,
            title = title,
            artist = artist,
            album = finalAlbum,
            albumArtist = finalAlbumArtist,
            genre = finalGenre,
            durationMs = row.durationMs,
            trackNumber = row.trackNumber,
            discNumber = row.discNumber,
            year = row.year,
            mimeType = row.mimeType,
            sizeBytes = row.sizeBytes,
            bitrate = row.bitrate,
            sampleRate = 0,
            displayName = row.displayName,
            folder = row.folder,
            albumId = row.albumId,
            dateAddedSec = row.dateAddedSec,
            dateModifiedSec = row.dateModifiedSec,
            metadataGuessed = edited == null && resolved.guessed,
            userEdited = edited != null,
            enriched = false,
            searchKey = SearchText.keyOf(title, artist, finalAlbum, finalGenre, row.displayName),
            lastPlayedAt = existing?.lastPlayedAt ?: 0L,
            playCount = existing?.playCount ?: 0,
            favorite = existing?.favorite ?: false,
        )
    }

    /** Result of merging embedded tags into a song; null fields mean "leave unchanged". */
    data class Enriched(
        val title: String,
        val artist: String?,
        val album: String?,
        val albumArtist: String?,
        val genre: String?,
        val trackNumber: Int,
        val discNumber: Int,
        val year: Int,
        val bitrate: Int,
        val sampleRate: Int,
        val guessed: Boolean,
        val searchKey: String,
    )

    /**
     * Embedded tags win over values guessed from the file name and fill gaps, but never replace
     * values that came from the platform index or from the user.
     */
    fun enrich(song: SongEntity, tags: EmbeddedTags): Enriched {
        val tagTitle = MetadataResolver.clean(tags.title)
        val takeTags = song.metadataGuessed
        val title = if (takeTags && tagTitle != null) tagTitle else song.title
        val artist = if (takeTags && tags.artist != null) tags.artist else song.artist ?: tags.artist
        val guessed = song.metadataGuessed && !(tagTitle != null && takeTags)
        val album = song.album ?: tags.album
        val albumArtist = song.albumArtist ?: tags.albumArtist
        val genre = song.genre ?: tags.genre
        return Enriched(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            genre = genre,
            trackNumber = if (song.trackNumber > 0) song.trackNumber else tags.trackNumber,
            discNumber = if (song.discNumber > 0) song.discNumber else tags.discNumber,
            year = if (song.year > 0) song.year else tags.year,
            bitrate = if (song.bitrate > 0) song.bitrate else tags.bitrate,
            sampleRate = if (song.sampleRate > 0) song.sampleRate else tags.sampleRate,
            guessed = guessed,
            searchKey = SearchText.keyOf(title, artist, album, genre, song.displayName),
        )
    }

    /** Builds an entity for a file found through the folder picker, where tags are the only source. */
    fun fromDocument(
        id: Long,
        uri: String,
        displayName: String,
        mimeType: String?,
        sizeBytes: Long,
        modifiedSec: Long,
        folder: String?,
        tags: EmbeddedTags?,
        existing: SongEntity?,
    ): SongEntity {
        val resolved = MetadataResolver.resolve(tags?.title, tags?.artist, displayName)
        val album = MetadataResolver.clean(tags?.album)
        val genre = MetadataResolver.clean(tags?.genre)
        val edited = existing?.takeIf { it.userEdited }
        val title = edited?.title ?: resolved.title
        val artist = if (edited != null) edited.artist else resolved.artist
        val finalAlbum = if (edited != null) edited.album else album
        val finalGenre = if (edited != null) edited.genre else genre
        return SongEntity(
            id = id,
            uri = uri,
            source = SongEntity.SOURCE_SAF,
            title = title,
            artist = artist,
            album = finalAlbum,
            albumArtist = if (edited != null) edited.albumArtist else tags?.albumArtist,
            genre = finalGenre,
            durationMs = tags?.durationMs ?: 0L,
            trackNumber = tags?.trackNumber ?: 0,
            discNumber = tags?.discNumber ?: 0,
            year = tags?.year ?: 0,
            mimeType = mimeType ?: tags?.mimeType,
            sizeBytes = sizeBytes,
            bitrate = tags?.bitrate ?: 0,
            sampleRate = tags?.sampleRate ?: 0,
            displayName = displayName,
            folder = folder,
            albumId = 0L,
            dateAddedSec = existing?.dateAddedSec ?: (System.currentTimeMillis() / 1000),
            dateModifiedSec = modifiedSec,
            metadataGuessed = edited == null && resolved.guessed,
            userEdited = edited != null,
            enriched = true,
            searchKey = SearchText.keyOf(title, artist, finalAlbum, finalGenre, displayName),
            lastPlayedAt = existing?.lastPlayedAt ?: 0L,
            playCount = existing?.playCount ?: 0,
            favorite = existing?.favorite ?: false,
        )
    }
}
