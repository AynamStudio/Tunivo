package com.tunivo.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunivo.app.core.ThemeMode

@Immutable
data class TunivoExtras(
    val secondaryText: Color,
    val outline: Color,
    val raised: Color,
    val glass: Color = TunivoColor.Elevated,
    val cornerRadius: Dp = 20.dp,
    val glassAlpha: Float = 0.25f,
    val motionScale: Float = 1f,
    val blurEnabled: Boolean = false,
    /** Always false — Tunivo surfaces are solid blocks, not glass. */
    val useGlass: Boolean = false,
)

val LocalIsDark = staticCompositionLocalOf { true }
val LocalExtras = staticCompositionLocalOf {
    TunivoExtras(TunivoColor.TextSecondary, TunivoColor.Border, TunivoColor.Card)
}
val LocalAppearance = staticCompositionLocalOf { AppearanceSettings() }

@Composable
fun TunivoTheme(appearance: AppearanceSettings, content: @Composable () -> Unit) {
    val palette = appearance.resolve()
    val scheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = TunivoColor.White,
            primaryContainer = palette.surfaceRaised,
            onPrimaryContainer = palette.secondary,
            secondary = palette.secondary,
            onSecondary = TunivoColor.Background,
            tertiary = palette.secondary,
            background = palette.background,
            onBackground = palette.onBackground,
            surface = palette.surface,
            onSurface = palette.onSurface,
            surfaceVariant = palette.surfaceRaised,
            onSurfaceVariant = palette.muted,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.surfaceRaised,
            surfaceContainerHighest = palette.surfaceRaised,
            outlineVariant = palette.outline,
            error = palette.danger,
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = TunivoColor.White,
            primaryContainer = palette.surfaceRaised,
            onPrimaryContainer = palette.primary,
            secondary = palette.secondary,
            tertiary = palette.secondary,
            background = palette.background,
            onBackground = palette.onBackground,
            surface = palette.surface,
            onSurface = palette.onSurface,
            surfaceVariant = palette.surfaceRaised,
            onSurfaceVariant = palette.muted,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.surfaceRaised,
            surfaceContainerHighest = palette.surfaceRaised,
            outlineVariant = palette.outline,
            error = palette.danger,
        )
    }
    val extras = TunivoExtras(
        secondaryText = palette.muted,
        outline = palette.outline,
        raised = palette.surfaceRaised,
        glass = palette.surface,
        cornerRadius = appearance.cornerRadiusDp.dp,
        glassAlpha = 1f,
        motionScale = appearance.motionScale(),
        blurEnabled = false,
        useGlass = false,
    )
    CompositionLocalProvider(
        LocalExtras provides extras,
        LocalIsDark provides palette.isDark,
        LocalAppearance provides appearance,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = tunivoTypography(appearance.fontScale),
            shapes = TunivoShapes.material,
            content = content,
        )
    }
}

@Composable
fun TunivoTheme(mode: ThemeMode, pureBlack: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val appearance = when {
        pureBlack -> AppearanceSettings(preset = ThemePreset.PURE_AMOLED)
        !dark -> AppearanceSettings(preset = ThemePreset.MINIMAL_LIGHT)
        else -> AppearanceSettings(preset = ThemePreset.MIDNIGHT_GLASS)
    }
    TunivoTheme(appearance, content)
}
