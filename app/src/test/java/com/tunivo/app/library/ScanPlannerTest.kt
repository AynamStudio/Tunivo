package com.tunivo.app.library

import com.tunivo.app.models.ScanStamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureNanoTime

class ScanPlannerTest {
    private fun stamp(id: Long) = ScanStamp(id, dateModifiedSec = 1_000 + id, sizeBytes = 5_000_000 + id, displayName = "s$id.mp3", folder = "Music/")

    private fun plan(existing: List<ScanStamp>, current: List<ScanStamp>): Triple<Int, Int, List<Long>> {
        val planner = ScanPlanner(existing)
        var added = 0
        var modified = 0
        current.forEach {
            when (planner.classify(it.id, it.dateModifiedSec, it.sizeBytes, it.displayName, it.folder)) {
                ScanPlanner.Change.ADDED -> added++
                ScanPlanner.Change.MODIFIED -> modified++
                ScanPlanner.Change.UNCHANGED -> Unit
            }
        }
        return Triple(added, modified, planner.removedIds())
    }

    @Test fun unchangedLibraryProducesNoWork() {
        val all = (1L..100L).map(::stamp)
        assertEquals(Triple(0, 0, emptyList<Long>()), plan(all, all))
    }

    @Test fun detectsAddedModifiedMovedAndDeleted() {
        val before = (1L..10L).map(::stamp)
        val after = before.toMutableList().apply {
            removeAt(0) // id 1 deleted
            this[0] = this[0].copy(sizeBytes = 1) // id 2 modified
            this[1] = this[1].copy(folder = "Moved/") // id 3 moved
            add(stamp(99)) // added
        }
        val (added, modified, removed) = plan(before, after)
        assertEquals(1, added)
        assertEquals(2, modified)
        assertEquals(listOf(1L), removed)
    }

    @Test fun scalesToTenThousandSongsWithOnlyTheChangedOnesFlagged() {
        listOf(100, 1_000, 5_000, 10_000).forEach { n ->
            val before = (1L..n).map(::stamp)
            val after = before.map { if (it.id % 100 == 0L) it.copy(dateModifiedSec = 0) else it } + stamp(n + 1L)
            lateinit var result: Triple<Int, Int, List<Long>>
            val ms = measureNanoTime { result = plan(before, after) } / 1_000_000
            assertEquals(1, result.first)
            assertEquals(n / 100, result.second)
            assertTrue(result.third.isEmpty())
            println("ScanPlanner $n songs: $ms ms")
            assertTrue("planning $n songs took $ms ms", ms < 1_000)
        }
    }
}
