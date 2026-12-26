package com.tunivo.app.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tunivo.app.ui.components.TunivoIcon
import com.tunivo.app.ui.components.TunivoTagline
import com.tunivo.app.ui.components.TunivoWordmark
import com.tunivo.app.ui.theme.TunivoColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Tunivo splash — natural, classy, clean.
 *
 * Calm midnight field, soft ambient light, vertical brand lockup.
 * Three motions: ambient settle, mark reveal, word + tagline rise.
 * Shown once per cold start via [rememberSaveable] in TunivoApp.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val ambient = remember { Animatable(0f) }
    val markAlpha = remember { Animatable(0f) }
    val markScale = remember { Animatable(0.92f) }
    val wordAlpha = remember { Animatable(0f) }
    val wordRise = remember { Animatable(14f) }
    val tagAlpha = remember { Animatable(0f) }
    val ruleAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch { ambient.animateTo(1f, tween(700, easing = EaseOutCubic)) }
        delay(280)

        launch { markAlpha.animateTo(1f, tween(640, easing = EaseOutCubic)) }
        launch { markScale.animateTo(1f, tween(780, easing = FastOutSlowInEasing)) }
        delay(420)

        launch { wordAlpha.animateTo(1f, tween(560, easing = EaseOutCubic)) }
        launch { wordRise.animateTo(0f, tween(620, easing = EaseOutCubic)) }
        delay(160)
        launch { ruleAlpha.animateTo(1f, tween(480, easing = EaseOutCubic)) }
        launch { tagAlpha.animateTo(1f, tween(520, easing = EaseOutCubic)) }

        // Hold, then hand off — total ~3.1s
        delay(1500)
        onFinished()
    }

    val breath = rememberInfiniteTransition(label = "splash-breath")
    val breathPulse by breath.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            tween(5200, easing = LinearEasing),
            RepeatMode.Reverse,
        ),
        label = "breath",
    )

    Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        SplashAtmosphere(
            progress = ambient.value,
            breath = breathPulse,
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 36.dp),
        ) {
            TunivoIcon(
                size = 88.dp,
                modifier = Modifier
                    .scale(markScale.value)
                    .alpha(markAlpha.value),
            )

            Spacer(Modifier.height(28.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .offset(y = wordRise.value.dp)
                    .alpha(wordAlpha.value),
            ) {
                TunivoWordmark(height = 38.dp)

                Spacer(Modifier.height(18.dp))

                Box(
                    Modifier
                        .width(28.dp)
                        .height(1.dp)
                        .alpha(ruleAlpha.value * 0.55f)
                        .background(TunivoColor.TextSecondary),
                )

                Spacer(Modifier.height(14.dp))

                TunivoTagline(modifier = Modifier.alpha(tagAlpha.value))
            }
        }
    }
}

/** Soft midnight field: deep wash, one ambient light, gentle floor vignette. */
@Composable
private fun SplashAtmosphere(
    progress: Float,
    breath: Float,
    modifier: Modifier = Modifier,
) {
    val p = progress.coerceIn(0f, 1f)
    Canvas(modifier) {
        val w = size.width
        val h = size.height

        // Solid midnight base — never transparent under the mark
        drawRect(TunivoColor.Background)

        val lightCenter = Offset(w * 0.5f, h * 0.32f)
        val lightRadius = minOf(w, h) * 0.72f * breath
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    TunivoColor.Primary.copy(alpha = 0.20f * p),
                    TunivoColor.Cyan.copy(alpha = 0.06f * p),
                    Color.Transparent,
                ),
                center = lightCenter,
                radius = lightRadius,
            ),
            radius = lightRadius,
            center = lightCenter,
        )

        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.58f to Color.Transparent,
                    0.78f to TunivoColor.BackgroundSecondary.copy(alpha = 0.50f * p),
                    1.0f to Color.Black.copy(alpha = 0.40f * p),
                ),
            ),
        )
    }
}
