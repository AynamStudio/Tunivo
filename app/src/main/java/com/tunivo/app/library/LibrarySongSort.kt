package com.tunivo.app.library

/**
 * Song list sort options for the Library Songs tab.
 * SQL clauses are applied only where the underlying columns exist.
 */
enum class LibrarySongSort(val label: String, val sqlOrder: String) {
    RECENTLY_ADDED(
        "Recently Added",
        "dateAddedSec DESC, id DESC",
    ),
    RECENTLY_PLAYED(
        "Recently Played",
        "CASE WHEN lastPlayedAt > 0 THEN 0 ELSE 1 END, lastPlayedAt DESC, title COLLATE NOCASE ASC",
    ),
    NAME_AZ(
        "Name – A to Z",
        "title COLLATE NOCASE ASC",
    ),
    NAME_ZA(
        "Name – Z to A",
        "title COLLATE NOCASE DESC",
    ),
    ARTIST_AZ(
        "Artist – A to Z",
        "COALESCE(artist, '') COLLATE NOCASE ASC, title COLLATE NOCASE ASC",
    ),
    DURATION_SHORT(
        "Duration – Shortest First",
        "durationMs ASC, title COLLATE NOCASE ASC",
    ),
    DURATION_LONG(
        "Duration – Longest First",
        "durationMs DESC, title COLLATE NOCASE ASC",
    ),
    ;

    companion object {
        val DEFAULT = RECENTLY_ADDED

        fun fromName(name: String?): LibrarySongSort =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** Quick filters for the Library Songs tab. All values map to real indexed data. */
enum class LibrarySongFilter(val label: String) {
    ALL("All songs"),
    FAVORITES("Favorites"),
    RECENTLY_ADDED("Recently Added"),
    RECENTLY_PLAYED("Recently Played"),
    ;

    companion object {
        fun fromName(name: String?): LibrarySongFilter =
            entries.firstOrNull { it.name == name } ?: ALL
    }
}
