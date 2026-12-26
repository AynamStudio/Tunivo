package com.tunivo.app.update

import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything the update system must remember across restarts, in its own private file. The mandatory lock is
 * written synchronously so it survives the process being killed right after it is received.
 */
class UpdatePreferences(private val sp: SharedPreferences, private val config: UpdateConfig) {
    @Synchronized
    fun lock(): MandatoryLock? {
        val raw = sp.getString(K_LOCK, null) ?: return null
        return try {
            val json = JSONObject(raw)
            val manifest = UpdateManifest.restore(json.getString("manifest"), config) ?: return null
            MandatoryLock(manifest, json.optLong("receivedAt", 0L), json.optLong("activatedAt", 0L))
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun saveLock(lock: MandatoryLock) {
        val json = JSONObject().put("manifest", lock.manifest.toJson().toString()).put("receivedAt", lock.receivedAt).put("activatedAt", lock.activatedAt)
        sp.edit(commit = true) { putString(K_LOCK, json.toString()) }
    }

    @Synchronized
    fun clearLock() {
        sp.edit(commit = true) { remove(K_LOCK) }
    }

    var lastCheckAttemptAt: Long
        get() = sp.getLong(K_LAST_ATTEMPT, 0L)
        set(v) = sp.edit { putLong(K_LAST_ATTEMPT, v) }

    var lastSuccessfulCheckAt: Long
        get() = sp.getLong(K_LAST_SUCCESS, 0L)
        set(v) = sp.edit { putLong(K_LAST_SUCCESS, v) }

    /** The newest release the backend described that the installed app does not yet have, optional or mandatory. */
    var knownRelease: UpdateManifest?
        get() = sp.getString(K_KNOWN, null)?.let { UpdateManifest.restore(it, config) }
        set(v) = sp.edit { if (v == null) remove(K_KNOWN) else putString(K_KNOWN, v.toJson().toString()) }

    /** The last 200 body and its ETag, keyed by the request they answered, so a 304 can be applied. */
    fun cachedCheck(key: String): Pair<String, String>? {
        if (sp.getString(K_CHECK_KEY, null) != key) return null
        val etag = sp.getString(K_CHECK_ETAG, null) ?: return null
        val body = sp.getString(K_CHECK_BODY, null) ?: return null
        return etag to body
    }

    fun saveCachedCheck(key: String, etag: String?, body: String) = sp.edit {
        if (etag == null) {
            remove(K_CHECK_KEY).remove(K_CHECK_ETAG).remove(K_CHECK_BODY)
        } else {
            putString(K_CHECK_KEY, key).putString(K_CHECK_ETAG, etag).putString(K_CHECK_BODY, body)
        }
    }

    /** Earliest time the next installation heartbeat may be sent, from the server's nextHeartbeatAfterSeconds. */
    var nextHeartbeatAt: Long
        get() = sp.getLong(K_NEXT_HEARTBEAT, 0L)
        set(v) = sp.edit { putLong(K_NEXT_HEARTBEAT, v) }

    var dismissedVersionCode: Long
        get() = sp.getLong(K_DISMISSED_CODE, 0L)
        private set(v) = sp.edit { putLong(K_DISMISSED_CODE, v) }

    var dismissedAt: Long
        get() = sp.getLong(K_DISMISSED_AT, 0L)
        private set(v) = sp.edit { putLong(K_DISMISSED_AT, v) }

    fun dismissOptional(versionCode: Long, now: Long) {
        dismissedVersionCode = versionCode
        dismissedAt = now
    }

    fun isDismissed(versionCode: Long, now: Long): Boolean =
        dismissedVersionCode == versionCode && now - dismissedAt < DISMISS_COOLDOWN_MS

    /** The version code of an install this app handed to Android and has not yet seen succeed. */
    var pendingInstallVersionCode: Long
        get() = sp.getLong(K_PENDING_INSTALL, 0L)
        set(v) = sp.edit(commit = true) { putLong(K_PENDING_INSTALL, v) }

    var lastNotifiedKey: String?
        get() = sp.getString(K_LAST_NOTIFIED, null)
        set(v) = sp.edit { putString(K_LAST_NOTIFIED, v) }

    var notificationsEnabled: Boolean
        get() = sp.getBoolean(K_NOTIFY, true)
        set(v) = sp.edit { putBoolean(K_NOTIFY, v) }

    var pushToken: String?
        get() = sp.getString(K_PUSH_TOKEN, null)
        set(v) = sp.edit { putString(K_PUSH_TOKEN, v) }

    /** A fingerprint of what was last sent to the device-registration endpoint, so it is only re-sent on change. */
    var registeredFingerprint: String?
        get() = sp.getString(K_REGISTERED, null)
        set(v) = sp.edit { putString(K_REGISTERED, v) }

    /** Random identifier for this installation only. It is not derived from the device and resets on reinstall. */
    @Synchronized
    fun installId(): String = sp.getString(K_INSTALL_ID, null) ?: UUID.randomUUID().toString().also { id ->
        sp.edit { putString(K_INSTALL_ID, id) }
    }

    @Synchronized
    fun queueEvent(event: JSONObject) {
        val queue = readQueue()
        queue.put(event)
        val start = (queue.length() - MAX_QUEUED_EVENTS).coerceAtLeast(0)
        val trimmed = JSONArray().also { out -> for (i in start until queue.length()) out.put(queue.get(i)) }
        sp.edit { putString(K_EVENTS, trimmed.toString()) }
    }

    @Synchronized
    fun peekEvents(max: Int): List<JSONObject> {
        val queue = readQueue()
        return (0 until minOf(max, queue.length())).mapNotNull { queue.optJSONObject(it) }
    }

    @Synchronized
    fun dropEvents(count: Int) {
        val queue = readQueue()
        val rest = JSONArray().also { out -> for (i in count until queue.length()) out.put(queue.get(i)) }
        sp.edit { putString(K_EVENTS, rest.toString()) }
    }

    private fun readQueue(): JSONArray = try {
        JSONArray(sp.getString(K_EVENTS, "[]"))
    } catch (_: Exception) {
        JSONArray()
    }

    companion object {
        const val FILE = "tunivo_update"
        const val DISMISS_COOLDOWN_MS = 24L * 60 * 60 * 1000
        private const val MAX_QUEUED_EVENTS = 100
        private const val K_LOCK = "mandatory_lock"
        private const val K_LAST_ATTEMPT = "last_check_attempt"
        private const val K_LAST_SUCCESS = "last_check_success"
        private const val K_KNOWN = "known_release"
        private const val K_DISMISSED_CODE = "dismissed_code"
        private const val K_DISMISSED_AT = "dismissed_at"
        private const val K_PENDING_INSTALL = "pending_install_code"
        private const val K_LAST_NOTIFIED = "last_notified_key"
        private const val K_NOTIFY = "notifications_enabled"
        private const val K_PUSH_TOKEN = "push_token"
        private const val K_REGISTERED = "registered_fingerprint"
        private const val K_INSTALL_ID = "install_id"
        private const val K_EVENTS = "events"
        private const val K_CHECK_KEY = "check_key"
        private const val K_CHECK_ETAG = "check_etag"
        private const val K_CHECK_BODY = "check_body"
        private const val K_NEXT_HEARTBEAT = "next_heartbeat_at"
    }
}
