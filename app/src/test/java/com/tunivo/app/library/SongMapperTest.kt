package com.tunivo.app.library

import com.tunivo.app.database.entities.SongEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SongMapperTest {
    private fun song(guessed: Boolean, album: String? = null, genre: String? = null) = SongEntity(
        id = 1, uri = "content://x/1", source = SongEntity.SOURCE_MEDIASTORE, title = "my song", artist = null,
        album = album, albumArtist = null, genre = genre, durationMs = 1000, trackNumber = 0, discNumber = 0, year = 0,
        mimeType = "audio/mpeg", sizeBytes = 1, bitrate = 0, sampleRate = 0, displayName = "my_song.mp3", folder = null,
        albumId = 0, dateAddedSec = 0, dateModifiedSec = 0, metadataGuessed = guessed, userEdited = false,
        enriched = false, searchKey = "",
    )

    private fun tags(title: String? = "Real Title", artist: String? = "Real Artist", album: String? = "Real Album", genre: String? = "Rock") =
        EmbeddedTags(title, artist, album, null, genre, 3, 1, 1999, 1000, 256, 44100, "audio/mpeg")

    @Test fun tagsReplaceGuessedTitleAndArtist() {
        val e = SongMapper.enrich(song(guessed = true), tags())
        assertEquals("Real Title", e.title)
        assertEquals("Real Artist", e.artist)
        assertFalse(e.guessed)
        assertEquals("Rock", e.genre)
        assertEquals(44100, e.sampleRate)
    }

    @Test fun platformValuesAreNotOverwrittenByTags() {
        val e = SongMapper.enrich(song(guessed = false, album = "From MediaStore"), tags())
        assertEquals("my song", e.title)
        assertEquals("From MediaStore", e.album)
        assertEquals("Real Artist", e.artist)
    }

    @Test fun missingTagsKeepTheGuessMarked() {
        val e = SongMapper.enrich(song(guessed = true), tags(title = null, artist = null, album = null, genre = null))
        assertEquals("my song", e.title)
        assertTrue(e.guessed)
    }

    @Test fun searchKeyIsRebuiltFromEnrichedValues() {
        val e = SongMapper.enrich(song(guessed = true), tags(genre = "Électro"))
        assertTrue("electro" in e.searchKey)
        assertTrue("my_song.mp3" in e.searchKey)
    }
}
