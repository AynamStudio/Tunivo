package com.tunivo.app.library

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build

/** Tags read from the file itself. Every field is optional because real files are messy. */
data class EmbeddedTags(
    val title: String?,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val genre: String?,
    val trackNumber: Int,
    val discNumber: Int,
    val year: Int,
    val durationMs: Long,
    val bitrate: Int,
    val sampleRate: Int,
    val mimeType: String?,
)

/**
 * Reads embedded tags (ID3, Vorbis comments, MP4 atoms...) with the platform decoders, so no
 * parsing library has to ship in the APK. It opens the file, so it is only used lazily: for the
 * song being played, for details, for files outside MediaStore and for the optional deep scan.
 */
class MetadataExtractor(private val context: Context) {

    /** Returns null if the file cannot be opened or is corrupted. */
    fun read(uri: Uri): EmbeddedTags? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            fun text(key: Int) = MetadataResolver.clean(retriever.extractMetadata(key))
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            EmbeddedTags(
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = text(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumArtist = text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                genre = text(MediaMetadataRetriever.METADATA_KEY_GENRE),
                trackNumber = MediaStoreRepository.parseLeadingInt(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                ) ?: 0,
                discNumber = MediaStoreRepository.parseLeadingInt(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER),
                ) ?: 0,
                year = parseYear(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR))
                    ?: parseYear(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)) ?: 0,
                durationMs = duration,
                bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0,
                sampleRate = sampleRate(retriever, uri),
                mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE),
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun sampleRate(retriever: MediaMetadataRetriever, uri: Uri): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()?.let { return it }
        }
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?.takeIf { it.containsKey(MediaFormat.KEY_SAMPLE_RATE) }
                ?.getInteger(MediaFormat.KEY_SAMPLE_RATE) ?: 0
        } catch (_: Exception) {
            0
        } finally {
            runCatching { extractor.release() }
        }
    }

    companion object {
        fun parseYear(value: String?): Int? =
            value?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it in 1000..2999 }
    }
}
