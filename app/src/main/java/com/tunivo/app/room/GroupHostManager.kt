package com.tunivo.app.room

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Monotonic nanosecond clock; `System.nanoTime` on the JVM, `SystemClock.elapsedRealtimeNanos` on Android. */
fun interface NanoClock {
    fun nanos(): Long
}

data class HostConfig(
    val roomId: String,
    val roomName: String,
    val hostName: String,
    /** Total phones including the host. */
    val maxMembers: Int,
    val sessionMaxMs: Long = 6 * 60 * 60 * 1000L,
    /** `precise` corrects drift beyond 25 ms; `relaxed` tolerates 60 ms and makes fewer corrections. */
    val syncMode: String = "precise",
)

data class MemberState(
    val memberId: String,
    val deviceId: String,
    val name: String,
    val online: Boolean = true,
    val readyTrackId: String? = null,
    val transferPercent: Int = 0,
    val driftMs: Int? = null,
    val rttMs: Int? = null,
    val buffering: Boolean = false,
)

data class PendingJoin(val requestId: String, val deviceName: String)

sealed interface HostEvent {
    data class MemberJoined(val member: MemberState) : HostEvent
    data class MemberLeft(val memberId: String, val name: String, val reason: String) : HostEvent
    data class MemberReady(val memberId: String, val trackId: String) : HostEvent
    data class Closed(val reason: String) : HostEvent
}

/**
 * The host side of a room: a TCP server that authenticates receivers, keeps the member list,
 * answers clock pings, serves the one selected track and relays the host's commands.
 *
 * Each receiver has two connections: a *control* connection (small JSON messages, heartbeats, clock
 * pings) and a *data* connection that only carries audio chunks, so a large transfer can never delay
 * a pause or distort a clock measurement. Nothing here touches Android APIs.
 */
