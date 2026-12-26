package com.tunivo.app.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataResolverTest {
    @Test fun realTagsAreTrustedAndNotMarkedGuessed() {
        val r = MetadataResolver.resolve("Blue Monday", "New Order", "03 - something else.mp3")
        assertEquals("Blue Monday", r.title)
        assertEquals("New Order", r.artist)
        assertFalse(r.guessed)
    }

    @Test fun artistDashTitleFileNameIsSplitAndMarkedGuessed() {
        val r = MetadataResolver.resolve(null, null, "Daft Punk - One More Time.flac")
        assertEquals("One More Time", r.title)
        assertEquals("Daft Punk", r.artist)
        assertTrue(r.guessed)
    }

    @Test fun trackNumberAndUnderscoresAreRemoved() {
        val r = MetadataResolver.resolve("<unknown>", "<unknown>", "07_my_song_name.mp3")
        assertEquals("my song name", r.title)
        assertNull(r.artist)
        assertTrue(r.guessed)
    }

    @Test fun titleEqualToFileNameCountsAsMissing() {
        val r = MetadataResolver.resolve("track01", null, "track01.mp3")
        assertTrue(r.guessed)
    }

    @Test fun knownArtistPrefixIsStrippedFromTitle() {
        val r = MetadataResolver.resolve(null, "Radiohead", "Radiohead - Reckoner.mp3")
        assertEquals("Reckoner", r.title)
        assertEquals("Radiohead", r.artist)
    }

    @Test fun placeholderValuesBecomeNull() {
        assertNull(MetadataResolver.clean("<unknown>"))
        assertNull(MetadataResolver.clean("  "))
        assertEquals("Abba", MetadataResolver.clean(" Abba "))
    }

    @Test fun nameWithoutExtensionStillWorks() {
        assertEquals("README", MetadataResolver.resolve(null, null, "README").title)
    }
}
