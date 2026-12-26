package com.tunivo.app.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The whole update workflow with fakes only for Android's installer and package manager. */
@RunWith(RobolectricTestRunner::class)
class UpdateFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val apk = "pretend-apk-bytes".toByteArray()
    private val apkSha = ApkIntegrityVerifier.sha256(File.createTempFile("tunivo-test", ".apk").also { it.writeBytes(apk); it.deleteOnExit() })
    private val server = TestHttpServer()
    private lateinit var config: UpdateConfig
    private val inspector = FakeInspector(code = 5, name = "0.5.0")
    private val api = FakeApi()
    private val installer = FakeInstaller()
    private val notifier = FakeNotifier()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var visible = true
    private var lockedActivations = 0
    private lateinit var prefs: UpdatePreferences
    private lateinit var gate: UpdatePolicyGate
    private lateinit var manager: UpdateManager
    private val prefsName = "flow_${System.nanoTime()}"

    @Before fun setUp() {
        listOf(5L, 10L, 12L).forEach { code -> server.handle("/api/v1/android/releases/${Fixtures.releaseId(code)}/download") { TestHttpServer.Response(200, apk) } }
        server.start()
        config = UpdateConfig("http://127.0.0.1:${server.port}", setOf("127.0.0.1"), true, emptySet(), "test")
        build()
    }

    private fun build() {
        prefs = Fixtures.prefs(context, prefsName, config)
        gate = UpdatePolicyGate(prefs, inspector::installedVersionCode, { lockedActivations++ }, installedIdentityIsOfficial = { true })
        val repo = UpdateRepository(api, config)
        val analytics = UpdateAnalytics(prefs, repo, inspector)
        manager = UpdateManager(
            prefs, gate, UpdateChecker(repo, prefs, gate, inspector, config), analytics,
            UpdateDownloader(File(tmpDir, "u"), config, { Long.MAX_VALUE }), ApkIntegrityVerifier(inspector, config), installer, notifier,
            DeviceRegistrar(prefs, repo, inspector, config, permissionState = { NotificationPermissionState.GRANTED }), inspector, scope, { visible },
        )
    }

    private val tmpDir by lazy { tmp.newFolder() }

    @After fun tearDown() { server.stop(); scope.cancel() }

    private fun release(code: Long, mandatory: Boolean, minimum: Long = 1) = Fixtures.manifest(
        latest = code, minimum = minimum, mandatory = mandatory, name = "9.9.$code",
        url = "http://127.0.0.1:${server.port}/api/v1/android/releases/${Fixtures.releaseId(code)}/download", sha = apkSha, size = apk.size.toLong(),
    )

    private fun serve(m: UpdateManifest) { api.checkResult = ApiResult.Ok(responseJson(m)) }

    private fun await(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond()) { check(System.currentTimeMillis() < end) { "Timed out waiting for $what" }; Thread.sleep(20) }
    }

    private fun events() = api.events.map { it.getString("eventType") }

    private fun flush() = runBlocking { UpdateAnalytics(prefs, UpdateRepository(api, config), inspector).flush() }

    @Test fun `mandatory update end to end - locks, downloads, verifies, installs, and unlocks only after the new version is read`() {
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        assertTrue(gate.isLocked)
        assertEquals(1, lockedActivations)

        inspector.archive = ApkInfo("com.tunivo.app", 10, "9.9.10", setOf("aa"))
        manager.startUpdate()
        await("installer launch") { installer.installed.isNotEmpty() }
        assertTrue("installer launched but the app must stay locked", gate.isLocked)
        assertTrue(manager.ui.value.phase == UpdatePhase.AwaitingInstaller)
        assertEquals(10L, prefs.pendingInstallVersionCode)

        // Android replaces the app. The new process starts, reads its own version and rechecks.
        inspector.code = 10; inspector.name = "9.9.10"
        build()
        serve(release(10, mandatory = true))
        manager.onForeground(cold = true)
        await("unlock") { !gate.isLocked }
        assertEquals(0L, prefs.pendingInstallVersionCode)
        assertEquals(null, prefs.lock())
        flush()
        val sent = events()
        listOf("update_check", "update_button_clicked", "apk_download_started", "apk_download_completed", "installer_launched", "update_confirmed")
            .forEach { assertTrue("missing $it in $sent", it in sent) }
    }

    @Test fun `a locked app installs a newer published release when the locked build was withdrawn, and stays locked until then`() {
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        assertTrue(gate.isLocked)
        server.handle("/api/v1/android/releases/${Fixtures.releaseId(10)}/download") { TestHttpServer.Response(410, "{}".toByteArray()) }
        serve(release(12, mandatory = false))
        runBlocking { manager.check(CheckTrigger.MANUAL) }
        assertTrue("an optional answer must never clear the lock", gate.isLocked)
        inspector.archive = ApkInfo("com.tunivo.app", 12, "9.9.12", setOf("aa"))
        manager.startUpdate()
        await("installer launch") { installer.installed.isNotEmpty() }
        assertEquals(12L, prefs.pendingInstallVersionCode)
        assertTrue(gate.isLocked)
    }

    @Test fun `cancelling the installer keeps a mandatory lock`() {
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        inspector.archive = ApkInfo("com.tunivo.app", 10, "9.9.10", setOf("aa"))
        manager.startUpdate()
        await("installer launch") { installer.installed.isNotEmpty() }
        manager.onInstallStatus(InstallStatus.Cancelled)
        assertTrue(gate.isLocked)
        val phase = manager.ui.value.phase as UpdatePhase.Failed
        assertEquals(UpdateErrorKind.INSTALL_CANCELLED, phase.error.kind)
        assertEquals(0L, prefs.pendingInstallVersionCode)
        // Retry is possible.
        manager.startUpdate()
        await("second installer launch") { installer.installed.size == 2 }
    }

    @Test fun `a file that fails verification is deleted, never reaches the installer, and the lock stays`() {
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        inspector.archive = ApkInfo("com.tunivo.app", 10, "9.9.10", setOf("attacker"))
        manager.startUpdate()
        await("failure") { manager.ui.value.phase is UpdatePhase.Failed }
        assertTrue(installer.installed.isEmpty())
        assertTrue(gate.isLocked)
        assertEquals(UpdateErrorKind.VERIFICATION, (manager.ui.value.phase as UpdatePhase.Failed).error.kind)
        assertTrue(File(tmpDir, "u").listFiles().orEmpty().none { it.name.endsWith(".apk") })
        flush()
        assertTrue("signature_failed" in events())
    }

    @Test fun `missing install permission pauses before the installer and does not unlock`() {
        installer.allowed = false
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        inspector.archive = ApkInfo("com.tunivo.app", 10, "9.9.10", setOf("aa"))
        manager.startUpdate()
        await("permission phase") { manager.ui.value.phase == UpdatePhase.AwaitingInstallPermission }
        assertTrue(installer.installed.isEmpty())
        assertTrue(gate.isLocked)
        installer.allowed = true
        manager.continueAfterPermission()
        await("installer launch") { installer.installed.isNotEmpty() }
    }

    @Test fun `offline with no apk shows a retryable offline error and stays locked`() {
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        server.stop()
        manager.startUpdate()
        await("failure") { manager.ui.value.phase is UpdatePhase.Failed }
        assertTrue(gate.isLocked)
        assertTrue(installer.installed.isEmpty())
    }

    @Test fun `the download route may redirect to a signed https object url and the file is still verified`() {
        server.handle("/api/v1/android/releases/${Fixtures.releaseId(10)}/download") { TestHttpServer.Response(302, ByteArray(0), mapOf("Location" to "/signed/object?X-Signature=abc")) }
        server.handle("/signed/object") { TestHttpServer.Response(200, apk) }
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        inspector.archive = ApkInfo("com.tunivo.app", 10, "9.9.10", setOf("aa"))
        manager.startUpdate()
        await("installer launch") { installer.installed.isNotEmpty() }
        assertTrue(gate.isLocked)
    }

    @Test fun `a push with the update action shows the update through a fresh check`() {
        serve(release(10, mandatory = false))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        manager.dismissOptional()
        runBlocking { manager.check(CheckTrigger.PUSH) }
        assertTrue(manager.ui.value.optionalPrompt != null)
    }

    @Test fun `the check sends exactly the contract query values and an installation id`() {
        serve(release(10, mandatory = false))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        val r = api.lastRequest!!
        assertEquals(5L, r.currentVersionCode)
        assertEquals("0.5.0", r.currentVersionName)
        assertEquals("test", r.channel)
        assertTrue(UpdateManifest.isUuid(r.installationId!!))
    }

    @Test fun `optional update failure never locks the app`() {
        serve(release(10, mandatory = false))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        assertFalse(gate.isLocked)
        assertTrue(manager.ui.value.optionalPrompt != null)
        inspector.archive = ApkInfo("com.tunivo.app", 10, "9.9.10", setOf("bad"))
        manager.startUpdate()
        await("failure") { manager.ui.value.phase is UpdatePhase.Failed }
        assertFalse(gate.isLocked)
        assertEquals(0, lockedActivations)
    }

    @Test fun `later hides the optional prompt for the cooldown and manual check shows it again`() {
        serve(release(10, mandatory = false))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        manager.dismissOptional()
        assertEquals(null, manager.ui.value.optionalPrompt)
        runBlocking { manager.check(CheckTrigger.BACKGROUND) }
        assertEquals("dismissed version is not re-offered during the cooldown", null, manager.ui.value.optionalPrompt)
        runBlocking { manager.check(CheckTrigger.MANUAL) }
        assertTrue(manager.ui.value.optionalPrompt != null)
    }

    @Test fun `foreground checks respect the cooldown`() {
        serve(release(5, mandatory = false))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        val after = api.checks
        runBlocking { manager.check(CheckTrigger.FOREGROUND) }
        assertEquals(after, api.checks)
        runBlocking { manager.check(CheckTrigger.MANUAL) }
        assertEquals(after + 1, api.checks)
    }

    @Test fun `a push only triggers a backend check and never locks by itself`() {
        api.checkResult = ApiResult.Failure(CheckFailure.OFFLINE)
        runBlocking { manager.onPush(PushMessage(PushType.MANDATORY_UPDATE, "t", "m", null, null)) }
        assertFalse("a push payload is not authoritative", gate.isLocked)
        assertEquals(1, api.checks)
        serve(release(10, mandatory = true))
        runBlocking { manager.onPush(PushMessage(PushType.MANDATORY_UPDATE, null, null, null, null)) }
        assertTrue(gate.isLocked)
    }

    @Test fun `announcements show a notice without a policy check and respect the notification setting`() {
        runBlocking { manager.onPush(PushMessage(PushType.FEATURE_ANNOUNCEMENT, "Hello", "World", null, null)) }
        assertEquals(listOf("Hello"), notifier.announcements)
        assertEquals(0, api.checks)
        manager.setNotificationsEnabled(false)
        runBlocking { manager.onPush(PushMessage(PushType.FEATURE_ANNOUNCEMENT, "Again", "x", null, null)) }
        assertEquals(1, notifier.announcements.size)
    }

    @Test fun `a mandatory update still works with notifications disabled and is notified only while backgrounded`() {
        manager.setNotificationsEnabled(false)
        visible = false
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.BACKGROUND) }
        assertTrue(gate.isLocked)
        assertEquals(1, notifier.mandatory.size)
        runBlocking { manager.check(CheckTrigger.BACKGROUND) }
        assertEquals("the same requirement is not re-announced", 1, notifier.mandatory.size)
    }

    @Test fun `analytics failure does not affect enforcement`() {
        api.eventsOk = false
        serve(release(10, mandatory = true))
        runBlocking { manager.check(CheckTrigger.LAUNCH) }
        assertTrue(gate.isLocked)
        flush()
        assertTrue(prefs.peekEvents(10).isNotEmpty())
    }
}
