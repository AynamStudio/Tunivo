package com.tunivo.app.update

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Runs the real downloader against a local HTTP server (cleartext is allowed only by this test's config). */
class UpdateDownloaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = TestHttpServer()
    private val payload = ByteArray(300_000) { (it % 251).toByte() }
    private val ranges = mutableListOf<String?>()
    private var failAfter = -1
    private lateinit var config: UpdateConfig
    private val base get() = "http://127.0.0.1:${server.port}"

    @Before fun start() {
        server.handle("/apk") { req ->
            val range = req.headers["range"]
            ranges += range
            val start = range?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull() ?: 0
            val body = payload.copyOfRange(start, payload.size)
            TestHttpServer.Response(if (range != null) 206 else 200, body, sendOnly = failAfter)
        }
        server.handle("/redirect") { TestHttpServer.Response(302, headers = mapOf("Location" to "http://evil.example/a.apk")) }
        server.handle("/redirect-credentials") { TestHttpServer.Response(302, headers = mapOf("Location" to "https://user:pw@signed.example/a.apk")) }
        server.handle("/redirect-signed") { TestHttpServer.Response(307, headers = mapOf("Location" to "/apk?X-Signature=short-lived")) }
        server.handle("/missing") { TestHttpServer.Response(404) }
        server.start()
        config = UpdateConfig(base, setOf("127.0.0.1"), true, emptySet(), "test")
    }

    @After fun stop() { server.stop() }

    private fun manifest(path: String = "/apk", size: Long = payload.size.toLong()) =
        Fixtures.manifest(latest = 10, url = base + path, size = size)

    private fun downloader(dir: File = tmp.newFolder(), free: Long = Long.MAX_VALUE) = UpdateDownloader(dir, config, { free })

    @Test fun `downloads the file into app storage and reports progress`() = runBlocking {
        val progress = mutableListOf<Long>()
        val dir = tmp.newFolder()
        val r = downloader(dir).download(manifest()) { done, _ -> progress += done }
        val file = (r as DownloadResult.Done).file
        assertTrue(file.absolutePath.startsWith(dir.absolutePath))
        assertEquals(payload.size.toLong(), file.length())
        assertTrue(file.readBytes().contentEquals(payload))
        assertEquals(payload.size.toLong(), progress.last())
    }

    @Test fun `an interrupted download resumes with a range request`() = runBlocking {
        val dir = tmp.newFolder()
        val d = downloader(dir)
        failAfter = 100_000
        val first = d.download(manifest()) { _, _ -> }
        assertTrue(first is DownloadResult.Failed)
        failAfter = -1
        val second = d.download(manifest()) { _, _ -> }
        val file = (second as DownloadResult.Done).file
        assertTrue(file.readBytes().contentEquals(payload))
        assertTrue("second request must ask for the remainder, got $ranges", ranges.last()?.startsWith("bytes=") == true)
    }

    @Test fun `an already downloaded file is reused without another request`() = runBlocking {
        val d = downloader()
        d.download(manifest()) { _, _ -> }
        val before = server.requests.size
        assertTrue(d.download(manifest()) { _, _ -> } is DownloadResult.Done)
        assertEquals(before, server.requests.size)
    }

    @Test fun `not enough free storage is reported before any bytes are written`() = runBlocking {
        val dir = tmp.newFolder()
        val r = downloader(dir, free = 1_000).download(manifest()) { _, _ -> }
        assertEquals(DownloadResult.Kind.INSUFFICIENT_STORAGE, (r as DownloadResult.Failed).kind)
        assertTrue("no bytes may be written", dir.listFiles().orEmpty().all { it.length() == 0L })
    }

    @Test fun `an address outside the trusted hosts is refused`() = runBlocking {
        val m = Fixtures.manifest(latest = 10, url = "http://evil.example/a.apk", size = 10)
        assertEquals(DownloadResult.Kind.UNTRUSTED_URL, (downloader().download(m) { _, _ -> } as DownloadResult.Failed).kind)
    }

    @Test fun `the download route follows its redirect to the signed object url`() = runBlocking {
        val r = downloader().download(manifest("/redirect-signed")) { _, _ -> }
        assertTrue((r as DownloadResult.Done).file.readBytes().contentEquals(payload))
        assertTrue(server.requests.any { it.path.contains("X-Signature") })
    }

    @Test fun `a redirect carrying credentials is not followed`() = runBlocking {
        val r = downloader().download(manifest("/redirect-credentials")) { _, _ -> }
        assertEquals(DownloadResult.Kind.UNTRUSTED_URL, (r as DownloadResult.Failed).kind)
    }

    @Test fun `a redirect to cleartext on an untrusted host is not followed`() = runBlocking {
        val r = downloader().download(manifest("/redirect")) { _, _ -> }
        assertEquals(DownloadResult.Kind.UNTRUSTED_URL, (r as DownloadResult.Failed).kind)
    }

    @Test fun `a server error is reported`() = runBlocking {
        val r = downloader().download(manifest("/missing")) { _, _ -> }
        assertEquals(DownloadResult.Kind.SERVER, (r as DownloadResult.Failed).kind)
    }

    @Test fun `a size that differs from the announced size is refused`() = runBlocking {
        val r = downloader().download(manifest(size = payload.size + 5L)) { _, _ -> }
        assertEquals(DownloadResult.Kind.SIZE_MISMATCH, (r as DownloadResult.Failed).kind)
    }

    @Test fun `cleanup removes old versions and keeps the wanted file`() = runBlocking {
        val dir = tmp.newFolder()
        val d = downloader(dir)
        val keep = d.download(manifest()) { _, _ -> } as DownloadResult.Done
        val old = File(dir, "tunivo-3-abcdef.apk").also { it.writeText("x") }
        d.cleanup(installedVersionCode = 5, keep = manifest())
        assertFalse(old.exists())
        assertTrue(keep.file.exists())
        d.cleanup(installedVersionCode = 10, keep = null)
        assertFalse(keep.file.exists())
    }
}
