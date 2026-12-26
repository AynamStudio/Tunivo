package com.tunivo.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunivo.app.R
import com.tunivo.app.ui.theme.LocalIsDark
import com.tunivo.app.ui.theme.TunivoColor
import com.tunivo.app.ui.theme.TunivoFontFamily

/** Official blue-gradient music-note mark. Never stretched — height drives size. */
@Composable
fun TunivoIcon(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    contentDescription: String? = "Tunivo",
) {
    Image(
        painter = painterResource(R.drawable.tunivo_icon),
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size).semantics { this.contentDescription = contentDescription ?: "" },
    )
}

/** Official Tunivo wordmark. Uses a dark ink variant on light themes so white never vanishes. */
@Composable
fun TunivoWordmark(
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
    contentDescription: String? = "Tunivo",
) {
    val dark = LocalIsDark.current
    Image(
        painter = painterResource(if (dark) R.drawable.tunivo_wordmark else R.drawable.tunivo_wordmark_dark),
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = modifier.height(height),
    )
}

/**
 * Compact header lockup: icon + wordmark in a row.
 * Prefer [TunivoWordmark] alone when space is tight; use this for brand-focused headers.
 */
@Composable
fun TunivoBrandLockup(
    modifier: Modifier = Modifier,
    iconSize: Dp = 28.dp,
    wordmarkHeight: Dp = 24.dp,
    showTagline: Boolean = false,
    horizontal: Boolean = true,
) {
    if (horizontal) {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TunivoIcon(size = iconSize)
            Column {
                TunivoWordmark(height = wordmarkHeight)
                if (showTagline) {
                    Spacer(Modifier.height(2.dp))
                    TunivoTagline()
                }
            }
        }
    } else {
        Column(
            modifier = modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TunivoIcon(size = iconSize)
            TunivoWordmark(height = wordmarkHeight)
            if (showTagline) TunivoTagline()
        }
    }
}

@Composable
fun TunivoTagline(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TaglinePart("MUSIC")
        TaglineDot()
        TaglinePart("CONNECT")
        TaglineDot()
        TaglinePart("TOGETHER")
    }
}

@Composable
private fun TaglinePart(text: String) {
    Text(
        text,
        color = TunivoColor.TextSecondary,
        fontFamily = TunivoFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 1.6.sp,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun TaglineDot() {
    Text(
        "•",
        color = TunivoColor.Cyan,
        fontFamily = TunivoFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
    )
}

/** @deprecated Prefer [TunivoWordmark] or [TunivoBrandLockup]. Kept for call-site compatibility. */
@Composable
fun TunivoLogo(modifier: Modifier = Modifier, height: Dp = 40.dp) {
    TunivoWordmark(modifier = modifier, height = height)
}

/** @deprecated Prefer [TunivoIcon]. */
@Composable
fun TunivoMark(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    TunivoIcon(modifier = modifier, size = size)
}
