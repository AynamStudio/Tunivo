package com.tunivo.app.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunivo.app.R
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.components.GlassSurface
import com.tunivo.app.ui.components.ScreenTopBar
import com.tunivo.app.ui.theme.AppearanceSettings
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.ThemePreset
import com.tunivo.app.ui.theme.TunivoColor
import com.tunivo.app.ui.theme.TunivoDimens
import com.tunivo.app.ui.theme.TunivoFontFamily
import com.tunivo.app.ui.theme.TunivoShapes
import com.tunivo.app.ui.theme.resolve
import kotlinx.coroutines.launch

private val themeTabs = listOf("Themes", "Customize", "Effects")

@Composable
fun ThemesScreen(onBack: () -> Unit, contentPadding: PaddingValues = PaddingValues()) {
    val store = LocalContainer.current.appearance
    val settings by store.settings.collectAsState(initial = AppearanceSettings())
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ScreenTopBar("Themes", onBack)
            Text(
                "Choose a look that fits the music. Changes apply instantly.",
                Modifier.padding(horizontal = TunivoDimens.pagePadding),
                color = LocalExtras.current.secondaryText,
                fontFamily = TunivoFontFamily,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(12.dp))
            PillTabs(themeTabs, tab) { tab = it }
            when (tab) {
                0 -> ThemesGrid(
                    settings = settings,
                    contentPadding = contentPadding,
                    onSelect = { preset -> scope.launch { store.setPreset(preset) } },
                )
                1 -> CustomizePane(settings, contentPadding) { update -> scope.launch { store.update(update) } }
                else -> EffectsPane(
                    settings,
                    contentPadding,
                    onUpdate = { update -> scope.launch { store.update(update) } },
                    onReset = { scope.launch { store.reset() } },
                )
            }
        }
    }
}

@Composable
private fun PillTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    GlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = TunivoDimens.pagePadding, vertical = 8.dp),
        shape = TunivoShapes.pill,
        contentPadding = 4.dp,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                Box(
                    Modifier
                        .weight(1f)
                        .clip(TunivoShapes.pill)
                        .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable { onSelect(i) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (on) MaterialTheme.colorScheme.onPrimary else LocalExtras.current.secondaryText,
                        fontFamily = TunivoFontFamily,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemesGrid(
    settings: AppearanceSettings,
    contentPadding: PaddingValues,
    onSelect: (ThemePreset) -> Unit,
) {
    val presets = ThemePreset.entries
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = TunivoDimens.pagePadding,
            end = TunivoDimens.pagePadding,
            top = 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 88.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(presets, key = { it.name }) { preset ->
            ThemePreviewCard(preset = preset, selected = settings.preset == preset, onClick = { onSelect(preset) })
        }
    }
}

@Composable
private fun ThemePreviewCard(preset: ThemePreset, selected: Boolean, onClick: () -> Unit) {
    val preview = AppearanceSettings(preset = if (preset == ThemePreset.CUSTOM) ThemePreset.MIDNIGHT_GLASS else preset).resolve()
    val extras = LocalExtras.current
    val borderColor = when {
        selected -> MaterialTheme.colorScheme.primary
        else -> extras.outline.copy(alpha = 0.45f)
    }

    GlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = TunivoShapes.featureCard,
        border = borderColor,
        contentPadding = 10.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.45f)
                    .clip(TunivoShapes.artwork),
            ) {
                Image(
                    painter = painterResource(preset.previewRes()),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Style badge — always dark chip so it stays readable on light previews too
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(TunivoShapes.pill)
                        .background(Color.Black.copy(alpha = 0.62f))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), TunivoShapes.pill)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        "Solid",
                        color = Color.White,
                        fontFamily = TunivoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(preview.primary),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 18.dp, bottom = 8.dp)
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(preview.secondary),
                )
                if (selected) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                preset.label,
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = TunivoFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            )
            Text(
                preset.description,
                color = LocalExtras.current.secondaryText,
                fontFamily = TunivoFontFamily,
                fontSize = 11.sp,
                maxLines = 2,
            )
        }
    }
}

private fun ThemePreset.previewRes(): Int = when (this) {
    ThemePreset.MIDNIGHT_GLASS -> R.drawable.theme_preview_midnight_glass
    ThemePreset.AURORA_BLUE -> R.drawable.theme_preview_aurora_blue
    ThemePreset.PURE_AMOLED -> R.drawable.theme_preview_pure_amoled
    ThemePreset.MINIMAL_LIGHT -> R.drawable.theme_preview_minimal_light
    ThemePreset.FROSTED_WHITE -> R.drawable.theme_preview_frosted_white
    ThemePreset.CUSTOM -> R.drawable.theme_preview_custom
}

@Composable
private fun CustomizePane(
    settings: AppearanceSettings,
    contentPadding: PaddingValues,
    onUpdate: ((AppearanceSettings) -> AppearanceSettings) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TunivoDimens.pagePadding)
            .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        GlassSurface(shape = TunivoShapes.featureCard, contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Accent and surfaces",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = TunivoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                )
                Text(
                    "Solid panels use the active palette — no frost or blur overlays.",
                    color = LocalExtras.current.secondaryText,
                    fontFamily = TunivoFontFamily,
                    fontSize = 12.sp,
                )
                SliderRow("Corner radius", (settings.cornerRadiusDp - 8f) / 24f) { v ->
                    onUpdate { it.copy(preset = ThemePreset.CUSTOM, cornerRadiusDp = 8f + v * 24f) }
                }
                SliderRow("Font scale", ((settings.fontScale - 0.85f) / 0.4f).coerceIn(0f, 1f)) { v ->
                    onUpdate { it.copy(preset = ThemePreset.CUSTOM, fontScale = 0.85f + v * 0.4f) }
                }
            }
        }
    }
}

@Composable
private fun EffectsPane(
    settings: AppearanceSettings,
    contentPadding: PaddingValues,
    onUpdate: ((AppearanceSettings) -> AppearanceSettings) -> Unit,
    onReset: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TunivoDimens.pagePadding)
            .padding(bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        GlassSurface(shape = TunivoShapes.featureCard, contentPadding = 16.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SliderRow("Artwork blur", settings.artworkBlur) { v ->
                    onUpdate { it.copy(preset = ThemePreset.CUSTOM, artworkBlur = v) }
                }
                SliderRow("Animation", settings.animationIntensity.coerceIn(0f, 1.5f) / 1.5f) { v ->
                    onUpdate { it.copy(preset = ThemePreset.CUSTOM, animationIntensity = v * 1.5f) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Performance mode",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontFamily = TunivoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                        )
                        Text(
                            "Reduces motion and disables artwork blur.",
                            color = LocalExtras.current.secondaryText,
                            fontFamily = TunivoFontFamily,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = settings.performanceMode,
                        onCheckedChange = { on -> onUpdate { it.copy(performanceMode = on) } },
                    )
                }
                TextButton(onClick = onReset) { Text("Reset to Midnight Navy") }
            }
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = TunivoFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
        )
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onChange,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = LocalExtras.current.outline,
            ),
        )
    }
}
