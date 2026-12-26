package com.tunivo.app.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The real HTTP client against a local server speaking the shapes of TUNIVO_API_CONTRACT.md v1.0.0. */
@RunWith(RobolectricTestRunner::class)
class UpdateApiContractTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = TestHttpServer()
    private lateinit var config: UpdateConfig
    private lateinit var api: HttpUpdateApi
    private var body = ""
    private var status = 200
    private val etag = "\"abc123\""

    @Before fun start() {
        server.handle("/api/v1/android/update-check") { req ->
            if (req.headers["if-none-match"] == etag) TestHttpServer.Response(304, headers = mapOf("ETag" to etag))
            else TestHttpServer.Response(status, body.toByteArray(), mapOf("ETag" to etag, "Content-Type" to "application/json"))
        }
        server.handle("/api/v1/android/installations/") { req -> TestHttpServer.Response(200, """{"success":true,"installationId":"${req.path.substringAfterLast('/')}","registered":true,"serverTime":"2026-01-01T00:00:00Z","nextHeartbeatAfterSeconds":7200}""".toByteArray()) }
        server.handle("/api/v1/android/events") { TestHttpServer.Response(200, """{"success":true,"acceptedCount":1,"duplicateCount":0,"rejectedCount":0,"serverTime":"2026-01-01T00:00:00Z"}""".toByteArray()) }
        server.start()
        config = UpdateConfig("http://127.0.0.1:${server.port}", setOf("127.0.0.1"), true, emptySet(), "stable")
        api = HttpUpdateApi(config, "TUNIVO-Android/test")
    }

    @After fun stop() { server.stop() }

    private fun releaseBody() = Fixtures.manifest(latest = 10, mandatory = true).copy(apkUrl = "http://127.0.0.1:${server.port}/api/v1/android/releases/${Fixtures.releaseId(10)}/download").toJson().toString()

    @Test fun `the update check sends exactly the four contract query parameters and the JSON headers`() {
        body = releaseBody()
        val id = "3f2b8a52-6d0e-4c83-9d61-0a1b2c3d4e5f"
        val r = api.checkForUpdate(UpdateCheckRequest(7, "0.7.0 beta", "internal", id))
        assertTrue(r is ApiResult.Ok)
        val req = server.requests.single()
        val query = req.path.substringAfter('?').split('&').associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        assertEquals(setOf("currentVersionCode", "currentVersionName", "channel", "installationId"), query.keys)
        assertEquals("7", query["currentVersionCode"])
        assertEquals("0.7.0 beta", query["currentVersionName"])
        assertEquals("internal", query["channel"])
        assertEquals(id, query["installationId"])
        assertEquals("application/json", req.headers["accept"])
        assertTrue(req.headers["user-agent"]!!.startsWith("TUNIVO-Android/"))
    }

    @Test fun `installationId is omitted when there is none`() {
        body = releaseBody()
        api.checkForUpdate(UpdateCheckRequest(7, "0.7.0", "stable", null))
        assertFalse(server.requests.single().path.contains("installationId"))
    }

    @Test fun `ETag is returned and If-None-Match yields not modified`() {
        body = releaseBody()
        assertEquals(etag, (api.checkForUpdate(UpdateCheckRequest(7, "0.7.0", "stable", null)) as ApiResult.Ok).etag)
        assertEquals(ApiResult.NotModified, api.checkForUpdate(UpdateCheckRequest(7, "0.7.0", "stable", null, ifNoneMatch = etag)))
    }

    @Test fun `error statuses become failures that carry the error code only`() {
        status = 503
        body = """{"success":false,"error":{"code":"release_not_configured","message":"x","requestId":"r","retryable":true}}"""
        val f = api.checkForUpdate(UpdateCheckRequest(7, "0.7.0", "stable", null)) as ApiResult.Failure
        assertEquals(503, f.httpStatus)
        assertEquals("release_not_configured", f.detail)
        status = 429
        assertEquals(CheckFailure.RATE_LIMITED, (api.checkForUpdate(UpdateCheckRequest(7, "0.7.0", "stable", null)) as ApiResult.Failure).kind)
    }

    @Test fun `registration uses PUT on the installation path with the contract body and no extra fields`() = runBlocking {
        val prefs = Fixtures.prefs(context)
        val inspector = FakeInspector(code = 7, name = "0.7.0")
        val registrar = DeviceRegistrar(prefs, UpdateRepository(api, config), inspector, config, permissionState = { NotificationPermissionState.GRANTED })
        prefs.pushToken = "token-value"
        assertTrue(registrar.registerIfNeeded())
        val req = server.requests.single()
        assertEquals("/api/v1/android/installations/${prefs.installId()}", req.path)
        assertEquals("PUT", req.method)
        assertTrue(prefs.nextHeartbeatAt > System.currentTimeMillis() + 7_000_000L)
    }

    @Test fun `registration body, token rules and heartbeat`() = runBlocking {
        val prefs = Fixtures.prefs(context)
        val api = FakeApi()
        val inspector = FakeInspector(code = 7, name = "0.7.0")
        var perm = NotificationPermissionState.GRANTED
        var clock = Fixtures.NOW
        val registrar = DeviceRegistrar(prefs, UpdateRepository(api, config), inspector, config, { perm }, { clock })
        prefs.pushToken = "token-value"
        assertTrue(registrar.registerIfNeeded())
        val (id, sent) = api.registrations.single()
        assertEquals(prefs.installId(), id)
        assertEquals(setOf("installationId", "versionCode", "versionName", "channel", "notificationPermission", "fcmToken"), sent.keys().asSequence().toSet())
        assertEquals(id, sent.getString("installationId"))
        assertEquals("token-value", sent.getString("fcmToken"))
        assertEquals("granted", sent.getString("notificationPermission"))

        registrar.registerIfNeeded()
        assertEquals("unchanged and inside the heartbeat window: no second call", 1, api.registrations.size)
        clock += 86_400_000L + 1
        registrar.registerIfNeeded()
        assertEquals("heartbeat due", 2, api.registrations.size)

        perm = NotificationPermissionState.DENIED
        registrar.registerIfNeeded()
        val denied = api.registrations.last().second
        assertTrue("a token is never sent without the permission", denied.isNull("fcmToken"))
        assertEquals("denied", denied.getString("notificationPermission"))

        perm = NotificationPermissionState.GRANTED
        prefs.notificationsEnabled = false
        registrar.registerIfNeeded()
        assertTrue("a token is never sent when the person turned update notifications off", api.registrations.last().second.isNull("fcmToken"))
        inspector.code = 8
        registrar.registerIfNeeded()
        assertEquals("a version change registers again", 8, api.registrations.last().second.getInt("versionCode"))
    }

    @Test fun `events carry every contract field with a stable eventId and at most 50 per batch`() = runBlocking {
        val prefs = Fixtures.prefs(context)
        val api = FakeApi()
        val inspector = FakeInspector(code = 7)
        val repo = UpdateRepository(api, config)
        val analytics = UpdateAnalytics(prefs, repo, inspector) { Fixtures.NOW }
        val release = Fixtures.manifest(latest = 10)
        analytics.track(UpdateEvent.DOWNLOAD_FAILED, release, downloadedBytes = 5, totalBytes = 1000, failure = FailureCode.NETWORK_ERROR)
        analytics.track(UpdateEvent.UPDATE_CHECK)
        repeat(60) { analytics.track(UpdateEvent.PROMPT_IMPRESSION, release) }
        val queued = prefs.peekEvents(100)
        val keys = setOf("eventId", "eventType", "clientOccurredAt", "installedVersionCode", "targetReleaseId", "targetVersionCode", "downloadedBytes", "totalBytes", "failureCode")
        queued.forEach { assertEquals(keys, it.keys().asSequence().toSet()) }
        val first = queued.first()
        assertEquals("download_failed", first.getString("eventType"))
        assertEquals("network_error", first.getString("failureCode"))
        assertEquals(Fixtures.releaseId(10), first.getString("targetReleaseId"))
        assertTrue(UpdateManifest.isUuid(first.getString("eventId")))
        assertTrue(java.time.Instant.parse(first.getString("clientOccurredAt")).toEpochMilli() == (Fixtures.NOW / 1000) * 1000)
        assertTrue(queued[1].isNull("targetReleaseId") && queued[1].isNull("failureCode"))

        api.eventsOk = false
        analytics.flush()
        assertEquals("a failed send keeps the events", queued.map { it.getString("eventId") }, prefs.peekEvents(100).map { it.getString("eventId") })
        api.eventsOk = true
        analytics.flush()
        assertEquals(50, api.events.size)
        assertEquals("the same eventIds are retried", queued.take(50).map { it.getString("eventId") }, api.events.map { it.getString("eventId") })
        analytics.flush()
        assertEquals(queued.size, api.events.size)
        assertTrue(prefs.peekEvents(10).isEmpty())
    }

    @Test fun `the checker applies a 304 to the cached answer and sends the stored ETag`() = runBlocking {
        body = releaseBody()
        val prefs = Fixtures.prefs(context)
        val inspector = FakeInspector(code = 5)
        val gate = UpdatePolicyGate(prefs, inspector::installedVersionCode, {})
        val checker = UpdateChecker(UpdateRepository(api, config), prefs, gate, inspector, config)
        assertTrue(checker.check() is UpdateResult.MandatoryRequired)
        assertNotNull(prefs.cachedCheck("5|0.5.0|stable"))
        assertTrue("304 re-applies the cached mandatory answer", checker.check() is UpdateResult.MandatoryRequired)
        assertEquals(etag, server.requests.last().headers["if-none-match"])
        assertTrue(gate.isLocked)
    }

    @Test fun `a no release answer is up to date and clears the offer but not a stored lock`() = runBlocking {
        body = noReleaseJson(2)
        val prefs = Fixtures.prefs(context)
        val inspector = FakeInspector(code = 5)
        val gate = UpdatePolicyGate(prefs, inspector::installedVersionCode, {})
        val checker = UpdateChecker(UpdateRepository(api, config), prefs, gate, inspector, config)
        assertEquals(UpdateResult.UpToDate, checker.check())
        assertNull(prefs.knownRelease)
        assertFalse(gate.isLocked)
    }

    @Test fun `unknown response properties are ignored`() = runBlocking {
        body = JSONObject(releaseBody()).put("futureField", listOf(1, 2)).toString()
        val prefs = Fixtures.prefs(context)
        val inspector = FakeInspector(code = 5)
        val gate = UpdatePolicyGate(prefs, inspector::installedVersionCode, {})
        assertTrue(UpdateChecker(UpdateRepository(api, config), prefs, gate, inspector, config).check() is UpdateResult.MandatoryRequired)
    }
}
