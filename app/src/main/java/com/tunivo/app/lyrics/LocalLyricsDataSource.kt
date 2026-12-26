package com.tunivo.app.lyrics

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Offline lyrics sources: user imports, disk cache, sidecar `.lrc` next to the audio file, and
 * any lyrics tag the platform retriever can surface. Never invents text.
 */
class LocalLyricsDataSource(
    private val context: Context,
    private val cache: LyricsCache,
) {
    suspend fun userImported(songId: Long): LyricsResult? {
        val raw = cache.getImported(songId) ?: return null
        return LrcParser.toResult(raw, LyricsSource.USER_IMPORTED).takeUnless { it is LyricsResult.Unavailable }
    }

    suspend fun locallyStored(songId: Long): LyricsResult? {
        val raw = cache.getCached(songId) ?: return null
        return LrcParser.toResult(raw, LyricsSource.LOCALLY_STORED).takeUnless { it is LyricsResult.Unavailable }
    }

    suspend fun embedded(query: SongLyricsQuery): LyricsResult? = withContext(Dispatchers.IO) {
        sidecar(query.uri)?.let { raw ->
            LrcParser.toResult(raw, LyricsSource.EMBEDDED).takeUnless { it is LyricsResult.Unavailable }
        } ?: tagLyrics(query.uri)?.let { raw ->
            LrcParser.toResult(raw, LyricsSource.EMBEDDED).takeUnless { it is LyricsResult.Unavailable }
        }
    }

    suspend fun importForSong(songId: Long, raw: String): LyricsResult {
        cache.putImported(songId, raw)
        return LrcParser.toResult(raw, LyricsSource.USER_IMPORTED)
    }

    private fun sidecar(uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        if (uri.scheme != "file") return null
        val path = uri.path ?: return null
        val audio = File(path)
        if (!audio.isFile) return null
        val base = audio.nameWithoutExtension
        val parent = audio.parentFile ?: return null
        for (ext in listOf("lrc", "LRC", "txt", "TXT")) {
            val candidate = File(parent, "$base.$ext")
            if (candidate.isFile && candidate.length() > 0) {
                val text = runCatching { candidate.readText(Charsets.UTF_8) }.getOrNull()
                if (!text.isNullOrBlank()) return text
            }
        }
        return null
    }

    /**
     * Best-effort: some OEM builds expose a lyrics key through [MediaMetadataRetriever].
     * When the platform returns nothing, we return null rather than guessing.
     */
    private fun tagLyrics(uriString: String?): String? {
        if (uriString.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            // Undocumented / OEM keys; only accept non-blank real payloads.
            val keys = listOf("lyrics", "LYRICS", "USLT")
            for (key in keys) {
                val value = runCatching {
                    val method = MediaMetadataRetriever::class.java.getMethod("extractMetadata", String::class.java)
                    method.invoke(retriever, key) as? String
                }.getOrNull()
                if (!value.isNullOrBlank()) return value
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
