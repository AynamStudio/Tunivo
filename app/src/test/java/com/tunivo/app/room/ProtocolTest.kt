package com.tunivo.app.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.util.Random

class ProtocolTest {
    @Test fun messageRoundTrips() {
        val out = ByteArrayOutputStream()
        out.writeMsg(Msg.of(MsgType.SEEK, "positionMs" to 1234L, "playing" to true))
        val msg = ByteArrayInputStream(out.toByteArray()).readMsg()
        assertEquals(MsgType.SEEK, msg.type)
        assertEquals(1234L, msg.long("positionMs"))
        assertTrue(msg.bool("playing"))
    }

    @Test fun oversizedFrameIsRefusedBeforeAllocating() {
        val bytes = byteArrayOf(Wire.FRAME_CONTROL.toByte(), 0x7f, 0, 0, 0)
        try {
            FrameCodec.read(ByteArrayInputStream(bytes))
            fail()
        } catch (_: ProtocolException) {
        }
    }

    @Test fun negativeLengthAndUnknownTypeAreRefused() {
        for (bytes in listOf(byteArrayOf(1, -1, -1, -1, -1), byteArrayOf(9, 0, 0, 0, 1, 0))) {
            try {
                FrameCodec.read(ByteArrayInputStream(bytes))
                fail()
            } catch (_: ProtocolException) {
            }
        }
    }

    @Test fun wrongVersionOrGarbageIsNotAMessage() {
        assertNull(Msg.parse("not json".toByteArray()))
        assertNull(Msg.parse("""{"t":"PLAY","v":99}""".toByteArray()))
        assertNull(Msg.parse("""{"v":1}""".toByteArray()))
        assertNotNull(Msg.parse("""{"t":"PLAY","v":1}""".toByteArray()))
    }

    @Test fun randomBytesNeverCrashTheReader() {
        val random = Random(42)
        repeat(2_000) {
            val bytes = ByteArray(random.nextInt(300)).also(random::nextBytes)
            try {
                ByteArrayInputStream(bytes).readMsg()
            } catch (_: IOException) {
                // ProtocolException and EOFException are both IOExceptions: the allowed failure mode.
            }
        }
    }

    @Test fun truncatedFrameIsEof() {
        val out = ByteArrayOutputStream()
        out.writeMsg(Msg.of(MsgType.PLAY))
        val cut = out.toByteArray().copyOf(out.size() - 3)
        try {
            ByteArrayInputStream(cut).readMsg()
            fail()
        } catch (_: EOFException) {
        }
    }

    @Test fun trackOfferRejectsUnsafeValues() {
        val good = TrackOffer("t1", "Song", "A", null, 1000, 10, "a".repeat(64), "audio/mpeg", "mp3")
        assertNotNull(TrackOffer.fromJson(good.toJson()))
        assertNull(TrackOffer.fromJson(good.copy(extension = "../x").toJson()))
        assertNull(TrackOffer.fromJson(good.copy(sizeBytes = TrackOffer.MAX_BYTES + 1).toJson()))
        assertNull(TrackOffer.fromJson(good.copy(sha256 = "short").toJson()))
        assertNull(TrackOffer.fromJson(good.copy(trackId = "").toJson()))
    }

    @Test fun invitationLinkRoundTripsAndOmitsTheShortCode() {
        val inv = RoomInvitationManager().build("room1", "Friday", "Manya", "192.168.1.5", 4040)
        val link = inv.toLink()
        val parsed = Invitation.parseLink(link)!!
        assertEquals(inv.token, parsed.token)
        assertEquals(4040, parsed.port)
        assertTrue(!link.contains(inv.code) || inv.code.length != 6)
        assertNull(Invitation.parseLink("https://example.com"))
        assertNull(Invitation.parseLink("tunivo://join?d=%%%"))
    }
}
