package com.tunivo.app.about

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keeps the policy honest: it must match what the manifest asks for and what the code does. */
class PrivacyPolicyTest {
    private val policy = File("src/main/assets/legal/privacy_policy.md").readText()
    private val manifest = File("src/main/AndroidManifest.xml").readText()

    private fun requestedPermissions(): Set<String> =
        Regex("<uses-permission[^>]*android:name=\"android\\.permission\\.([A-Z_]+)\"").findAll(manifest).map { it.groupValues[1] }.toSet()

    @Test fun `has every required section in order`() {
        val headings = MarkdownLite.parse(policy).filterIsInstance<MarkdownLite.Block.Heading>().map { it.text }
        assertEquals(
            listOf(
                "TUNIVO Privacy Policy",
                "A. Local Music Library",
                "B. Room Session and Local Network",
                "C. Internet and External Services",
                "D. Permissions",
                "E. User Control",
                "F. Feedback and Bug Reports",
                "G. Children's Privacy",
                "H. Policy Updates",
            ),
            headings,
        )
    }

    @Test fun `shows a last updated date`() {
        assertEquals("20 December 2026", LegalContent.policyDate(policy))
    }

    @Test fun `lists every permission the app requests`() {
        val requested = requestedPermissions()
        assertTrue(requested.isNotEmpty())
        val missing = requested.filterNot { policy.contains(it) }
        assertTrue("Permissions requested in the manifest but missing from the policy: $missing", missing.isEmpty())
    }

    @Test fun `lists no permission the app does not request`() {
        val requested = requestedPermissions()
        val mentioned = Regex("\\b([A-Z]{3,}(?:_[A-Z]+)+|BLUETOOTH|CAMERA|INTERNET)\\b").findAll(policy).map { it.value }.toSet()
        val unknown = mentioned.filterNot { it in requested }
        assertTrue("Policy names permissions that are not in the manifest: $unknown", unknown.isEmpty())
    }

    @Test fun `does not include any third party service SDK`() {
        val gradle = File("build.gradle.kts").readText()
        listOf("play-services", "crashlytics", "analytics", "sentry", "admob", "mlkit", "okhttp", "retrofit").forEach {
            assertFalse("Dependency '$it' appeared; the policy does not mention it. Update both.", gradle.contains(it, ignoreCase = true))
        }
        assertTrue("Firebase Cloud Messaging is the one disclosed service", policy.contains("Firebase Cloud Messaging"))
    }

    @Test fun `policy discloses the update traffic`() {
        listOf("https://tunivo.aynam.in", "random installation identifier", "update events", "required updates", "REQUEST_INSTALL_PACKAGES").forEach {
            assertTrue("Policy must mention '$it'", policy.contains(it, ignoreCase = true))
        }
    }

    @Test fun `policy discloses optional online lyrics`() {
        assertTrue(policy.contains("lrclib.net", ignoreCase = true))
        assertTrue(policy.contains("online lyrics", ignoreCase = true))
    }

    @Test fun `only disclosed packages talk to the internet`() {
        val allowed = setOf("update", "lyrics")
        val offenders = File("src/main/java").walkTopDown().filter { it.extension == "kt" }
            .filter { f -> f.parentFile.name !in allowed }
            .filter { f -> Regex("HttpURLConnection|URL\\(|OkHttp|HttpClient|openConnection").containsMatchIn(f.readText()) }
            .map { it.name }.toList()
        assertTrue("These files talk to the internet outside disclosed packages, so policy section C must be reviewed: $offenders", offenders.isEmpty())
    }

    @Test fun `invents no contact address and makes no absolute claims`() {
        assertFalse(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[a-z]{2,}").containsMatchIn(policy))
        assertFalse(policy.contains("zero data", ignoreCase = true))
        assertFalse(policy.contains("never leaves", ignoreCase = true))
        assertFalse(policy.contains("all data stays", ignoreCase = true))
    }

    @Test fun `discloses the audio transfer and the unencrypted local traffic`() {
        assertTrue(policy.contains("audio of the songs"))
        assertTrue(policy.contains("not encrypted"))
    }

    @Test fun `hosted page is generated from the same source and is up to date`() {
        val page = MarkdownLite.toHtmlPage(policy)
        val target = File("../website/privacy/index.html")
        if (System.getenv("UPDATE_WEBSITE") == "1") {
            target.parentFile.mkdirs()
            target.writeText(page)
        }
        assertTrue("Missing ${target.path}. Run: UPDATE_WEBSITE=1 ./gradlew :app:testDebugUnitTest --tests '*PrivacyPolicyTest*'", target.isFile)
        assertEquals("website/privacy/index.html is stale; regenerate it from the policy source.", page, target.readText())
        assertTrue(page.contains("<h1>TUNIVO Privacy Policy</h1>"))
        assertFalse(page.contains("<script", ignoreCase = true))
    }
}