class GroupHostManager(
    private val config: HostConfig,
    val invitation: RoomInvitationManager,
    private val clock: NanoClock,
    private val transfer: AudioTransferManager,
    private val sourceFor: (trackId: String) -> TrackSource?,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private class Conn(val socket: Socket, private val scope: CoroutineScope) {
        private val outbox = Channel<ByteArray>(OUTBOX_CAPACITY)
        @Volatile var closed = false
        val nonce: String = RoomCrypto.randomHex(16)

        init {
            scope.launch {
                try {
                    val out = socket.getOutputStream()
                    for (bytes in outbox) {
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
            val ok = outbox.trySend(msg.toBytes()).isSuccess
            if (!ok) close()
            return ok
        }

        fun close() {
            closed = true
            outbox.close()
            runCatching { socket.close() }
        }

        /** Lets queued messages (a rejection reason, a goodbye) reach the peer before the socket goes away. */
        fun closeAfterFlush() {
            outbox.close()
            scope.launch {
                delay(FLUSH_GRACE_MS)
                close()
            }
        }
    }

    private class Member(val memberId: String, val deviceId: String, val name: String, val sessionKey: ByteArray, val conn: Conn)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val members = ConcurrentHashMap<String, Member>()
    private val approvedDevices = ConcurrentHashMap.newKeySet<String>()
    private val pendingDecisions = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val failuresByAddress = ConcurrentHashMap<String, LongArray>()
    private val codeFailures = AtomicInteger()
    private val handshakes = AtomicInteger()
    private var server: ServerSocket? = null

    private val _state = MutableStateFlow<List<MemberState>>(emptyList())
    val memberStates: StateFlow<List<MemberState>> = _state.asStateFlow()

    private val _pending = MutableStateFlow<List<PendingJoin>>(emptyList())
    val pendingJoins: StateFlow<List<PendingJoin>> = _pending.asStateFlow()

    private val _codeLocked = MutableStateFlow(false)
    /** True after too many wrong codes; joining then needs the QR code or a rotated invitation. */
    val codeJoinLocked: StateFlow<Boolean> = _codeLocked.asStateFlow()

    private val _events = MutableSharedFlow<HostEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<HostEvent> = _events

    @Volatile var currentTrack: TrackOffer? = null
        private set

    @Volatile var port: Int = 0
        private set

    @Volatile private var running = false
    private val startedAt = wallClock()

    /** Opens the room's server. [preferredPort] is tried first, then any free port. */
    fun start(preferredPort: Int = 0): Int {
        val s = ServerSocket()
        s.reuseAddress = true
        try {
            s.bind(InetSocketAddress(preferredPort), 8)
        } catch (e: java.io.IOException) {
            if (preferredPort == 0) throw e
            s.close()
            return start(0)
        }
        server = s
        port = s.localPort
        running = true
        scope.launch { acceptLoop(s) }
        scope.launch { heartbeatLoop() }
        scope.launch {
            delay(config.sessionMaxMs)
            stop("expired")
        }
        return port
    }

    fun rotateInvitation() {
        invitation.rotate()
        codeFailures.set(0)
        _codeLocked.value = false
    }

    fun approve(requestId: String) {
        pendingDecisions[requestId]?.complete(true)
    }

    fun deny(requestId: String) {
        pendingDecisions[requestId]?.complete(false)
    }

    fun setTrack(offer: TrackOffer) {
        currentTrack = offer
        _state.update { list -> list.map { it.copy(readyTrackId = null, transferPercent = 0, driftMs = null, buffering = false) } }
        broadcast(Msg.of(MsgType.TRACK_SELECTED, "track" to offer.toJson()))
    }

    fun broadcast(msg: Msg, exceptMemberId: String? = null) {
        for (m in members.values) if (m.memberId != exceptMemberId) m.conn.send(msg)
    }

    fun sendTo(memberId: String, msg: Msg) {
        members[memberId]?.conn?.send(msg)
    }

    fun onlineCount(): Int = members.size

    fun kick(memberId: String) {
        members[memberId]?.let {
            it.conn.send(Msg.of(MsgType.LEAVE_ROOM, "reason" to "removed"))
            dropMember(it, "removed", notifyOthers = true)
        }
    }

    fun stop(reason: String = "host_closed") {
        if (!running) return
        running = false
        broadcast(Msg.of(MsgType.LEAVE_ROOM, "reason" to reason))
        // Give the writer coroutines a moment to flush the goodbye before sockets are torn down.
        val closing = members.values.toList()
        members.clear()
        _state.value = emptyList()
        _events.tryEmit(HostEvent.Closed(reason))
        scope.launch(Dispatchers.IO) {
            delay(150)
            closing.forEach { it.conn.close() }
            runCatching { server?.close() }
            scope.cancel()
        }
    }

    // ---- accepting ------------------------------------------------------------------------------

    private suspend fun acceptLoop(s: ServerSocket) {
        while (running && scope.isActive) {
            val socket = try {
                s.accept()
            } catch (_: IOException) {
                break
            }
            if (handshakes.get() >= MAX_HANDSHAKES) {
                runCatching { socket.close() }
                continue
            }
            scope.launch { handleConnection(socket) }
        }
    }

    private fun handleConnection(socket: Socket) {
        handshakes.incrementAndGet()
        var handedOff = false
        val conn = Conn(socket, scope)
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val input = socket.getInputStream()
            conn.send(Msg.of(MsgType.HELLO, "nonce" to conn.nonce, "roomId" to config.roomId))
            val first = input.readMsg()
            when (first.type) {
                MsgType.ROOM_JOIN_REQUEST -> {
                    val member = handleJoin(conn, first, socket.remoteAddress())
                    if (member != null) {
                        handedOff = true
                        handshakes.decrementAndGet()
                        runControlLoop(member)
                    }
                }
                MsgType.DATA_ATTACH -> {
                    handedOff = true
                    handshakes.decrementAndGet()
                    runDataLoop(conn, first)
                }
                else -> conn.send(Msg.of(MsgType.ERROR, "reason" to "unexpected"))
            }
        } catch (_: IOException) {
        } catch (_: RuntimeException) {
        } finally {
            if (!handedOff) handshakes.decrementAndGet()
            if (members.values.none { it.conn === conn }) conn.closeAfterFlush()
        }
    }

    private fun Socket.remoteAddress(): String = (remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress ?: "unknown"

    // ---- joining --------------------------------------------------------------------------------

    private fun reject(conn: Conn, reason: String) {
        conn.send(Msg.of(MsgType.ROOM_JOIN_REJECTED, "reason" to reason))
        conn.closeAfterFlush()
    }

    private fun handleJoin(conn: Conn, request: Msg, remote: String): Member? {
        val bucket = failuresByAddress.computeIfAbsent(remote) { LongArray(2) }
        val now = wallClock()
        synchronized(bucket) {
            if (bucket[0] >= MAX_FAILURES_PER_ADDRESS && now - bucket[1] < LOCKOUT_MS) {
                reject(conn, "too_many_attempts")
                return null
            }
        }
        val deviceId = request.str("deviceId")
        val deviceName = request.str("deviceName").take(40).ifBlank { "Phone" }
        val method = request.str("method")
        val cnonce = request.str("cnonce")
        val proof = request.str("proof")
        if (deviceId.length !in 8..64 || cnonce.length !in 16..64 || (method != "token" && method != "code")) {
            reject(conn, "malformed")
            return null
        }
        if (now - startedAt > config.sessionMaxMs) {
            reject(conn, "room_expired")
            return null
        }
        val knownDevice = approvedDevices.contains(deviceId)
        if (!knownDevice && !invitation.isOpen()) {
            reject(conn, "invitation_expired")
            return null
        }
        if (method == "code" && _codeLocked.value) {
            reject(conn, "code_locked")
            return null
        }
        val secret = if (method == "token") invitation.token else invitation.code
        val expected = RoomCrypto.hmac(secret, "join", conn.nonce, cnonce, deviceId, method)
        if (!RoomCrypto.constantTimeEquals(expected, proof)) {
            synchronized(bucket) {
                if (now - bucket[1] >= LOCKOUT_MS) bucket[0] = 0
                bucket[0]++
                bucket[1] = now
            }
            if (method == "code" && codeFailures.incrementAndGet() >= MAX_CODE_FAILURES) _codeLocked.value = true
            reject(conn, "bad_credentials")
            return null
        }
        val replacing = members.values.firstOrNull { it.deviceId == deviceId }
        val others = members.size - if (replacing != null) 1 else 0
        if (others >= config.maxMembers - 1) {
            reject(conn, "room_full")
            return null
        }
        if (method == "code" && !knownDevice) {
            val requestId = RoomCrypto.randomHex(4)
            val decision = CompletableDeferred<Boolean>()
            pendingDecisions[requestId] = decision
            _pending.update { it + PendingJoin(requestId, deviceName) }
            conn.send(Msg.of(MsgType.ROOM_JOIN_REQUEST, "state" to "waiting_for_host"))
            val approved = try {
                runBlockingOnWorker { withTimeoutOrNull(APPROVAL_TIMEOUT_MS) { decision.await() } } == true
            } finally {
                pendingDecisions.remove(requestId)
                _pending.update { list -> list.filterNot { it.requestId == requestId } }
            }
            if (!approved) {
                reject(conn, "declined")
                return null
            }
        }
        approvedDevices.add(deviceId)

        val sessionKey = RoomCrypto.hmac(secret, "session", conn.nonce, cnonce).toByteArray(Charsets.UTF_8)
        val member = Member(RoomCrypto.randomHex(6), deviceId, deviceName, sessionKey, conn)
        if (replacing != null) dropMember(replacing, "replaced", notifyOthers = false)
        members[member.memberId] = member
        val state = MemberState(member.memberId, deviceId, deviceName)
        _state.update { it.filterNot { s -> s.deviceId == deviceId } + state }

        val roster = JSONArray()
        _state.value.forEach { roster.put(JSONObject().put("id", it.memberId).put("name", it.name)) }
        conn.send(
            Msg.of(
                MsgType.ROOM_JOIN_ACCEPTED,
                "roomId" to config.roomId,
                "roomName" to config.roomName,
                "hostName" to config.hostName,
                "memberId" to member.memberId,
                "maxMembers" to config.maxMembers,
                "syncMode" to config.syncMode,
                "hostProof" to RoomCrypto.hmac(secret, "host", cnonce, conn.nonce),
                "members" to roster,
                "hostNanos" to clock.nanos(),
            ),
        )
        currentTrack?.let { conn.send(Msg.of(MsgType.TRACK_SELECTED, "track" to it.toJson())) }
        broadcast(Msg.of(MsgType.MEMBER_CONNECTED, "memberId" to member.memberId, "name" to member.name), exceptMemberId = member.memberId)
        _events.tryEmit(HostEvent.MemberJoined(state))
        return member
    }

    /** `runBlocking`-free bridge: handshake threads are plain coroutines on IO, so a nested wait is fine. */
    private fun <T> runBlockingOnWorker(block: suspend () -> T): T = kotlinx.coroutines.runBlocking { block() }

    // ---- control connection ---------------------------------------------------------------------

    private fun runControlLoop(member: Member) {
        val socket = member.conn.socket
        socket.soTimeout = CONTROL_TIMEOUT_MS
        val input = socket.getInputStream()
        var reason = "connection_lost"
        try {
            while (running) {
                val msg = try {
                    input.readMsg()
                } catch (_: SocketTimeoutException) {
                    reason = "timeout"
                    break
                } catch (_: ProtocolException) {
                    reason = "protocol_error"
                    break
                }
                when (msg.type) {
                    MsgType.HEARTBEAT -> Unit
                    MsgType.CLOCK_PING -> member.conn.send(
                        Msg.of(MsgType.CLOCK_PONG, "id" to msg.long("id"), "t0" to msg.long("t0"), "t1" to clock.nanos()),
                    )
                    MsgType.TRACK_READY -> {
                        val trackId = msg.str("trackId")
                        if (trackId == currentTrack?.trackId) {
                            updateMember(member.memberId) { it.copy(readyTrackId = trackId, transferPercent = 100) }
                            _events.tryEmit(HostEvent.MemberReady(member.memberId, trackId))
                        }
                    }
                    MsgType.TRANSFER_PROGRESS -> if (msg.str("trackId") == currentTrack?.trackId) {
                        updateMember(member.memberId) { it.copy(transferPercent = msg.int("percent").coerceIn(0, 100)) }
                    }
                    MsgType.SYNC_UPDATE -> updateMember(member.memberId) {
                        it.copy(
                            driftMs = if (msg.body.has("driftMs")) msg.int("driftMs") else null,
                            rttMs = if (msg.body.has("rttMs")) msg.int("rttMs") else it.rttMs,
                            buffering = msg.bool("buffering"),
                        )
                    }
                    MsgType.LEAVE_ROOM -> {
                        reason = "left"
                        break
                    }
                    else -> Unit
                }
            }
        } catch (_: IOException) {
        } finally {
            if (members[member.memberId] === member) dropMember(member, reason, notifyOthers = true)
        }
    }

    private fun updateMember(memberId: String, change: (MemberState) -> MemberState) {
        _state.update { list -> list.map { if (it.memberId == memberId) change(it) else it } }
    }

    private fun dropMember(member: Member, reason: String, notifyOthers: Boolean) {
        if (!members.remove(member.memberId, member)) return
        member.conn.closeAfterFlush()
        _state.update { list -> list.filterNot { it.memberId == member.memberId } }
        if (notifyOthers) {
            broadcast(Msg.of(MsgType.MEMBER_DISCONNECTED, "memberId" to member.memberId, "name" to member.name, "reason" to reason))
            _events.tryEmit(HostEvent.MemberLeft(member.memberId, member.name, reason))
        }
    }

    // ---- data connection ------------------------------------------------------------------------

    private fun runDataLoop(conn: Conn, attach: Msg) {
        val socket = conn.socket
        val member = members[attach.str("memberId")]
        val proof = attach.str("proof")
        val ok = member != null &&
            RoomCrypto.constantTimeEquals(RoomCrypto.hmac(member.sessionKey, "data", conn.nonce), proof)
        if (!ok) {
            conn.send(Msg.of(MsgType.ERROR, "reason" to "unauthorized"))
            return
        }
        conn.send(Msg.of(MsgType.DATA_ACCEPTED))
        socket.soTimeout = DATA_IDLE_TIMEOUT_MS
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        try {
            while (running) {
                val request = input.readMsg()
                if (request.type != MsgType.TRACK_FETCH) continue
                val trackId = request.str("trackId")
                val offer = currentTrack
                val source = if (offer != null && offer.trackId == trackId) sourceFor(trackId) else null
                if (source == null) {
                    synchronized(output) { output.writeMsg(Msg.of(MsgType.ERROR, "reason" to "Track is no longer shared", "retry" to false)) }
                    continue
                }
                transfer.serve(output, source, request.long("offset"))
            }
        } catch (_: IOException) {
        } finally {
            conn.closeAfterFlush()
        }
    }

    // ---- heartbeat ------------------------------------------------------------------------------

    private suspend fun heartbeatLoop() {
        while (running && scope.isActive) {
            delay(HEARTBEAT_INTERVAL_MS)
            broadcast(Msg.of(MsgType.HEARTBEAT))
        }
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 3_000L
        const val CONTROL_TIMEOUT_MS = 10_000
        private const val HANDSHAKE_TIMEOUT_MS = 8_000
        private const val DATA_IDLE_TIMEOUT_MS = 120_000
        private const val APPROVAL_TIMEOUT_MS = 60_000L
        private const val MAX_HANDSHAKES = 16
        private const val MAX_FAILURES_PER_ADDRESS = 5
        private const val MAX_CODE_FAILURES = 12
        private const val LOCKOUT_MS = 60_000L
        private const val OUTBOX_CAPACITY = 128
        private const val FLUSH_GRACE_MS = 250L
    }
}
