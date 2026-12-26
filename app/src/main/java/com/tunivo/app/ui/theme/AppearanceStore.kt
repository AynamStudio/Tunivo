package com.tunivo.app.ui.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.appearanceDataStore: DataStore<Preferences> by preferencesDataStore(name = "tunivo_appearance")

/** Persists theme presets and customization knobs in DataStore. */
class AppearanceStore(private val context: Context) {
    private val _snapshot = MutableStateFlow(AppearanceSettings())
    /** Latest settings for synchronous readers (lyrics online gate, etc.). */
    val snapshot: StateFlow<AppearanceSettings> = _snapshot.asStateFlow()

    val settings: Flow<AppearanceSettings> = context.appearanceDataStore.data.map { prefs ->
        AppearanceSettings(
            preset = prefs[K_PRESET]?.let { runCatching { ThemePreset.valueOf(it) }.getOrNull() } ?: ThemePreset.MIDNIGHT_GLASS,
            primaryAccent = prefs[K_PRIMARY],
            secondaryAccent = prefs[K_SECONDARY],
            background = prefs[K_BG],
            surface = prefs[K_SURFACE],
            glassIntensity = prefs[K_GLASS] ?: 0.55f,
            cornerRadiusDp = prefs[K_RADIUS] ?: 20f,
            artworkBlur = prefs[K_BLUR] ?: 0.55f,
            backgroundGradients = prefs[K_GRADIENTS] ?: true,
            animationIntensity = prefs[K_MOTION] ?: 1f,
            performanceMode = prefs[K_PERF] ?: false,
            fontScale = prefs[K_FONT] ?: 1f,
            lyricsFontScale = prefs[K_LYRICS_FONT] ?: 1f,
            miniPlayerStyle = prefs[K_MINI]?.let { runCatching { MiniPlayerStyle.valueOf(it) }.getOrNull() } ?: MiniPlayerStyle.SOLID,
            artworkShape = prefs[K_ART]?.let { runCatching { ArtworkShape.valueOf(it) }.getOrNull() } ?: ArtworkShape.ROUNDED,
            playerControlStyle = prefs[K_CONTROLS]?.let { runCatching { PlayerControlStyle.valueOf(it) }.getOrNull() }
                ?: PlayerControlStyle.FILLED,
            onlineLyricsEnabled = prefs[K_ONLINE_LYRICS] ?: true,
            lyricsAutoScroll = prefs[K_LYRICS_SCROLL] ?: true,
        )
    }

    fun start(scope: CoroutineScope) {
        scope.launch {
            settings.collect { _snapshot.value = it }
        }
    }

    suspend fun update(transform: (AppearanceSettings) -> AppearanceSettings) {
        context.appearanceDataStore.edit { prefs ->
            val current = AppearanceSettings(
                preset = prefs[K_PRESET]?.let { runCatching { ThemePreset.valueOf(it) }.getOrNull() } ?: ThemePreset.MIDNIGHT_GLASS,
                primaryAccent = prefs[K_PRIMARY],
                secondaryAccent = prefs[K_SECONDARY],
                background = prefs[K_BG],
                surface = prefs[K_SURFACE],
                glassIntensity = prefs[K_GLASS] ?: 0.55f,
                cornerRadiusDp = prefs[K_RADIUS] ?: 20f,
                artworkBlur = prefs[K_BLUR] ?: 0.55f,
                backgroundGradients = prefs[K_GRADIENTS] ?: true,
                animationIntensity = prefs[K_MOTION] ?: 1f,
                performanceMode = prefs[K_PERF] ?: false,
                fontScale = prefs[K_FONT] ?: 1f,
                lyricsFontScale = prefs[K_LYRICS_FONT] ?: 1f,
                miniPlayerStyle = prefs[K_MINI]?.let { runCatching { MiniPlayerStyle.valueOf(it) }.getOrNull() } ?: MiniPlayerStyle.SOLID,
                artworkShape = prefs[K_ART]?.let { runCatching { ArtworkShape.valueOf(it) }.getOrNull() } ?: ArtworkShape.ROUNDED,
                playerControlStyle = prefs[K_CONTROLS]?.let { runCatching { PlayerControlStyle.valueOf(it) }.getOrNull() }
                    ?: PlayerControlStyle.FILLED,
                onlineLyricsEnabled = prefs[K_ONLINE_LYRICS] ?: true,
                lyricsAutoScroll = prefs[K_LYRICS_SCROLL] ?: true,
            )
            val next = transform(current)
            prefs[K_PRESET] = next.preset.name
            writeLong(prefs, K_PRIMARY, next.primaryAccent)
            writeLong(prefs, K_SECONDARY, next.secondaryAccent)
            writeLong(prefs, K_BG, next.background)
            writeLong(prefs, K_SURFACE, next.surface)
            prefs[K_GLASS] = next.glassIntensity
            prefs[K_RADIUS] = next.cornerRadiusDp
            prefs[K_BLUR] = next.artworkBlur
            prefs[K_GRADIENTS] = next.backgroundGradients
            prefs[K_MOTION] = next.animationIntensity
            prefs[K_PERF] = next.performanceMode
            prefs[K_FONT] = next.fontScale
            prefs[K_LYRICS_FONT] = next.lyricsFontScale
            prefs[K_MINI] = next.miniPlayerStyle.name
            prefs[K_ART] = next.artworkShape.name
            prefs[K_CONTROLS] = next.playerControlStyle.name
            prefs[K_ONLINE_LYRICS] = next.onlineLyricsEnabled
            prefs[K_LYRICS_SCROLL] = next.lyricsAutoScroll
            _snapshot.value = next
        }
    }

    suspend fun setPreset(preset: ThemePreset) = update {
        AppearanceSettings(preset = preset).copy(
            onlineLyricsEnabled = it.onlineLyricsEnabled,
            lyricsAutoScroll = it.lyricsAutoScroll,
            performanceMode = it.performanceMode,
        )
    }

    suspend fun reset() = update { AppearanceSettings() }

    private fun writeLong(prefs: androidx.datastore.preferences.core.MutablePreferences, key: Preferences.Key<Long>, value: Long?) {
        if (value == null) prefs.remove(key) else prefs[key] = value
    }

    private companion object {
        val K_PRESET = stringPreferencesKey("preset")
        val K_PRIMARY = longPreferencesKey("primary")
        val K_SECONDARY = longPreferencesKey("secondary")
        val K_BG = longPreferencesKey("background")
        val K_SURFACE = longPreferencesKey("surface")
        val K_GLASS = floatPreferencesKey("glass")
        val K_RADIUS = floatPreferencesKey("radius")
        val K_BLUR = floatPreferencesKey("blur")
        val K_GRADIENTS = booleanPreferencesKey("gradients")
        val K_MOTION = floatPreferencesKey("motion")
        val K_PERF = booleanPreferencesKey("perf")
        val K_FONT = floatPreferencesKey("font")
        val K_LYRICS_FONT = floatPreferencesKey("lyrics_font")
        val K_MINI = stringPreferencesKey("mini")
        val K_ART = stringPreferencesKey("art")
        val K_CONTROLS = stringPreferencesKey("controls")
        val K_ONLINE_LYRICS = booleanPreferencesKey("online_lyrics")
        val K_LYRICS_SCROLL = booleanPreferencesKey("lyrics_scroll")
    }
}
