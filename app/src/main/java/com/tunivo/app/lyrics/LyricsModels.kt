package com.tunivo.app.lyrics

/** One timed line. [timeMs] is the start offset from the beginning of the track. */
data class LyricsLine(
    val timeMs: Long,
    val text: String,
)

/** Where a lyrics payload came from. Order matches the repository fallback priority. */
enum class LyricsSource {
    USER_IMPORTED,
    LOCALLY_STORED,
    EMBEDDED,
    ONLINE,
}

/**
 * Result of a lyrics lookup. Never invents text: [Unavailable] means nothing trustworthy
 * was found after every source was tried.
 */
sealed interface LyricsResult {
    data class Synced(
        val lines: List<LyricsLine>,
        val source: LyricsSource,
        val raw: String,
    ) : LyricsResult

    data class Plain(
        val text: String,
        val source: LyricsSource,
    ) : LyricsResult

    data object Unavailable : LyricsResult
}

/** Identity used to look up lyrics for the currently playing (or selected) song. */
data class SongLyricsQuery(
    val songId: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    val uri: String? = null,
)
