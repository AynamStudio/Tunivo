package com.tunivo.app.update

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

sealed interface DownloadResult {
    data class Done(val file: File) : DownloadResult
    data class Failed(val kind: Kind, val detail: String? = null) : DownloadResult
    enum class Kind { OFFLINE, SERVER, INSUFFICIENT_STORAGE, UNTRUSTED_URL, SIZE_MISMATCH, IO }
}

/**
 * Downloads one APK into the app's own storage. Only trusted https addresses are used, including after every
 * redirect. An interrupted download keeps its partial file and is resumed with a Range request. It does not
 * install or open anything; verification and installation are separate steps.
 */
class UpdateDownloader(
    private val directory: File,
    private val config: UpdateConfig,
    private val freeSpace: (File) -> Long = { it.usableSpace },
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    fun targetFile(manifest: UpdateManifest) = File(directory, "tunivo-${manifest.latestVersionCode}-${manifest.sha256.take(12)}.apk")
    private fun partFile(manifest: UpdateManifest) = File(directory, targetFile(manifest).name + ".part")

    suspend fun download(manifest: UpdateManifest, onProgress: (downloaded: Long, total: Long) -> Unit): DownloadResult =
        withContext(Dispatchers.IO) {
            try {
                run(manifest, onProgress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnknownHostException) {
                DownloadResult.Failed(DownloadResult.Kind.OFFLINE)
            } catch (e: SocketTimeoutException) {
                DownloadResult.Failed(DownloadResult.Kind.OFFLINE, "timeout")
            } catch (e: IOException) {
                DownloadResult.Failed(if (isNoSpace(e)) DownloadResult.Kind.INSUFFICIENT_STORAGE else DownloadResult.Kind.IO, e.javaClass.simpleName)
            }
        }

    private suspend fun run(manifest: UpdateManifest, onProgress: (Long, Long) -> Unit): DownloadResult {
        if (!config.isTrustedUrl(manifest.apkUrl)) return DownloadResult.Failed(DownloadResult.Kind.UNTRUSTED_URL)
        directory.mkdirs()
        val target = targetFile(manifest)
        if (target.isFile && (manifest.fileSize == 0L || target.length() == manifest.fileSize)) {
            onProgress(target.length(), target.length())
            return DownloadResult.Done(target)
        }
        val part = partFile(manifest)
        var offset = if (part.isFile) part.length() else 0L
        if (manifest.fileSize in 1..offset) { part.delete(); offset = 0 }

        val connection = connect(manifest.apkUrl, offset) ?: return DownloadResult.Failed(DownloadResult.Kind.UNTRUSTED_URL, "redirect")
        try {
            val status = connection.responseCode
            if (status != 200 && status != 206) return DownloadResult.Failed(DownloadResult.Kind.SERVER, "HTTP $status")
            if (status == 200 && offset > 0) { part.delete(); offset = 0 }
            val contentLength = connection.contentLengthLong
            val total = when {
                manifest.fileSize > 0 -> manifest.fileSize
                contentLength > 0 -> contentLength + offset
                else -> 0L
            }
            if (manifest.fileSize > 0 && contentLength > 0 && contentLength + offset != manifest.fileSize) {
                part.delete()
                return DownloadResult.Failed(DownloadResult.Kind.SIZE_MISMATCH, "server length differs from the announced size")
            }
            val remaining = if (total > 0) total - offset else 0L
            if (freeSpace(directory) < remaining + SAFETY_MARGIN_BYTES) return DownloadResult.Failed(DownloadResult.Kind.INSUFFICIENT_STORAGE)

            var done = offset
            var lastReport = 0L
            RandomAccessFile(part, "rw").use { out ->
                out.seek(offset)
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (done > MAX_BYTES) throw IOException("Download larger than allowed")
                        val t = System.nanoTime()
                        if (t - lastReport > REPORT_INTERVAL_NS) { lastReport = t; onProgress(done, total) }
                    }
                }
            }
            if (total > 0 && done != total) return DownloadResult.Failed(DownloadResult.Kind.IO, "incomplete")
            if (!part.renameTo(target)) return DownloadResult.Failed(DownloadResult.Kind.IO, "could not finalise file")
            onProgress(done, if (total > 0) total else done)
            return DownloadResult.Done(target)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Opens the address, following redirects by hand. The first hop must be the trusted TUNIVO download route; the
     * route answers with a redirect to a short-lived signed object-storage URL on a host the app cannot know in
     * advance, so later hops need only be https (no embedded credentials). The APK is accepted only after its full
     * SHA-256, package and signature checks, whatever host served the bytes.
     */
    private fun connect(start: String, offset: Long): HttpURLConnection? {
        var url = start
        repeat(MAX_REDIRECTS + 1) { hop ->
            if (hop == 0) {
                if (!config.isTrustedUrl(url)) return null
            } else if (!isAcceptableRedirectTarget(url)) return null
            val c = open(URL(url))
            c.instanceFollowRedirects = false
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.useCaches = false
            c.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) c.setRequestProperty("Range", "bytes=$offset-")
            val status = c.responseCode
            if (status in 301..308 && status != 304) {
                val next = c.getHeaderField("Location")
                c.disconnect()
                url = runCatching { java.net.URI(url).resolve(next ?: return null).toString() }.getOrNull() ?: return null
            } else {
                return c
            }
        }
        return null
    }

    private fun isAcceptableRedirectTarget(url: String): Boolean {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (uri.host.isNullOrBlank() || uri.userInfo != null) return false
        return uri.scheme == "https" || (config.allowCleartext && config.isTrustedUrl(url))
    }

    fun delete(manifest: UpdateManifest) {
        targetFile(manifest).delete()
        partFile(manifest).delete()
    }

    /** Removes downloaded updates for versions the installed app already has or passed. */
    fun cleanup(installedVersionCode: Long, keep: UpdateManifest?) {
        directory.listFiles()?.forEach { f ->
            val code = f.name.removePrefix("tunivo-").substringBefore('-').toLongOrNull()
            val keepIt = keep != null && (f == targetFile(keep) || f == partFile(keep))
            if (!keepIt && (code == null || code <= installedVersionCode)) f.delete()
        }
    }

    private fun isNoSpace(e: IOException) = e.message?.contains("ENOSPC", ignoreCase = true) == true || e.message?.contains("No space", ignoreCase = true) == true

    private companion object {
        const val MAX_REDIRECTS = 4
        const val TIMEOUT_MS = 20_000
        const val SAFETY_MARGIN_BYTES = 50L * 1024 * 1024
        const val MAX_BYTES = 400L * 1024 * 1024
        const val REPORT_INTERVAL_NS = 150_000_000L
    }
}
