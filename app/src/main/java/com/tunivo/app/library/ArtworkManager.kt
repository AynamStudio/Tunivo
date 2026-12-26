package com.tunivo.app.library

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.tunivo.app.database.TunivoDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Loads album art lazily as small thumbnails.
 *
 * Priority: embedded / MediaStore art → cached decode → bundled fallback covers
 * (deterministic by albumId or songId). Genuine covers are never overwritten.
 *
 * - Memory: one byte-bounded LRU shared by all lists; full-size covers are never decoded for lists.
 * - Disk: on Android 10+ the system already caches `loadThumbnail` results, so nothing is stored
 *   by TUNIVO. Only on Android 8-9, where art must be extracted from the file, are 256 px JPEG
 *   thumbnails cached in `cacheDir/artwork` under a hard size limit.
 * - Songs without real art are remembered so embedded decode is not retried; fallback still loads.
 */
class ArtworkManager(private val context: Context, private val db: () -> TunivoDatabase) {
    /**
     * Display derivatives. Prefer decoding a larger source then downscaling with high-quality
     * filtering — never invent online URLs. [SMALL]/[LIBRARY]/[MINI] and [NOW_PLAYING] map to
     * list / library / mini-player / full-player targets; [LARGE] remains an alias of [NOW_PLAYING]
     * for existing call sites.
     */
    enum class Size(val px: Int) {
        LIST(128),
        SMALL(256),
        MINI(256),
        LIBRARY(512),
        LARGE(1080),
        NOW_PLAYING(1080),
    }

    private val resolver: ContentResolver = context.contentResolver
    private val memory = object : LruCache<String, Bitmap>(memoryBudgetBytes()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val missing = LruCache<String, Boolean>(MISSING_ENTRIES)
    private val fallbackKeys = LruCache<String, Boolean>(MISSING_ENTRIES)
    private val gate = Semaphore(2)
    private val diskDir = File(context.cacheDir, DIR_NAME)

    fun peek(songId: Long, size: Size): Bitmap? = memory.get(key(songId, size))

    suspend fun load(songId: Long, size: Size): Bitmap? {
        val key = key(songId, size)
        memory.get(key)?.let { return it }
        return gate.withPermit {
            memory.get(key)?.let { return@withPermit it }
            withContext(Dispatchers.IO) {
                val knownMissingReal = missing.get(key) == true
                val real = if (knownMissingReal) null else decode(songId, size)
                if (real != null) {
                    memory.put(key, real)
                    fallbackKeys.remove(key)
                    return@withContext real
                }
                missing.put(key, true)
                val fallback = bundledFallback(songId, size)
                memory.put(key, fallback)
                fallbackKeys.put(key, true)
                fallback
            }
        }
    }

    /** True when the displayed cover is a bundled fallback (no embedded / MediaStore art). */
    fun isFallbackCover(songId: Long, size: Size = Size.SMALL): Boolean =
        fallbackKeys.get(key(songId, size)) == true

    private suspend fun bundledFallback(songId: Long, size: Size): Bitmap {
        val albumId = db().songDao().get(songId)?.albumId ?: 0L
        val stable = if (albumId != 0L) albumId else songId
        val preset = ArtworkPreset.forKey(stable)
        return ArtworkPresetBitmaps.load(context, preset, size.px)
    }

    /** Bytes of artwork currently held in RAM; shown in diagnostics. */
    fun memoryBytes(): Int = memory.size()

    fun trimMemory(aggressive: Boolean) {
        if (aggressive) memory.evictAll() else memory.trimToSize(memory.maxSize() / 2)
    }

    fun clearAll() {
        memory.evictAll()
        missing.evictAll()
        fallbackKeys.evictAll()
        ArtworkPresetBitmaps.clear()
        diskDir.deleteRecursively()
    }

    fun diskBytes(): Long = directorySize(diskDir)

    private suspend fun uriFor(songId: Long): Uri? =
        if (songId > 0) {
            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId)
        } else {
            db().songDao().get(songId)?.uri?.let(Uri::parse)
        }

    private suspend fun decode(songId: Long, size: Size): Bitmap? {
        val uri = uriFor(songId) ?: return null
        // Prefer embedded full picture (often true album art), then MediaStore thumbnail.
        val fromFile = embedded(uri, size)
        if (fromFile != null) {
            if (size.px <= Size.LIBRARY.px) writeDisk(songId, size, fromFile)
            return fromFile
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && songId > 0) {
                // Request at least the target size; system may return smaller when that is all it has.
                val request = size.px.coerceAtLeast(512)
                resolver.loadThumbnail(uri, android.util.Size(request, request), null)
                    ?.let { scaleDown(it, size.px) }
            } else {
                readDisk(songId, size)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun embedded(uri: Uri, size: Size): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val longest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            // Decode near target with ARGB for sharper downscale on HD displays.
            val decodeTarget = size.px.coerceAtLeast(512)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(longest, decodeTarget)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            scaleDown(decoded, size.px)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxSide) return bitmap
        val s = maxSide.toFloat() / longest
        val w = (bitmap.width * s).toInt().coerceAtLeast(1)
        val h = (bitmap.height * s).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true).also {
            if (it !== bitmap && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun readDisk(songId: Long, size: Size): Bitmap? {
        if (size.px > Size.LIBRARY.px) return null
        val file = File(diskDir, diskName(songId, size))
        if (!file.exists()) return null
        file.setLastModified(System.currentTimeMillis())
        return BitmapFactory.decodeFile(file.path)
    }

    private fun writeDisk(songId: Long, size: Size, bitmap: Bitmap) {
        if (size.px > Size.LIBRARY.px) return
        try {
            diskDir.mkdirs()
            FileOutputStream(File(diskDir, diskName(songId, size))).use {
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                bitmap.compress(format, 88, it)
            }
            enforceDiskLimit()
        } catch (_: Exception) {
            // Caching is best effort; a full disk must never break playback or browsing.
        }
    }

    private fun diskName(songId: Long, size: Size) = "$songId@${size.px}.webp"

    private fun enforceDiskLimit() {
        val files = diskDir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= DISK_LIMIT_BYTES) return
        for (file in files.sortedBy { it.lastModified() }) {
            total -= file.length()
            file.delete()
            if (total <= DISK_LIMIT_BYTES * 3 / 4) break
        }
    }

    private fun key(songId: Long, size: Size) = "$songId@${size.px}"

    companion object {
        private const val DIR_NAME = "artwork"
        private const val DISK_LIMIT_BYTES = 48L * 1024 * 1024
        private const val MISSING_ENTRIES = 2048

        private fun memoryBudgetBytes(): Int {
            val max = Runtime.getRuntime().maxMemory()
            return (max / 16).coerceIn(2L * 1024 * 1024, 12L * 1024 * 1024).toInt()
        }

        fun sampleSize(source: Int, target: Int): Int {
            var sample = 1
            while (source / (sample * 2) >= target) sample *= 2
            return sample
        }

        fun directorySize(dir: File): Long =
            if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
