package com.tunivo.app.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsMatcherTest {

    private val lines = listOf(
        LyricsLine(0, "A"),
        LyricsLine(1_000, "B"),
        LyricsLine(2_500, "C"),
    )

    @Test
    fun activeLineFollowsPosition() {
        assertEquals(-1, LyricsMatcher.activeLineIndex(lines, -1))
        assertEquals(0, LyricsMatcher.activeLineIndex(lines, 0))
        assertEquals(0, LyricsMatcher.activeLineIndex(lines, 999))
        assertEquals(1, LyricsMatcher.activeLineIndex(lines, 1_000))
        assertEquals(2, LyricsMatcher.activeLineIndex(lines, 9_000))
        assertEquals(-1, LyricsMatcher.activeLineIndex(emptyList(), 100))
    }

    @Test
    fun scoresExactTitleAndArtist() {
        val query = SongLyricsQuery(1, "I Want to Live", "Borislav Slavov", "Baldur's Gate 3", 233_000)
        val score = LyricsMatcher.scoreCandidate(query, "I Want to Live", "Borislav Slavov", "Baldur's Gate 3", 233.0)
        assertTrue(score > 80)
    }

    @Test
    fun rejectsUnrelatedTitle() {
        val query = SongLyricsQuery(1, "Song A", "Artist", null, 180_000)
        assertTrue(LyricsMatcher.scoreCandidate(query, "Totally Different", "Artist", null, 180.0) < 0)
    }
}
