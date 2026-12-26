package com.tunivo.app.update

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import org.json.JSONObject

/** Query of `GET /api/v1/android/update-check` (contract 4.1). Nothing else is sent. */
class UpdateCheckRequest(
    val currentVersionCode: Long,
    val currentVersionName: String,
    val channel: String,
    val installationId: String?,
    val ifNoneMatch: String? = null,
)

sealed interface ApiResult {
    data class Ok(val body: String, val etag: String? = null) : ApiResult
    data object NotModified : ApiResult
    data class Failure(val kind: CheckFailure, val httpStatus: Int? = null, val detail: String? = null) : ApiResult
}

/** The three public Android endpoints of TUNIVO_API_CONTRACT.md. Blocking; callers run it off the main thread. */
interface UpdateApiService {
    fun checkForUpdate(request: UpdateCheckRequest): ApiResult
    fun registerInstallation(installationId: String, body: JSONObject): ApiResult
    fun sendEvents(body: JSONObject): ApiResult
}

/**
 * HTTPS client built on the platform's HttpURLConnection, so no extra networking library is added. Redirects are
 * not followed, response size is capped, and a non-https address is refused unless this is a debug build that
 * explicitly allows cleartext to a developer machine.
 */
class HttpUpdateApi(
    private val config: UpdateConfig,
    private val userAgent: String,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : UpdateApiService {

    override fun checkForUpdate(request: UpdateCheckRequest): ApiResult {
        fun q(v: String) = URLEncoder.encode(v, "UTF-8")
        val query = buildString {
            append("currentVersionCode=${request.currentVersionCode}&currentVersionName=${q(request.currentVersionName)}&channel=${q(request.channel)}")
            request.installationId?.let { append("&installationId=${q(it)}") }
        }
        return call("GET", "$CHECK_PATH?$query", null, request.ifNoneMatch)
    }

    override fun registerInstallation(installationId: String, body: JSONObject): ApiResult =
        call("PUT", "$INSTALLATIONS_PATH/${URLEncoder.encode(installationId, "UTF-8")}", body.toString(), null)

    override fun sendEvents(body: JSONObject): ApiResult = call("POST", EVENTS_PATH, body.toString(), null)

    private fun call(method: String, pathAndQuery: String, body: String?, ifNoneMatch: String?): ApiResult {
        val address = config.baseUrl.trimEnd('/') + pathAndQuery
        if (!config.isTrustedUrl(address)) return ApiResult.Failure(CheckFailure.INVALID_RESPONSE, detail = "Refused to contact an untrusted or non-https address.")
        val connection = try {
            open(URL(address))
        } catch (e: IOException) {
            return ApiResult.Failure(CheckFailure.OFFLINE, detail = e.javaClass.simpleName)
        }
        return try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", userAgent)
            ifNoneMatch?.let { connection.setRequestProperty("If-None-Match", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            when {
                status == 304 -> ApiResult.NotModified
                status == 429 -> ApiResult.Failure(CheckFailure.RATE_LIMITED, httpStatus = status, detail = errorCode(connection))
                status !in 200..299 -> ApiResult.Failure(CheckFailure.SERVER, httpStatus = status, detail = errorCode(connection))
                else -> ApiResult.Ok(readCapped(connection), connection.getHeaderField("ETag")?.takeIf { it.length <= 256 })
            }
        } catch (e: SocketTimeoutException) {
            ApiResult.Failure(CheckFailure.TIMEOUT)
        } catch (e: UnknownHostException) {
            ApiResult.Failure(CheckFailure.OFFLINE)
        } catch (e: IOException) {
            ApiResult.Failure(CheckFailure.OFFLINE, detail = e.javaClass.simpleName)
        } finally {
            connection.disconnect()
        }
    }

    /** The contract's error envelope carries a short machine code; it is kept for diagnostics only. */
    private fun errorCode(connection: HttpURLConnection): String? = runCatching {
        val text = connection.errorStream?.use { it.readBytes().take(MAX_BODY_BYTES).toByteArray().toString(Charsets.UTF_8) } ?: return null
        JSONObject(text).optJSONObject("error")?.optString("code")?.take(48)?.takeIf { c -> c.all { ch -> ch.isLetterOrDigit() || ch == '_' } }
    }.getOrNull()

    private fun readCapped(connection: HttpURLConnection): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        connection.inputStream.use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BODY_BYTES) throw IOException("Response too large")
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val CHECK_PATH = "/api/v1/android/update-check"
        const val INSTALLATIONS_PATH = "/api/v1/android/installations"
        const val EVENTS_PATH = "/api/v1/android/events"
        private const val TIMEOUT_MS = 15_000
        private const val MAX_BODY_BYTES = 256 * 1024
    }
}
