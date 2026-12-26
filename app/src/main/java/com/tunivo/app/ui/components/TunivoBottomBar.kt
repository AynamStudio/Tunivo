package com.tunivo.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunivo.app.ui.Tab
import com.tunivo.app.ui.theme.LocalIsDark
import com.tunivo.app.ui.theme.TunivoColor
import com.tunivo.app.ui.theme.TunivoDimens
import com.tunivo.app.ui.theme.TunivoFontFamily

private val NavInactive = TunivoColor.TextSecondary // #AAB7CC
private val NavActiveIcon = TunivoColor.Primary // #168BFF
private val NavActiveLabel = TunivoColor.White

/**
 * Minimal full-bleed bottom navigation matching the Tunivo reference:
 * no outer border, no glass card, no oversized selected pill —
 * icon + label color with a tiny indicator dot under the selected tab.
 */
@Composable
fun TunivoBottomBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalIsDark.current
    val barColor = if (dark) MaterialTheme.colorScheme.background else Color(0xFFF4F6FA)

    Column(
        modifier
            .fillMaxWidth()
            .background(barColor)
            .navigationBarsPadding(),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.08f)),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .height(TunivoDimens.bottomBarHeight)
                .selectableGroup()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { tab ->
                NavItem(
                    tab = tab,
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                )
            }
        }
    }
}

@Composable
private fun RowScope.NavItem(tab: Tab, selected: Boolean, onClick: () -> Unit) {
    val iconColor by animateColorAsState(
        targetValue = if (selected) NavActiveIcon else NavInactive,
        animationSpec = tween(180),
        label = "nav-icon",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) NavActiveLabel else NavInactive,
        animationSpec = tween(180),
        label = "nav-label",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.05f else 1f,
        animationSpec = tween(160),
        label = "nav-scale",
    )
    val indicatorAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(180),
        label = "nav-dot",
    )

    Column(
        Modifier
            .weight(1f)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(
            imageVector = tab.icon(),
            contentDescription = tab.label,
            tint = iconColor,
            modifier = Modifier
                .size(24.dp)
                .scale(scale),
        )
        Text(
            tab.label,
            color = labelColor,
            fontFamily = TunivoFontFamily,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier
                .padding(top = 1.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(NavActiveIcon.copy(alpha = indicatorAlpha)),
        )
    }
}

private fun Tab.icon(): ImageVector = when (this) {
    Tab.Home -> Icons.Rounded.Home
    Tab.Library -> Icons.Rounded.LibraryMusic
    Tab.Search -> Icons.Rounded.Search
    Tab.Room -> Icons.Rounded.Groups
    Tab.Settings -> Icons.Rounded.Settings
}
