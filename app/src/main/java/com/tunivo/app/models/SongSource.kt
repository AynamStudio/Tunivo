package com.tunivo.app.models

/** Describes a list of songs so that screens, paging and the queue can share one definition. */
sealed interface SongSource {
    data object All : SongSource
    data object Favorites : SongSource
    data object RecentlyAdded : SongSource
    data object RecentlyPlayed : SongSource
    data class Album(val album: String, val artist: String?) : SongSource
    data class Artist(val artist: String) : SongSource
    data class Genre(val genre: String) : SongSource
    data class Playlist(val id: Long) : SongSource
}
