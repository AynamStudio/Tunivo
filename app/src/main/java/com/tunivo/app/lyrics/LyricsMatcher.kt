package com.tunivo.app.lyrics

import com.tunivo.app.core.SearchText
import kotlin.math.abs

/**
 * Picks the active lyric line for a playback position and ranks remote candidates against a
 * local song query. Matching never invents lyrics — it only chooses among real payloads.
 */
object LyricsMatcher {

    /**
     * Index of the last line whose [LyricsLine.timeMs] is ≤ [positionMs], or -1 when none.
     */
    fun activeLineIndex(lines: List<LyricsLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return best
    }

    /**
     * Scores how well a remote record matches [query]. Higher is better; negative means reject.
     * Duration is compared in seconds with a ±2s tolerance (LRCLIB's own rule of thumb).
     */
    fun scoreCandidate(
        query: SongLyricsQuery,
        trackName: String?,
        artistName: String?,
        albumName: String?,
        durationSec: Double?,
    ): Int {
        val qTitle = SearchText.normalize(query.title)
        val cTitle = SearchText.normalize(trackName.orEmpty())
        if (qTitle.isEmpty() || cTitle.isEmpty()) return -1
        var score = 0
        if (qTitle == cTitle) score += 50
        else if (cTitle.contains(qTitle) || qTitle.contains(cTitle)) score += 25
        else return -1

        val qArtist = SearchText.normalize(query.artist.orEmpty())
        val cArtist = SearchText.normalize(artistName.orEmpty())
        when {
            qArtist.isNotEmpty() && qArtist == cArtist -> score += 30
            qArtist.isNotEmpty() && cArtist.isNotEmpty() &&
                (cArtist.contains(qArtist) || qArtist.contains(cArtist)) -> score += 15
            qArtist.isEmpty() -> score += 5
        }

        val qAlbum = SearchText.normalize(query.album.orEmpty())
        val cAlbum = SearchText.normalize(albumName.orEmpty())
        if (qAlbum.isNotEmpty() && qAlbum == cAlbum) score += 10

        if (query.durationMs > 0 && durationSec != null && durationSec > 0) {
            val localSec = query.durationMs / 1000.0
            val delta = abs(localSec - durationSec)
            score += when {
                delta <= 2.0 -> 20
                delta <= 5.0 -> 5
                else -> -40
            }
        }
        return score
    }
}
