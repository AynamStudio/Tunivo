package com.tunivo.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.LocalIsDark
import com.tunivo.app.ui.theme.TunivoShapes

/**
 * Solid raised surface used across Tunivo panels.
 * Glassmorphism (blur / translucent wash / luminous edge) is intentionally disabled —
 * every theme renders opaque blocks that match the active palette.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = TunivoShapes.glass,
    fill: Color? = null,
    border: Color? = null,
    contentPadding: Dp = 0.dp,
    @Suppress("UNUSED_PARAMETER") forceGlass: Boolean? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val extras = LocalExtras.current
    val dark = LocalIsDark.current
    val resolvedFill = fill ?: MaterialTheme.colorScheme.surface
    val resolvedBorder = border ?: extras.outline.copy(alpha = if (dark) 0.22f else 0.14f)

    Box(
        modifier
            .clip(shape)
            .background(resolvedFill)
            .border(1.dp, resolvedBorder, shape),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

@Composable
fun GradientCard(
    brush: Brush,
    modifier: Modifier = Modifier,
    shape: Shape = TunivoShapes.featureCard,
    contentPadding: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .clip(shape)
            .background(brush)
            .padding(contentPadding),
        content = content,
    )
}
