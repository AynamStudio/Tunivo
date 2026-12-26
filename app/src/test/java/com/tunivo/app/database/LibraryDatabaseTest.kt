package com.tunivo.app.database

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.test.core.app.ApplicationProvider
import com.tunivo.app.core.SearchText
import com.tunivo.app.database.dao.SongQueries
import com.tunivo.app.database.entities.PlaylistEntity
import com.tunivo.app.database.entities.SongEntity
import com.tunivo.app.library.LibraryRepository
import com.tunivo.app.library.LibrarySongSort
import com.tunivo.app.library.MetadataExtractor
import com.tunivo.app.library.PlaylistRepository
import com.tunivo.app.library.SearchFilter
import com.tunivo.app.models.SongSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.system.measureNanoTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryDatabaseTest {
    private lateinit var db: TunivoDatabase
    private lateinit var library: LibraryRepository
    private lateinit var playlists: PlaylistRepository

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TunivoDatabase::class.java).allowMainThreadQueries().build()
        library = LibraryRepository(db, MetadataExtractor(context))
        playlists = PlaylistRepository(db)
    }

    @After fun tearDown() = db.close()

    private fun song(
        id: Long,
        title: String = "Song $id",
        artist: String? = "Artist ${id % 50}",
        album: String? = "Album ${id % 200}",
        genre: String? = "Genre ${id % 10}",
        added: Long = id,
        fileName: String = "file$id.mp3",
    ) = SongEntity(
        id = id, uri = "content://media/external/audio/media/$id", source = SongEntity.SOURCE_MEDIASTORE,
        title = title, artist = artist, album = album, albumArtist = null, genre = genre,
        durationMs = 200_000, trackNumber = (id % 12).toInt(), discNumber = 0, year = 2020, mimeType = "audio/mpeg",
        sizeBytes = 5_000_000, bitrate = 0, sampleRate = 0, displayName = fileName, folder = "Music/",
        albumId = id % 200, dateAddedSec = added, dateModifiedSec = added,
        metadataGuessed = false, userEdited = false, enriched = false,
        searchKey = SearchText.keyOf(title, artist, album, genre, fileName),
    )

    private suspend fun fill(n: Int) {
        (1..n).chunked(500).forEach { chunk -> db.songDao().upsert(chunk.map { song(it.toLong()) }) }
    }

    @Test fun searchIsAccentInsensitiveAndMatchesEveryField() = runBlocking {
        db.songDao().upsert(
            listOf(
                song(1, title = "Café del Mar", artist = "Energy 52", album = "Ibiza", genre = "Electronic", fileName = "01 cafe.mp3"),
                song(2, title = "Other", artist = "Zoë", album = "Moods", genre = "Jazz", fileName = "other.flac"),
            ),
        )
        assertEquals(listOf(1L), library.search("cafe mar", SearchFilter.SONGS).songs.map { it.id })
        assertEquals(listOf(2L), library.search("ZOE", SearchFilter.SONGS).songs.map { it.id })
        assertEquals(listOf(2L), library.search("other.flac", SearchFilter.SONGS).songs.map { it.id })
        assertEquals(listOf("Jazz"), library.search("jaz", SearchFilter.GENRES).genres.map { it.genre })
        assertEquals(listOf("Ibiza"), library.search("ibi", SearchFilter.ALBUMS).albums.map { it.album })
        assertEquals(listOf("Zoë"), library.search("zoe", SearchFilter.ARTISTS).artists.map { it.artist })
    }

    @Test fun searchEscapesLikeWildcards() = runBlocking {
        db.songDao().upsert(listOf(song(1, title = "100% Pure"), song(2, title = "100 Pure")))
        assertEquals(listOf(1L), library.search("100%", SearchFilter.SONGS).songs.map { it.id })
        assertTrue(library.search("_", SearchFilter.SONGS).songs.isEmpty())
    }

    @Test fun recentFilterReturnsOnlyRecentlyAddedFiles() = runBlocking {
        val now = System.currentTimeMillis() / 1000
        db.songDao().upsert(listOf(song(1, added = now - 100), song(2, added = now - 90L * 24 * 3600)))
        assertEquals(listOf(1L), library.search("", SearchFilter.RECENT).songs.map { it.id })
    }

    @Test fun libraryScalesAndSearchStaysFast() = runBlocking {
        var total = 0
        listOf(100, 1_000, 5_000, 10_000).forEach { n ->
            db.clearAllTables()
            val insertMs = measureNanoTime { fill(n) } / 1_000_000
            assertEquals(n, db.songDao().count())
            library.search("song 7", SearchFilter.SONGS)
            var hits = 0
            val searchMs = measureNanoTime { hits = library.search("song 77", SearchFilter.SONGS).songs.size } / 1_000_000
            assertTrue(hits > 0 || n < 77)
            assertTrue("search over $n songs took $searchMs ms", searchMs < 1_000)
            println("library=$n insert=${insertMs}ms search=${searchMs}ms (JVM/Robolectric, not a phone)")
            total += n
        }
        assertTrue(total > 0)
    }

    @Test fun pagingLoadsOnlyOnePageOfARankedLibrary() = runBlocking {
        fill(5_000)
        val byName = db.songDao().pagedRows(SongQueries.rows(SongSource.All, LibrarySongSort.NAME_AZ))
        val page = byName.load(PagingSource.LoadParams.Refresh(null, 60, false)) as PagingSource.LoadResult.Page
        assertEquals(60, page.data.size)
        assertNotNull(page.nextKey)
        assertEquals(page.data.map { it.title.lowercase() }.sorted(), page.data.map { it.title.lowercase() })

        val byAdded = db.songDao().pagedRows(SongQueries.rows(SongSource.All))
        val addedPage = byAdded.load(PagingSource.LoadParams.Refresh(null, 60, false)) as PagingSource.LoadResult.Page
        assertEquals(60, addedPage.data.size)
        assertEquals(LibrarySongSort.DEFAULT.sqlOrder, SongQueries.orderFor(SongSource.All, null))
    }

    @Test fun listsForAlbumArtistAndGenreSources() = runBlocking {
        db.songDao().upsert(listOf(song(1, album = "A", artist = "X", genre = "G"), song(2, album = "A", artist = "X", genre = "G"), song(3, album = "B", artist = "Y", genre = "H")))
        assertEquals(setOf(1L, 2L), library.songIds(SongSource.Album("A", "X")).toSet())
        assertEquals(setOf(3L), library.songIds(SongSource.Artist("y")).toSet())
        assertEquals(setOf(3L), library.songIds(SongSource.Genre("h")).toSet())
    }

    @Test fun favoritesAndPlayHistoryAreUserState() = runBlocking {
        db.songDao().upsert(listOf(song(1), song(2)))
        library.setFavorite(1, true)
        library.recordPlay(2)
        assertEquals(listOf(1L), library.songIds(SongSource.Favorites))
        assertEquals(listOf(2L), library.songIds(SongSource.RecentlyPlayed))
        assertEquals(1, db.songDao().get(2)!!.playCount)
    }

    @Test fun userEditsSurviveEnrichment() = runBlocking {
        db.songDao().upsert(listOf(song(1, title = "orig", artist = "orig artist")))
        library.edit(1, "Mine", "Me", null, null, "Rock")
        db.songDao().applyEnrichment(1, "tag title", "tag artist", null, null, null, 1, 1, 2001, 320, 44100, false, "x")
        val s = db.songDao().get(1)!!
        assertEquals("Mine", s.title)
        assertEquals("Me", s.artist)
        assertTrue(s.userEdited)
        assertFalse(s.metadataGuessed)
    }

    @Test fun incrementalDeleteRemovesOnlyThoseSongs() = runBlocking {
        fill(1_200)
        db.songDao().replaceChunked((1L..700L).toList(), listOf(song(5_000)))
        assertEquals(501, db.songDao().count())
        assertNull(db.songDao().get(1))
        assertNotNull(db.songDao().get(701))
    }

    @Test fun playlistsStoreReferencesReorderAndSurviveMissingSongs() = runBlocking {
        db.songDao().upsert(listOf(song(1), song(2), song(3)))
        val id = playlists.create("Road trip", listOf(1, 2, 3))
        assertEquals(listOf(1L, 2L, 3L), playlists.playableSongIds(id))

        val entries = playlists.observeItems(id).first()
        playlists.move(id, entries[2].entryId, -2)
        assertEquals(listOf(3L, 1L, 2L), playlists.playableSongIds(id))

        playlists.removeEntry(id, entries[0].entryId)
        assertEquals(listOf(3L, 2L), playlists.playableSongIds(id))
        assertEquals(listOf(0, 1), playlists.observeItems(id).first().map { it.position })

        db.songDao().deleteByIds(listOf(3))
        val items = playlists.observeItems(id).first()
        assertEquals(2, items.size)
        assertNull("deleted file is shown as unavailable, not dropped", items.first { it.songId == 3L }.song)
        assertEquals(listOf(2L), playlists.playableSongIds(id))

        playlists.rename(id, "  Roadtrip  ")
        assertEquals("Roadtrip", playlists.observePlaylist(id).first()!!.name)
        playlists.delete(id)
        assertTrue(playlists.observeItems(id).first().isEmpty())
        assertEquals(3 - 1, db.songDao().count()) // songs are never touched by playlist deletion
    }

    @Test fun blankPlaylistNameFallsBackToDefault() = runBlocking {
        val id = playlists.create("   ")
        assertTrue(playlists.observePlaylist(id).first()!!.name.isNotBlank())
        assertTrue(PlaylistEntity::class.java.simpleName.isNotEmpty())
    }
}
