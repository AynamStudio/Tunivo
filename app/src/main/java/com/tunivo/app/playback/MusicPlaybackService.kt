package com.tunivo.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.tunivo.app.AppContainer
import com.tunivo.app.MainActivity
import com.tunivo.app.TunivoApplication
import com.tunivo.app.core.Prefs
import com.tunivo.app.models.SavedSession
import com.tunivo.app.update.GateState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Owns the ExoPlayer and the media session. Media3 supplies the notification, lock-screen
 * controls, headset buttons and foreground-service handling; this class only wires TUNIVO's
 * library into it.
 */
@OptIn(UnstableApi::class)
class MusicPlaybackService : MediaSessionService() {
    private lateinit var container: AppContainer
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    private var playRequestedAt = 0L
    private var playCountRunnable: Runnable? = null
    private var consecutiveErrors = 0

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.K_NOISY) player.setHandleAudioBecomingNoisy(container.prefs.pauseWhenNoisy.value)
    }

    override fun onCreate() {
        super.onCreate()
        container = (application as TunivoApplication).container
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(container.prefs.pauseWhenNoisy.value)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(PlayerListener())
        container.prefs.registerListener(prefsListener)

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setCallback(SessionCallback())
            .setBitmapLoader(ArtworkBitmapLoader(container.artwork, scope))
            .setSessionActivity(openApp)
            .build()

        // A mandatory update ends playback here too, so it cannot continue (or be restarted from a headset,
        // the lock screen or another app) while the app is locked, even if no screen is open.
        scope.launch {
            container.updateGate.state.collect { if (it is GateState.Locked) stopForMandatoryUpdate() }
        }
    }

    private val locked: Boolean get() = container.updateGate.isLocked

    private fun stopForMandatoryUpdate() {
        cancelPlayCount()
        player.stop()
        player.clearMediaItems()
        pauseAllPlayersAndStopSelf()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = if (locked) null else session

    /**
     * The user swiped TUNIVO out of Recent Apps. Playback and every TUNIVO-owned background operation end here.
     * The queue and position are saved first (that is the user's own data), then the room, sockets, hotspot,
     * locks and notifications are shut down and the player is stopped and emptied. This is a normal, supported
     * callback: no process is killed and nothing is deleted from the user's library.
     *
     * Not delivered: a force stop from system settings, a low-memory kill or a reboot. In those cases Android
     * ends the process (and with it every socket, lock and hotspot reservation) without calling the app, and the
     * temporary room cache is cleared on the next start.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        cancelPlayCount()
        persistSession()
        container.shutdownForTaskRemoval()
        player.stop()
        player.clearMediaItems()
        pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        persistSession()
        cancelPlayCount()
        session?.release()
        session = null
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun persistSession() {
        val count = player.mediaItemCount
        if (count == 0) return
        val ids = (0 until count).mapNotNull { player.getMediaItemAt(it).mediaId.toLongOrNull() }
        if (ids.size != count) return
        container.prefs.saveSession(
            SavedSession(ids, player.currentMediaItemIndex.coerceIn(0, ids.lastIndex), player.currentPosition.coerceAtLeast(0)),
        )
    }

    /** A play is counted after half the track or 30 seconds of uninterrupted listening. */
    private fun schedulePlayCount() {
        cancelPlayCount()
        val item = player.currentMediaItem ?: return
        val id = item.mediaId.toLongOrNull() ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: PLAY_COUNT_MS
        val delay = minOf(PLAY_COUNT_MS, duration / 2).coerceAtLeast(2_000L)
        val runnable = Runnable { scope.launch { container.library.recordPlay(id) } }
        playCountRunnable = runnable
        handler.postDelayed(runnable, delay)
    }

    private fun cancelPlayCount() {
        playCountRunnable?.let(handler::removeCallbacks)
        playCountRunnable = null
    }

    private inner class PlayerListener : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            persistSession()
            if (player.isPlaying) schedulePlayCount()
            mediaItem?.mediaId?.toLongOrNull()?.let { id -> scope.launch { container.library.enrich(id) } }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady && locked) { stopForMandatoryUpdate(); return }
            if (playWhenReady) playRequestedAt = SystemClock.elapsedRealtime()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                consecutiveErrors = 0
                if (playRequestedAt > 0) {
                    container.perf.onPlaybackStart(SystemClock.elapsedRealtime() - playRequestedAt)
                    playRequestedAt = 0
                }
                schedulePlayCount()
            } else {
                cancelPlayCount()
                persistSession()
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) persistSession()
        }

        override fun onPlayerError(error: PlaybackException) {
            // Missing, corrupted or unsupported file: move on instead of getting stuck on one track.
            consecutiveErrors++
            if (player.hasNextMediaItem() && consecutiveErrors < MAX_SKIPS) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(COMMAND_PREFERRED_OUTPUT, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            if (locked) return Futures.immediateFailedFuture(UnsupportedOperationException("Tunivo must be updated"))
            val future = SettableFuture.create<MutableList<MediaItem>>()
            scope.launch {
                try {
                    future.set(resolve(mediaItems).toMutableList())
                } catch (e: Exception) {
                    future.setException(e)
                }
            }
            return future
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            if (locked) return Futures.immediateFailedFuture(UnsupportedOperationException("Tunivo must be updated"))
            val saved = container.prefs.loadSession()
                ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Nothing to resume"))
            val future = SettableFuture.create<MediaItemsWithStartPosition>()
            scope.launch {
                try {
                    val items = resolve(saved.songIds.map(MediaItems::reference))
                    if (items.isEmpty()) {
                        future.setException(UnsupportedOperationException("Saved songs are gone"))
                    } else {
                        val index = saved.index.coerceIn(0, items.lastIndex)
                        future.set(MediaItemsWithStartPosition(items, index, saved.positionMs))
                    }
                } catch (e: Exception) {
                    future.setException(e)
                }
            }
            return future
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == COMMAND_PREFERRED_OUTPUT) {
                val deviceId = args.getInt(ARG_DEVICE_ID, NO_DEVICE)
                val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                val device: AudioDeviceInfo? = if (deviceId == NO_DEVICE) {
                    null
                } else {
                    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == deviceId }
                }
                player.setPreferredAudioDevice(device)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
    }

    private suspend fun resolve(items: List<MediaItem>): List<MediaItem> {
        val wanted = items.map { it.mediaId.toLongOrNull() }
        val resolved = container.library.songs(wanted.filterNotNull()).associateBy { it.id }
        return items.mapIndexedNotNull { index, item ->
            when {
                item.localConfiguration != null -> item
                item.mediaId.startsWith(ROOM_PREFIX) -> roomItem(item)
                else -> wanted[index]?.let { resolved[it] }?.let(MediaItems::playable)
            }
        }
    }

    /** Room tracks are only ever played from the room cache; any other location is refused. */
    private fun roomItem(item: MediaItem): MediaItem? {
        val uri = item.requestMetadata.mediaUri ?: return null
        val root = java.io.File(cacheDir, ROOM_CACHE_DIR).canonicalFile
        val file = runCatching { java.io.File(requireNotNull(uri.path)).canonicalFile }.getOrNull() ?: return null
        if (uri.scheme != "file" || file.parentFile != root || !file.isFile) return null
        return item.buildUpon().setUri(uri).build()
    }

    companion object {
        const val ROOM_PREFIX = "room:"
        const val ROOM_CACHE_DIR = "room"
        const val COMMAND_PREFERRED_OUTPUT = "com.tunivo.app.PREFERRED_OUTPUT"
        const val ARG_DEVICE_ID = "device_id"
        const val NO_DEVICE = -1
        private const val PLAY_COUNT_MS = 30_000L
        private const val MAX_SKIPS = 5
    }
}
