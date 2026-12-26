package com.tunivo.app.update

enum class MandatoryReason { RELEASE_MANDATORY, MINIMUM_SUPPORTED_VERSION, UNSPECIFIED }

sealed interface PolicyDecision {
    data object UpToDate : PolicyDecision
    data class Optional(val manifest: UpdateManifest) : PolicyDecision
    data class Mandatory(val manifest: UpdateManifest, val reason: MandatoryReason) : PolicyDecision
}

/**
 * What a stored mandatory policy requires. Kept until a version that satisfies it is actually installed.
 * [manifest] carries every field TUNIVO_API_CONTRACT.md requires to be persisted (policyId, policyRevision,
 * requiredVersionCode, minimumSupportedVersionCode, latestVersionCode, apkUrl, sha256, fileSize) and [receivedAt].
 */
data class MandatoryLock(val manifest: UpdateManifest, val receivedAt: Long, val activatedAt: Long = receivedAt) {
    val requiredVersionCode: Long get() = manifest.requiredVersionCode ?: manifest.latestVersionCode
    val policyRevision: Long get() = manifest.policyRevision
}

object UpdatePolicy {
    /**
     * The backend decides what is mandatory (contract section 3: mandatory = updateAvailable && (release.mandatory ||
     * current < minimumSupported)). The app only compares integer version codes to see whether that decision applies
     * to the version that is really installed. Version names are never compared.
     */
    fun evaluate(installedVersionCode: Long, manifest: UpdateManifest): PolicyDecision {
        val required = manifest.requiredVersionCode
        return when {
            manifest.mandatory && required != null && installedVersionCode < required ->
                PolicyDecision.Mandatory(manifest, reasonOf(manifest.mandatoryReason))
            manifest.updateAvailable && installedVersionCode < manifest.latestVersionCode -> PolicyDecision.Optional(manifest)
            else -> PolicyDecision.UpToDate
        }
    }

    private fun reasonOf(raw: String?) = when (raw) {
        "release_mandatory" -> MandatoryReason.RELEASE_MANDATORY
        "minimum_supported_version" -> MandatoryReason.MINIMUM_SUPPORTED_VERSION
        else -> MandatoryReason.UNSPECIFIED
    }
}
