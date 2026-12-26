package com.tunivo.app.room

import org.json.JSONObject

/**
 * What the host publishes so others can join. [token] is high-entropy and travels only inside the
 * QR code / invite link; [code] is the short number people can read out. A join with the token is
 * accepted at once, a join with only the code has to be approved by the host.
 */
data class Invitation(
    val roomId: String,
    val roomName: String,
    val hostName: String,
    val address: String,
    val port: Int,
    val token: String,
    val code: String,
    val expiresAtEpochMs: Long,
) {
    /** `tunivo://join?d=...`; used both for the QR code and for the shareable link. The short code is not in it. */
    fun toLink(): String {
        val json = JSONObject()
            .put("r", roomId).put("n", roomName).put("h", hostName)
            .put("a", address).put("p", port).put("k", token).put("e", expiresAtEpochMs)
        return "$SCHEME://$HOST?d=" + RoomCrypto.base64Url(json.toString().toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val SCHEME = "tunivo"
        const val HOST = "join"

        /** Parses a link produced by [toLink]; returns null for anything else. */
        fun parseLink(text: String): ParsedInvite? = try {
            val trimmed = text.trim()
            if (!trimmed.startsWith("$SCHEME://$HOST?d=")) {
                null
            } else {
                val json = JSONObject(String(RoomCrypto.fromBase64Url(trimmed.substringAfter("?d=").substringBefore('&')), Charsets.UTF_8))
                val port = json.getInt("p")
                val token = json.getString("k")
                if (port !in 1..65535 || token.length < 16) {
                    null
                } else {
                    ParsedInvite(
                        roomId = json.getString("r"),
                        roomName = json.optString("n", "Room"),
                        hostName = json.optString("h", ""),
                        address = json.getString("a"),
                        port = port,
                        token = token,
                        expiresAtEpochMs = json.optLong("e", 0L),
                    )
                }
            }
        } catch (_: Exception) {
            null
        }

        fun isValidCode(code: String): Boolean = code.length == 6 && code.all { it in '0'..'9' }
    }
}

data class ParsedInvite(
    val roomId: String,
    val roomName: String,
    val hostName: String,
    val address: String,
    val port: Int,
    val token: String,
    val expiresAtEpochMs: Long,
)

/** Creates and rotates invitations for one room. */
class RoomInvitationManager(private val joinWindowMs: Long = DEFAULT_JOIN_WINDOW_MS, private val now: () -> Long = System::currentTimeMillis) {
    var token: String = RoomCrypto.newToken()
        private set
    var code: String = RoomCrypto.newCode()
        private set
    var expiresAt: Long = now() + joinWindowMs
        private set

    fun rotate() {
        token = RoomCrypto.newToken()
        code = RoomCrypto.newCode()
        expiresAt = now() + joinWindowMs
    }

    fun isOpen(): Boolean = now() < expiresAt

    fun build(roomId: String, roomName: String, hostName: String, address: String, port: Int): Invitation =
        Invitation(roomId, roomName, hostName, address, port, token, code, expiresAt)

    companion object {
        const val DEFAULT_JOIN_WINDOW_MS = 30 * 60 * 1000L
    }
}
