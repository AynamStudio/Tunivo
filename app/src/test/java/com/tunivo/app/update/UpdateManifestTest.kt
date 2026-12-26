package com.tunivo.app.update

import com.tunivo.app.update.Fixtures.config
import com.tunivo.app.update.Fixtures.manifest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdateManifestTest {
    private fun parse(json: JSONObject) = UpdateManifest.parse(json.toString(), config)
    private fun base() = manifest().toJson()
    private fun mandatory() = manifest(mandatory = true).toJson()
    private fun assertInvalid(json: JSONObject, contains: String? = null) {
        val r = parse(json)
        assertTrue("expected Invalid but was $r", r is UpdateManifest.Parsed.Invalid)
        if (contains != null) assertTrue((r as UpdateManifest.Parsed.Invalid).reason, r.reason.contains(contains, ignoreCase = true))
    }

    @Test fun `a well formed response is accepted and round trips`() {
        val r = parse(base()) as UpdateManifest.Parsed.Release
        assertEquals(manifest(), r.manifest)
        assertEquals(manifest(), UpdateManifest.restore(r.manifest.toJson().toString(), config))
    }

    @Test fun `a mandatory response is accepted with its required version`() {
        val m = (parse(mandatory()) as UpdateManifest.Parsed.Release).manifest
        assertEquals(10L, m.requiredVersionCode)
        assertEquals("release_mandatory", m.mandatoryReason)
    }

    @Test fun `unknown properties are ignored`() = assertTrue(parse(base().put("somethingNew", mapOf("a" to 1))) is UpdateManifest.Parsed.Release)

    @Test fun `a 200 with no release is a normal answer that announces nothing`() {
        val r = UpdateManifest.parse(noReleaseJson(revision = 3), config)
        assertEquals(UpdateManifest.Parsed.NoRelease(3), r)
    }

    @Test fun `no release data with an update announced is refused`() {
        val json = JSONObject(noReleaseJson()).put("updateAvailable", true)
        assertInvalid(json)
        assertInvalid(JSONObject(noReleaseJson()).put("mandatory", true).put("requiredVersionCode", 3))
    }

    @Test fun `success false and non json are refused`() {
        assertInvalid(base().put("success", false))
        assertTrue(UpdateManifest.parse("<html>", config) is UpdateManifest.Parsed.Invalid)
    }

    @Test fun `a different contract major version is refused`() {
        assertInvalid(base().put("contractVersion", "2.0.0"), "contractVersion")
        assertTrue(parse(base().put("contractVersion", "1.4.2")) is UpdateManifest.Parsed.Release)
    }

    @Test fun `version codes must be integers`() {
        assertInvalid(base().put("latestVersionCode", "10"))
        assertInvalid(base().put("latestVersionCode", 10.5))
        assertInvalid(base().put("minimumSupportedVersionCode", JSONObject.NULL))
    }

    @Test fun `mandatory must be a real boolean`() = assertInvalid(base().put("mandatory", "true"))

    @Test fun `mandatory requires requiredVersionCode equal to latest and a reason and a policy`() {
        assertInvalid(mandatory().put("requiredVersionCode", JSONObject.NULL), "requiredVersionCode")
        assertInvalid(mandatory().put("requiredVersionCode", 9), "requiredVersionCode")
        assertInvalid(mandatory().put("mandatoryReason", JSONObject.NULL), "mandatoryReason")
        assertInvalid(mandatory().put("mandatoryReason", "because"), "mandatoryReason")
        assertInvalid(mandatory().put("policyId", JSONObject.NULL), "policyId")
    }

    @Test fun `a non mandatory response must not carry a requirement`() {
        assertInvalid(base().put("requiredVersionCode", 10), "null")
        assertInvalid(base().put("mandatoryReason", "release_mandatory"), "null")
    }

    @Test fun `minimum above latest is refused so bad data cannot lock the app`() =
        assertInvalid(base().put("latestVersionCode", 5).put("minimumSupportedVersionCode", 9), "minimum")

    @Test fun `apk url must be the https download route of the release on a trusted host`() {
        val id = Fixtures.releaseId(10)
        assertInvalid(base().put("apkUrl", "http://${Fixtures.HOST}/api/v1/android/releases/$id/download"), "apkUrl")
        assertInvalid(base().put("apkUrl", "https://evil.example/api/v1/android/releases/$id/download"), "apkUrl")
        assertInvalid(base().put("apkUrl", "https://${Fixtures.HOST}@evil.example/api/v1/android/releases/$id/download"), "apkUrl")
        assertInvalid(base().put("apkUrl", "https://${Fixtures.HOST}/apk/tunivo.apk"), "apkUrl")
        assertInvalid(base().put("apkUrl", "https://${Fixtures.HOST}/api/v1/android/releases/${Fixtures.releaseId(11)}/download"), "apkUrl")
        assertInvalid(base().put("apkUrl", "https://${Fixtures.HOST}/api/v1/android/releases/$id/download?x=1"), "apkUrl")
        assertInvalid(base().put("apkUrl", "file:///sdcard/a.apk"), "apkUrl")
        assertInvalid(base().put("apkUrl", JSONObject.NULL))
    }

    @Test fun `sha256 must be 64 lower case hex digits`() {
        assertInvalid(base().put("sha256", "abc"), "sha256")
        assertInvalid(base().put("sha256", "z".repeat(64)), "sha256")
        assertInvalid(base().put("sha256", Fixtures.SHA.uppercase()), "sha256")
    }

    @Test fun `file size must be a positive integer in range`() {
        assertInvalid(base().put("fileSize", 0))
        assertInvalid(base().put("fileSize", -1))
        assertInvalid(base().put("fileSize", 10_000_000_000L))
    }

    @Test fun `ids must be uuids and channel a known value`() {
        assertInvalid(base().put("releaseId", "not-a-uuid"), "releaseId")
        assertInvalid(base().put("channel", "nightly"), "channel")
        assertInvalid(base().put("policyId", "x"), "policyId")
    }

    @Test fun `remote text is stripped of control characters and bounded`() {
        val json = base().put("releaseTitle", "Hello\u0000\u0007 World " + "x".repeat(500))
            .put("releaseNotes", org.json.JSONArray(listOf("a\nb\u0000", "y".repeat(1000))))
        val m = (parse(json) as UpdateManifest.Parsed.Release).manifest
        assertTrue(m.releaseTitle.length <= 120)
        assertTrue(m.releaseTitle.none { it.isISOControl() })
        assertTrue(m.releaseNotes.all { it.length <= 500 && it.none { c -> c.isISOControl() } })
    }

    @Test fun `a stored manifest that is corrupt restores to null and one on another host still restores`() {
        assertNull(UpdateManifest.restore("not json", config))
        assertNull(UpdateManifest.restore("{}", config))
        val other = UpdateConfig("https://other.invalid", setOf("other.invalid"), false, emptySet(), "stable")
        assertEquals(manifest(), UpdateManifest.restore(manifest().toJson().toString(), other))
    }
}
