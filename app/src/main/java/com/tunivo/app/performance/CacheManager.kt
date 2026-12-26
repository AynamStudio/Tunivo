package com.tunivo.app.performance

import android.content.Context
import com.tunivo.app.database.TunivoDatabase
import com.tunivo.app.library.ArtworkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class StorageReport(
    val appBytes: Long,
    val databaseBytes: Long,
    val artworkCacheBytes: Long,
    val totalCacheBytes: Long,
    val indexedSongs: Int,
)

/** Measures what TUNIVO stores on disk and clears the parts that can be rebuilt. */
class CacheManager(
    private val context: Context,
    private val db: TunivoDatabase,
    private val artwork: ArtworkManager,
) {
    suspend fun report(): StorageReport = withContext(Dispatchers.IO) {
        val info = context.applicationInfo
        val apkFiles = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty().toList()
        val dbFile = context.getDatabasePath(TunivoDatabase.FILE_NAME)
        val dbBytes = dbFile.parentFile?.listFiles { f -> f.name.startsWith(dbFile.name) }?.sumOf { it.length() } ?: 0L
        StorageReport(
            appBytes = apkFiles.sumOf { File(it).length() },
            databaseBytes = dbBytes,
            artworkCacheBytes = artwork.diskBytes(),
            totalCacheBytes = ArtworkManager.directorySize(context.cacheDir) + ArtworkManager.directorySize(context.codeCacheDir),
            indexedSongs = db.songDao().count(),
        )
    }

    /** Deletes disposable caches only. Music files, the song index and playlists are untouched. */
    suspend fun clearCaches() = withContext(Dispatchers.IO) {
        artwork.clearAll()
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }
}
