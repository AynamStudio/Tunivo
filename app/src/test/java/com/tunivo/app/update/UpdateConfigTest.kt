package com.tunivo.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateConfigTest {
    private val c = Fixtures.config

    @Test fun `only https on a trusted host is trusted`() {
        assertTrue(c.isTrustedUrl("https://${Fixtures.HOST}/x"))
        assertTrue(c.isTrustedUrl("https://${Fixtures.HOST.uppercase()}/x"))
        assertFalse(c.isTrustedUrl("http://${Fixtures.HOST}/x"))
        assertFalse(c.isTrustedUrl("https://other.example/x"))
        assertFalse(c.isTrustedUrl("https://${Fixtures.HOST}.evil.example/x"))
        assertFalse(c.isTrustedUrl("https://user:pw@${Fixtures.HOST}/x"))
        assertFalse(c.isTrustedUrl("ftp://${Fixtures.HOST}/x"))
        assertFalse(c.isTrustedUrl("not a url"))
    }

    @Test fun `cleartext is possible only when the build explicitly allows it`() {
        val debug = UpdateConfig("http://localhost:1", setOf("localhost"), true, emptySet(), "debug")
        assertTrue(debug.isTrustedUrl("http://localhost:1/x"))
        assertFalse(debug.isTrustedUrl("http://elsewhere:1/x"))
    }

    @Test fun `fingerprints are normalised`() {
        val withCert = UpdateConfig("https://a", setOf("a"), false, setOf("AA:BB:cc"), "stable")
        assertEquals(setOf("aabbcc"), withCert.officialCertSha256)
    }
}
