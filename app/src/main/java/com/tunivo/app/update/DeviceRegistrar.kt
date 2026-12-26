package com.tunivo.app.update

import org.json.JSONObject

/** `notificationPermission` values of the contract. */
enum class NotificationPermissionState(val wire: String) { UNKNOWN("unknown"), GRANTED("granted"), DENIED("denied"), UNAVAILABLE("unavailable") }

/**
 * `PUT /api/v1/android/installations/{installationId}` (contract 4.2). The body is limited to the random per-install
 * id, the installed version, the release channel, the notification permission state and, only when the person allows
 * update notifications and Android granted the permission, the push token. It is sent on first launch, when the app
 * version, channel, permission or token changes, and otherwise no more often than the server's nextHeartbeatAfterSeconds.
 */
class DeviceRegistrar(
    private val prefs: UpdatePreferences,
    private val repository: UpdateRepository,
    private val inspector: PackageInspector,
    private val config: UpdateConfig,
    private val permissionState: () -> NotificationPermissionState,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun registerIfNeeded(force: Boolean = false): Boolean {
        val permission = permissionState()
        val token = if (prefs.notificationsEnabled && permission == NotificationPermissionState.GRANTED) prefs.pushToken?.takeIf { it.length <= MAX_TOKEN } else null
        val id = prefs.installId()
        val versionCode = inspector.installedVersionCode()
        val body = JSONObject()
            .put("installationId", id)
            .put("versionCode", versionCode)
            .put("versionName", inspector.installedVersionName().take(MAX_VERSION_NAME).ifBlank { "unknown" })
            .put("channel", config.channel)
            .put("notificationPermission", permission.wire)
            .put("fcmToken", token ?: JSONObject.NULL)
        val fingerprint = listOf(versionCode, body.getString("versionName"), config.channel, permission.wire, token.orEmpty()).joinToString("|")
        val unchanged = fingerprint == prefs.registeredFingerprint
        if (!force && unchanged && now() < prefs.nextHeartbeatAt) return true
        val response = repository.registerInstallation(id, body) ?: return false
        prefs.registeredFingerprint = fingerprint
        prefs.nextHeartbeatAt = now() + response.nextHeartbeatAfterSeconds * 1000
        return true
    }

    private companion object {
        const val MAX_TOKEN = 4096
        const val MAX_VERSION_NAME = 64
    }
}
