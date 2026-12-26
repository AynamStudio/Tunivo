package com.tunivo.app.update

import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Typed answer of `PUT /installations/{id}` (contract 4.2). */
data class InstallationRegistrationResponse(val installationId: String, val nextHeartbeatAfterSeconds: Long)

/** Typed answer of `POST /events` (contract 4.3). */
data class UpdateEventBatchResponse(val acceptedCount: Int, val duplicateCount: Int, val rejectedCount: Int)

/** Backend access: fetch and validate the manifest, register the installation, send events. All off the main thread. */
class UpdateRepository(
    private val api: UpdateApiService,
    private val config: UpdateConfig,
) {
    sealed interface Fetched {
        data class Release(val manifest: UpdateManifest, val body: String, val etag: String?) : Fetched
        data class NoRelease(val policyRevision: Long, val body: String, val etag: String?) : Fetched
        /** 304: the body this request's ETag was taken from is still current. */
        data object NotModified : Fetched
        data class Failed(val reason: CheckFailure, val detail: String? = null) : Fetched
    }

    suspend fun fetchManifest(request: UpdateCheckRequest): Fetched = withContext(Dispatchers.IO) {
        when (val result = api.checkForUpdate(request)) {
            is ApiResult.Failure -> Fetched.Failed(result.kind, result.detail ?: result.httpStatus?.let { "HTTP $it" })
            ApiResult.NotModified -> if (request.ifNoneMatch != null) Fetched.NotModified else Fetched.Failed(CheckFailure.INVALID_RESPONSE, "Unexpected 304")
            is ApiResult.Ok -> when (val parsed = UpdateManifest.parse(result.body, config)) {
                is UpdateManifest.Parsed.Release -> Fetched.Release(parsed.manifest, result.body, result.etag)
                is UpdateManifest.Parsed.NoRelease -> Fetched.NoRelease(parsed.policyRevision, result.body, result.etag)
                is UpdateManifest.Parsed.Invalid -> Fetched.Failed(CheckFailure.INVALID_RESPONSE, parsed.reason)
            }
        }
    }

    suspend fun registerInstallation(installationId: String, body: JSONObject): InstallationRegistrationResponse? = withContext(Dispatchers.IO) {
        val ok = api.registerInstallation(installationId, body) as? ApiResult.Ok ?: return@withContext null
        runCatching {
            val json = JSONObject(ok.body)
            require(json.opt("success") == true && json.opt("registered") == true && json.optString("installationId") == installationId)
            val next = json.opt("nextHeartbeatAfterSeconds")
            require(next is Number && next.toLong() >= MIN_HEARTBEAT_SECONDS)
            Instant.parse(json.getString("serverTime"))
            InstallationRegistrationResponse(installationId, next.toLong())
        }.getOrNull()
    }

    suspend fun sendEvents(body: JSONObject): UpdateEventBatchResponse? = withContext(Dispatchers.IO) {
        val ok = api.sendEvents(body) as? ApiResult.Ok ?: return@withContext null
        runCatching {
            val json = JSONObject(ok.body)
            require(json.opt("success") == true)
            UpdateEventBatchResponse(json.getInt("acceptedCount"), json.getInt("duplicateCount"), json.getInt("rejectedCount"))
        }.getOrNull()
    }

    companion object {
        const val MIN_HEARTBEAT_SECONDS = 3600L
    }
}
