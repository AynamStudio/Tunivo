package com.tunivo.app.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Compatibility aliases — prefer [TunivoColor] / [TunivoGradients] in new code. */
object Brand {
    val Midnight = TunivoColor.Background
    val Surface = TunivoColor.Elevated
    val SurfaceRaised = TunivoColor.Card
    val Royal = TunivoColor.Primary
    val RoyalDeep = TunivoColor.Primary
    val Cyan = TunivoColor.Cyan
    val SoftWhite = TunivoColor.TextPrimary
    val Muted = TunivoColor.TextSecondary
    val Slate = TunivoColor.TextMuted
    val Danger = TunivoColor.Error
    val Frost = TunivoColor.GlassFill
    val GlassBorder = TunivoColor.Border.copy(alpha = 0.55f)
    val AuroraBrush = TunivoGradients.Brand
    val NightBrush = Brush.verticalGradient(listOf(TunivoColor.Elevated, TunivoColor.Background))
}

object TunivoColors {
    val Teal = TunivoColor.Primary
    val TealDeep = TunivoColor.Primary
    val Mint = TunivoColor.Cyan
    val MintGreen = TunivoColor.Cyan
    val Aqua = TunivoColor.Cyan
    val Charcoal = TunivoColor.Background
    val CharcoalSurface = TunivoColor.Elevated
    val CharcoalRaised = TunivoColor.Card
    val Danger = TunivoColor.Error
}

val BrandGradient = TunivoGradients.Brand
