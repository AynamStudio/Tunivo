package com.tunivo.app.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportPromptTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    private fun show(due: Long = 0L, setup: Boolean = true, shown: Boolean = false, room: Boolean = false, at: Long = now) =
        SupportPrompt.shouldShow(at, due, setup, shown, room)

    @Test fun `shows on the first launch once setup is done`() = assertTrue(show())

    @Test fun `does not show before first-run setup is finished`() = assertFalse(show(setup = false))

    @Test fun `does not show twice in one app session`() = assertFalse(show(shown = true))

    @Test fun `does not interrupt an active room session`() = assertFalse(show(room = true))

    @Test fun `remind me later schedules exactly seven days ahead`() {
        assertEquals(7 * day, SupportPrompt.REMINDER_MS)
        assertEquals(now + 7 * day, SupportPrompt.nextDueAfterRemindLater(now))
    }

    @Test fun `stays hidden for seven days after a dismissal and returns when due`() {
        val due = SupportPrompt.nextDueAfterRemindLater(now)
        assertFalse(show(due = due, at = now))
        assertFalse(show(due = due, at = now + 6 * day + 23 * 60 * 60 * 1000))
        assertTrue(show(due = due, at = due))
        assertTrue(show(due = due, at = due + 30 * day))
    }

    @Test fun `never shows again after the person used a support action`() {
        assertFalse(show(due = SupportPrompt.NEVER, at = Long.MAX_VALUE - 1))
        assertFalse(show(due = SupportPrompt.NEVER, at = now + 3650 * day))
    }
}
