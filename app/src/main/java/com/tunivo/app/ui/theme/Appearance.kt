package com.tunivo.app.ui.theme

import androidx.compose.ui.graphics.Color

enum class ThemePreset(val label: String, val description: String) {
    MIDNIGHT_GLASS("Midnight Navy", "Deep navy surfaces, solid panels, blue accents"),
    AURORA_BLUE("Aurora Blue", "Deep blue with cyan highlights"),
    PURE_AMOLED("Pure AMOLED", "True black, high contrast"),
    MINIMAL_LIGHT("Minimal Light", "Off-white surfaces, navy type"),
    FROSTED_WHITE("Soft White", "Light solid surfaces, soft contrast"),
    CUSTOM("Custom", "Your own colors and intensity"),
    ;

    /** Glassmorphism is retired — every preset uses solid opaque surfaces. */
    val usesGlassmorphism: Boolean
        get() = false
}

enum class MiniPlayerStyle { COMPACT, GLASS, SOLID }
enum class ArtworkShape { ROUNDED, CIRCLE, SQUARE }
enum class PlayerControlStyle { FILLED, OUTLINE, MINIMAL }

/**
 * All appearance knobs the theme engine understands. Presets fill defaults; CUSTOM (and any
 * non-null override field) lets the person tune further. Persisted via [AppearanceStore].
 */
data class AppearanceSettings(
    val preset: ThemePreset = ThemePreset.MIDNIGHT_GLASS,
    val primaryAccent: Long? = null,
    val secondaryAccent: Long? = null,
    val background: Long? = null,
    val surface: Long? = null,
    val glassIntensity: Float = 0.55f,
    val cornerRadiusDp: Float = 20f,
    val artworkBlur: Float = 0.55f,
    val backgroundGradients: Boolean = true,
    val animationIntensity: Float = 1f,
    val performanceMode: Boolean = false,
    val fontScale: Float = 1f,
    val lyricsFontScale: Float = 1f,
    val miniPlayerStyle: MiniPlayerStyle = MiniPlayerStyle.SOLID,
    val artworkShape: ArtworkShape = ArtworkShape.ROUNDED,
    val playerControlStyle: PlayerControlStyle = PlayerControlStyle.FILLED,
    val onlineLyricsEnabled: Boolean = true,
    val lyricsAutoScroll: Boolean = true,
) {
    fun colorOr(override: Long?, fallback: Color): Color = override?.let { Color(it) } ?: fallback

    /** Effective glass alpha after performance mode. */
    fun glassAlpha(): Float = if (performanceMode) 0.08f else (0.12f + glassIntensity * 0.35f).coerceIn(0.08f, 0.55f)

    fun blurEnabled(): Boolean = !performanceMode && artworkBlur > 0.05f

    fun motionScale(): Float = if (performanceMode) 0.35f else animationIntensity.coerceIn(0f, 1.5f)
}

data class ResolvedPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val primary: Color,
    val secondary: Color,
    val onPrimary: Color,
    val onBackground: Color,
    val onSurface: Color,
    val muted: Color,
    val outline: Color,
    val danger: Color,
)

fun AppearanceSettings.resolve(): ResolvedPalette {
    val base = when (preset) {
        ThemePreset.MIDNIGHT_GLASS, ThemePreset.CUSTOM -> ResolvedPalette(
            isDark = true,
            background = TunivoColor.Background,
            surface = TunivoColor.Elevated,
            surfaceRaised = TunivoColor.Card,
            primary = TunivoColor.Primary,
            secondary = TunivoColor.Cyan,
            onPrimary = TunivoColor.White,
            onBackground = TunivoColor.TextPrimary,
            onSurface = TunivoColor.TextPrimary,
            muted = TunivoColor.TextSecondary,
            outline = TunivoColor.Border,
            danger = TunivoColor.Error,
        )
        ThemePreset.AURORA_BLUE -> ResolvedPalette(
            isDark = true,
            background = Color(0xFF06101F),
            surface = Color(0xFF0C1A33),
            surfaceRaised = Color(0xFF13284A),
            primary = TunivoColor.Cyan,
            secondary = TunivoColor.PrimaryBright,
            onPrimary = TunivoColor.Background,
            onBackground = TunivoColor.TextPrimary,
            onSurface = TunivoColor.TextPrimary,
            muted = TunivoColor.TextSecondary,
            outline = TunivoColor.Cyan.copy(alpha = 0.35f),
            danger = TunivoColor.Error,
        )
        ThemePreset.PURE_AMOLED -> ResolvedPalette(
            isDark = true,
            background = TunivoColor.Black,
            surface = Color(0xFF0A0A0A),
            surfaceRaised = Color(0xFF141414),
            primary = TunivoColor.Primary,
            secondary = TunivoColor.Cyan,
            onPrimary = TunivoColor.White,
            onBackground = TunivoColor.TextPrimary,
            onSurface = TunivoColor.TextPrimary,
            muted = TunivoColor.TextMuted,
            outline = Color(0x22FFFFFF),
            danger = TunivoColor.Error,
        )
        ThemePreset.MINIMAL_LIGHT -> ResolvedPalette(
            isDark = false,
            background = Color(0xFFF4F6FA),
            surface = Color.White,
            surfaceRaised = Color(0xFFE8ECF4),
            primary = TunivoColor.Primary,
            secondary = Color(0xFF0E7A9B),
            onPrimary = Color.White,
            onBackground = TunivoColor.Background,
            onSurface = TunivoColor.Background,
            muted = TunivoColor.TextMuted,
            outline = TunivoColor.Border.copy(alpha = 0.35f),
            danger = Color(0xFFB42318),
        )
        ThemePreset.FROSTED_WHITE -> ResolvedPalette(
            isDark = false,
            background = Color(0xFFEEF2F8),
            surface = Color(0xFFFFFFFF),
            surfaceRaised = Color(0xFFE8EDF5),
            primary = TunivoColor.Primary,
            secondary = TunivoColor.Cyan,
            onPrimary = Color.White,
            onBackground = TunivoColor.Background,
            onSurface = TunivoColor.Background,
            muted = TunivoColor.TextMuted,
            outline = TunivoColor.Primary.copy(alpha = 0.2f),
            danger = Color(0xFFB42318),
        )
    }
    return base.copy(
        background = colorOr(background, base.background),
        surface = colorOr(surface, base.surface),
        primary = colorOr(primaryAccent, base.primary),
        secondary = colorOr(secondaryAccent, base.secondary),
    )
}
