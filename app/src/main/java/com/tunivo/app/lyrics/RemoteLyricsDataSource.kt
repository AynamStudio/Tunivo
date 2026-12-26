package com.tunivo.app.lyrics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.tunivo.app.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * LRCLIB online provider ([https://lrclib.net](https://lrclib.net)). Public API, no key.
 * Uses [HttpURLConnection]. Skips the network when the device is offline so playback is never blocked.
 */
class RemoteLyricsDataSource(
    private val context: Context,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : LyricsProvider {

    override suspend fun fetch(query: SongLyricsQuery): LyricsResult? = withContext(Dispatchers.IO) {
        if (!isOnline()) return@withContext null
        if (query.title.isBlank()) return@withContext null
        val direct = getBySignature(query)
        if (direct != null) return@withContext direct
        searchBest(query)
    }

    private fun getBySignature(query: SongLyricsQuery): LyricsResult? {
        val artist = query.artist?.takeIf { it.isNotBlank() } ?: return null
        val params = buildString {
            append("track_name=").append(enc(query.title))
            append("&artist_name=").append(enc(artist))
            query.album?.takeIf { it.isNotBlank() }?.let { append("&album_name=").append(enc(it)) }
            if (query.durationMs > 0) append("&duration=").append((query.durationMs / 1000L).coerceIn(1, 3600))
        }
        val body = httpGet("$BASE/api/get?$params") ?: return null
        return parseRecord(JSONObject(body), query, requireScore = false)
    }

    private fun searchBest(query: SongLyricsQuery): LyricsResult? {
        val params = buildString {
            append("track_name=").append(enc(query.title))
            query.artist?.takeIf { it.isNotBlank() }?.let { append("&artist_name=").append(enc(it)) }
            query.album?.takeIf { it.isNotBlank() }?.let { append("&album_name=").append(enc(it)) }
        }
        val body = httpGet("$BASE/api/search?$params") ?: return null
        val array = JSONArray(body)
        var best: Pair<Int, LyricsResult>? = null
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val scored = parseRecord(obj, query, requireScore = true) ?: continue
            val score = LyricsMatcher.scoreCandidate(
                query = query,
                trackName = obj.optString("trackName").ifBlank { obj.optString("name") },
                artistName = obj.optString("artistName"),
                albumName = obj.optString("albumName"),
                durationSec = obj.optDouble("duration").takeIf { !it.isNaN() && it > 0 },
            )
            if (score < 0) continue
            if (best == null || score > best.first) best = score to scored
        }
        return best?.second
    }

    private fun parseRecord(obj: JSONObject, query: SongLyricsQuery, requireScore: Boolean): LyricsResult? {
        if (obj.optBoolean("instrumental", false)) return null
        if (requireScore) {
            val score = LyricsMatcher.scoreCandidate(
                query = query,
                trackName = obj.optString("trackName").ifBlank { obj.optString("name") },
                artistName = obj.optString("artistName"),
                albumName = obj.optString("albumName"),
                durationSec = obj.optDouble("duration").takeIf { !it.isNaN() && it > 0 },
            )
            if (score < 0) return null
        }
        val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (synced != null) {
            val result = LrcParser.toResult(synced, LyricsSource.ONLINE)
            if (result !is LyricsResult.Unavailable) return result
        }
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (plain != null) {
            val result = LrcParser.toResult(plain, LyricsSource.ONLINE)
            if (result !is LyricsResult.Unavailable) return result
        }
        return null
    }

    private fun httpGet(url: String): String? {
        val connection = try {
            open(URL(url))
        } catch (_: IOException) {
            return null
        }
        return try {
            connection.requestMethod = "GET"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty(
                "User-Agent",
                "TUNIVO-Android/${BuildConfig.VERSION_NAME} (https://tunivo.aynam.in)",
            )
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (code !in 200..299) return null
            val stream = connection.inputStream
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toString(Charsets.UTF_8.name())
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        // Skip online lookup when there is no usable network; do not require VALIDATED so
        // captive / briefly-unvalidated links still attempt a fast timeout instead of hanging UI.
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        private const val BASE = "https://lrclib.net"
        private const val TIMEOUT_MS = 8_000
        private const val MAX_BYTES = 512 * 1024
    }
}
