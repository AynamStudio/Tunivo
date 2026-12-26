package com.tunivo.app.room

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Random

/** Real sockets on the loopback interface, real hashing, real files. No mocks of the networking. */
class RoomIntegrationTest {
    @get:Rule val tmp = TemporaryFolder()

    private val clock = NanoClock { System.nanoTime() }
    private lateinit var host: GroupHostManager
    private lateinit var audio: ByteArray
    private lateinit var offer: TrackOffer
    private val receivers = mutableListOf<GroupReceiverManager>()
    private var port = 0
    private lateinit var invitation: RoomInvitationManager

    private class BytesSource(val bytes: ByteArray, val dropAfter: Int = -1) : TrackSource {
        override val sizeBytes get() = bytes.size.toLong()
        override fun open(offset: Long): InputStream = ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
    }

    @Volatile private var source: TrackSource? = null

    @Before fun setUp() {
        audio = ByteArray(3_000_000 + 17).also { Random(7).nextBytes(it) }
        val sha = RoomCrypto.hex(MessageDigest.getInstance("SHA-256").digest(audio))
        offer = TrackOffer("track1", "Song", "Artist", "Album", 200_000, audio.size.toLong(), sha, "audio/mpeg", "mp3")
        source = BytesSource(audio)
        invitation = RoomInvitationManager()
        host = newHost(maxMembers = 3)
        port = host.start()
    }

    private fun newHost(maxMembers: Int) = GroupHostManager(
        HostConfig("room-1", "Test room", "Host", maxMembers),
        invitation = invitation.takeIf { ::invitation.isInitialized } ?: RoomInvitationManager(),
        clock = clock,
        transfer = AudioTransferManager(tmp.newFolder()),
        sourceFor = { source },
    )

    @After fun tearDown() {
        receivers.forEach { it.leave() }
        host.stop()
    }

    private fun receiver() = GroupReceiverManager(clock).also(receivers::add)

    private fun target(secret: String = invitation.token, token: Boolean = true, device: String = RoomCrypto.randomHex(8)) =
        JoinTarget("127.0.0.1", port, secret, token, device, "Phone-$device")

