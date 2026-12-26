package com.tunivo.app.about

/**
 * Decides when the "Enjoying Tunivo?" card may appear. Pure so it can be unit tested without Android.
 *
 * The card is never compulsory and never blocks playback. It appears once the person has got past first-run
 * setup, at most once per app session, and again only when the reminder they asked for has come due.
 */
object SupportPrompt {
    const val REMINDER_DAYS = 7L
    const val REMINDER_MS = REMINDER_DAYS * 24 * 60 * 60 * 1000

    /** "Never show again" marker, stored after the person engaged with a support action. */
    const val NEVER = Long.MAX_VALUE

    fun shouldShow(now: Long, dueAt: Long, setupDone: Boolean, shownThisSession: Boolean, roomActive: Boolean): Boolean =
        setupDone && !shownThisSession && !roomActive && dueAt != NEVER && now >= dueAt

    fun nextDueAfterRemindLater(now: Long): Long = now + REMINDER_MS
}
