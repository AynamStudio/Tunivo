package com.tunivo.app.update

import java.time.Instant
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * One release offered by `GET /api/v1/android/update-check`, in the exact field names of TUNIVO_API_CONTRACT.md
 * section 4.1. Nothing is hard-coded by the app. This is also the shape persisted for a mandatory lock.
 */
data class UpdateManifest(
    val policyId: String?,
    val policyRevision: Long,
    val channel: String,
    val checkedAt: String?,
    val latestVersion: String,
    val latestVersionCode: Long,
    val minimumSupportedVersionCode: Long,
    val updateAvailable: Boolean,
    val mandatory: Boolean,
    val requiredVersionCode: Long?,
    val mandatoryReason: String?,
    val releaseId: String,
    val releaseTitle: String,
    val releaseNotes: List<String>,
    val apkUrl: String,
    val sha256: String,
    val fileSize: Long,
    val publishedAt: String?,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("success", true)
        .put("contractVersion", CONTRACT_VERSION)
        .put("policyId", policyId ?: JSONObject.NULL)
        .put("policyRevision", policyRevision)
        .put("channel", channel)
        .put("checkedAt", checkedAt ?: JSONObject.NULL)
        .put("latestVersion", latestVersion)
        .put("latestVersionCode", latestVersionCode)
        .put("minimumSupportedVersionCode", minimumSupportedVersionCode)
        .put("updateAvailable", updateAvailable)
        .put("mandatory", mandatory)
        .put("requiredVersionCode", requiredVersionCode ?: JSONObject.NULL)
        .put("mandatoryReason", mandatoryReason ?: JSONObject.NULL)
        .put("releaseId", releaseId)
        .put("releaseTitle", releaseTitle)
        .put("releaseNotes", JSONArray(releaseNotes))
        .put("apkUrl", apkUrl)
        .put("sha256", sha256)
        .put("fileSize", fileSize)
        .put("publishedAt", publishedAt ?: JSONObject.NULL)

    /** What a valid 200 response can mean. A response with no release is a normal, non-blocking answer. */
    sealed interface Parsed {
        data class Release(val manifest: UpdateManifest) : Parsed
        data class NoRelease(val policyRevision: Long) : Parsed
        data class Invalid(val reason: String) : Parsed
    }

    companion object {
        const val CONTRACT_VERSION = "1.0.0"
        private const val CONTRACT_MAJOR = "1."
        private const val MAX_NOTES = 100
        private const val MAX_NOTE_CHARS = 500
        private const val MAX_TITLE_CHARS = 120
        private const val MAX_VERSION_NAME = 64
        private const val MAX_APK_BYTES = 1L * 1024 * 1024 * 1024
        private val HEX64 = Regex("^[0-9a-f]{64}$")
        private val CHANNELS = setOf("stable", "beta", "internal")
        private val REASONS = setOf("release_mandatory", "minimum_supported_version")
        const val DOWNLOAD_PATH_PREFIX = "/api/v1/android/releases/"
        const val DOWNLOAD_PATH_SUFFIX = "/download"

        /**
         * Reads and validates a 200 body. A response that is malformed, internally inconsistent, from a different
         * contract major version or points at an untrusted APK address is refused whole, so it can never lock the
         * app or start a download.
         */
        fun parse(body: String, config: UpdateConfig, checkAddress: Boolean = true): Parsed {
            val json = try {
                JSONObject(body)
            } catch (e: JSONException) {
                return Parsed.Invalid("The response was not valid JSON.")
            }
            return try {
                read(json, config, checkAddress)
            } catch (e: IllegalArgumentException) {
                Parsed.Invalid(e.message ?: "Malformed update response.")
            }
        }

        private fun read(json: JSONObject, config: UpdateConfig, checkAddress: Boolean): Parsed {
            require(json.opt("success") == true) { "success must be true." }
            val version = json.opt("contractVersion")
            require(version is String && version.startsWith(CONTRACT_MAJOR)) { "Unsupported contractVersion." }
            val revision = integer(json, "policyRevision", min = 0)
            val channel = json.opt("channel")
            require(channel is String && channel in CHANNELS) { "channel is not a known channel." }
            val updateAvailable = json.opt("updateAvailable")
            val mandatory = json.opt("mandatory")
            require(updateAvailable is Boolean) { "updateAvailable must be true or false." }
            require(mandatory is Boolean) { "mandatory must be true or false." }
            val latestCode = nullableInteger(json, "latestVersionCode", min = 1)
            val required = nullableInteger(json, "requiredVersionCode", min = 1)
            val reason = json.opt("mandatoryReason").takeIf { it != JSONObject.NULL }
            require(reason == null || (reason is String && reason in REASONS)) { "mandatoryReason is not recognised." }

            if (latestCode == null) {
                require(!updateAvailable && !mandatory && required == null && reason == null) { "A response without a release cannot announce an update." }
                return Parsed.NoRelease(revision)
            }

            val latestName = string(json, "latestVersion", MAX_VERSION_NAME)
            val minimum = integer(json, "minimumSupportedVersionCode", min = 0)
            require(minimum <= latestCode) { "minimumSupportedVersionCode is higher than latestVersionCode, so no installable release satisfies it." }
            if (mandatory) {
                require(updateAvailable) { "A mandatory response must have updateAvailable." }
                require(required == latestCode) { "requiredVersionCode must equal latestVersionCode when mandatory." }
                require(reason != null) { "mandatoryReason is required when mandatory." }
            } else {
                require(required == null && reason == null) { "requiredVersionCode and mandatoryReason must be null when not mandatory." }
            }
            val releaseId = json.opt("releaseId")
            require(releaseId is String && isUuid(releaseId)) { "releaseId must be a UUID." }
            val apkUrl = (json.opt("apkUrl") as? String)?.trim().orEmpty()
            require(apkUrl.startsWith("https://") || config.allowCleartext) { "apkUrl must be https." }
            if (checkAddress) {
                require(config.isTrustedUrl(apkUrl)) { "apkUrl is not an https address on a trusted TUNIVO host." }
                val path = runCatching { java.net.URI(apkUrl) }.getOrNull()
                require(path != null && path.rawQuery == null && path.rawFragment == null && path.rawPath == "$DOWNLOAD_PATH_PREFIX$releaseId$DOWNLOAD_PATH_SUFFIX") {
                    "apkUrl is not the official download route for this release."
                }
            }
            val sha = json.opt("sha256")
            require(sha is String && HEX64.matches(sha)) { "sha256 is not 64 lower-case hexadecimal digits." }
            val size = integer(json, "fileSize", min = 1)
            require(size <= MAX_APK_BYTES) { "fileSize is out of range." }
            val policyId = json.opt("policyId").takeIf { it != JSONObject.NULL }
            require(policyId == null || (policyId is String && isUuid(policyId))) { "policyId must be a UUID." }
            require(!mandatory || policyId != null) { "policyId is required when mandatory." }
            val notes = when (val raw = json.opt("releaseNotes")) {
                is JSONArray -> (0 until minOf(raw.length(), MAX_NOTES)).mapNotNull { (raw.opt(it) as? String)?.let { s -> clean(s, MAX_NOTE_CHARS) }?.takeIf { s -> s.isNotBlank() } }
                JSONObject.NULL, null -> emptyList()
                else -> throw IllegalArgumentException("releaseNotes must be an array of strings.")
            }
            val title = (json.opt("releaseTitle") as? String)?.let { clean(it, MAX_TITLE_CHARS) }?.takeIf { it.isNotBlank() } ?: "TUNIVO $latestName"
            return Parsed.Release(
                UpdateManifest(
                    policyId = policyId as String?,
                    policyRevision = revision,
                    channel = channel,
                    checkedAt = timestamp(json, "checkedAt"),
                    latestVersion = latestName,
                    latestVersionCode = latestCode,
                    minimumSupportedVersionCode = minimum,
                    updateAvailable = updateAvailable,
                    mandatory = mandatory,
                    requiredVersionCode = required,
                    mandatoryReason = reason as String?,
                    releaseId = releaseId.lowercase(),
                    releaseTitle = title,
                    releaseNotes = notes,
                    apkUrl = apkUrl,
                    sha256 = sha,
                    fileSize = size,
                    publishedAt = timestamp(json, "publishedAt"),
                ),
            )
        }

        /** Reads the copy kept in storage, which is the same shape. Null when it does not validate. */
        fun restore(raw: String, config: UpdateConfig): UpdateManifest? = (parse(raw, config, checkAddress = false) as? Parsed.Release)?.manifest

        fun isUuid(value: String): Boolean = runCatching { UUID.fromString(value).toString().equals(value, ignoreCase = true) }.getOrDefault(false)

        private fun integer(json: JSONObject, name: String, min: Long): Long {
            val v = json.opt(name)
            require(v is Number && v !is Double && v !is Float && v.toLong() >= min) { "$name must be an integer of at least $min." }
            return v.toLong()
        }

        private fun nullableInteger(json: JSONObject, name: String, min: Long): Long? =
            if (!json.has(name) || json.isNull(name)) null else integer(json, name, min)

        private fun string(json: JSONObject, name: String, max: Int): String {
            val v = json.opt(name)
            require(v is String && v.isNotBlank()) { "$name must be a non-empty string." }
            return clean(v, max).also { require(it.isNotBlank()) { "$name must be a non-empty string." } }
        }

        private fun timestamp(json: JSONObject, name: String): String? {
            val v = json.opt(name)
            if (v == null || v == JSONObject.NULL) return null
            require(v is String && runCatching { Instant.parse(v) }.isSuccess) { "$name must be an ISO-8601 UTC time." }
            return v
        }

        /** Remote text is shown on screen, so control characters are removed and length is bounded. */
        private fun clean(value: String, max: Int): String =
            value.filterNot { it.isISOControl() && it != ' ' }.trim().take(max)
    }
}
