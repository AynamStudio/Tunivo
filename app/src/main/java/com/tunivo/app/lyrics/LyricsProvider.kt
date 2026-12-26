package com.tunivo.app.lyrics

/**
 * Online (or otherwise remote) lyrics source. Implementations must not invent lyrics and must
 * fail soft when offline — callers never block playback on this.
 */
fun interface LyricsProvider {
    /**
     * Returns synced/plain lyrics, or null when nothing was found / the request was skipped.
     * Implementations should throw only for unexpected programmer errors; network failures
     * return null.
     */
    suspend fun fetch(query: SongLyricsQuery): LyricsResult?
}
