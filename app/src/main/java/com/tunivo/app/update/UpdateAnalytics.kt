package com.tunivo.app.update

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** `eventType` values allowed by TUNIVO_API_CONTRACT.md section 4.3. No other type is ever sent. */
enum class UpdateEvent(val wire: String) {
    UPDATE_CHECK("update_check"),
    PROMPT_IMPRESSION("prompt_impression"),
    UPDATE_BUTTON_CLICKED("update_button_clicked"),
    APK_DOWNLOAD_STARTED("apk_download_started"),
    APK_DOWNLOAD_COMPLETED("apk_download_completed"),
    INSTALLER_LAUNCHED("installer_launched"),
    INSTALLER_CANCELLED("installer_cancelled"),
    INSTALL_FAILED("install_failed"),
    CHECKSUM_FAILED("checksum_failed"),
    SIGNATURE_FAILED("signature_failed"),
    PACKAGE_MISMATCH("package_mismatch"),
    UPDATE_CONFIRMED("update_confirmed"),
    DOWNLOAD_FAILED("download_failed"),
}

/** `failureCode` allowlist of the contract. Free-form exception text is never reported. */
enum class FailureCode(val wire: String) {
    NETWORK_ERROR("network_error"),
    HTTP_ERROR("http_error"),
    DOWNLOAD_INTERRUPTED("download_interrupted"),
    CHECKSUM_MISMATCH("checksum_mismatch"),
    SIGNATURE_MISMATCH("signature_mismatch"),
    PACKAGE_MISMATCH("package_mismatch"),
    INSTALLER_PERMISSION_REQUIRED("installer_permission_required"),
    INSTALLER_CANCELLED("installer_cancelled"),
    INSTALL_FAILED("install_failed"),
    INSUFFICIENT_STORAGE("insufficient_storage"),
    UNKNOWN("unknown"),
}

/**
 * Update events are queued on the phone and sent best-effort. Each carries every field of the contract's event
 * object, a once-generated `eventId` that is reused on retry so the server can deduplicate, and no free text.
 * Recording never throws and never blocks, so analytics cannot interfere with enforcement or playback.
 */
class UpdateAnalytics(
    private val prefs: UpdatePreferences,
    private val repository: UpdateRepository,
    private val inspector: PackageInspector,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun track(
        event: UpdateEvent,
        target: UpdateManifest? = null,
        downloadedBytes: Long? = null,
        totalBytes: Long? = null,
        failure: FailureCode? = null,
    ) {
        runCatching {
            prefs.queueEvent(
                JSONObject()
                    .put("eventId", UUID.randomUUID().toString())
                    .put("eventType", event.wire)
                    .put("clientOccurredAt", Instant.ofEpochMilli(now()).toString().let { if (it.contains('.')) it.substringBefore('.') + "Z" else it })
                    .put("installedVersionCode", inspector.installedVersionCode())
                    .put("targetReleaseId", target?.releaseId ?: JSONObject.NULL)
                    .put("targetVersionCode", target?.latestVersionCode ?: JSONObject.NULL)
                    .put("downloadedBytes", downloadedBytes?.coerceAtLeast(0) ?: JSONObject.NULL)
                    .put("totalBytes", totalBytes?.coerceAtLeast(0) ?: JSONObject.NULL)
                    .put("failureCode", failure?.wire ?: JSONObject.NULL),
            )
        }
    }

    /** Sends queued events. Events leave the queue only after the backend accepted the batch. */
    suspend fun flush() = flushLock.withLock {
        runCatching {
            val cutoff = now() - MAX_AGE_MS
            val peeked = prefs.peekEvents(MAX_BATCH)
            if (peeked.isEmpty()) return@runCatching
            val batch = peeked.filter { e -> runCatching { Instant.parse(e.getString("clientOccurredAt")).toEpochMilli() >= cutoff }.getOrDefault(false) }
            if (batch.isNotEmpty()) {
                val body = JSONObject().put("installationId", prefs.installId()).put("events", JSONArray(batch))
                if (repository.sendEvents(body) == null) return@runCatching
            }
            prefs.dropEvents(peeked.size)
        }
    }

    private companion object {
        /** One flush at a time: two overlapping flushes would drop events queued in between. */
        val flushLock = Mutex()
        const val MAX_BATCH = 50
        const val MAX_AGE_MS = 25L * 24 * 60 * 60 * 1000
    }
}
