package com.tunivo.app.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tunivo.app.update.Fixtures.manifest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The offline and persistence scenarios of the mandatory-update policy, against real preferences storage. */
@RunWith(RobolectricTestRunner::class)
class MandatoryUpdateEnforcementTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefsName = "enforce_${System.nanoTime()}"
    private val inspector = FakeInspector(code = 5, name = "0.5.0")
    private val api = FakeApi()
    private var activations = 0
    private var clock = Fixtures.NOW

    private fun prefs() = Fixtures.prefs(context, prefsName)
    private var officialIdentity = true
    private fun gate(p: UpdatePreferences = prefs()) =
        UpdatePolicyGate(p, inspector::installedVersionCode, { activations++ }, { clock }, { officialIdentity })
    private fun checker(p: UpdatePreferences, g: UpdatePolicyGate) =
        UpdateChecker(UpdateRepository(api, Fixtures.config), p, g, inspector, Fixtures.config) { clock }

    private fun respond(m: UpdateManifest) { api.checkResult = ApiResult.Ok(responseJson(m)) }

    // Scenario A: no mandatory update ever received.
    @Test fun `no mandatory update ever received - offline use is normal and never falsely locked`() = runBlocking {
        val p = prefs(); val g = gate(p)
        api.checkResult = ApiResult.Failure(CheckFailure.OFFLINE)
        val r = checker(p, g).check()
        assertTrue(r is UpdateResult.Failed)
        assertEquals(GateState.Open, g.state.value)
        assertFalse(g.isLocked)
        assertEquals(0, activations)
    }

    @Test fun `optional failures and optional releases never lock`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, minimum = 1, mandatory = false))
        assertTrue(checker(p, g).check() is UpdateResult.OptionalAvailable)
        assertEquals(GateState.Open, g.state.value)
        api.checkResult = ApiResult.Ok("garbage")
        assertTrue(checker(p, g).check() is UpdateResult.Failed)
        assertEquals(GateState.Open, g.state.value)
        assertNull(p.lock())
    }

    // Scenario B: cached mandatory policy while offline, including after restart.
    @Test fun `cached mandatory policy keeps the app locked offline and across restart`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true))
        val r = checker(p, g).check() as UpdateResult.MandatoryRequired
        assertTrue(r.newlyLocked)
        assertTrue(g.isLocked)

        // The device goes offline and the process is killed and restarted.
        api.checkResult = ApiResult.Failure(CheckFailure.OFFLINE)
        val restarted = gate(prefs())
        assertTrue("lock must be restored from storage", restarted.isLocked)
        restarted.enforceIfLocked()
        assertEquals("a restored lock must stop restricted work at process start", 2, activations)
        assertTrue(checker(prefs(), restarted).check() is UpdateResult.Failed)
        assertTrue("a failed check must not lift the lock", restarted.isLocked)
    }

    // Scenario C: mandatory policy arrives while the app is running.
    @Test fun `mandatory policy received while running locks immediately and stops restricted work once`() = runBlocking {
        val p = prefs(); val g = gate(p)
        assertEquals(GateState.Open, g.state.value)
        respond(manifest(latest = 10, mandatory = true))
        checker(p, g).check()
        assertTrue(g.state.value is GateState.Locked)
        assertEquals(1, activations)
        checker(p, g).check()
        assertEquals("repeated checks do not re-run shutdown", 1, activations)
    }

    @Test fun `a mandatory response for the minimum supported version locks`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, minimum = 8, mandatory = true).copy(mandatoryReason = "minimum_supported_version"))
        assertTrue(checker(p, g).check() is UpdateResult.MandatoryRequired)
        assertTrue(g.isLocked)
    }

    @Test fun `the persisted lock holds every field the contract requires`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, minimum = 8, mandatory = true, revision = 7))
        checker(p, g).check()
        val lock = prefs().lock()!!
        assertEquals(Fixtures.POLICY_ID, lock.manifest.policyId)
        assertEquals(7L, lock.policyRevision)
        assertEquals(10L, lock.requiredVersionCode)
        assertEquals(8L, lock.manifest.minimumSupportedVersionCode)
        assertEquals(10L, lock.manifest.latestVersionCode)
        assertTrue(lock.manifest.apkUrl.endsWith("/download"))
        assertEquals(Fixtures.SHA, lock.manifest.sha256)
        assertEquals(1000L, lock.manifest.fileSize)
        assertEquals(Fixtures.NOW, lock.receivedAt)
    }

    // Scenario D: time never unlocks.
    @Test fun `time passing and restarts do not unlock the app`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true))
        checker(p, g).check()
        clock = java.time.Instant.parse("2035-01-01T00:00:00Z").toEpochMilli()
        val restarted = gate(prefs())
        assertTrue("an old cached policy still locks", restarted.isLocked)
        api.checkResult = ApiResult.Failure(CheckFailure.OFFLINE)
        checker(prefs(), restarted).check()
        assertTrue(restarted.isLocked)
    }

    @Test fun `server errors, unconfigured answers and invalid bodies never clear the lock`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true))
        checker(p, g).check()
        for (failure in listOf(ApiResult.Failure(CheckFailure.SERVER, 503, "release_not_configured"), ApiResult.Failure(CheckFailure.TIMEOUT), ApiResult.Failure(CheckFailure.RATE_LIMITED, 429), ApiResult.Ok("{}"), ApiResult.Ok("<html>"))) {
            api.checkResult = failure
            assertTrue(checker(prefs(), g).check() is UpdateResult.Failed)
            assertTrue(g.isLocked)
        }
    }

    @Test fun `a no release answer never clears the lock`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true))
        checker(p, g).check()
        api.checkResult = ApiResult.Ok(noReleaseJson(revision = 99))
        assertEquals(UpdateResult.UpToDate, checker(prefs(), g).check())
        assertTrue(g.isLocked)
        assertTrue(gate(prefs()).isLocked)
    }

    @Test fun `an optional answer cannot erase the lock while the installed version is below the requirement`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true, revision = 2))
        checker(p, g).check()
        respond(manifest(latest = 10, minimum = 1, mandatory = false, revision = 3))
        assertTrue(checker(prefs(), g).check() is UpdateResult.OptionalAvailable)
        assertTrue(g.isLocked)
        assertTrue(gate(prefs()).isLocked)
    }

    @Test fun `an older policy revision never weakens or replaces a newer requirement`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 12, mandatory = true, revision = 5))
        checker(p, g).check()
        respond(manifest(latest = 10, mandatory = true, revision = 4))
        assertTrue(checker(prefs(), g).check() is UpdateResult.MandatoryRequired)
        assertEquals(12L, prefs().lock()!!.requiredVersionCode)
        assertEquals(5L, prefs().lock()!!.policyRevision)
    }

    @Test fun `a newer mandatory response raises the stored requirement`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true, revision = 1))
        checker(p, g).check()
        respond(manifest(latest = 12, mandatory = true, revision = 2))
        checker(p, g).check()
        assertEquals(12L, prefs().lock()!!.requiredVersionCode)
        assertEquals(1, activations)
    }

    // Unlock paths.
    @Test fun `unlock happens only when the real installed version satisfies the lock`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true))
        checker(p, g).check()
        assertTrue(g.reevaluate() is UpdatePolicyGate.Reevaluation.StillLocked)
        inspector.code = 9
        assertTrue("one version short is still locked", g.reevaluate() is UpdatePolicyGate.Reevaluation.StillLocked)
        inspector.code = 10
        assertTrue(g.reevaluate() is UpdatePolicyGate.Reevaluation.SatisfiedByInstall)
        assertEquals(GateState.Open, g.state.value)
        assertNull(prefs().lock())
    }

    @Test fun `a high enough version with an unverified signing identity does not unlock`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true))
        checker(p, g).check()
        inspector.code = 11
        officialIdentity = false
        assertTrue(g.reevaluate() is UpdatePolicyGate.Reevaluation.StillLocked)
        assertTrue(gate(prefs()).isLocked)
        officialIdentity = true
        assertTrue(g.reevaluate() is UpdatePolicyGate.Reevaluation.SatisfiedByInstall)
    }

    @Test fun `after install the recheck can relock when a newer requirement exists`() = runBlocking {
        val p = prefs(); val g = gate(p)
        respond(manifest(latest = 10, mandatory = true))
        checker(p, g).check()
        inspector.code = 10
        g.reevaluate()
        respond(manifest(latest = 12, minimum = 11, mandatory = true, revision = 2))
        checker(p, g).check()
        assertTrue(g.isLocked)
    }

    @Test fun `a corrupt stored lock does not leave the app locked forever or crash`() {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().putString("mandatory_lock", "{broken").commit()
        assertEquals(GateState.Open, gate().state.value)
    }

    @Test fun `the lock is written synchronously so it survives the process dying right after receipt`() {
        val p = prefs()
        gate(p).activate(manifest(latest = 10, mandatory = true))
        val raw = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).getString("mandatory_lock", null)
        assertTrue(raw != null && raw.contains("latestVersionCode"))
    }
}
