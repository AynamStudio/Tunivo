package com.tunivo.app.room

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import androidx.core.net.toUri
import com.tunivo.app.core.Prefs
import com.tunivo.app.database.entities.SongEntity
import com.tunivo.app.library.ArtworkManager
import com.tunivo.app.library.LibraryRepository
import com.tunivo.app.playback.MusicPlaybackService
import com.tunivo.app.playback.PlayerController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File

enum class RoomRole { NONE, HOST, RECEIVER }

enum class RoomPhase { IDLE, STARTING, OPEN, CONNECTING, WAITING_APPROVAL, RECONNECTING, ENDED }

data class MemberUi(
    val memberId: String,
    val name: String,
    val isHost: Boolean,
    val status: String,
    val driftMs: Int? = null,
)

data class TrackUi(val id: String, val title: String, val artist: String?, val album: String?, val durationMs: Long, val artwork: Bitmap?)

data class SyncUi(
    /** True only while a drift has been measured against a synchronised clock and is within tolerance. */
    val verified: Boolean = false,
    val driftMs: Long? = null,
    val rttMs: Long = 0,
    val buffering: Boolean = false,
    val clockSynced: Boolean = false,
    /** Playback was paused on this phone while the host is playing. */
    val pausedLocally: Boolean = false,
)

data class RoomUiState(
    val role: RoomRole = RoomRole.NONE,
    val phase: RoomPhase = RoomPhase.IDLE,
    val roomName: String = "",
    val hostName: String = "",
    val maxMembers: Int = 2,
    val invitation: Invitation? = null,
    val inviteLink: String? = null,
    val qr: Bitmap? = null,
    val members: List<MemberUi> = emptyList(),
    val pending: List<PendingJoin> = emptyList(),
    val track: TrackUi? = null,
    val queueIndex: Int = 0,
    val queueSize: Int = 0,
    val hostPlaying: Boolean = false,
    /** Host: hashing the chosen song. Receiver: downloading it. */
    val preparing: Boolean = false,
    val transferPercent: Int? = null,
    val transferError: String? = null,
    val sync: SyncUi = SyncUi(),
    val readyCount: Int = 0,
    val codeLocked: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val endedReason: String? = null,
    /** The room runs on this phone's own hotspot rather than on a shared Wi-Fi network. */
    val viaHotspot: Boolean = false,
) {
    val active: Boolean get() = role != RoomRole.NONE && phase != RoomPhase.ENDED && phase != RoomPhase.IDLE
}

/**
 * Owns the one room this phone may be in, as host or receiver, and ties the networking core to the
 * app: library songs on the host, the Media3 player on both sides, Wi-Fi lock, discovery and the UI state.
 * Normal local playback is untouched unless a room is open.
 */
