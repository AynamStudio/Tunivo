package com.tunivo.app.library

import com.tunivo.app.database.dao.SongQueries
import com.tunivo.app.models.SongSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySongSortTest {

    @Test
    fun defaultSortIsRecentlyAdded() {
        assertEquals(LibrarySongSort.RECENTLY_ADDED, LibrarySongSort.DEFAULT)
        assertTrue(SongQueries.orderFor(SongSource.All, null).contains("dateAddedSec DESC"))
    }

    @Test
    fun customSortOverridesAllSourceOrder() {
        val order = SongQueries.orderFor(SongSource.All, LibrarySongSort.NAME_ZA)
        assertEquals(LibrarySongSort.NAME_ZA.sqlOrder, order)
    }

    @Test
    fun artistSortUsesArtistThenTitle() {
        val order = SongQueries.orderFor(SongSource.Favorites, LibrarySongSort.ARTIST_AZ)
        assertTrue(order.contains("artist"))
        assertTrue(order.contains("title"))
    }

    @Test
    fun durationSortsAreAvailable() {
        assertTrue(SongQueries.orderFor(SongSource.All, LibrarySongSort.DURATION_SHORT).startsWith("durationMs ASC"))
        assertTrue(SongQueries.orderFor(SongSource.All, LibrarySongSort.DURATION_LONG).startsWith("durationMs DESC"))
    }

    @Test
    fun albumSourceKeepsTrackOrderRegardlessOfSort() {
        val album = SongSource.Album("Night", "Zoe")
        val withSort = SongQueries.orderFor(album, LibrarySongSort.NAME_ZA)
        val without = SongQueries.orderFor(album, null)
        assertEquals(without, withSort)
        assertTrue(withSort.contains("trackNumber"))
    }

    @Test
    fun fromNameFallsBackToDefault() {
        assertEquals(LibrarySongSort.RECENTLY_ADDED, LibrarySongSort.fromName(null))
        assertEquals(LibrarySongSort.RECENTLY_ADDED, LibrarySongSort.fromName("nope"))
        assertEquals(LibrarySongSort.NAME_AZ, LibrarySongSort.fromName("NAME_AZ"))
    }

    @Test
    fun filterFromNameFallsBackToAll() {
        assertEquals(LibrarySongFilter.ALL, LibrarySongFilter.fromName(null))
        assertEquals(LibrarySongFilter.FAVORITES, LibrarySongFilter.fromName("FAVORITES"))
    }

    @Test
    fun rowsQueryIncludesSelectedOrder() {
        val query = SongQueries.rows(SongSource.All, LibrarySongSort.RECENTLY_PLAYED)
        val sql = query.sql
        assertTrue(sql.contains("ORDER BY"))
        assertTrue(sql.contains("lastPlayedAt"))
    }
}
