package com.tunivo.app.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object TunivoGradients {
    val Brand = Brush.linearGradient(listOf(TunivoColor.Primary, TunivoColor.Cyan))
    val BrandVertical = Brush.verticalGradient(listOf(TunivoColor.PrimaryBright, TunivoColor.Primary))
    val CreateRoom = Brush.linearGradient(
        colors = listOf(TunivoColor.Primary, TunivoColor.Cyan),
        start = Offset(0f, 0f),
        end = Offset(900f, 400f),
    )
    val JoinRoom = Brush.linearGradient(
        colors = listOf(Color(0xFF5B6CFF), TunivoColor.Magenta),
        start = Offset(0f, 0f),
        end = Offset(900f, 400f),
    )
    /** Soft floor wash for splash / brand moments — restrained, not neon. */
    val SplashAmbient = Brush.verticalGradient(
        0.0f to Color.Transparent,
        0.55f to Color.Transparent,
        0.82f to TunivoColor.BackgroundSecondary.copy(alpha = 0.35f),
        1.0f to Color.Black.copy(alpha = 0.40f),
    )
    val PageAmbient = Brush.radialGradient(
        colors = listOf(TunivoColor.Primary.copy(alpha = 0.12f), Color.Transparent),
        center = Offset(200f, 0f),
        radius = 700f,
    )
    val Favorites = Brush.linearGradient(listOf(Color(0xFFFF5C9A), Color(0xFFFF8A5C)))
    val Playlists = Brush.linearGradient(listOf(TunivoColor.Primary, TunivoColor.Cyan))
}
