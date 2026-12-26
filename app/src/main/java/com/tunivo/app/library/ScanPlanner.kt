package com.tunivo.app.library

import com.tunivo.app.models.ScanStamp

/**
 * Decides which files changed since the last scan, without reading the files. Rows from the
 * platform are fed in one at a time; whatever was never seen is reported as removed.
 */
class ScanPlanner(existing: List<ScanStamp>) {
    enum class Change { UNCHANGED, ADDED, MODIFIED }

    private val known = HashMap<Long, ScanStamp>(existing.size * 2)
    private val unseen = HashSet<Long>(existing.size * 2)

    init {
        existing.forEach {
            known[it.id] = it
            unseen += it.id
        }
    }

    fun classify(id: Long, dateModifiedSec: Long, sizeBytes: Long, displayName: String, folder: String?): Change {
        unseen -= id
        val old = known[id] ?: return Change.ADDED
        val same = old.dateModifiedSec == dateModifiedSec && old.sizeBytes == sizeBytes &&
            old.displayName == displayName && old.folder == folder
        return if (same) Change.UNCHANGED else Change.MODIFIED
    }

    fun removedIds(): List<Long> = unseen.toList()
}
