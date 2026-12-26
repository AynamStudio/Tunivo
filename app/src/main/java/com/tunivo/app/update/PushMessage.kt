package com.tunivo.app.update

enum class PushType(val wire: String) {
    NEW_VERSION("new_version"),
    MANDATORY_UPDATE("mandatory_update"),
    SECURITY_UPDATE("security_update"),
    BUG_FIX("bug_fix"),
    FEATURE_ANNOUNCEMENT("feature_announcement"),
}

/**
 * A push payload (contract section 7) is only a hint to go and ask the backend. It is never a source of policy: no
 * field of it can lock the app, choose a download address or name a checksum. A payload whose schemaVersion is not
 * "1", whose type is unknown or whose route is not the update screen is ignored.
 */
data class PushMessage(val type: PushType, val title: String?, val message: String?, val targetReleaseId: String?, val notificationId: String?) {
    /** Every update type makes the app fetch the authoritative policy; a plain announcement does not. */
    val requiresPolicyCheck: Boolean get() = type != PushType.FEATURE_ANNOUNCEMENT

    companion object {
        const val SCHEMA_VERSION = "1"
        const val ROUTE = "tunivo://updates"
        const val OPEN_UPDATE_ACTION = "TUNIVO_OPEN_UPDATE"

        fun parse(data: Map<String, String>, notificationTitle: String? = null, notificationBody: String? = null): PushMessage? {
            if (data["schemaVersion"]?.trim() != SCHEMA_VERSION) return null
            val type = data["type"]?.trim()?.lowercase()?.let { raw -> PushType.entries.firstOrNull { it.wire == raw } } ?: return null
            data["route"]?.let { if (it.trim() != ROUTE) return null }
            fun text(value: String?, max: Int) = value?.filterNot { it.isISOControl() }?.trim()?.take(max)?.takeIf { it.isNotEmpty() }
            val release = data["targetReleaseId"]?.trim()?.takeIf { UpdateManifest.isUuid(it) }
            val id = data["notificationId"]?.trim()?.takeIf { UpdateManifest.isUuid(it) }
            return PushMessage(type, text(notificationTitle ?: data["title"], 80), text(notificationBody ?: data["message"], 200), release, id)
        }
    }
}
