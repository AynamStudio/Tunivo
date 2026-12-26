package com.tunivo.app.room

import java.io.InputStream
import org.json.JSONObject

/** Everything a receiver needs to fetch, verify and show one track. Never includes a file path or content URI. */
data class TrackOffer(
    val trackId: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val sizeBytes: Long,
    val sha256: String,
    val mimeType: String?,
    val extension: String,
    val artworkJpegBase64: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", trackId).put("title", title).put("artist", artist ?: JSONObject.NULL).put("album", album ?: JSONObject.NULL)
        .put("dur", durationMs).put("size", sizeBytes).put("sha", sha256).put("mime", mimeType ?: JSONObject.NULL)
        .put("ext", extension).put("art", artworkJpegBase64 ?: JSONObject.NULL)

    companion object {
        /** `optString` turns a JSON null into the text "null"; this returns a real null instead. */
        private fun JSONObject.nullableString(key: String): String? =
            if (has(key) && !isNull(key)) optString(key, "").ifEmpty { null } else null

        const val MAX_BYTES = 250L * 1024 * 1024

        fun fromJson(json: JSONObject?): TrackOffer? {
            if (json == null) return null
            return try {
                val offer = TrackOffer(
                    trackId = json.getString("id"),
                    title = json.optString("title", "Unknown"),
                    artist = json.nullableString("artist"),
                    album = json.nullableString("album"),
                    durationMs = json.optLong("dur", 0),
                    sizeBytes = json.getLong("size"),
                    sha256 = json.getString("sha"),
                    mimeType = json.nullableString("mime"),
                    extension = json.optString("ext", "bin"),
                    artworkJpegBase64 = json.nullableString("art"),
                )
                val sane = offer.trackId.length in 1..64 && offer.sizeBytes in 1..MAX_BYTES &&
                    offer.sha256.length == 64 && offer.extension.matches(Regex("[A-Za-z0-9]{1,6}"))
                if (sane) offer else null
            } catch (_: Exception) {
                null
            }
        }
    }
}

/** Something the host can stream a track from, starting at any byte offset. */
interface TrackSource {
    val sizeBytes: Long
    fun open(offset: Long): InputStream
}
