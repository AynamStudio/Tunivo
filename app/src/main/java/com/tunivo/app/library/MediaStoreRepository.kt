package com.tunivo.app.library

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** One row as reported by MediaStore, before it is turned into a database entity. */
class MediaStoreAudio(
    val id: Long,
    val uri: Uri,
    val title: String?,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val genre: String?,
    val albumId: Long,
    val durationMs: Long,
    val trackNumber: Int,
    val discNumber: Int,
    val year: Int,
    val mimeType: String?,
    val sizeBytes: Long,
    val bitrate: Int,
    val displayName: String,
    val folder: String?,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
)

/**
 * Thin wrapper around the MediaStore audio collection. Only indexed columns are read, so no audio
 * file is opened while listing the library.
 */
class MediaStoreRepository(private val context: Context) {
    private val resolver: ContentResolver = context.applicationContext.contentResolver

    private val collection: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

    private val projection: Array<String> = buildList {
        add(MediaStore.Audio.Media._ID)
        add(MediaStore.Audio.Media.TITLE)
        add(MediaStore.Audio.Media.ARTIST)
        add(MediaStore.Audio.Media.ALBUM)
        add(MediaStore.Audio.Media.ALBUM_ID)
        add(MediaStore.Audio.Media.DURATION)
        add(MediaStore.Audio.Media.MIME_TYPE)
        add(MediaStore.Audio.Media.SIZE)
        add(MediaStore.Audio.Media.DATE_ADDED)
        add(MediaStore.Audio.Media.DATE_MODIFIED)
        add(MediaStore.Audio.Media.DISPLAY_NAME)
        add(MediaStore.Audio.Media.TRACK)
        add(MediaStore.Audio.Media.YEAR)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(MediaStore.Audio.Media.RELATIVE_PATH)
        } else {
            @Suppress("DEPRECATION")
            add(MediaStore.Audio.Media.DATA)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(MediaStore.Audio.Media.GENRE)
            add(MediaStore.Audio.Media.ALBUM_ARTIST)
            add(MediaStore.Audio.Media.BITRATE)
            add(MediaStore.Audio.Media.DISC_NUMBER)
        }
    }.toTypedArray()

    /** Music only: ringtones, alarms and notification sounds are not part of a music library. */
    private val selection: String =
        "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND " +
            "${MediaStore.Audio.Media.IS_ALARM} = 0 AND ${MediaStore.Audio.Media.IS_NOTIFICATION} = 0"

    fun count(): Int =
        resolver.query(collection, arrayOf(MediaStore.Audio.Media._ID), selection, null, null)?.use { it.count } ?: 0

    /** Number of rows added or modified after [generation]; only available from Android 11. */
    fun changedSince(generation: Long): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val sel = "($selection) AND (${MediaStore.MediaColumns.GENERATION_ADDED} > ? OR " +
            "${MediaStore.MediaColumns.GENERATION_MODIFIED} > ?)"
        val args = arrayOf(generation.toString(), generation.toString())
        return resolver.query(collection, arrayOf(MediaStore.Audio.Media._ID), sel, args, null)?.use { it.count }
    }

    fun currentGeneration(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            MediaStore.getGeneration(context, MediaStore.VOLUME_EXTERNAL)
        } else {
            0L
        }

    /** Opens a forward-only cursor over every music row; the caller must close it. */
    fun open(): AudioCursor? {
        val cursor = resolver.query(collection, projection, selection, null, null) ?: return null
        return AudioCursor(cursor, RowReader(cursor))
    }

    class AudioCursor internal constructor(
        private val cursor: android.database.Cursor,
        private val reader: Any,
    ) : java.io.Closeable {
        fun next(): MediaStoreAudio? =
            if (cursor.moveToNext()) (reader as RowReader).read() else null

        override fun close() = cursor.close()
    }

    internal inner class RowReader(private val c: android.database.Cursor) {
        private val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        private val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        private val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        private val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        private val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        private val iDuration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        private val iMime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
        private val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
        private val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
        private val iModified = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
        private val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
        private val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
        private val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
        private val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        private val iPath = c.getColumnIndexOrThrow(
            if (modern) MediaStore.Audio.Media.RELATIVE_PATH else @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA,
        )
        private val r30 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        private val iGenre = if (r30) c.getColumnIndexOrThrow(MediaStore.Audio.Media.GENRE) else -1
        private val iAlbumArtist = if (r30) c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ARTIST) else -1
        private val iBitrate = if (r30) c.getColumnIndexOrThrow(MediaStore.Audio.Media.BITRATE) else -1
        private val iDisc = if (r30) c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISC_NUMBER) else -1

        fun read(): MediaStoreAudio {
            val id = c.getLong(iId)
            val rawTrack = c.getInt(iTrack)
            // Legacy encoding: disc * 1000 + track.
            val track = if (rawTrack >= 1000) rawTrack % 1000 else rawTrack
            var disc = if (rawTrack >= 1000) rawTrack / 1000 else 0
            if (iDisc >= 0) parseLeadingInt(c.getString(iDisc))?.let { disc = it }
            val path = c.getString(iPath)
            val folder = if (modern) path else path?.substringBeforeLast('/', "")
            return MediaStoreAudio(
                id = id,
                uri = ContentUris.withAppendedId(collection, id),
                title = c.getString(iTitle),
                artist = c.getString(iArtist),
                album = c.getString(iAlbum),
                albumArtist = if (iAlbumArtist >= 0) c.getString(iAlbumArtist) else null,
                genre = if (iGenre >= 0) c.getString(iGenre) else null,
                albumId = c.getLong(iAlbumId),
                durationMs = c.getLong(iDuration),
                trackNumber = track,
                discNumber = disc,
                year = c.getInt(iYear),
                mimeType = c.getString(iMime),
                sizeBytes = c.getLong(iSize),
                bitrate = if (iBitrate >= 0) c.getInt(iBitrate) else 0,
                displayName = c.getString(iName) ?: id.toString(),
                folder = folder,
                dateAddedSec = c.getLong(iAdded),
                dateModifiedSec = c.getLong(iModified),
            )
        }
    }

    companion object {
        /** Parses the leading integer of strings like `2` or `3/12`. */
        fun parseLeadingInt(value: String?): Int? =
            value?.takeWhile { it.isDigit() }?.takeIf { it.isNotEmpty() }?.toIntOrNull()
    }
}
