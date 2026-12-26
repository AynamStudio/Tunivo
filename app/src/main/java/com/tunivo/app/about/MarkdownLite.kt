package com.tunivo.app.about

/**
 * A deliberately tiny Markdown subset (headings, paragraphs, bullet lists) used for the privacy policy, so the
 * in-app screen and the hosted web page are produced from the exact same source file.
 */
object MarkdownLite {
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Paragraph(val text: String) : Block
        data class Bullets(val items: List<String>) : Block
    }

    fun parse(source: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = StringBuilder()
        var bullets = mutableListOf<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) blocks += Block.Paragraph(paragraph.toString().trim()).also { paragraph.clear() }
        }
        fun flushBullets() {
            if (bullets.isNotEmpty()) blocks += Block.Bullets(bullets).also { bullets = mutableListOf() }
        }
        for (raw in source.lines()) {
            val line = raw.trimEnd()
            when {
                line.isBlank() -> { flushParagraph(); flushBullets() }
                line.startsWith("#") -> {
                    flushParagraph(); flushBullets()
                    val level = line.takeWhile { it == '#' }.length.coerceIn(1, 3)
                    blocks += Block.Heading(level, line.trimStart('#').trim())
                }
                line.startsWith("- ") -> { flushParagraph(); bullets += line.removePrefix("- ").trim() }
                else -> { flushBullets(); if (paragraph.isNotEmpty()) paragraph.append(' '); paragraph.append(line.trim()) }
            }
        }
        flushParagraph(); flushBullets()
        return blocks
    }

    fun escapeHtml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private val urlRegex = Regex("https?://[^\\s)]+[^\\s).,]")

    private fun inlineHtml(text: String): String =
        escapeHtml(text).replace(Regex("https?://[^\\s)<]+[^\\s).,<]")) { "<a href=\"${it.value}\">${it.value}</a>" }

    fun urlsIn(text: String): List<String> = urlRegex.findAll(text).map { it.value }.toList()

    /** A complete, self-contained HTML page. No scripts and no external requests, so it is safe to host as is. */
    fun toHtmlPage(source: String, title: String = "TUNIVO Privacy Policy"): String {
        val body = parse(source).joinToString("\n") { block ->
            when (block) {
                is Block.Heading -> "<h${block.level}>${inlineHtml(block.text)}</h${block.level}>"
                is Block.Paragraph -> "<p>${inlineHtml(block.text)}</p>"
                is Block.Bullets -> "<ul>\n" + block.items.joinToString("\n") { "<li>${inlineHtml(it)}</li>" } + "\n</ul>"
            }
        }
        return """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escapeHtml(title)}</title>
<meta name="description" content="How TUNIVO, an offline-first music player for Android, handles your information.">
<style>
:root{color-scheme:dark light}
body{margin:0;background:#0b0f0e;color:#e6efec;font:16px/1.65 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
main{max-width:720px;margin:0 auto;padding:40px 20px 72px}
h1{font-size:2rem;margin:0 0 .25em}
h2{font-size:1.2rem;margin:2em 0 .4em;color:#5eead4}
a{color:#5eead4}
li{margin:.4em 0}
footer{margin-top:3em;color:#8aa39d;font-size:.9rem}
@media (prefers-color-scheme:light){body{background:#fff;color:#14201d}h2,a{color:#0f766e}footer{color:#4b635d}}
</style>
</head>
<body>
<main>
$body
<footer>${escapeHtml(DeveloperLinks.DEVELOPED_UNDER)}. ${escapeHtml(DeveloperLinks.MADE_WITH_LOVE)}.</footer>
</main>
</body>
</html>
"""
    }
}
