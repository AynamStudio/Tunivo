package com.tunivo.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.tunivo.app.AppContainer
import com.tunivo.app.ui.components.MiniPlayer
import com.tunivo.app.ui.components.TunivoBottomBar
import com.tunivo.app.ui.splash.SplashScreen
import com.tunivo.app.ui.components.SongActionsHost
import com.tunivo.app.ui.components.SongActionsState
import com.tunivo.app.ui.home.HomeScreen
import com.tunivo.app.ui.library.LibraryScreen
import com.tunivo.app.ui.library.PlaylistScreen
import com.tunivo.app.ui.library.SongListScreen
import com.tunivo.app.ui.lyrics.LyricsScreen
import com.tunivo.app.ui.player.NowPlayingScreen
import com.tunivo.app.ui.search.SearchScreen
import com.tunivo.app.ui.room.RoomCreateScreen
import com.tunivo.app.ui.room.RoomHubScreen
import com.tunivo.app.ui.room.RoomJoinScreen
import com.tunivo.app.ui.room.RoomScanScreen
import com.tunivo.app.ui.room.SongPickerScreen
import com.tunivo.app.ui.about.AboutScreen
import com.tunivo.app.ui.about.LicensesScreen
import com.tunivo.app.ui.about.PrivacyPolicyScreen
import com.tunivo.app.ui.about.SupportPromptHost
import com.tunivo.app.ui.settings.DiagnosticsScreen
import com.tunivo.app.ui.settings.SettingsScreen
import com.tunivo.app.ui.settings.ThemesScreen
import com.tunivo.app.ui.settings.StorageScreen
import com.tunivo.app.ui.update.ReleaseNotesScreen

class AppCallbacks(
    val requestMediaAccess: () -> Unit,
    val pickFolder: () -> Unit,
    val requestBluetoothPermission: () -> Unit,
)

private fun Tab.icon(): ImageVector = when (this) {
    Tab.Home -> Icons.Rounded.Home
    Tab.Library -> Icons.Rounded.LibraryMusic
    Tab.Search -> Icons.Rounded.Search
    Tab.Room -> Icons.Rounded.Groups
    Tab.Settings -> Icons.Rounded.Settings
}

