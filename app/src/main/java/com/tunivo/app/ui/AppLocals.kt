package com.tunivo.app.ui

import androidx.compose.runtime.compositionLocalOf
import com.tunivo.app.AppContainer
import com.tunivo.app.models.SongRow

val LocalContainer = compositionLocalOf<AppContainer> { error("AppContainer not provided") }

/** Handlers every screen needs without threading them through each composable. */
class UiActions(
    val openSongMenu: (SongRow) -> Unit,
    val navigate: (Route) -> Unit,
    val back: () -> Unit,
    val openNowPlaying: () -> Unit,
    val requestMediaAccess: () -> Unit,
    val pickFolder: () -> Unit,
    val requestBluetoothPermission: () -> Unit,
    val openLibraryPlaylists: () -> Unit = {},
    val openSearch: () -> Unit = {},
)

val LocalActions = compositionLocalOf<UiActions> { error("UiActions not provided") }
