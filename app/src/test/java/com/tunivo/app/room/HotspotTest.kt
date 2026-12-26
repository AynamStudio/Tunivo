package com.tunivo.app.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.ServerSocket

class HotspotTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun ip(s: String) = InetAddress.getByName(s).address

    @Test fun subnetMatchingFollowsThePrefixLength() {
        assertTrue(Ipv4.sameSubnet(ip("192.168.43.1"), 24, ip("192.168.43.77")))
        assertFalse(Ipv4.sameSubnet(ip("192.168.43.1"), 24, ip("192.168.44.77")))
        assertTrue(Ipv4.sameSubnet(ip("10.1.2.3"), 12, ip("10.15.255.1")))
        assertFalse(Ipv4.sameSubnet(ip("10.1.2.3"), 12, ip("10.16.0.1")))
        assertTrue(Ipv4.sameSubnet(ip("172.20.10.1"), 28, ip("172.20.10.14")))
        assertFalse(Ipv4.sameSubnet(ip("172.20.10.1"), 28, ip("172.20.10.16")))
        assertFalse(Ipv4.sameSubnet(ip("10.0.0.1"), 0, ip("10.0.0.2")))
        assertFalse(Ipv4.sameSubnet(ByteArray(16), 64, ByteArray(16)))
    }

    @Test fun hotspotInterfacesAreRecognisedByNameAndSituation() {
        assertTrue(Interfaces.looksLikeHotspot("ap0", "192.168.43.1", "192.168.1.5"))
        assertTrue(Interfaces.looksLikeHotspot("swlan0", "192.168.43.1", null))
        assertTrue(Interfaces.looksLikeHotspot("wlan1", "192.168.49.1", "192.168.1.5"))
        assertTrue(Interfaces.looksLikeHotspot("wlan0", "192.168.43.1", null))
        assertFalse("the Wi-Fi client interface is not a hotspot", Interfaces.looksLikeHotspot("wlan0", "192.168.1.5", "192.168.1.5"))
        assertFalse(Interfaces.looksLikeHotspot("wlan0", "192.168.1.9", "192.168.1.5"))
        assertFalse(Interfaces.looksLikeHotspot("rmnet_data0", "10.20.30.40", null))
    }

    @Test fun wifiQrEscapesSpecialCharacters() {
        assertEquals("WIFI:T:WPA;S:Home;P:secret12;;", wifiQrPayload("Home", "secret12"))
        assertEquals("WIFI:T:WPA;S:a\\;b\\,c\\:d;P:p\\\\q\\\"r;;", wifiQrPayload("a;b,c:d", "p\\q\"r"))
        assertEquals("WIFI:T:nopass;S:Open;;", wifiQrPayload("Open", null))
    }

    @Test fun hostUsesThePreferredPortAndFallsBackWhenItIsTaken() {
        val taken = ServerSocket(0)
        val free = ServerSocket(0).use { it.localPort }
        fun host() = GroupHostManager(
            HostConfig("room-1", "Test room", "Host", 3),
            invitation = RoomInvitationManager(),
            clock = NanoClock { System.nanoTime() },
            transfer = AudioTransferManager(tmp.newFolder()),
            sourceFor = { null },
        )
        val first = host()
        val second = host()
        try {
            assertEquals(free, first.start(free))
            val port = second.start(taken.localPort)
            assertTrue("fell back to another port", port != taken.localPort && port > 0)
        } finally {
            first.stop(); second.stop(); taken.close()
        }
    }
}
