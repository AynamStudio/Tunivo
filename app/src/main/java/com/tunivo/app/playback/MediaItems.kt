package com.tunivo.app.playback

import androidx.core.net.toUri
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.tunivo.app.database.entities.SongEntity

/** Conversions between database songs and Media3 items. */
object MediaItems {
    const val ART_SCHEME = "tunivo-art"

    fun artworkUri(songId: Long): Uri = "$ART_SCHEME://$songId".toUri()

    /** A controller only needs to send ids; the service resolves them to playable items. */
    fun reference(songId: Long): MediaItem = MediaItem.Builder().setMediaId(songId.toString()).build()

    fun playable(song: SongEntity): MediaItem = MediaItem.Builder()
        .setMediaId(song.id.toString())
        .setUri(song.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(song.title)
                .setArtist(song.artist)
                .setAlbumTitle(song.album)
                .setArtworkUri(artworkUri(song.id))
                .setDurationMs(song.durationMs.takeIf { it > 0 })
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build(),
        )
        .build()
}
