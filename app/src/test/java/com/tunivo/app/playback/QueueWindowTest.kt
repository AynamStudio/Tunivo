package com.tunivo.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueWindowTest {
    private fun ids(n: Int) = List(n) { it.toLong() }

    @Test fun smallListsAreUsedWhole() {
        val w = QueueManager.window(ids(50), 10)
        assertEquals(50, w.ids.size)
        assertEquals(10, w.startIndex)
    }

    @Test fun emptyListIsSafe() {
        val w = QueueManager.window(emptyList(), 3)
        assertTrue(w.ids.isEmpty())
        assertEquals(0, w.startIndex)
    }

    @Test fun largeListsAreWindowedAroundTheTappedSong() {
        listOf(0, 400, 5_000, 9_999).forEach { start ->
            val w = QueueManager.window(ids(10_000), start)
            assertEquals(QueueManager.MAX_QUEUE, w.ids.size)
            assertEquals("tapped song must stay playable at its slot", start.toLong(), w.ids[w.startIndex])
        }
    }
}
