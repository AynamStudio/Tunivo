package com.tunivo.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunivo.app.ui.theme.LocalExtras
import com.tunivo.app.ui.theme.TunivoShapes

/**
 * Solid panel. Kept as [GlassPanel] for call-site compatibility; no frost/blur.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    radius: Dp? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = if (radius != null) RoundedCornerShape(radius) else TunivoShapes.glass
    GlassSurface(
        modifier = modifier,
        shape = shape,
        contentPadding = contentPadding,
        content = content,
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onTint: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
    content: @Composable BoxScope.() -> Unit,
) {
    val extras = LocalExtras.current
    GlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(extras.cornerRadius),
        contentPadding = 16.dp,
    ) {
        Box(Modifier.matchParentSize().background(onTint))
        content()
    }
}
