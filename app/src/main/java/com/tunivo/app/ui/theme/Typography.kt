package com.tunivo.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.tunivo.app.R

@OptIn(ExperimentalTextApi::class)
private fun manrope(weight: Int) = Font(
    R.font.manrope,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val TunivoFontFamily = FontFamily(manrope(400), manrope(500), manrope(600), manrope(700), manrope(800))

/** Typography hierarchy from the UI reference. */
fun tunivoTypography(scale: Float = 1f): Typography {
    fun style(size: Float, line: Float, weight: Int, spacing: Float = 0f) = TextStyle(
        fontFamily = TunivoFontFamily,
        fontWeight = FontWeight(weight),
        fontSize = (size * scale).sp,
        lineHeight = (line * scale).sp,
        letterSpacing = spacing.sp,
    )
    return Typography(
        displaySmall = style(30f, 36f, 800, -0.4f),      // Hero
        headlineLarge = style(25f, 32f, 700, -0.3f),     // Page title
        headlineMedium = style(22f, 28f, 700, -0.2f),
        headlineSmall = style(18f, 24f, 600),             // Section
        titleLarge = style(18f, 24f, 600),
        titleMedium = style(15f, 20f, 600),               // Track title
        titleSmall = style(14f, 18f, 600),
        bodyLarge = style(14f, 20f, 500),
        bodyMedium = style(13f, 18f, 400),                // Artist
        bodySmall = style(11f, 15f, 500),                 // Metadata
        labelLarge = style(14f, 18f, 600),
        labelMedium = style(11f, 14f, 600),
        labelSmall = style(10f, 13f, 600),                // Nav label
    )
}
