package com.tunivo.app.room

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

data class JoinTarget(
    val address: String,
    val port: Int,
    /** The invitation token (QR / link) or the six-digit code. */
    val secret: String,
    val usesToken: Boolean,
    val deviceId: String,
    val deviceName: String,
)

data class RosterEntry(val memberId: String, val name: String)

data class RoomInfo(val roomId: String, val roomName: String, val hostName: String, val memberId: String, val maxMembers: Int, val syncMode: String = "precise")

sealed interface JoinOutcome {
    data class Joined(val info: RoomInfo) : JoinOutcome
    data class Failed(val reason: String, val userMessage: String) : JoinOutcome
}

enum class LinkState { IDLE, CONNECTING, WAITING_FOR_HOST_APPROVAL, CONNECTED, RECONNECTING, CLOSED }

sealed interface ReceiverEvent {
    data class Track(val offer: TrackOffer) : ReceiverEvent
    /** PLAY, PAUSE, SEEK, NEXT, PREVIOUS or SYNC_UPDATE from the host. */
    data class Command(val msg: Msg) : ReceiverEvent
    data class MemberJoined(val name: String) : ReceiverEvent
    data class MemberLeft(val name: String) : ReceiverEvent
    data class Closed(val reason: String) : ReceiverEvent
}

fun describeRejection(reason: String): String = when (reason) {
    "bad_credentials" -> "That code or invitation is not valid for this room."
    "room_full" -> "This room is full."
    "declined" -> "The host declined your request."
    "invitation_expired" -> "This invitation has expired. Ask the host for a new one."
    "room_expired" -> "This room has ended."
    "code_locked" -> "Too many wrong codes. Scan the host's QR code instead."
    "too_many_attempts" -> "Too many attempts. Wait a minute and try again."
    else -> "The host could not accept the connection."
}

