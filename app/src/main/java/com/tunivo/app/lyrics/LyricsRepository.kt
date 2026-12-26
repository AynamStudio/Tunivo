package com.tunivo.app.lyrics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Resolves lyrics with a fixed offline-first fallback:
 * user-imported → locally stored → embedded metadata → online provider → unavailable.
 *
 * Online work is best-effort and never required for playback to continue.
 */
class LyricsRepository(
    private val local: LocalLyricsDataSource,
    private val remote: LyricsProvider,
    private val cache: LyricsCache,
    private val onlineEnabled: () -> Boolean = { true },
) {
    suspend fun lyricsFor(query: SongLyricsQuery): LyricsResult = withContext(Dispatchers.IO) {
        if (query.songId <= 0L && query.title.isBlank()) return@withContext LyricsResult.Unavailable

        local.userImported(query.songId)?.let { return@withContext it }
        local.locallyStored(query.songId)?.let { return@withContext it }
        local.embedded(query)?.let { return@withContext it }

        if (!onlineEnabled()) return@withContext LyricsResult.Unavailable
        val online = runCatching { remote.fetch(query) }.getOrNull()
        if (online != null && online !is LyricsResult.Unavailable) {
            rawPayload(online)?.let { cache.putCached(query.songId, it) }
            return@withContext online
        }
        LyricsResult.Unavailable
    }

    /** Persists a user-supplied LRC/plain file for [songId]. */
    suspend fun importLyrics(songId: Long, raw: String): LyricsResult =
        local.importForSong(songId, raw)

    private fun rawPayload(result: LyricsResult): String? = when (result) {
        is LyricsResult.Synced -> result.raw
        is LyricsResult.Plain -> result.text
        LyricsResult.Unavailable -> null
    }
}