@Composable
fun TunivoApp(container: AppContainer, vm: MainViewModel, hasMediaPermission: Boolean, callbacks: AppCallbacks) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var showSplash by rememberSaveable { mutableStateOf(true) }
    val routes = remember { mutableStateListOf<Route>() }
    var nowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    val songActions = remember { SongActionsState() }
    val snackbar = remember { SnackbarHostState() }
    var pendingMessage by remember { mutableStateOf<String?>(null) }
    val playback by container.player.state.collectAsState()

    val ui = remember(callbacks) {
        UiActions(
            openSongMenu = { songActions.menuSongId = it.id },
            navigate = { route ->
                when (route) {
                    Route.RoomHub -> {
                        tab = Tab.Room
                        // Hub is the Room tab itself — drop any leftover hub route.
                        routes.removeAll { it == Route.RoomHub }
                    }
                    Route.RoomCreate, Route.RoomJoin, Route.RoomScan, is Route.RoomPickSongs -> {
                        tab = Tab.Room
                        routes.removeAll { it == Route.RoomHub }
                        if (routes.lastOrNull() != route) routes.add(route)
                    }
                    else -> routes.add(route)
                }
            },
            back = { if (routes.isNotEmpty()) routes.removeAt(routes.lastIndex) },
            openNowPlaying = { nowPlayingOpen = true },
            requestMediaAccess = callbacks.requestMediaAccess,
            pickFolder = callbacks.pickFolder,
            requestBluetoothPermission = callbacks.requestBluetoothPermission,
            openLibraryPlaylists = {
                routes.clear()
                tab = Tab.Library
            },
            openSearch = {
                routes.clear()
                tab = Tab.Search
            },
        )
    }

    LaunchedEffect(pendingMessage) {
        pendingMessage?.let { snackbar.showSnackbar(it); pendingMessage = null }
    }
    LaunchedEffect(Unit) {
        container.room.pendingInvite.collect { link ->
            if (link != null) {
                container.room.pendingInvite.value = null
                tab = Tab.Room
                routes.clear()
                if (routes.lastOrNull() != Route.RoomJoin) routes.add(Route.RoomJoin)
                container.room.joinFromLink(link)
            }
        }
    }
    LaunchedEffect(Unit) {
        container.player.errors.collect { snackbar.showSnackbar(it) }
    }
    LaunchedEffect(Unit) {
        if (container.databaseRecovered) snackbar.showSnackbar("The library index could not be opened and was rebuilt. Playlists and favorites were reset.")
    }

    BackHandler(enabled = nowPlayingOpen) { nowPlayingOpen = false }
    BackHandler(enabled = !nowPlayingOpen && routes.isNotEmpty()) { routes.removeAt(routes.lastIndex) }
    BackHandler(enabled = !nowPlayingOpen && routes.isEmpty() && tab != Tab.Home) { tab = Tab.Home }

    CompositionLocalProvider(LocalContainer provides container, LocalActions provides ui) {
        if (showSplash) {
            SplashScreen(onFinished = { showSplash = false })
            return@CompositionLocalProvider
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0),
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!showSplash) {
                    Column {
                        if (playback.hasMedia) {
                            MiniPlayer(playback, container.player, onOpen = { nowPlayingOpen = true })
                        }
                        TunivoBottomBar(selected = tab, onSelect = { routes.clear(); tab = it })
                    }
                }
            },
        ) { padding ->
            val content = PaddingValues(bottom = padding.calculateBottomPadding(), top = padding.calculateTopPadding())
            val route = routes.lastOrNull()
            val back = { if (routes.isNotEmpty()) routes.removeAt(routes.lastIndex); Unit }
            val message: (String) -> Unit = { msg -> pendingMessage = msg }
            when (route) {
                null -> when (tab) {
                    Tab.Home -> HomeScreen(vm, hasMediaPermission, content)
                    Tab.Library -> LibraryScreen(vm, content)
                    Tab.Search -> SearchScreen(content)
                    Tab.Room -> RoomHubScreen(onBack = null, contentPadding = content)
                    Tab.Settings -> SettingsScreen(vm, hasMediaPermission, content)
                }
                is Route.SongList -> SongListScreen(route, back, content)
                is Route.Playlist -> PlaylistScreen(route.id, vm, back, content)
                Route.RoomHub -> RoomHubScreen(back, content)
                Route.RoomCreate -> RoomCreateScreen(back, content)
                Route.RoomJoin -> RoomJoinScreen(back, content)
                Route.RoomScan -> RoomScanScreen(back, content)
                is Route.RoomPickSongs -> SongPickerScreen(route.forActiveRoom, back, content)
                Route.Themes -> ThemesScreen(back, content)
                Route.Storage -> StorageScreen(back, message, content)
                Route.Diagnostics -> DiagnosticsScreen(back, content)
                Route.About -> AboutScreen(back)
                Route.PrivacyPolicy -> PrivacyPolicyScreen(back)
                Route.Licenses -> LicensesScreen(back)
                Route.ReleaseNotes -> {
                    val update by container.updateManager.ui.collectAsState()
                    ReleaseNotesScreen(update.knownRelease, back)
                }
                Route.Lyrics -> LyricsScreen(back, content)
            }
            SongActionsHost(songActions, vm, message)
        }
        val roomState by container.room.state.collectAsState()
        val folders by container.prefs.folders.collectAsState()
        val updateUi by container.updateManager.ui.collectAsState()
        SupportPromptHost(
            container = container,
            setupDone = hasMediaPermission || folders.isNotEmpty(),
            roomActive = roomState.active || updateUi.optionalPrompt != null,
            onOpenAbout = { routes.clear(); tab = Tab.Settings; routes.add(Route.About) },
        )
        AnimatedVisibility(
            visible = nowPlayingOpen,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
                NowPlayingScreen(vm, onClose = { nowPlayingOpen = false })
            }
        }
    }
}
