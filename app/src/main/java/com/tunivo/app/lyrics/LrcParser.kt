package com.tunivo.app.lyrics

/**
 * Parses LRC-formatted lyrics. Supports timestamps of the form `[mm:ss.xx]`, `[mm:ss.xxx]`,
 * and optional hours `[hh:mm:ss.xx]`. Multiple timestamps on one line duplicate the text.
 * Metadata tags (`[ar:]`, `[ti:]`, `[offset:]`, …) are ignored for display; `[offset:]` is
 * applied to every line time. Never invents lyrics — empty or unparseable input yields empty lists.
 */
object LrcParser {

    private val TIMESTAMP = Regex("""\[(\d{1,2}):(\d{1,2})(?:\.(\d{1,3}))?\]""")
    private val HOUR_TIMESTAMP = Regex("""\[(\d{1,2}):(\d{1,2}):(\d{1,2})(?:\.(\d{1,3}))?\]""")
    private val OFFSET_TAG = Regex("""\[offset:([+-]?\d+)\]""", RegexOption.IGNORE_CASE)
    private val META_TAG = Regex("""\[[a-zA-Z]+:[^\]]*\]""")

    fun parse(raw: String): List<LyricsLine> {
        if (raw.isBlank()) return emptyList()
        var offsetMs = 0L
        val lines = ArrayList<LyricsLine>()
        for (original in raw.lineSequence()) {
            val line = original.trim()
            if (line.isEmpty()) continue
            OFFSET_TAG.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { offsetMs = it }
            val times = mutableListOf<Long>()
            var cursor = 0
            while (cursor < line.length) {
                val hour = HOUR_TIMESTAMP.matchAt(line, cursor)
                if (hour != null) {
                    times += toMs(
                        hours = hour.groupValues[1].toInt(),
                        minutes = hour.groupValues[2].toInt(),
                        seconds = hour.groupValues[3].toInt(),
                        fraction = hour.groupValues[4],
                    )
                    cursor = hour.range.last + 1
                    continue
                }
                val mm = TIMESTAMP.matchAt(line, cursor)
                if (mm != null) {
                    times += toMs(
                        hours = 0,
                        minutes = mm.groupValues[1].toInt(),
                        seconds = mm.groupValues[2].toInt(),
                        fraction = mm.groupValues[3],
                    )
                    cursor = mm.range.last + 1
                    continue
                }
                break
            }
            if (times.isEmpty()) continue
            val text = line.substring(cursor).let { META_TAG.replace(it, "") }.trim()
            if (text.isEmpty()) continue
            for (t in times) {
                lines += LyricsLine(timeMs = (t + offsetMs).coerceAtLeast(0L), text = text)
            }
        }
        return lines.sortedWith(compareBy({ it.timeMs }, { it.text }))
    }

    /** True when [raw] contains at least one timed lyric line (not only metadata). */
    fun hasSyncedLines(raw: String): Boolean = parse(raw).isNotEmpty()

    /**
     * Builds a [LyricsResult] from raw text: synced LRC when timestamps parse, otherwise plain
     * text when non-blank. Blank input is [LyricsResult.Unavailable].
     */
    fun toResult(raw: String, source: LyricsSource): LyricsResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return LyricsResult.Unavailable
        val synced = parse(trimmed)
        return if (synced.isNotEmpty()) {
            LyricsResult.Synced(synced, source, trimmed)
        } else {
            // Drop LRC metadata-only payloads so we never show empty "lyrics".
            val plain = trimmed.lineSequence()
                .map { META_TAG.replace(it.trim(), "").trim() }
                .filter { it.isNotEmpty() && !it.startsWith("[") }
                .joinToString("\n")
                .trim()
            if (plain.isEmpty()) LyricsResult.Unavailable else LyricsResult.Plain(plain, source)
        }
    }

    private fun toMs(hours: Int, minutes: Int, seconds: Int, fraction: String?): Long {
        val frac = fraction.orEmpty()
        val millis = when {
            frac.isEmpty() -> 0
            frac.length == 1 -> frac.toInt() * 100
            frac.length == 2 -> frac.toInt() * 10
            else -> frac.take(3).padEnd(3, '0').toInt()
        }
        return hours * 3_600_000L + minutes * 60_000L + seconds * 1_000L + millis
    }
}