/** The receiver side: authenticates to a host, follows its commands, and fetches the track over a separate data connection. */
class GroupReceiverManager(
    private val clock: NanoClock,
    /** Where sockets come from; the app supplies ones that leave through the right Wi-Fi network. */
    private val socketTo: (String) -> Socket = { Socket() },
) {
    private class Outbox(val socket: Socket, scope: CoroutineScope) {
        private val queue = Channel<ByteArray>(64)
        @Volatile var closed = false

        init {
            scope.launch {
                try {
                    val out = socket.getOutputStream()
                    for (bytes in queue) {
                        FrameCodec.write(out, Wire.FRAME_CONTROL, bytes)
                        out.flush()
                    }
                } catch (_: Exception) {
                    close()
                }
            }
        }

        fun send(msg: Msg): Boolean {
            if (closed) return false
            val ok = queue.trySend(msg.toBytes()).isSuccess
            if (!ok) close()
            return ok
        }

        fun close() {
            closed = true
            queue.close()
            runCatching { socket.close() }
        }
    }

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var outbox: Outbox? = null
    @Volatile private var target: JoinTarget? = null
    @Volatile private var sessionKey: ByteArray? = null
    @Volatile private var leaving = false
    private var loopJob: Job? = null

    val clockSync = ClockSyncManager()

    private val _link = MutableStateFlow(LinkState.IDLE)
    val link: StateFlow<LinkState> = _link.asStateFlow()

    private val _roster = MutableStateFlow<List<RosterEntry>>(emptyList())
    val roster: StateFlow<List<RosterEntry>> = _roster.asStateFlow()

    private val _info = MutableStateFlow<RoomInfo?>(null)
    val roomInfo: StateFlow<RoomInfo?> = _info.asStateFlow()

    private val _events = MutableSharedFlow<ReceiverEvent>(replay = 0, extraBufferCapacity = 64)
    val events: SharedFlow<ReceiverEvent> = _events

    /** Host's track announcements are remembered so a late collector (the UI) never misses the current one. */
    @Volatile var currentTrack: TrackOffer? = null
        private set

    suspend fun join(join: JoinTarget): JoinOutcome = withContext(Dispatchers.IO) {
        if (!scope.isActive) scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        leaving = false
        target = join
        _link.value = LinkState.CONNECTING
        when (val result = handshake(join, firstAttempt = true)) {
            is JoinOutcome.Joined -> {
                _link.value = LinkState.CONNECTED
                startLoops()
                result
            }
            is JoinOutcome.Failed -> {
                _link.value = LinkState.IDLE
                result
            }
        }
    }

    private fun handshake(join: JoinTarget, firstAttempt: Boolean): JoinOutcome {
        val socket = socketTo(join.address)
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(join.address, join.port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = if (firstAttempt) APPROVAL_WAIT_MS else HANDSHAKE_TIMEOUT_MS
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val hello = input.readMsg()
            if (hello.type != MsgType.HELLO) return fail(socket, "protocol", "That is not a TUNIVO room.")
            val nonce = hello.str("nonce")
            val cnonce = RoomCrypto.randomHex(16)
            val method = if (join.usesToken) "token" else "code"
            output.writeMsg(
                Msg.of(
                    MsgType.ROOM_JOIN_REQUEST,
                    "deviceId" to join.deviceId,
                    "deviceName" to join.deviceName,
                    "method" to method,
                    "cnonce" to cnonce,
                    "proof" to RoomCrypto.hmac(join.secret, "join", nonce, cnonce, join.deviceId, method),
                ),
            )
            var reply = input.readMsg()
            if (reply.type == MsgType.ROOM_JOIN_REQUEST) {
                if (firstAttempt) _link.value = LinkState.WAITING_FOR_HOST_APPROVAL
                reply = input.readMsg()
            }
            if (reply.type == MsgType.ROOM_JOIN_REJECTED) {
                val reason = reply.str("reason", "rejected")
                return fail(socket, reason, describeRejection(reason))
            }
            if (reply.type != MsgType.ROOM_JOIN_ACCEPTED) return fail(socket, "protocol", "Unexpected reply from the host.")
            val expectedProof = RoomCrypto.hmac(join.secret, "host", cnonce, nonce)
            if (!RoomCrypto.constantTimeEquals(expectedProof, reply.str("hostProof"))) {
                return fail(socket, "host_unverified", "The host could not prove it holds this invitation.")
            }
            sessionKey = RoomCrypto.hmac(join.secret, "session", nonce, cnonce).toByteArray(Charsets.UTF_8)
            val info = RoomInfo(
                roomId = reply.str("roomId"),
                roomName = reply.str("roomName", "Room"),
                hostName = reply.str("hostName"),
                memberId = reply.str("memberId"),
                maxMembers = reply.int("maxMembers", 2),
                syncMode = reply.str("syncMode", "precise"),
            )
            val roster = buildList {
                reply.arr("members")?.let { arr ->
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { add(RosterEntry(it.optString("id"), it.optString("name"))) }
                }
            }
            _roster.value = roster
            _info.value = info
            socket.soTimeout = CONTROL_TIMEOUT_MS
            outbox?.close()
            outbox = Outbox(socket, scope)
            clockSync.reset()
            // The accepted message carries the host clock at send time: a first, coarse estimate until pings refine it.
            return JoinOutcome.Joined(info)
        } catch (e: java.net.ConnectException) {
            runCatching { socket.close() }
            return JoinOutcome.Failed("unreachable", "Could not reach the host. Make sure both phones are on the same Wi-Fi or hotspot.")
        } catch (e: SocketTimeoutException) {
            runCatching { socket.close() }
            return JoinOutcome.Failed("timeout", "The host did not respond in time.")
        } catch (e: ProtocolException) {
            runCatching { socket.close() }
            return JoinOutcome.Failed("protocol", "That is not a compatible TUNIVO room.")
        } catch (e: IOException) {
            runCatching { socket.close() }
            return JoinOutcome.Failed("io", "Connection failed: ${e.message ?: "network error"}")
        }
    }

    private fun fail(socket: Socket, reason: String, message: String): JoinOutcome.Failed {
        runCatching { socket.close() }
        return JoinOutcome.Failed(reason, message)
    }

    fun send(msg: Msg): Boolean = outbox?.send(msg) ?: false

    private fun startLoops() {
        loopJob?.cancel()
        loopJob = scope.launch {
            launch { heartbeatLoop() }
            launch { clockLoop() }
            readLoop()
        }
    }

    private suspend fun heartbeatLoop() {
        while (scope.isActive) {
            delay(GroupHostManager.HEARTBEAT_INTERVAL_MS)
            send(Msg.of(MsgType.HEARTBEAT))
        }
    }

    private var pingId = 0L

    private suspend fun clockLoop() {
        var n = 0
        while (scope.isActive) {
            send(Msg.of(MsgType.CLOCK_PING, "id" to ++pingId, "t0" to clock.nanos()))
            n++
            delay(if (n < 8) 250L else CLOCK_REFRESH_MS)
        }
    }

    private suspend fun readLoop() {
        var closedReason: String? = null
        while (scope.isActive && closedReason == null) {
            val socket = outbox?.socket ?: break
            try {
                val input = socket.getInputStream()
                while (scope.isActive) {
                    val msg = input.readMsg()
                    closedReason = handle(msg)
                    if (closedReason != null) break
                }
            } catch (_: IOException) {
                // fall through to reconnect handling
            }
            if (closedReason != null || leaving) break
            if (!reconnect()) {
                closedReason = "connection_lost"
            }
        }
        if (!leaving) finish(closedReason ?: "connection_lost")
    }

    /** Returns a reason when the room is over, null to keep going. */
    private fun handle(msg: Msg): String? {
        when (msg.type) {
            MsgType.HEARTBEAT -> Unit
            MsgType.CLOCK_PONG -> {
                val t2 = clock.nanos()
                clockSync.addSample(msg.long("t0"), msg.long("t1"), t2)
            }
            MsgType.TRACK_SELECTED -> TrackOffer.fromJson(msg.obj("track"))?.let {
                currentTrack = it
                _events.tryEmit(ReceiverEvent.Track(it))
            }
            MsgType.PLAY, MsgType.PAUSE, MsgType.SEEK, MsgType.NEXT, MsgType.PREVIOUS, MsgType.SYNC_UPDATE ->
                _events.tryEmit(ReceiverEvent.Command(msg))
            MsgType.MEMBER_CONNECTED -> {
                val entry = RosterEntry(msg.str("memberId"), msg.str("name"))
                _roster.value = _roster.value.filterNot { it.memberId == entry.memberId } + entry
                _events.tryEmit(ReceiverEvent.MemberJoined(entry.name))
            }
            MsgType.MEMBER_DISCONNECTED -> {
                _roster.value = _roster.value.filterNot { it.memberId == msg.str("memberId") }
                _events.tryEmit(ReceiverEvent.MemberLeft(msg.str("name")))
            }
            MsgType.LEAVE_ROOM -> return msg.str("reason", "host_closed")
        }
        return null
    }

    private suspend fun reconnect(): Boolean {
        val join = target ?: return false
        _link.value = LinkState.RECONNECTING
        outbox?.close()
        val deadline = System.nanoTime() + RECONNECT_WINDOW_MS * 1_000_000L
        var wait = 500L
        while (scope.isActive && !leaving && System.nanoTime() < deadline) {
            delay(wait)
            wait = minOf(wait * 2, 4_000L)
            when (val r = handshake(join, firstAttempt = false)) {
                is JoinOutcome.Joined -> {
                    _link.value = LinkState.CONNECTED
                    // The host re-announces the current track on accept; the new connection needs fresh clock samples.
                    scope.launch { repeat(6) { send(Msg.of(MsgType.CLOCK_PING, "id" to ++pingId, "t0" to clock.nanos())); delay(250) } }
                    return true
                }
                is JoinOutcome.Failed -> if (r.reason !in RETRYABLE) return false
            }
        }
        return false
    }

    /** Opens an authenticated data connection for the transfer manager. */
    fun openDataLink(): DataLink {
        val join = target ?: throw IOException("Not in a room")
        val key = sessionKey ?: throw IOException("Not in a room")
        val memberId = _info.value?.memberId ?: throw IOException("Not in a room")
        val socket = socketTo(join.address)
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(join.address, join.port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = DATA_TIMEOUT_MS
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val hello = input.readMsg()
            if (hello.type != MsgType.HELLO) throw ProtocolException("Unexpected greeting")
            // The session key was derived against the control connection's nonce; the data connection
            // proves possession of it by signing its own fresh nonce.
            output.writeMsg(Msg.of(MsgType.DATA_ATTACH, "memberId" to memberId, "proof" to RoomCrypto.hmac(key, "data", hello.str("nonce"))))
            val ack = input.readMsg()
            if (ack.type != MsgType.DATA_ACCEPTED) throw TransferException("Host refused the data connection", retryable = false)
            return DataLink(input, output) { runCatching { socket.close() } }
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
    }

    fun leave() {
        if (leaving) return
        leaving = true
        send(Msg.of(MsgType.LEAVE_ROOM, "reason" to "left"))
        val box = outbox
        scope.launch(Dispatchers.IO) {
            delay(150)
            box?.close()
            scope.cancel()
        }
        _link.value = LinkState.CLOSED
        _roster.value = emptyList()
        _info.value = null
        currentTrack = null
    }

    private fun finish(reason: String) {
        outbox?.close()
        _link.value = LinkState.CLOSED
        _events.tryEmit(ReceiverEvent.Closed(reason))
        _roster.value = emptyList()
        scope.cancel()
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val HANDSHAKE_TIMEOUT_MS = 8_000
        private const val APPROVAL_WAIT_MS = 75_000
        private const val CONTROL_TIMEOUT_MS = 10_000
        private const val DATA_TIMEOUT_MS = 20_000
        private const val CLOCK_REFRESH_MS = 8_000L
        private const val RECONNECT_WINDOW_MS = 30_000L
        private val RETRYABLE = setOf("unreachable", "timeout", "io")
    }
}
