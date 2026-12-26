package com.tunivo.app.core

import java.text.Normalizer
import java.util.Locale

/** Text normalisation shared by the indexer (when writing `searchKey`) and the search box. */
object SearchText {
    private val combiningMarks = Regex("\\p{Mn}+")
    private val whitespace = Regex("\\s+")

    fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return combiningMarks.replace(decomposed, "")
            .lowercase(Locale.ROOT)
            .let { whitespace.replace(it, " ") }
            .trim()
    }

    fun tokens(query: String): List<String> =
        normalize(query).split(' ').filter { it.isNotEmpty() }.distinct().take(MAX_TOKENS)

    fun keyOf(title: String, artist: String?, album: String?, genre: String?, fileName: String): String =
        normalize(listOfNotNull(title, artist, album, genre, fileName).joinToString(" "))

    private const val MAX_TOKENS = 6
}
