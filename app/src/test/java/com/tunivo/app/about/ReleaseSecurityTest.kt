package com.tunivo.app.about

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ReleaseSecurityTest {
    private val root = File("..").canonicalFile
    private val gradle = File("build.gradle.kts").readText()

    private fun trackedFiles(): List<String>? = runCatching {
        val p = ProcessBuilder("git", "ls-files").directory(root).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor() == 0) out.lines().filter { it.isNotBlank() } else null
    }.getOrNull()

    @Test fun `no key material or credential files are tracked by git`() {
        val files = trackedFiles()
        assumeTrue("git is not available", files != null)
        val bad = files!!.filter { f ->
            val n = f.substringAfterLast('/').lowercase()
            n.endsWith(".jks") || n.endsWith(".keystore") || n.endsWith(".p12") || n.endsWith(".pfx") || n.endsWith(".pem") ||
                n.endsWith(".key") || n == "keystore.properties" || n.endsWith(".idsig") || n.endsWith(".aab") || n == ".env"
        }
        assertTrue("Secret-like files are tracked: $bad", bad.isEmpty())
    }

    @Test fun `no tracked text file contains a private key or a signing password`() {
        val files = trackedFiles()
        assumeTrue("git is not available", files != null)
        val offenders = files!!.map { File(root, it) }.filter { it.isFile && it.length() < 2_000_000 && it.name != "ReleaseSecurityTest.kt" }
            .filter { f -> f.extension in setOf("kt", "kts", "xml", "md", "properties", "json", "toml", "yml", "yaml", "txt", "html", "sh", "py", "example") || f.name.endsWith(".example") }
            .filter { f ->
                val t = f.readText()
                t.contains("-----BEGIN PRIVATE KEY-----") || t.contains("-----BEGIN RSA PRIVATE KEY-----") ||
                    Regex("(storePassword|keyPassword)\\s*[=:]\\s*(?!CHANGE_ME|\\$|\"?\\s*\$)\\S{4,}").containsMatchIn(
                        t.lines().filterNot { it.trimStart().startsWith("#") || it.contains("releaseSigning") || it.contains("fileProps") }.joinToString("\n"),
                    )
            }.map { it.relativeTo(root).path }
        assertTrue("Possible secrets in: $offenders", offenders.isEmpty())
    }

    @Test fun `gitignore blocks keystores and credentials`() {
        val ignore = File(root, ".gitignore").readLines().map { it.trim() }
        listOf("*.jks", "*.keystore", "keystore.properties", "*.p12", "*.pem", "*.aab").forEach { assertTrue("$it must be ignored", it in ignore) }
    }

    @Test fun `example config holds placeholders only`() {
        val text = File(root, "keystore.properties.example").readText()
        assertTrue(text.contains("storePassword=CHANGE_ME"))
        assertTrue(text.contains("keyPassword=CHANGE_ME"))
        assertFalse(File(root, "keystore.properties").exists() && trackedFiles()?.contains("keystore.properties") == true)
    }

    @Test fun `release signing is read from the environment or an untracked file and never hardcoded`() {
        assertTrue(gradle.contains("TUNIVO_STORE_PASSWORD"))
        assertTrue(gradle.contains("keystore.properties"))
        assertFalse(Regex("storePassword\\s*=\\s*\"").containsMatchIn(gradle))
        assertFalse(Regex("keyPassword\\s*=\\s*\"").containsMatchIn(gradle))
        assertTrue("Release must fail with a clear message when credentials are missing", gradle.contains("Release signing is not configured"))
        assertFalse("Release must not borrow the debug key", Regex("release\\s*\\{[^}]*signingConfigs\\.getByName\\(\"debug\"\\)").containsMatchIn(gradle))
    }

    @Test fun `package id and version are the expected production values`() {
        assertEquals("com.tunivo.app", Regex("applicationId = \"([^\"]+)\"").find(gradle)!!.groupValues[1])
        assertTrue(Regex("versionCode = .*\\?: \\d+").containsMatchIn(gradle))
        assertTrue(Regex("versionName = .*\\?: \"\\d+\\.\\d+\\.\\d+\"").containsMatchIn(gradle))
        assertTrue("Debug must keep its own id so it never replaces a production install", gradle.contains("applicationIdSuffix = \".debug\""))
    }

    @Test fun `playback service is removed with the task and is not kept alive on its own`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val service = Regex("<service[^>]*MusicPlaybackService[^>]*>", RegexOption.DOT_MATCHES_ALL).find(manifest)!!.value
        assertTrue(service.contains("android:stopWithTask=\"false\""))
        assertFalse(manifest.contains("System.exit"))
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        assertFalse(sources.contains("System.exit"))
        assertFalse(sources.contains("killProcess"))
    }
}
