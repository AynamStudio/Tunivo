package com.tunivo.app.library

import androidx.core.net.toUri
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.tunivo.app.core.Prefs
import com.tunivo.app.database.TunivoDatabase
import com.tunivo.app.database.entities.SongEntity
import com.tunivo.app.performance.PerformanceMonitor
import com.tunivo.app.performance.ScanMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

sealed interface ScanState {
    data object Idle : ScanState
    data class Scanning(val processed: Int, val folder: Boolean) : ScanState
    data class Failed(val message: String) : ScanState
}

/**
 * Keeps the Room index in sync with MediaStore and with any user-selected folders.
 *
 * Scans are incremental: file stamps (modified time, size, name, folder) are compared with the
 * database and only added or changed rows are written. Nothing here runs unless the app is open
 * and asks for it, so there is no background service or periodic job.
 */
class MusicScanner(
    private val context: Context,
    private val db: TunivoDatabase,
    private val prefs: Prefs,
    private val perf: PerformanceMonitor,
    private val extractor: MetadataExtractor,
) {
    private val mediaStore = MediaStoreRepository(context)
    private val dao = db.songDao()
    private val mutex = Mutex()

    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state: StateFlow<ScanState> = _state

    /** Scans MediaStore and every selected folder. [force] skips the "nothing changed" fast path. */
    suspend fun scan(force: Boolean = false): ScanMetrics? {
        if (!mutex.tryLock()) return null
        val started = System.nanoTime()
        try {
            return withContext(Dispatchers.IO) {
                var added = 0
                var updated = 0
                var removed = 0
                var seen = 0
                var skipped = false
                try {
                    val ms = scanMediaStore(force)
                    skipped = ms.skipped
                    added += ms.added
                    updated += ms.updated
                    removed += ms.removed
                    seen += ms.seen
                    prefs.folders.value.forEach { tree ->
                        val f = scanFolder(tree.toUri())
                        added += f.added
                        updated += f.updated
                        removed += f.removed
                        seen += f.seen
                        skipped = false
                    }
                    ScanMetrics(
                        durationMs = (System.nanoTime() - started) / 1_000_000,
                        songsSeen = seen,
                        added = added,
                        updated = updated,
                        removed = removed,
                        skippedByFastPath = skipped,
                    ).also {
                        perf.onScan(it)
                        _state.value = ScanState.Idle
                    }
                } catch (e: CancellationException) {
                    _state.value = ScanState.Idle
                    throw e
                } catch (e: SecurityException) {
                    _state.value = ScanState.Failed("Permission to read audio was denied.")
                    null
                } catch (e: Exception) {
                    _state.value = ScanState.Failed(e.message ?: "Scanning failed.")
                    null
                }
            }
        } finally {
            mutex.unlock()
        }
    }

    private data class Part(val added: Int, val updated: Int, val removed: Int, val seen: Int, val skipped: Boolean = false)

    private suspend fun scanMediaStore(force: Boolean): Part {
        val generation = mediaStore.currentGeneration()
        val stamps = dao.stamps(SongEntity.SOURCE_MEDIASTORE)
        val lastGeneration = prefs.scanGeneration
        if (!force && lastGeneration > 0 && stamps.isNotEmpty()) {
            val changed = mediaStore.changedSince(lastGeneration)
            if (changed == 0 && mediaStore.count() == stamps.size) {
                return Part(0, 0, 0, stamps.size, skipped = true)
            }
        }

        val planner = ScanPlanner(stamps)
        val batch = ArrayList<MediaStoreAudio>(BATCH)
        var added = 0
        var updated = 0
        var seen = 0
        suspend fun flush() {
            if (batch.isEmpty()) return
            val existing = dao.existing(batch.map { it.id }).associateBy { it.id }
            dao.upsert(batch.map { SongMapper.fromMediaStore(it, existing[it.id]) })
            batch.clear()
            _state.value = ScanState.Scanning(seen, folder = false)
        }

        val cursor = mediaStore.open() ?: return Part(0, 0, 0, 0)
        cursor.use {
            while (true) {
                val row = it.next() ?: break
                coroutineContext.ensureActive()
                seen++
                when (planner.classify(row.id, row.dateModifiedSec, row.sizeBytes, row.displayName, row.folder)) {
                    ScanPlanner.Change.UNCHANGED -> continue
                    ScanPlanner.Change.ADDED -> added++
                    ScanPlanner.Change.MODIFIED -> updated++
                }
                batch += row
                if (batch.size >= BATCH) flush()
            }
        }
        flush()
        val removedIds = planner.removedIds()
        if (removedIds.isNotEmpty()) dao.replaceChunked(removedIds, emptyList())
        prefs.scanGeneration = generation
        return Part(added, updated, removedIds.size, seen)
    }

    /** Scans one Storage Access Framework tree. Tags are read per new or changed file only. */
    private suspend fun scanFolder(tree: Uri): Part {
        val resolver = context.contentResolver
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val stamps = dao.stamps(SongEntity.SOURCE_SAF)
        val prefix = tree.toString()
        val mine = dao.idsForUriPrefix(prefix).toHashSet()
        val planner = ScanPlanner(stamps.filter { it.id in mine })
        val mediaStorePrints = dao.mediaStoreFingerprints().toHashSet()
        var added = 0
        var updated = 0
        var seen = 0
        val pending = ArrayList<SongEntity>()
        val stack = ArrayDeque<Pair<String, String>>()
        stack.add(treeId to "")
        while (stack.isNotEmpty()) {
            coroutineContext.ensureActive()
            val (docId, path) = stack.removeLast()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cursor = try {
                resolver.query(children, DOC_PROJECTION, null, null, null)
            } catch (_: Exception) {
                null
            } ?: continue
            val entries = cursor.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(Doc(c.getString(0), c.getString(1).orEmpty(), c.getString(2), c.getLong(3), c.getLong(4)))
                    }
                }
            }
            for (doc in entries) {
                if (doc.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    stack.add(doc.id to "$path/${doc.name}")
                    continue
                }
                if (!isAudio(doc)) continue
                if ("${doc.name}|${doc.size}" in mediaStorePrints) continue
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, doc.id)
                val id = stableId(uri.toString())
                val modifiedSec = doc.lastModifiedMs / 1000
                seen++
                val change = planner.classify(id, modifiedSec, doc.size, doc.name, path)
                when (change) {
                    ScanPlanner.Change.UNCHANGED -> Unit
                    ScanPlanner.Change.ADDED, ScanPlanner.Change.MODIFIED -> {
                        val tags = extractor.read(uri)
                        val old = dao.get(id)
                        pending += SongMapper.fromDocument(id, uri.toString(), doc.name, doc.mime, doc.size, modifiedSec, path, tags, old)
                        if (change == ScanPlanner.Change.ADDED) added++ else updated++
                        if (pending.size >= SAF_BATCH) {
                            dao.upsert(pending.toList())
                            pending.clear()
                            _state.value = ScanState.Scanning(seen, folder = true)
                        }
                    }
                }
            }
        }
        if (pending.isNotEmpty()) dao.upsert(pending.toList())
        val removed = planner.removedIds()
        if (removed.isNotEmpty()) dao.replaceChunked(removed, emptyList())
        return Part(added, updated, removed.size, seen)
    }

    /** Removes the songs that were indexed from [tree]; the files themselves are never touched. */
    suspend fun forgetFolder(tree: String) = withContext(Dispatchers.IO) {
        dao.replaceChunked(dao.idsForUriPrefix(tree), emptyList())
    }

    private class Doc(val id: String, val name: String, val mime: String?, val size: Long, val lastModifiedMs: Long)

    private fun isAudio(doc: Doc): Boolean {
        val mime = doc.mime.orEmpty()
        if (mime.startsWith("audio/") || mime == "application/ogg") return true
        if (mime != "application/octet-stream" && mime.isNotEmpty()) return false
        return doc.name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS
    }

    companion object {
        private const val BATCH = 500
        private const val SAF_BATCH = 25
        private val DOC_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "wav", "aac", "m4a", "ogg", "oga", "opus", "wma", "amr", "mka", "mid")

        /** 63-bit FNV-1a hash made negative so it can never collide with a MediaStore id. */
        fun stableId(value: String): Long {
            var hash = -0x340d631b7bdddcdbL
            for (ch in value) {
                hash = (hash xor ch.code.toLong()) * 0x100000001b3L
            }
            return -(hash ushr 1) - 1
        }
    }
}
