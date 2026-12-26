package com.tunivo.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushMessageTest {
    private val release = Fixtures.releaseId(10)
    private fun data(type: String, vararg extra: Pair<String, String>) =
        mapOf("schemaVersion" to "1", "type" to type, "notificationId" to "11111111-1111-4111-8111-111111111111", "targetReleaseId" to release, "route" to "tunivo://updates") + extra

    @Test fun `all five documented types parse`() {
        listOf("new_version", "mandatory_update", "security_update", "bug_fix", "feature_announcement").forEach { wire ->
            assertEquals(wire, PushMessage.parse(data(wire))?.type?.wire)
        }
        assertEquals(release, PushMessage.parse(data("new_version"))!!.targetReleaseId)
    }

    @Test fun `a missing or different schemaVersion is ignored`() {
        assertNull(PushMessage.parse(data("new_version") - "schemaVersion"))
        assertNull(PushMessage.parse(data("new_version", "schemaVersion" to "2")))
    }

    @Test fun `unknown type or a route other than the update screen is ignored`() {
        assertNull(PushMessage.parse(data("root_me")))
        assertNull(PushMessage.parse(emptyMap()))
        assertNull(PushMessage.parse(data("new_version", "route" to "tunivo://join/abc")))
    }

    @Test fun `only an announcement skips the policy check`() {
        listOf("new_version", "security_update", "mandatory_update", "bug_fix").forEach { assertTrue(PushMessage.parse(data(it))!!.requiresPolicyCheck) }
        assertFalse(PushMessage.parse(data("feature_announcement"))!!.requiresPolicyCheck)
    }

    @Test fun `payload cannot carry a download address or a lock`() {
        val m = PushMessage.parse(data("mandatory_update", "apkUrl" to "https://evil.example/a.apk", "sha256" to "x", "mandatory" to "true"))!!
        assertEquals(PushMessage(PushType.MANDATORY_UPDATE, null, null, release, "11111111-1111-4111-8111-111111111111"), m)
    }

    @Test fun `a target release that is not a uuid is dropped`() = assertNull(PushMessage.parse(data("new_version", "targetReleaseId" to "../../x"))!!.targetReleaseId)

    @Test fun `notification block text is used and cleaned and bounded`() {
        val m = PushMessage.parse(data("feature_announcement"), "Hi\u0000" + "t".repeat(200), "m".repeat(500))!!
        assertTrue(m.title!!.length <= 80 && m.title.none { it.isISOControl() })
        assertEquals(200, m.message!!.length)
    }
}
