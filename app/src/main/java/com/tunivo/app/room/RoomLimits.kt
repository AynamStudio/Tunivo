package com.tunivo.app.room

/**
 * Soft caps for Room Session size.
 * Includes the host phone — e.g. max 20 means host + up to 19 guests.
 */
object RoomLimits {
    const val MIN_MEMBERS = 2
    /** Hard ceiling above the old 5-phone UI chips and past the reference "10" default. */
    const val MAX_MEMBERS = 20
    const val DEFAULT_MEMBERS = 10

    fun clamp(count: Int): Int = count.coerceIn(MIN_MEMBERS, MAX_MEMBERS)
}
