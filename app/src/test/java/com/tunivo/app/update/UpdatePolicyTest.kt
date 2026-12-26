package com.tunivo.app.update

import com.tunivo.app.update.Fixtures.manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    private fun decide(installed: Long, m: UpdateManifest) = UpdatePolicy.evaluate(installed, m)

    @Test fun `installed equal to latest is up to date`() = assertEquals(PolicyDecision.UpToDate, decide(10, manifest(latest = 10)))

    @Test fun `installed newer than latest is up to date and never downgraded`() = assertEquals(PolicyDecision.UpToDate, decide(11, manifest(latest = 10, mandatory = true)))

    @Test fun `older with optional release is optional`() = assertTrue(decide(5, manifest(latest = 10, minimum = 1)) is PolicyDecision.Optional)

    @Test fun `older with a mandatory release is mandatory with the backend reason`() {
        val d = decide(5, manifest(latest = 10, minimum = 1, mandatory = true))
        assertEquals(MandatoryReason.RELEASE_MANDATORY, (d as PolicyDecision.Mandatory).reason)
    }

    @Test fun `the backend flag decides, the app does not recompute the minimum supported rule`() {
        // The backend reports mandatory=false although minimum is above installed: the app must follow the response.
        assertTrue(decide(5, manifest(latest = 10, minimum = 8, mandatory = false)) is PolicyDecision.Optional)
    }

    @Test fun `a minimum supported mandatory response carries its reason`() {
        val m = manifest(latest = 10, minimum = 8, mandatory = true).copy(mandatoryReason = "minimum_supported_version")
        assertEquals(MandatoryReason.MINIMUM_SUPPORTED_VERSION, (decide(5, m) as PolicyDecision.Mandatory).reason)
    }

    @Test fun `a mandatory flag does not apply to a version that already has the release`() =
        assertEquals(PolicyDecision.UpToDate, decide(10, manifest(latest = 10, mandatory = true)))

    @Test fun `a mandatory response without a required version cannot lock`() {
        val m = manifest(latest = 10, mandatory = true).copy(requiredVersionCode = null)
        assertTrue(decide(5, m) is PolicyDecision.Optional)
    }

    @Test fun `comparison uses version codes and ignores version names`() {
        assertEquals(PolicyDecision.UpToDate, decide(10, manifest(latest = 10, name = "0.0.9")))
        assertTrue(decide(9, manifest(latest = 10, name = "0.0.2")) is PolicyDecision.Optional)
    }
}