class RoomSessionManager(
    private val context: Context,
    private val prefs: Prefs,
    private val library: LibraryRepository,
    private val artwork: ArtworkManager,
    private val player: PlayerController,
    val network: LocalNetworkManager,
    val discovery: NetworkDiscoveryManager,
    private val hotspot: HotspotManager? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val clock = NanoClock { SystemClock.elapsedRealtimeNanos() }
    private val cacheDir = File(context.cacheDir, MusicPlaybackService.ROOM_CACHE_DIR)
    private val transfer = AudioTransferManager(cacheDir)

    /** Songs chosen on the Create Room screen before the room exists. */
    val draftSongs = MutableStateFlow<List<com.tunivo.app.models.SongRow>>(emptyList())

    /** Create Room's connection choice; kept here so it survives a trip to the song picker. */
    val draftViaHotspot = MutableStateFlow(false)

    /** An invitation link opened from outside the app (camera, browser, chat) waiting to be used. */
    val pendingInvite = MutableStateFlow<String?>(null)

    private val _state = MutableStateFlow(RoomUiState())
    val state: StateFlow<RoomUiState> = _state.asStateFlow()

    private var host: GroupHostManager? = null
    private var receiver: GroupReceiverManager? = null
    private var sync: PlaybackSyncManager? = null
    private val jobs = mutableListOf<Job>()
    private var transferJob: Job? = null
    private var retained = false

    // Host-side playback model.
    private var queue: List<SongEntity> = emptyList()
    private var currentOffer: TrackOffer? = null
    private var currentSource: TrackSource? = null
    private var roomPlaying = false
    private var scheduling = false
    private var autoStartJob: Job? = null

    // Receiver-side.
    private var readyTrackId: String? = null
    private var localPausedTicks = 0

    init {
        // A previous process may have been killed mid-room; its cached audio is never needed again.
        cacheDir.deleteRecursively()
    }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    fun dismissError() = _state.update { it.copy(error = null) }

    /** Leaves an ended room's summary screen and returns to idle. */
    fun acknowledgeEnded() {
        if (_state.value.phase == RoomPhase.ENDED) _state.value = RoomUiState()
    }

    // ---------------------------------------------------------------------------------------------
    // Host
    // ---------------------------------------------------------------------------------------------

    /** Opens a room. Returns an error message, or null on success. */
    suspend fun createRoom(roomName: String, maxMembers: Int, songIds: List<Long>, visibleNearby: Boolean, relaxedSync: Boolean = false, viaHotspot: Boolean = false): String? {
        if (_state.value.active) return "You are already in a room."
        if (songIds.isEmpty()) return "Choose a song first."
        val cappedMembers = RoomLimits.clamp(maxMembers)
        network.refresh()
        val local = network.network.value
        val address = (if (viaHotspot) local.hotspotAddress else local.address)
            ?: return if (viaHotspot) "Your hotspot is not active. Turn it on in Android settings, then try again."
            else "Connect to Wi-Fi, or turn on your phone's hotspot and have friends join it, then try again."
        _state.value = RoomUiState(role = RoomRole.HOST, phase = RoomPhase.STARTING, roomName = roomName, maxMembers = cappedMembers, preparing = true, viaHotspot = viaHotspot)
        val songs = library.songs(songIds).let { found -> songIds.mapNotNull { id -> found.firstOrNull { it.id == id } } }
        if (songs.isEmpty()) {
            _state.value = RoomUiState()
            return "Those songs are no longer in your library."
        }
        queue = songs
        val roomId = RoomCrypto.randomHex(12)
        val hostName = prefs.roomDisplayName.value
        val invitations = RoomInvitationManager()
        val manager = GroupHostManager(
            config = HostConfig(roomId, roomName, hostName, cappedMembers, syncMode = if (relaxedSync) "relaxed" else "precise"),
            invitation = invitations,
            clock = clock,
            transfer = transfer,
            sourceFor = { id -> currentSource.takeIf { currentOffer?.trackId == id } },
        )
        val port = try {
            withContext(Dispatchers.IO) { manager.start(if (viaHotspot) HOTSPOT_PORT else 0) }
        } catch (e: Exception) {
            _state.value = RoomUiState()
            return "Could not open a room on this network: ${e.message ?: "unknown error"}"
        }
        host = manager
        val invitation = invitations.build(roomId, roomName, hostName, address, port)
        player.retain(); retained = true
        network.holdWifi()
        network.startWatching()
        if (visibleNearby) discovery.advertise(roomId, roomName, hostName, port)
        _state.update {
            it.copy(
                phase = RoomPhase.OPEN, hostName = hostName, invitation = invitation, inviteLink = invitation.toLink(),
                qr = QrCode.render(invitation.toLink()), queueSize = songs.size,
            )
        }
        launchHostCollectors(manager, invitations)
        val failure = selectTrack(0, autoStart = false)
        if (failure != null) {
            closeRoom()
            return failure
        }
        return null
    }

    private fun launchHostCollectors(manager: GroupHostManager, invitations: RoomInvitationManager) {
        jobs += scope.launch {
            manager.memberStates.collect { members ->
                val hostEntry = MemberUi("host", prefs.roomDisplayName.value, isHost = true, status = "Host")
                val offerId = currentOffer?.trackId
                val ui = members.map { m ->
                    MemberUi(
                        m.memberId, m.name, false,
                        status = when {
                            !m.online -> "Disconnected"
                            m.readyTrackId == offerId && offerId != null -> if (m.buffering) "Buffering" else "Ready"
                            m.transferPercent in 1..99 -> "Receiving ${m.transferPercent}%"
                            else -> "Connected"
                        },
                        driftMs = m.driftMs,
                    )
                }
                _state.update {
                    it.copy(
                        members = listOf(hostEntry) + ui,
                        readyCount = members.count { m -> m.readyTrackId == offerId && offerId != null },
                    )
                }
            }
        }
        jobs += scope.launch { manager.pendingJoins.collect { p -> _state.update { it.copy(pending = p) } } }
        jobs += scope.launch { manager.codeJoinLocked.collect { l -> _state.update { it.copy(codeLocked = l) } } }
        jobs += scope.launch {
            manager.events.collect { event ->
                when (event) {
                    is HostEvent.MemberJoined -> notice("${event.member.name} joined")
                    is HostEvent.MemberLeft -> notice(
                        when (event.reason) {
                            "left" -> "${event.name} left the room"
                            "removed" -> "${event.name} was removed"
                            else -> "${event.name} lost connection"
                        },
                    )
                    is HostEvent.MemberReady -> if (roomPlaying && !scheduling) {
                        manager.sendTo(event.memberId, Msg.of(MsgType.PLAY, *hostTimeline(playing = true).toBody()))
                    }
                    is HostEvent.Closed -> if (event.reason == "expired") {
                        _state.update { it.copy(notice = "The room expired after its time limit.") }
                        closeRoom()
                    }
                }
            }
        }
        jobs += scope.launch { hostLoop(manager) }
    }

    private suspend fun hostLoop(manager: GroupHostManager) {
        var ticks = 0
        while (scope.isActive) {
            delay(1_000)
            ticks++
            val playing = player.isPlayingNow()
            _state.update { it.copy(hostPlaying = playing || roomPlaying) }
            if (scheduling) continue
            if (roomPlaying && player.hasEnded()) {
                onHostTrackEnded()
                continue
            }
            if (playing != roomPlaying && currentOffer != null) {
                // Started or paused from the notification, headset or lock screen: the room follows the host.
                roomPlaying = playing
                val type = if (playing) MsgType.PLAY else MsgType.PAUSE
                manager.broadcast(Msg.of(type, *hostTimeline(playing).toBody()))
            } else if (ticks % 2 == 0 && currentOffer != null) {
                manager.broadcast(Msg.of(MsgType.SYNC_UPDATE, *hostTimeline(roomPlaying).toBody()))
            }
        }
    }

    private fun hostTimeline(playing: Boolean, positionMs: Long = player.positionMs(), refNanos: Long = clock.nanos()): Timeline =
        Timeline(currentOffer?.trackId.orEmpty(), positionMs, refNanos, playing)

    private suspend fun onHostTrackEnded() {
        val index = _state.value.queueIndex
        if (index < queue.lastIndex) {
            selectTrack(index + 1, autoStart = true)
        } else {
            roomPlaying = false
            host?.broadcast(Msg.of(MsgType.PAUSE, *hostTimeline(false, positionMs = currentOffer?.durationMs ?: 0).toBody()))
            _state.update { it.copy(hostPlaying = false) }
        }
    }

    /** Makes queue entry [index] the shared track: hashes it, announces it, and loads it on the host. */
    private suspend fun selectTrack(index: Int, autoStart: Boolean): String? {
        val manager = host ?: return null
        val song = queue.getOrNull(index) ?: return null
        autoStartJob?.cancel()
        roomPlaying = false
        scheduling = false
        _state.update { it.copy(preparing = true, queueIndex = index, hostPlaying = false, error = null) }
        val built = try {
            withContext(Dispatchers.IO) { buildOffer(song) }
        } catch (e: TooLarge) {
            _state.update { it.copy(preparing = false) }
            return "\"${song.title}\" is larger than the 250 MB room limit."
        } catch (e: Exception) {
            _state.update { it.copy(preparing = false) }
            return "Couldn't read \"${song.title}\": ${e.message ?: "file unavailable"}"
        }
        currentOffer = built.first
        currentSource = built.second
        val art = built.first.artworkJpegBase64?.let { b64 -> runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() }
            ?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
        manager.setTrack(built.first)
        player.prepareSongs(listOf(song.id))
        _state.update {
            it.copy(
                preparing = false, readyCount = 0,
                track = TrackUi(built.first.trackId, song.title, song.artist, song.album, song.durationMs, art),
            )
        }
        if (autoStart) {
            autoStartJob = scope.launch {
                withTimeoutOrNull(AUTO_START_WAIT_MS) {
                    while (isActive) {
                        val members = manager.memberStates.value
                        if (members.all { it.readyTrackId == built.first.trackId }) break
                        delay(250)
                    }
                }
                startRoomPlayback(0)
            }
        }
        return null
    }

    private class TooLarge : Exception()

    private suspend fun buildOffer(song: SongEntity): Pair<TrackOffer, TrackSource> {
        val source = ContentTrackSource(context.contentResolver, song.uri.toUri())
        if (source.sizeBytes > TrackOffer.MAX_BYTES) throw TooLarge()
        val sha = AudioTransferManager.sha256Hex(source)
        val art = artworkBase64(song.id)
        val ext = song.displayName.substringAfterLast('.', "").lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,6}")) }
            ?: when (song.mimeType) {
                "audio/mpeg" -> "mp3"; "audio/flac", "audio/x-flac" -> "flac"; "audio/ogg" -> "ogg"
                "audio/mp4", "audio/aac", "audio/x-m4a" -> "m4a"; "audio/wav", "audio/x-wav" -> "wav"; else -> "audio"
            }
        val offer = TrackOffer(
            trackId = RoomCrypto.randomHex(8), title = song.title, artist = song.artist, album = song.album,
            durationMs = song.durationMs, sizeBytes = source.sizeBytes, sha256 = sha, mimeType = song.mimeType,
            extension = ext, artworkJpegBase64 = art,
        )
        return offer to source
    }

    private suspend fun artworkBase64(songId: Long): String? {
        val bitmap = artwork.load(songId, ArtworkManager.Size.LARGE) ?: return null
        val scaled = Bitmap.createScaledBitmap(bitmap, ART_PX, ART_PX, true)
        var quality = 80
        while (quality >= 40) {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            // The control channel carries this inside one frame, so it has to stay far below its 64 KB limit.
            if (out.size() <= MAX_ART_BYTES) return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            quality -= 10
        }
        return null
    }

    fun hostTogglePlay() {
        if (_state.value.role != RoomRole.HOST || host == null || currentOffer == null) return
        scope.launch {
            if (roomPlaying) {
                roomPlaying = false
                scheduling = false
                val pos = player.positionMs()
                player.pause()
                host?.broadcast(Msg.of(MsgType.PAUSE, *hostTimeline(false, pos).toBody()))
                _state.update { it.copy(hostPlaying = false) }
            } else {
                val ended = player.hasEnded()
                startRoomPlayback(if (ended) 0 else player.positionMs())
            }
        }
    }

    /** Tells everyone to start at [positionMs] a moment from now, and starts the host at the same instant. */
    private fun startRoomPlayback(positionMs: Long, type: String = MsgType.PLAY) {
        val manager = host ?: return
        val offer = currentOffer ?: return
        roomPlaying = true
        scheduling = true
        val ref = clock.nanos() + LEAD_MS * 1_000_000L
        manager.broadcast(Msg.of(type, *Timeline(offer.trackId, positionMs, ref, true).toBody()))
        _state.update { it.copy(hostPlaying = true) }
        scope.launch {
            player.pause()
            player.seekTo(positionMs)
            val wait = (ref - clock.nanos()) / 1_000_000L
            if (wait > 0) delay(wait)
            if (roomPlaying) player.play()
            // The host's player needs a moment to report that it is playing; the loop must not read that gap as a pause.
            delay(700)
            scheduling = false
        }
    }

    fun hostSeek(positionMs: Long) {
        if (_state.value.role != RoomRole.HOST || currentOffer == null) return
        val target = positionMs.coerceAtLeast(0)
        if (roomPlaying) {
            startRoomPlayback(target, MsgType.SEEK)
        } else {
            player.seekTo(target)
            host?.broadcast(Msg.of(MsgType.SEEK, *hostTimeline(false, target).toBody()))
        }
    }

    fun hostNext() = hostSkip(+1)

    fun hostPrevious() {
        if (player.positionMs() > 3_000) hostSeek(0) else hostSkip(-1)
    }

    private fun hostSkip(delta: Int) {
        val index = _state.value.queueIndex + delta
        if (_state.value.role != RoomRole.HOST || index !in queue.indices) return
        val wasPlaying = roomPlaying
        host?.broadcast(Msg.of(if (delta > 0) MsgType.NEXT else MsgType.PREVIOUS))
        scope.launch {
            player.pause()
            selectTrack(index, autoStart = wasPlaying)?.let { msg -> _state.update { it.copy(error = msg) } }
        }
    }

    /** Appends songs to the room queue. They are only transferred when they become the current track. */
    fun hostAddSongs(ids: List<Long>) {
        if (_state.value.role != RoomRole.HOST) return
        scope.launch {
            val found = library.songs(ids)
            val add = ids.mapNotNull { id -> found.firstOrNull { it.id == id } }.filter { s -> queue.none { it.id == s.id } }
            if (add.isEmpty()) return@launch
            queue = queue + add
            _state.update { it.copy(queueSize = queue.size) }
        }
    }

    fun hostPlaySongNow(id: Long) {
        if (_state.value.role != RoomRole.HOST) return
        scope.launch {
            var index = queue.indexOfFirst { it.id == id }
            if (index < 0) {
                library.song(id)?.let { queue = queue + it }
                index = queue.lastIndex
                _state.update { it.copy(queueSize = queue.size) }
            }
            if (index < 0) return@launch
            val wasPlaying = roomPlaying
            player.pause()
            selectTrack(index, autoStart = wasPlaying)?.let { msg -> _state.update { it.copy(error = msg) } }
        }
    }

    fun approve(requestId: String) = host?.approve(requestId)

    fun deny(requestId: String) = host?.deny(requestId)

    fun kick(memberId: String) = host?.kick(memberId)

    fun newInvitation() {
        val manager = host ?: return
        manager.rotateInvitation()
        val old = _state.value.invitation ?: return
        val fresh = manager.invitation.build(old.roomId, old.roomName, old.hostName, old.address, manager.port)
        _state.update { it.copy(invitation = fresh, inviteLink = fresh.toLink(), qr = QrCode.render(fresh.toLink()), codeLocked = false) }
        discovery.advertise(old.roomId, old.roomName, old.hostName, manager.port)
    }

    // ---------------------------------------------------------------------------------------------
    // Receiver
    // ---------------------------------------------------------------------------------------------

    /** Joins from a scanned QR code or an opened invitation link. Progress and failures are reported through [state]. */
    fun joinFromLink(text: String) {
        val invite = Invitation.parseLink(text)
        if (invite == null) {
            _state.update { it.copy(error = "That is not a TUNIVO invitation.") }
            return
        }
        if (invite.expiresAtEpochMs in 1 until System.currentTimeMillis()) {
            _state.update { it.copy(error = "This invitation has expired. Ask the host for a new one.") }
            return
        }
        join(JoinTarget(invite.address, invite.port, invite.token, true, prefs.roomDeviceId, prefs.roomDisplayName.value), invite.roomName, invite.hostName)
    }

    fun joinWithCode(address: String, port: Int, code: String, roomNameHint: String = "", hostHint: String = "") {
        if (!Invitation.isValidCode(code)) {
            _state.update { it.copy(error = "Enter the 6-digit code shown on the host's phone.") }
            return
        }
        join(JoinTarget(address.trim(), port, code, false, prefs.roomDeviceId, prefs.roomDisplayName.value), roomNameHint, hostHint)
    }

    private fun join(target: JoinTarget, roomName: String, hostName: String) {
        if (_state.value.active) {
            _state.update { it.copy(error = "Leave your current room first.") }
            return
        }
        _state.value = RoomUiState(role = RoomRole.RECEIVER, phase = RoomPhase.CONNECTING, roomName = roomName, hostName = hostName)
        network.startWatching()
        val manager = GroupReceiverManager(clock, socketTo = network::socketTo)
        receiver = manager
        jobs += scope.launch {
            val phaseJob = launch {
                manager.link.collect { link ->
                    _state.update {
                        when (link) {
                            LinkState.CONNECTING -> it.copy(phase = RoomPhase.CONNECTING)
                            LinkState.WAITING_FOR_HOST_APPROVAL -> it.copy(phase = RoomPhase.WAITING_APPROVAL)
                            LinkState.CONNECTED -> if (it.role == RoomRole.RECEIVER && it.phase != RoomPhase.IDLE) it.copy(phase = RoomPhase.OPEN) else it
                            LinkState.RECONNECTING -> it.copy(phase = RoomPhase.RECONNECTING)
                            else -> it
                        }
                    }
                }
            }
            val outcome = manager.join(target)
            when (outcome) {
                is JoinOutcome.Failed -> {
                    phaseJob.cancel()
                    receiver = null
                    _state.value = RoomUiState(error = outcome.userMessage)
                    if (!_state.value.active) network.stopWatching()
                }
                is JoinOutcome.Joined -> {
                    player.retain(); retained = true
                    network.holdWifi()
                    val info = outcome.info
                    _state.update {
                        it.copy(phase = RoomPhase.OPEN, roomName = info.roomName, hostName = info.hostName, maxMembers = info.maxMembers)
                    }
                    startReceiverLoops(manager)
                }
            }
        }
    }

    private fun startReceiverLoops(manager: GroupReceiverManager) {
        val adapter = object : SyncPlayer {
            override fun positionMs() = player.positionMs()
            override fun isPlaying() = player.isPlayingNow()
            override fun isBuffering() = player.isBufferingNow()
            override fun play() = player.play()
            override fun pause() = player.pause()
            override fun seekTo(positionMs: Long) = player.seekTo(positionMs).let { }
            override fun setSpeed(speed: Float) = player.setSpeed(speed)
        }
        val relaxed = manager.roomInfo.value?.syncMode == "relaxed"
        val controller = if (relaxed) DriftController(toleranceMs = 60, settleMs = 25, seekThresholdMs = 500) else DriftController()
        val engine = PlaybackSyncManager(adapter, manager.clockSync, clock, manualOffsetMs = { prefs.syncOffsetMs.value }, controller = controller)
        sync = engine
        jobs += scope.launch {
            manager.roster.collect { roster ->
                val info = manager.roomInfo.value
                val members = buildList {
                    add(MemberUi("host", info?.hostName.orEmpty(), isHost = true, status = "Host"))
                    roster.forEach { add(MemberUi(it.memberId, it.name, false, if (it.memberId == info?.memberId) "You" else "Connected")) }
                }
                _state.update { it.copy(members = members) }
            }
        }
        jobs += scope.launch {
            manager.events.collect { event ->
                when (event) {
                    is ReceiverEvent.Track -> onTrackOffered(manager, engine, event.offer)
                    is ReceiverEvent.Command -> onHostCommand(engine, event.msg)
                    is ReceiverEvent.MemberJoined -> notice("${event.name} joined")
                    is ReceiverEvent.MemberLeft -> notice("${event.name} left")
                    is ReceiverEvent.Closed -> endAsReceiver(event.reason)
                }
            }
        }
        manager.currentTrack?.let { offer -> jobs += scope.launch { onTrackOffered(manager, engine, offer) } }
        jobs += scope.launch {
            var ticks = 0
            while (isActive) {
                delay(500)
                ticks++
                val report = engine.tick()
                val behind = engine.expectsPlaying && !player.isPlayingNow() && !player.isBufferingNow()
                localPausedTicks = if (behind) localPausedTicks + 1 else 0
                val pausedLocally = localPausedTicks >= 4
                _state.update {
                    it.copy(
                        sync = SyncUi(report.synced && !pausedLocally, report.driftMs, report.rttMs, report.buffering, manager.clockSync.isSynced, pausedLocally),
                        hostPlaying = engine.expectsPlaying,
                    )
                }
                if (ticks % 4 == 0 && readyTrackId != null) {
                    manager.send(
                        Msg.of(
                            MsgType.SYNC_UPDATE,
                            "driftMs" to report.driftMs?.toInt(), "rttMs" to report.rttMs.toInt(), "buffering" to report.buffering,
                        ),
                    )
                }
            }
        }
    }

    private fun onHostCommand(engine: PlaybackSyncManager, msg: Msg) {
        if (msg.type == MsgType.NEXT || msg.type == MsgType.PREVIOUS) return
        val timeline = Timeline.from(msg, playing = if (msg.type == MsgType.PAUSE) false else if (msg.type == MsgType.PLAY) true else null) ?: return
        val ready = readyTrackId == timeline.trackId
        engine.onTimeline(timeline, trackReady = ready, refresh = msg.type == MsgType.SYNC_UPDATE)
    }

    private fun onTrackOffered(manager: GroupReceiverManager, engine: PlaybackSyncManager, offer: TrackOffer) {
        if (readyTrackId == offer.trackId) {
            // Re-announced after a reconnect: nothing to download, but the host needs to hear we are ready again.
            manager.send(Msg.of(MsgType.TRACK_READY, "trackId" to offer.trackId))
            return
        }
        transferJob?.cancel()
        engine.stop()
        readyTrackId = null
        localPausedTicks = 0
        val art = offer.artworkJpegBase64?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }
        val bitmap = art?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        _state.update {
            it.copy(
                track = TrackUi(offer.trackId, offer.title, offer.artist, offer.album, offer.durationMs, bitmap),
                transferPercent = 0, transferError = null, sync = SyncUi(clockSynced = manager.clockSync.isSynced),
                hostPlaying = false,
            )
        }
        transferJob = scope.launch {
            var lastSent = -1
            try {
                val file = withContext(Dispatchers.IO) {
                    transfer.fetch(offer, connect = { manager.openDataLink() }, onProgress = { done, total ->
                        val pct = (done * 100 / total).toInt()
                        _state.update { it.copy(transferPercent = pct) }
                        if (pct / 5 != lastSent / 5) {
                            lastSent = pct
                            manager.send(Msg.of(MsgType.TRANSFER_PROGRESS, "trackId" to offer.trackId, "percent" to pct))
                        }
                    })
                }
                player.loadRoomTrack(file, offer.trackId, offer.title, offer.artist, offer.album, offer.durationMs, art)
                val prepared = withTimeoutOrNull(READY_TIMEOUT_MS) {
                    player.state.first { it.mediaId == MusicPlaybackService.ROOM_PREFIX + offer.trackId && it.isReady }
                }
                if (prepared == null) {
                    _state.update { it.copy(transferError = "This phone could not decode the shared song.") }
                    return@launch
                }
                readyTrackId = offer.trackId
                _state.update { it.copy(transferPercent = null) }
                manager.send(Msg.of(MsgType.TRACK_READY, "trackId" to offer.trackId))
                engine.trackBecameReady()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(transferError = e.message ?: "Transfer failed") }
            }
        }
    }

    /** Called from the UI after headphones were unplugged or playback was paused by hand. */
    fun resumeFollowingHost() {
        sync?.resync()
        localPausedTicks = 0
    }

    fun retryTransfer() {
        val r = receiver ?: return
        val e = sync ?: return
        r.currentTrack?.let { onTrackOffered(r, e, it) }
    }

    private fun endAsReceiver(reason: String) {
        val message = when (reason) {
            "host_closed" -> "The host closed the room."
            "removed" -> "The host removed you from the room."
            "expired" -> "The room expired."
            else -> "The connection to the host was lost."
        }
        teardown()
        _state.value = RoomUiState(role = RoomRole.RECEIVER, phase = RoomPhase.ENDED, endedReason = message)
    }

    // ---------------------------------------------------------------------------------------------
    // Shared
    // ---------------------------------------------------------------------------------------------

    fun setSyncOffset(ms: Int) {
        prefs.setSyncOffsetMs(ms)
    }

    /** Leaves (receiver) or closes (host) the room. */
    fun leave() {
        when (_state.value.role) {
            RoomRole.RECEIVER -> receiver?.leave()
            RoomRole.HOST -> Unit
            RoomRole.NONE -> Unit
        }
        closeRoom()
    }

    private fun closeRoom() {
        teardown()
        _state.value = RoomUiState()
    }

    /**
     * Ends everything this manager owns when the user removes TUNIVO from Recent Apps: the room (host or
     * receiver), every socket, discovery, the app-created hotspot, the Wi-Fi lock and the temporary audio
     * cache. Safe to call repeatedly and when nothing is running. Songs, playlists and settings are untouched.
     */
    fun shutdown() {
        runCatching { closeRoom() }
        runCatching { scope.coroutineContext.cancelChildren() }
        runCatching { hotspot?.stop() }
        runCatching { discovery.stopDiscovery() }
        runCatching { discovery.stopAdvertising() }
        runCatching { network.releaseWifi() }
        runCatching { network.stopWatching() }
        draftSongs.value = emptyList()
        draftViaHotspot.value = false
        pendingInvite.value = null
        _state.value = RoomUiState()
        runCatching { cacheDir.deleteRecursively() }
    }

    private fun teardown() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        transferJob?.cancel()
        autoStartJob?.cancel()
        host?.stop()
        host = null
        receiver?.leave()
        receiver = null
        sync?.stop()
        sync = null
        discovery.stopAdvertising()
        hotspot?.stop()
        network.releaseWifi()
        network.stopWatching()
        if (retained) {
            player.release()
            retained = false
        }
        currentOffer = null
        currentSource = null
        queue = emptyList()
        roomPlaying = false
        scheduling = false
        readyTrackId = null
        if (_state.value.role == RoomRole.RECEIVER) player.stopAndClear()
        scope.launch(Dispatchers.IO) { transfer.prune(null) }
    }

    private fun notice(text: String) = _state.update { it.copy(notice = text) }

    companion object {
        /** Tried first in hotspot mode so a friend can join with only the code, without any discovery. */
        const val HOTSPOT_PORT = 47821

        /** How far ahead of "now" a scheduled start is placed so every receiver gets the message before the instant arrives. */
        const val LEAD_MS = 1_200L
        private const val AUTO_START_WAIT_MS = 20_000L
        private const val READY_TIMEOUT_MS = 10_000L
        private const val ART_PX = 256
        private const val MAX_ART_BYTES = 36 * 1024
    }
}
