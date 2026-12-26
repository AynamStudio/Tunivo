package com.tunivo.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Tunivo design tokens. Screens must use these — never hardcode hex.
 * Palette aligned to the midnight navy brand system.
 */
object TunivoColor {
    val Background = Color(0xFF080F20)
    val BackgroundSecondary = Color(0xFF0B1528)
    val Elevated = Color(0xFF111D35)
    val Card = Color(0xFF172642)
    val Primary = Color(0xFF168BFF)
    val PrimaryBright = Color(0xFF2A9BFF)
    val Cyan = Color(0xFF16C9E8)
    /** Accent for favorites / secondary highlights — not a primary brand color. */
    val Magenta = Color(0xFF7B5CFF)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFAAB7CC)
    val TextMuted = Color(0xFF7A889E)
    val Border = Color(0x33FFFFFF)
    val Divider = Color(0x1AFFFFFF)
    val Success = Color(0xFF2DD6A3)
    val Error = Color(0xFFFF5C72)
    val White = Color(0xFFFFFFFF)
    val Black = Color(0xFF000000)
    /** Opaque elevated fill — kept for call-site compatibility; not translucent. */
    val GlassFill = Elevated
    val GlassBorder = Border
    val NavBar = Color(0xF2080F20)
    val Favorite = Color(0xFFFF5C9A)
}
