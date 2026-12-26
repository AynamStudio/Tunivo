package com.tunivo.app.ui

import com.tunivo.app.models.SongSource

enum class Tab(val label: String) {
    Home("Home"),
    Library("Library"),
    Search("Search"),
    Room("Room"),
    Settings("Settings"),
}

/** Screens pushed on top of the tab content. */
sealed interface Route {
    data class SongList(val title: String, val subtitle: String?, val source: SongSource) : Route
    data class Playlist(val id: Long) : Route
    data object RoomHub : Route
    data object RoomCreate : Route
    data object RoomJoin : Route
    data object RoomScan : Route
    data class RoomPickSongs(val forActiveRoom: Boolean) : Route
    data object Storage : Route
    data object Diagnostics : Route
    data object About : Route
    data object PrivacyPolicy : Route
    data object Licenses : Route
    data object ReleaseNotes : Route
    data object Lyrics : Route
    data object Themes : Route
}
