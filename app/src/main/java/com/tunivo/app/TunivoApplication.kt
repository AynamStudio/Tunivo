package com.tunivo.app

import android.app.Application
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.tunivo.app.bluetooth.BluetoothFallbackManager
import com.tunivo.app.core.Prefs
import com.tunivo.app.ui.theme.AppearanceStore
import com.tunivo.app.database.TunivoDatabase
import com.tunivo.app.library.ArtworkManager
import com.tunivo.app.library.LibraryRepository
import com.tunivo.app.library.MetadataExtractor
import com.tunivo.app.library.MusicScanner
import com.tunivo.app.library.PlaylistRepository
import com.tunivo.app.lyrics.LocalLyricsDataSource
import com.tunivo.app.lyrics.LyricsCache
import com.tunivo.app.lyrics.LyricsRepository
import com.tunivo.app.lyrics.RemoteLyricsDataSource
import com.tunivo.app.performance.CacheManager
import com.tunivo.app.performance.MemoryManager
import com.tunivo.app.performance.PerformanceMonitor
import com.tunivo.app.playback.PlayerController
import com.tunivo.app.room.HotspotManager
import com.tunivo.app.room.HotspotState
import com.tunivo.app.room.LocalNetworkManager
import com.tunivo.app.room.NetworkDiscoveryManager
import com.tunivo.app.room.RoomSessionManager
import com.tunivo.app.update.AndroidPackageInspector
import com.tunivo.app.update.ApkInstaller
import com.tunivo.app.update.ApkIntegrityVerifier
import com.tunivo.app.update.DeviceRegistrar
import com.tunivo.app.update.HttpUpdateApi
import com.tunivo.app.update.MandatoryLock
import com.tunivo.app.update.NotificationPermissionState
import com.tunivo.app.update.UpdateAnalytics
import com.tunivo.app.update.UpdateChecker
import com.tunivo.app.update.UpdateConfig
import com.tunivo.app.update.UpdateDownloader
import com.tunivo.app.update.UpdateManager
import com.tunivo.app.update.UpdateNotificationManager
import com.tunivo.app.update.UpdatePolicyGate
import com.tunivo.app.update.UpdatePreferences
import com.tunivo.app.update.UpdateRepository
import com.tunivo.app.update.UpdateWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

