package com.tunivo.app.library

/**
 * Turns whatever metadata is available into a displayable title/artist without inventing facts.
 *
 * When the title comes from the file name instead of a tag, [Resolved.guessed] is set so the UI can
 * say the value is uncertain.
 */
object MetadataResolver {
    data class Resolved(val title: String, val artist: String?, val guessed: Boolean)

    private val unknownValues = setOf("<unknown>", "unknown", "unknown artist", "unknown album", "<unknown artist>")
    private val trackPrefix = Regex("^\\s*\\(?\\d{1,3}\\)?\\s*[.)\\-]\\s*(?=\\S)|^\\s*0\\d\\s+(?=\\S)")
    private val spaces = Regex("\\s+")

    /** Null for blank or placeholder values such as `<unknown>`. */
    fun clean(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.lowercase() in unknownValues) return null
        return trimmed
    }

    fun stem(displayName: String): String {
        val dot = displayName.lastIndexOf('.')
        return if (dot > 0 && displayName.length - dot <= 6) displayName.substring(0, dot) else displayName
    }

    fun resolve(rawTitle: String?, rawArtist: String?, displayName: String): Resolved {
        val stem = stem(displayName)
        val title = clean(rawTitle)
        val artist = clean(rawArtist)
        val titleIsFileName = title == null || title.equals(stem, ignoreCase = true) || title.equals(displayName, ignoreCase = true)
        if (!titleIsFileName) return Resolved(title!!, artist, guessed = false)

        val pretty = prettify(stem).ifEmpty { stem.ifEmpty { displayName } }
        if (artist != null) {
            val prefix = "$artist - "
            val title2 = if (pretty.startsWith(prefix, ignoreCase = true) && pretty.length > prefix.length) {
                pretty.substring(prefix.length).trim()
            } else {
                pretty
            }
            return Resolved(title2, artist, guessed = true)
        }
        val parts = pretty.split(" - ").map { it.trim() }
        if (parts.size == 2 && parts.all { it.isNotEmpty() }) {
            return Resolved(parts[1], parts[0], guessed = true)
        }
        return Resolved(pretty, null, guessed = true)
    }

    /** Replaces underscores, strips a leading track number and collapses whitespace. */
    fun prettify(stem: String): String {
        val spaced = stem.replace('_', ' ')
        val withoutTrack = trackPrefix.replaceFirst(spaced, "")
        return spaces.replace(withoutTrack, " ").trim()
    }
}