    private suspend fun <T> eventually(timeoutMs: Long = 5_000, check: () -> T?): T {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            check()?.let { return it }
            delay(20)
        }
        fail("condition not met in $timeoutMs ms")
        error("unreachable")
    }

    private suspend fun await(timeoutMs: Long = 5_000, check: () -> Any?) {
        eventually(timeoutMs, check)
    }

    @Test fun joinWithTokenIsAcceptedAndRosterIsReal(): Unit = runBlocking {
        val r = receiver()
        val outcome = r.join(target())
        assertTrue(outcome.toString(), outcome is JoinOutcome.Joined)
        val info = (outcome as JoinOutcome.Joined).info
        assertEquals("Test room", info.roomName)
        eventually { host.memberStates.value.takeIf { it.size == 1 } }
        assertEquals(LinkState.CONNECTED, r.link.value)
    }

    @Test fun wrongTokenIsRejectedAndNothingJoins(): Unit = runBlocking {
        val r = receiver()
        val outcome = r.join(target(secret = RoomCrypto.newToken()))
        assertEquals("bad_credentials", (outcome as JoinOutcome.Failed).reason)
        assertTrue(host.memberStates.value.isEmpty())
    }

    @Test fun codeJoinNeedsHostApproval(): Unit = runBlocking {
        val r = receiver()
        val join = async(Dispatchers.IO) { r.join(target(secret = invitation.code, token = false)) }
        val pending = eventually { host.pendingJoins.value.firstOrNull() }
        assertTrue(host.memberStates.value.isEmpty())
        host.approve(pending.requestId)
        assertTrue(join.await() is JoinOutcome.Joined)
        assertEquals(1, host.memberStates.value.size)
    }

    @Test fun declinedCodeJoinIsRejected(): Unit = runBlocking {
        val r = receiver()
        val join = async(Dispatchers.IO) { r.join(target(secret = invitation.code, token = false)) }
        val pending = eventually { host.pendingJoins.value.firstOrNull() }
        host.deny(pending.requestId)
        assertEquals("declined", (join.await() as JoinOutcome.Failed).reason)
        assertTrue(host.memberStates.value.isEmpty())
    }

    @Test fun roomFullAndExpiredInvitationAreEnforced(): Unit = runBlocking {
        val a = receiver(); val b = receiver(); val c = receiver()
        assertTrue(a.join(target()) is JoinOutcome.Joined)
        assertTrue(b.join(target()) is JoinOutcome.Joined)
        assertEquals("room_full", (c.join(target()) as JoinOutcome.Failed).reason)
    }

    @Test fun expiredInvitationIsRefused(): Unit = runBlocking {
        var now = 0L
        val inv = RoomInvitationManager(joinWindowMs = 1_000, now = { now })
        invitation = inv
        host.stop()
        host = newHost(3)
        port = host.start()
        now = 5_000
        val r = receiver()
        assertEquals("invitation_expired", (r.join(target(inv.token)) as JoinOutcome.Failed).reason)
    }

    @Test fun repeatedWrongCodesLockOutTheCodePath(): Unit = runBlocking {
        var last: JoinOutcome? = null
        repeat(6) {
            last = receiver().join(target(secret = "000000", token = false))
        }
        assertEquals("too_many_attempts", (last as JoinOutcome.Failed).reason)
        // A legitimate token holder on the same address is also paused briefly: this is the documented trade-off.
    }

    @Test fun garbageOnTheSocketDoesNotAffectTheRoom(): Unit = runBlocking {
        val r = receiver()
        assertTrue(r.join(target()) is JoinOutcome.Joined)
        withContext(Dispatchers.IO) {
            java.net.Socket("127.0.0.1", port).use { s ->
                s.getOutputStream().write(ByteArray(2000).also(Random(1)::nextBytes))
                s.getOutputStream().flush()
                delay(100)
            }
        }
        delay(200)
        assertEquals(1, host.memberStates.value.size)
        assertEquals(LinkState.CONNECTED, r.link.value)
    }

    @Test fun trackIsTransferredVerifiedAndMatchesByteForByte(): Unit = runBlocking(Dispatchers.IO) {
        val r = receiver()
        assertTrue(r.join(target()) is JoinOutcome.Joined)
        host.setTrack(offer)
        val seen = eventually { r.currentTrack }
        assertEquals("Song", seen.title)
        // The app deletes cacheDir/room at start, so the directory may not exist when a track arrives.
        val cache = AudioTransferManager(java.io.File(tmp.newFolder(), "room"))
        var last = 0L
        val file = cache.fetch(seen, connect = { r.openDataLink() }, onProgress = { done, _ -> last = done })
        assertEquals(audio.size.toLong(), last)
        assertTrue(audio.contentEquals(file.readBytes()))
        // A second request is served from the verified cache without a connection.
        val again = cache.fetch(seen, connect = { throw IOException("must not connect") })
        assertEquals(file, again)
    }

    @Test fun missingMetadataStaysNullAcrossTheWire() {
        val sparse = offer.copy(artist = null, album = null, mimeType = null, artworkJpegBase64 = null)
        val back = TrackOffer.fromJson(org.json.JSONObject(sparse.toJson().toString()))!!
        assertEquals(null, back.artist)
        assertEquals(null, back.album)
        assertEquals(null, back.mimeType)
        assertEquals(null, back.artworkJpegBase64)
    }

    @Test fun interruptedTransferResumesFromThePartFile(): Unit = runBlocking(Dispatchers.IO) {
        val r = receiver()
        assertTrue(r.join(target()) is JoinOutcome.Joined)
        host.setTrack(offer)
        val seen = eventually { r.currentTrack }
        val cache = AudioTransferManager(tmp.newFolder())
        var attempts = 0
        var firstAttemptEnd = 0L
        val file = cache.fetch(seen, connect = {
            attempts++
            val link = r.openDataLink()
            if (attempts == 1) {
                DataLink(CuttingStream(link.input, 700_000) { firstAttemptEnd = it }, link.output) { link.close() }
            } else {
                link
            }
        })
        assertTrue("attempts=$attempts", attempts >= 2)
        assertTrue(firstAttemptEnd in 1 until audio.size)
        assertTrue(audio.contentEquals(file.readBytes()))
    }

    private class CuttingStream(private val inner: InputStream, private val limit: Long, private val onCut: (Long) -> Unit) : InputStream() {
        private var read = 0L
        override fun read(): Int {
            val one = ByteArray(1)
            var n = read(one, 0, 1)
            while (n == 0) n = read(one, 0, 1)
            return if (n < 0) -1 else one[0].toInt() and 0xff
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (read >= limit) {
                onCut(read)
                throw IOException("connection reset (simulated cut)")
            }
            val n = inner.read(b, off, len)
            if (n > 0) read += n
            return n
        }
    }

    @Test fun corruptedHostFileFailsTheIntegrityCheckAndIsNotKept(): Unit = runBlocking(Dispatchers.IO) {
        val bad = audio.copyOf().also { it[1_000] = (it[1_000] + 1).toByte() }
        source = BytesSource(bad)
        val r = receiver()
        assertTrue(r.join(target()) is JoinOutcome.Joined)
        host.setTrack(offer)
        val seen = eventually { r.currentTrack }
        val cache = AudioTransferManager(tmp.newFolder())
        try {
            cache.fetch(seen, connect = { r.openDataLink() })
            fail("should not accept corrupted audio")
        } catch (e: TransferException) {
            assertFalse(e.retryable)
        }
        assertEquals(null, cache.cached(seen))
    }

    @Test fun dataConnectionWithoutValidProofIsRefused(): Unit = runBlocking(Dispatchers.IO) {
        val r = receiver()
        assertTrue(r.join(target()) is JoinOutcome.Joined)
        java.net.Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 3_000
            val hello = s.getInputStream().readMsg()
            s.getOutputStream().writeMsg(Msg.of(MsgType.DATA_ATTACH, "memberId" to host.memberStates.value.first().memberId, "proof" to "deadbeef"))
            assertEquals(MsgType.ERROR, s.getInputStream().readMsg().type)
            assertEquals(MsgType.HELLO, hello.type)
        }
    }

    @Test fun clockSyncConvergesAndHostSeesTrackReady(): Unit = runBlocking(Dispatchers.IO) {
        val r = receiver()
        assertTrue(r.join(target()) is JoinOutcome.Joined)
        eventually { r.clockSync.takeIf { it.sampleCount >= 3 } }
        // Same process, same clock: the offset must be tiny and RTT sane.
        assertTrue("offset ${r.clockSync.offsetNanos}", kotlin.math.abs(r.clockSync.offsetNanos) < 20_000_000)
        host.setTrack(offer)
        eventually { r.currentTrack }
        r.send(Msg.of(MsgType.TRACK_READY, "trackId" to offer.trackId))
        await { host.memberStates.value.firstOrNull()?.takeIf { it.readyTrackId == offer.trackId } }
    }

    @Test fun hostCommandsReachReceiversAndHostCloseIsReported(): Unit = runBlocking(Dispatchers.IO) {
        val a = receiver(); val b = receiver()
        assertTrue(a.join(target()) is JoinOutcome.Joined)
        assertTrue(b.join(target()) is JoinOutcome.Joined)
        eventually { host.memberStates.value.takeIf { it.size == 2 } }
        val gotA = async { withTimeout(5_000) { a.events.first { it is ReceiverEvent.Command } } }
        val gotB = async { withTimeout(5_000) { b.events.first { it is ReceiverEvent.Command } } }
        delay(100)
        host.broadcast(Msg.of(MsgType.PAUSE, "trackId" to "x", "positionMs" to 10L, "refNanos" to 1L, "playing" to false))
        assertEquals(MsgType.PAUSE, (gotA.await() as ReceiverEvent.Command).msg.type)
        assertNotNull(gotB.await())
        val closed = async { withTimeout(5_000) { a.events.first { it is ReceiverEvent.Closed } } }
        delay(100)
        host.stop("host_closed")
        assertEquals("host_closed", (closed.await() as ReceiverEvent.Closed).reason)
    }

    @Test fun receiverLeavingIsReflectedImmediately(): Unit = runBlocking(Dispatchers.IO) {
        val a = receiver()
        assertTrue(a.join(target()) is JoinOutcome.Joined)
        eventually { host.memberStates.value.takeIf { it.size == 1 } }
        a.leave()
        await { host.memberStates.value.takeIf { it.isEmpty() } }
    }

    @Test fun kickedReceiverIsRemovedAndToldWhy(): Unit = runBlocking(Dispatchers.IO) {
        val a = receiver()
        assertTrue(a.join(target()) is JoinOutcome.Joined)
        val member = eventually { host.memberStates.value.firstOrNull() }
        val closed = async { withTimeout(5_000) { a.events.first { it is ReceiverEvent.Closed } } }
        delay(100)
        host.kick(member.memberId)
        assertEquals("removed", (closed.await() as ReceiverEvent.Closed).reason)
        await { host.memberStates.value.takeIf { it.isEmpty() } }
    }
}
