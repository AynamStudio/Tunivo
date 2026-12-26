package com.tunivo.app.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun parsesMmSsXxTimestamps() {
        val raw = """
            [00:12.00]First line
            [01:05.50]Second line
            [02:00.99]Third
        """.trimIndent()
        val lines = LrcParser.parse(raw)
        assertEquals(3, lines.size)
        assertEquals(12_000L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)
        assertEquals(65_500L, lines[1].timeMs)
        assertEquals(120_990L, lines[2].timeMs)
    }

    @Test
    fun parsesCentisecondsAndMilliseconds() {
        assertEquals(1_230L, LrcParser.parse("[00:01.23]a").single().timeMs)
        assertEquals(1_234L, LrcParser.parse("[00:01.234]a").single().timeMs)
        assertEquals(1_200L, LrcParser.parse("[00:01.2]a").single().timeMs)
    }

    @Test
    fun multipleTimestampsShareText() {
        val lines = LrcParser.parse("[00:10.00][00:20.00]Chorus")
        assertEquals(2, lines.size)
        assertEquals(10_000L, lines[0].timeMs)
        assertEquals(20_000L, lines[1].timeMs)
        assertEquals("Chorus", lines[0].text)
        assertEquals("Chorus", lines[1].text)
    }

    @Test
    fun appliesOffsetTag() {
        val lines = LrcParser.parse(
            """
            [offset:500]
            [00:01.00]Hello
            """.trimIndent(),
        )
        assertEquals(1_500L, lines.single().timeMs)
    }

    @Test
    fun ignoresMetadataOnlyAndBlank() {
        assertTrue(LrcParser.parse("[ar:Artist]\n[ti:Title]\n").isEmpty())
        assertTrue(LrcParser.parse("").isEmpty())
        assertTrue(LrcParser.parse("   \n\n").isEmpty())
    }

    @Test
    fun neverInventsLyricsFromGarbage() {
        assertTrue(LrcParser.parse("not lrc at all").isEmpty())
        assertEquals(LyricsResult.Unavailable, LrcParser.toResult("   ", LyricsSource.ONLINE))
    }

    @Test
    fun toResultPrefersSyncedThenPlain() {
        val synced = LrcParser.toResult("[00:01.00]Hi", LyricsSource.EMBEDDED)
        assertTrue(synced is LyricsResult.Synced)
        assertEquals("Hi", (synced as LyricsResult.Synced).lines.single().text)

        val plain = LrcParser.toResult("verse one\nverse two", LyricsSource.ONLINE)
        assertTrue(plain is LyricsResult.Plain)
        assertEquals("verse one\nverse two", (plain as LyricsResult.Plain).text)
    }

    @Test
    fun sortsByTime() {
        val lines = LrcParser.parse(
            """
            [00:30.00]Later
            [00:10.00]Earlier
            """.trimIndent(),
        )
        assertEquals(listOf("Earlier", "Later"), lines.map { it.text })
    }
}
