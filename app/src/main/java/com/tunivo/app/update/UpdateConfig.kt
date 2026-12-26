package com.tunivo.app.update

import com.tunivo.app.BuildConfig
import java.net.URI

/**
 * Where updates come from and which hosts may serve an APK. Release builds are fixed to the production site by
 * the build script; a different base URL is possible in debug builds only.
 */
class UpdateConfig(
    val baseUrl: String,
    trustedHosts: Set<String>,
    val allowCleartext: Boolean,
    officialCertSha256: Set<String>,
    val channel: String,
) {
    val trustedHosts: Set<String> = trustedHosts.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    /** SHA-256 fingerprints (lower-case hex) of the official production signing certificate, when the build supplies it. */
    val officialCertSha256: Set<String> = officialCertSha256.map(::normalizeFingerprint).filter { it.isNotEmpty() }.toSet()

    /** True only for an https address on an explicitly trusted host (http only when this build allows cleartext). */
    fun isTrustedUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (uri.userInfo != null) return false
        val schemeOk = uri.scheme == "https" || (allowCleartext && uri.scheme == "http")
        return schemeOk && host in trustedHosts
    }

    companion object {
        fun fromBuildConfig() = UpdateConfig(
            baseUrl = BuildConfig.UPDATE_BASE_URL,
            trustedHosts = BuildConfig.UPDATE_TRUSTED_HOSTS.split(',').toSet(),
            allowCleartext = BuildConfig.UPDATE_ALLOW_CLEARTEXT,
            officialCertSha256 = if (BuildConfig.OFFICIAL_CERT_SHA256.isBlank()) emptySet() else setOf(BuildConfig.OFFICIAL_CERT_SHA256),
            channel = BuildConfig.UPDATE_CHANNEL,
        )

        fun normalizeFingerprint(value: String): String = value.lowercase().filter { it in "0123456789abcdef" }
    }
}
