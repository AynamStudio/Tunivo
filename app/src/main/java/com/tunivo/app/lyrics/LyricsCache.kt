package com.tunivo.app.lyrics

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * File-backed lyrics cache under `cacheDir/lyrics/`. Online hits and other durable local copies
 * land here so a later offline play can skip the network. Cleared with the rest of the app cache.
 */
class LyricsCache(context: Context) {
    private val root: File = File(context.cacheDir, "lyrics").also { it.mkdirs() }
    private val importedRoot: File = File(context.filesDir, "lyrics/imported").also { it.mkdirs() }

    suspend fun getCached(songId: Long): String? = withContext(Dispatchers.IO) {
        readIfPresent(cacheFile(songId))
    }

    suspend fun putCached(songId: Long, raw: String) = withContext(Dispatchers.IO) {
        if (raw.isBlank()) return@withContext
        runCatching {
            root.mkdirs()
            cacheFile(songId).writeText(raw, Charsets.UTF_8)
        }
    }

    suspend fun getImported(songId: Long): String? = withContext(Dispatchers.IO) {
        readIfPresent(importedFile(songId))
    }

    suspend fun putImported(songId: Long, raw: String) = withContext(Dispatchers.IO) {
        if (raw.isBlank()) return@withContext
        runCatching {
            importedRoot.mkdirs()
            importedFile(songId).writeText(raw, Charsets.UTF_8)
        }
    }

    suspend fun clearCached() = withContext(Dispatchers.IO) {
        root.listFiles()?.forEach { it.delete() }
    }

    private fun cacheFile(songId: Long) = File(root, "$songId.lrc")
    private fun importedFile(songId: Long) = File(importedRoot, "$songId.lrc")

    private fun readIfPresent(file: File): String? {
        if (!file.isFile || file.length() == 0L) return null
        return runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