/**
 * Hand-written service locator. A DI framework would add start-up work and APK size for a
 * graph of a dozen objects, so everything is created lazily on first use.
 */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Set when the song index had to be rebuilt because the database could not be opened. */
    @Volatile var databaseRecovered: Boolean = false
        private set

    val prefs: Prefs by lazy { Prefs(context) }
    val appearance: AppearanceStore by lazy { AppearanceStore(context).also { it.start(appScope) } }
    val perf: PerformanceMonitor by lazy { PerformanceMonitor() }

    val database: TunivoDatabase by lazy { openDatabase() }
    val extractor: MetadataExtractor by lazy { MetadataExtractor(context) }
    val library: LibraryRepository by lazy { LibraryRepository(database, extractor) }
    val playlists: PlaylistRepository by lazy { PlaylistRepository(database) }
    val scanner: MusicScanner by lazy { MusicScanner(context, database, prefs, perf, extractor) }
    val artwork: ArtworkManager by lazy { ArtworkManager(context) { database } }
    val cache: CacheManager by lazy { CacheManager(context, database, artwork) }
    val memory: MemoryManager by lazy { MemoryManager(artwork) }
    val player: PlayerController by lazy { PlayerController(context, prefs, library) }
    val lyricsCache: LyricsCache by lazy { LyricsCache(context) }
    val lyrics: LyricsRepository by lazy {
        val cache = lyricsCache
        LyricsRepository(
            local = LocalLyricsDataSource(context, cache),
            remote = RemoteLyricsDataSource(context),
            cache = cache,
            onlineEnabled = { appearance.snapshot.value.onlineLyricsEnabled },
        )
    }
    val bluetooth: BluetoothFallbackManager by lazy { BluetoothFallbackManager(context) }
    private val localNetworkLazy = lazy { LocalNetworkManager(context) }
    private val discoveryLazy = lazy { NetworkDiscoveryManager(context) }
    private val hotspotLazy = lazy { HotspotManager(context, localNetwork).also(::keepPlaybackServiceWhileHotspotRuns) }
    private val roomLazy = lazy { RoomSessionManager(context, prefs, library, artwork, player, localNetwork, discovery, hotspot) }
    val localNetwork: LocalNetworkManager get() = localNetworkLazy.value
    val discovery: NetworkDiscoveryManager get() = discoveryLazy.value
    val hotspot: HotspotManager get() = hotspotLazy.value
    val room: RoomSessionManager get() = roomLazy.value

    // ---- update management -------------------------------------------------------------------------

    /** Separate from [appScope] so that stopping every restricted operation never cancels the update system itself. */
    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile var uiVisible: Boolean = false

    val updateConfig: UpdateConfig by lazy { UpdateConfig.fromBuildConfig() }
    val updatePrefs: UpdatePreferences by lazy { UpdatePreferences(context.getSharedPreferences(UpdatePreferences.FILE, Context.MODE_PRIVATE), updateConfig) }
    /**
     * A lock may end only if the installed package is signed by the official TUNIVO identity: a non-empty signer set
     * that is contained in the pinned production certificate set when the build supplies one. Without a pinned value
     * (development builds) any signer that Android reports for this package is accepted, since an update cannot be
     * installed over a differently signed app anyway.
     */
    private fun installedIdentityIsOfficial(): Boolean {
        val signers = packageInspector.installedSigners()
        if (signers.isEmpty()) return false
        val pinned = updateConfig.officialCertSha256
        return pinned.isEmpty() || pinned.containsAll(signers)
    }

    private fun notificationPermissionState(): NotificationPermissionState =
        if (androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) NotificationPermissionState.GRANTED else NotificationPermissionState.DENIED

    val packageInspector: AndroidPackageInspector by lazy { AndroidPackageInspector(context) }
    val updateGate: UpdatePolicyGate by lazy { UpdatePolicyGate(
            prefs = updatePrefs,
            installedVersionCode = packageInspector::installedVersionCode,
            onActivated = ::onMandatoryLockActivated,
            installedIdentityIsOfficial = ::installedIdentityIsOfficial,
        ) }
    private val updateRepository by lazy {
        UpdateRepository(HttpUpdateApi(updateConfig, "TUNIVO-Android/${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"), updateConfig)
    }
    private val updateAnalytics by lazy { UpdateAnalytics(updatePrefs, updateRepository, packageInspector) }
    val updateManager: UpdateManager by lazy {
        UpdateManager(
            prefs = updatePrefs,
            gate = updateGate,
            checker = UpdateChecker(updateRepository, updatePrefs, updateGate, packageInspector, updateConfig),
            analytics = updateAnalytics,
            downloader = UpdateDownloader(java.io.File(context.filesDir, "updates"), updateConfig),
            verifier = ApkIntegrityVerifier(packageInspector, updateConfig),
            installer = ApkInstaller(context),
            notifier = UpdateNotificationManager(context),
            registrar = DeviceRegistrar(updatePrefs, updateRepository, packageInspector, updateConfig, ::notificationPermissionState),
            inspector = packageInspector,
            scope = updateScope,
            isUiVisible = { uiVisible },
        )
    }

    /** Applied at process start: a lock that was saved earlier must stop restricted work before anything can start it. */
    fun enforceMandatoryUpdateIfLocked() = updateGate.enforceIfLocked()

    private fun onMandatoryLockActivated(lock: MandatoryLock) {
        holdScope.launch {
            stopAllOperations(cancelNotifications = false)
        }
    }

    /** True once the developer-support card has been shown in this app session, so it never repeats within one. */
    @Volatile var supportPromptShown: Boolean = false

    /**
     * Android only tells a service, not an activity, that the user swiped the app away. While a hotspot made by
     * TUNIVO is running there may be no room yet, so the playback service is kept bound to make sure its
     * task-removed callback exists and can switch the hotspot off.
     */
    private fun keepPlaybackServiceWhileHotspotRuns(manager: HotspotManager) {
        var held = false
        holdScope.launch {
            manager.state.collect { state ->
                val needed = state is HotspotState.Starting || state is HotspotState.Active
                if (needed && !held) { player.retain(); held = true }
                if (!needed && held) { player.release(); held = false }
            }
        }
    }

    private val holdScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Stops every TUNIVO-owned background operation. Called when the user removes the app from Recent Apps.
     * Idempotent, never throws, never touches music files, playlists, favourites or settings, and keeps the
     * process-wide scopes usable so a relaunch in the same process starts clean.
     */
    fun shutdownForTaskRemoval() = stopAllOperations(cancelNotifications = true)

    /**
     * Ends the room, sockets, discovery, the TUNIVO hotspot, Wi-Fi locks and playback. Shared by task removal and by
     * the mandatory-update lock. [cancelNotifications] is false for the lock so the update notice can stay.
     */
    private fun stopAllOperations(cancelNotifications: Boolean) {
        if (roomLazy.isInitialized()) runCatching { room.shutdown() }
        if (hotspotLazy.isInitialized()) runCatching { hotspot.stop() }
        if (discoveryLazy.isInitialized()) runCatching { discovery.stopDiscovery(); discovery.stopAdvertising() }
        if (localNetworkLazy.isInitialized()) runCatching { localNetwork.releaseWifi(); localNetwork.stopWatching() }
        runCatching { player.shutdown() }
        runCatching { appScope.coroutineContext.cancelChildren() }
        if (cancelNotifications) runCatching { NotificationManagerCompat.from(context).cancelAll() }
    }

    private fun openDatabase(): TunivoDatabase {
        val first = TunivoDatabase.create(context)
        return try {
            first.openHelper.writableDatabase
            first
        } catch (e: Exception) {
            // Migration failure or corruption: the index is rebuildable from MediaStore, so start clean.
            runCatching { first.close() }
            context.deleteDatabase(TunivoDatabase.FILE_NAME)
            databaseRecovered = true
            TunivoDatabase.create(context)
        }
    }
}

class TunivoApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.enforceMandatoryUpdateIfLocked()
        container.memory.register(this)
        container.appScope.launch(Dispatchers.IO) { container.database }
        container.appScope.launch(Dispatchers.IO) { runCatching { UpdateWorker.schedule(this@TunivoApplication) } }
    }
}
