package com.tunivo.app.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.tunivo.app.core.Prefs
import com.tunivo.app.library.LibraryRepository
import com.tunivo.app.models.SavedSession
import com.tunivo.app.models.SongSource
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class QueueEntry(val index: Int, val songId: Long, val title: String, val artist: String?)

data class PlaybackUiState(
    val connected: Boolean = false,
    val songId: Long? = null,
    val mediaId: String? = null,
    val isReady: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val queue: List<QueueEntry> = emptyList(),
    val queueIndex: Int = 0,
) {
    val hasMedia: Boolean get() = songId != null
}

/**
 * UI-side handle to the playback service. It connects when the app is visible and releases the
 * connection when the app is hidden, so the service (and the player) only live while something is
 * playing or the UI is open.
 */
class PlayerController(
    private val context: Context,
    private val prefs: Prefs,
    private val library: LibraryRepository,
) {
    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errors: SharedFlow<String> = _errors

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val listener = ControllerListener()
    private var pendingStart: ((MediaController) -> Unit)? = null

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            publish(c)
            pendingStart?.let { start ->
                pendingStart = null
                start(c)
            }
        }, MoreExecutors.directExecutor())
    }

    private var retainCount = 0

    /** Keeps the connection alive while the UI is hidden (a room session needs to keep following the host). */
    fun retain() {
        retainCount++
        connect()
    }

    fun release() {
        if (retainCount > 0) retainCount--
    }

    /** Drops every hold and the connection to the playback service, for when the whole app is being closed. */
    fun shutdown() {
        retainCount = 0
        runCatching { stopAndClear() }
        disconnect()
    }

    fun disconnect() {
        if (retainCount > 0) return
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        controller = null
        future = null
        pendingStart = null
        _state.value = PlaybackUiState()
    }

    /** Current position, read on demand by whichever UI is showing a progress bar. */
    fun positionMs(): Long = controller?.currentPosition?.coerceAtLeast(0) ?: 0L

    fun bufferedMs(): Long = controller?.bufferedPosition?.coerceAtLeast(0) ?: 0L

    val savedSession: SavedSession? get() = prefs.loadSession()

    // ---- starting playback --------------------------------------------------------------

    fun playSongs(ids: List<Long>, startIndex: Int, shuffle: Boolean = false) {
        if (ids.isEmpty()) return
        val start: (MediaController) -> Unit = { c ->
            val window = QueueManager.window(ids, startIndex)
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(window.ids.map(MediaItems::reference), window.startIndex, 0L)
            c.prepare()
            c.play()
        }
        val c = controller
        if (c != null) start(c) else pendingStart = start
    }

    /** Resolves [source] to ids and starts the song with id [startId], if given. */
    suspend fun playSource(source: SongSource, startId: Long? = null, shuffle: Boolean = false, ids: List<Long>? = null) {
        val list = ids ?: library.songIds(source)
        if (list.isEmpty()) return
        val index = when {
            startId != null -> list.indexOf(startId).coerceAtLeast(0)
            shuffle -> list.indices.random()
            else -> 0
        }
        playSongs(list, index, shuffle)
    }

    /** Loads songs without starting them; used by a room host that starts playback at a scheduled instant. */
    fun prepareSongs(ids: List<Long>) {
        if (ids.isEmpty()) return
        val start: (MediaController) -> Unit = { c ->
            c.shuffleModeEnabled = false
            c.setMediaItems(ids.map(MediaItems::reference), 0, 0L)
            c.prepare()
            c.pause()
        }
        val c = controller
        if (c != null) start(c) else pendingStart = start
    }

    /** Loads the verified room track from the app cache, paused, ready to be started by the sync engine. */
    fun loadRoomTrack(file: java.io.File, trackId: String, title: String, artist: String?, album: String?, durationMs: Long, artwork: ByteArray?) {
        val start: (MediaController) -> Unit = { c ->
            val meta = MediaMetadata.Builder()
                .setTitle(title).setArtist(artist).setAlbumTitle(album)
                .setDurationMs(durationMs.takeIf { it > 0 })
                .setIsPlayable(true).setIsBrowsable(false)
            if (artwork != null) meta.setArtworkData(artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            val item = MediaItem.Builder()
                .setMediaId(MusicPlaybackService.ROOM_PREFIX + trackId)
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(android.net.Uri.fromFile(file)).build())
                .setMediaMetadata(meta.build())
                .build()
            c.shuffleModeEnabled = false
            c.setMediaItems(listOf(item), 0, 0L)
            c.prepare()
            c.pause()
        }
        val c = controller
        if (c != null) start(c) else pendingStart = start
    }

    fun resumeSavedSession() {
        val saved = prefs.loadSession() ?: return
        val start: (MediaController) -> Unit = { c ->
            c.setMediaItems(saved.songIds.map(MediaItems::reference), saved.index, saved.positionMs)
            c.prepare()
            c.play()
        }
        val c = controller
        if (c != null) start(c) else pendingStart = start
    }

    fun playNext(ids: List<Long>) = controller?.let { QueueManager.playNext(it, ids) }

    fun addToQueue(ids: List<Long>) = controller?.let { QueueManager.append(it, ids) }

    fun removeFromQueue(index: Int) = controller?.let { QueueManager.remove(it, index) }

    fun moveInQueue(from: Int, to: Int) = controller?.let { QueueManager.move(it, from, to) }

    fun skipTo(index: Int) {
        controller?.let {
            it.seekToDefaultPosition(index)
            it.play()
        }
    }

    // ---- transport ----------------------------------------------------------------------

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun play() {
        controller?.play()
    }

    fun pause() {
        controller?.pause()
    }

    fun isPlayingNow(): Boolean = controller?.isPlaying == true

    fun isBufferingNow(): Boolean = controller?.playbackState == Player.STATE_BUFFERING

    fun hasEnded(): Boolean = controller?.playbackState == Player.STATE_ENDED

    fun setSpeed(speed: Float) {
        controller?.setPlaybackParameters(PlaybackParameters(speed))
    }

    fun next() = controller?.seekToNextMediaItem()

    fun previous() = controller?.seekToPrevious()

    fun seekTo(positionMs: Long) = controller?.seekTo(positionMs)

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun stopAndClear() {
        controller?.let {
            it.stop()
            it.clearMediaItems()
        }
    }

    /** Routes playback to a specific output device id, or back to the system default when null. */
    fun setPreferredOutput(deviceId: Int?) {
        val args = Bundle().apply { putInt(MusicPlaybackService.ARG_DEVICE_ID, deviceId ?: MusicPlaybackService.NO_DEVICE) }
        controller?.sendCustomCommand(SessionCommand(MusicPlaybackService.COMMAND_PREFERRED_OUTPUT, Bundle.EMPTY), args)
    }

    // ---- state mirroring ----------------------------------------------------------------

    private fun publish(c: Player, rebuildQueue: Boolean = true) {
        val item = c.currentMediaItem
        val count = c.mediaItemCount
        _state.update {
            PlaybackUiState(
                connected = true,
                songId = item?.mediaId?.toLongOrNull(),
                mediaId = item?.mediaId,
                isReady = c.playbackState == Player.STATE_READY,
                title = item?.mediaMetadata?.title?.toString(),
                artist = item?.mediaMetadata?.artist?.toString(),
                album = item?.mediaMetadata?.albumTitle?.toString(),
                durationMs = c.duration.takeIf { it > 0 } ?: item?.mediaMetadata?.durationMs ?: 0L,
                isPlaying = c.isPlaying,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                shuffle = c.shuffleModeEnabled,
                repeatMode = c.repeatMode,
                hasNext = c.hasNextMediaItem(),
                hasPrevious = c.hasPreviousMediaItem(),
                queue = if (rebuildQueue || it.queue.size != count) {
                    List(count) { i ->
                        val m = c.getMediaItemAt(i)
                        QueueEntry(i, m.mediaId.toLongOrNull() ?: 0L, m.mediaMetadata.title?.toString().orEmpty(), m.mediaMetadata.artist?.toString())
                    }
                } else {
                    it.queue
                },
                queueIndex = c.currentMediaItemIndex,
            )
        }
    }

    private inner class ControllerListener : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(
            player,
            rebuildQueue = events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_PLAYLIST_METADATA_CHANGED, Player.EVENT_MEDIA_METADATA_CHANGED),
        )

        override fun onPlayerError(error: PlaybackException) {
            val name = controller?.currentMediaItem?.mediaMetadata?.title ?: "this song"
            val reason = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "the file is missing"
                PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "Tunivo no longer has access to it"
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> "the file looks corrupted"
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "this device cannot decode the format"
                else -> "playback failed"
            }
            _errors.tryEmit("Couldn't play $name: $reason. Skipping.")
        }
    }
}
