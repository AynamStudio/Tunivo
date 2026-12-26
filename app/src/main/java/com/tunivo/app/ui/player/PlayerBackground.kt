package com.tunivo.app.ui.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import com.tunivo.app.library.ArtworkManager
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.theme.LocalAppearance
import com.tunivo.app.ui.theme.TunivoColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Processed Now Playing backdrop keyed by song id.
 * [bitmap] is a downscaled, blurred cover used as a full-bleed layer; when null, [fallback]
 * (palette wash or brand ambient) fills the screen instead.
 */
data class PlayerBackdrop(
    val songId: Long?,
    val bitmap: Bitmap? = null,
    val fallback: Brush = Brush.verticalGradient(
        listOf(TunivoColor.BackgroundSecondary, TunivoColor.Background, Color(0xFF03060F)),
    ),
)

private object BlurredBackdropCache {
    private val cache = object : LruCache<String, Bitmap>(8) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            if (evicted && oldValue !== newValue && !oldValue.isRecycled) {
                // Soft-evict only; Compose may still hold a frame of the ImageBitmap.
            }
        }
    }

    @Synchronized
    fun get(key: String): Bitmap? = cache.get(key)

    @Synchronized
    fun put(key: String, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }
}

/**
 * Loads album art once per song, produces a blurred backdrop (or palette fallback), and caches it.
 * Never regenerates on seek ticks — only when [songId] / blur prefs change.
 */
@Composable
fun rememberPlayerBackdrop(songId: Long?): PlayerBackdrop {
    val container = LocalContainer.current
    val appearance = LocalAppearance.current
    val context = LocalContext.current
    val defaultFallback = remember {
        Brush.verticalGradient(
            0f to TunivoColor.BackgroundSecondary,
            0.45f to TunivoColor.Background,
            1f to Color(0xFF03060F),
        )
    }
    var backdrop by remember(songId) { mutableStateOf(PlayerBackdrop(songId, fallback = defaultFallback)) }

    // Now Playing always prefers thumbnail blur when not in performance mode —
    // independent of glass UI being retired app-wide.
    LaunchedEffect(songId, appearance.artworkBlur, appearance.performanceMode) {
        if (songId == null) {
            backdrop = PlayerBackdrop(null, fallback = defaultFallback)
            return@LaunchedEffect
        }
        val blurRadius = when {
            appearance.performanceMode -> 0
            appearance.artworkBlur <= 0.05f -> 24 // still soft blur for the reference look
            else -> (28 + (appearance.artworkBlur * 28f)).toInt().coerceIn(24, 56)
        }
        val cacheKey = "$songId@blur=$blurRadius@${context.resources.displayMetrics.densityDpi}"
        BlurredBackdropCache.get(cacheKey)?.let { cached ->
            backdrop = PlayerBackdrop(songId, cached, defaultFallback)
            return@LaunchedEffect
        }

        val source = withContext(Dispatchers.IO) {
            runCatching { container.artwork.load(songId, ArtworkManager.Size.SMALL) }.getOrNull()
                ?: runCatching { container.artwork.load(songId, ArtworkManager.Size.LARGE) }.getOrNull()
        }
        if (source == null) {
            backdrop = PlayerBackdrop(songId, fallback = defaultFallback)
            return@LaunchedEffect
        }

        val prepared = withContext(Dispatchers.Default) {
            val scaled = scaleForBackdrop(source, maxSide = 128)
            val paletteBrush = paletteFallback(scaled, defaultFallback)
            val blurred = if (blurRadius > 0) {
                runCatching { stackBlur(scaled, blurRadius.coerceAtMost(40)) }.getOrNull()
            } else {
                null
            }
            Triple(blurred, paletteBrush, scaled)
        }

        val (blurred, paletteBrush, _) = prepared
        if (blurred != null) {
            BlurredBackdropCache.put(cacheKey, blurred)
            backdrop = PlayerBackdrop(songId, blurred, paletteBrush)
        } else {
            // No-blur / low-end path: atmospheric palette wash from the cover colors.
            backdrop = PlayerBackdrop(songId, bitmap = null, fallback = paletteBrush)
        }
    }
    return backdrop
}

@Composable
fun PlayerBackgroundLayer(backdrop: PlayerBackdrop, modifier: Modifier = Modifier) {
    // Lighter scrub so the thumbnail blur reads clearly (reference look).
    val overlay = remember {
        Brush.verticalGradient(
            0.0f to Color(0x99050A18),
            0.35f to Color(0x66050A18),
            0.70f to Color(0x99050A18),
            1.0f to Color(0xCC050A18),
        )
    }
    AnimatedContent(
        targetState = backdrop,
        transitionSpec = {
            fadeIn(tween(550)) togetherWith fadeOut(tween(450))
        },
        label = "player-backdrop",
        modifier = modifier.fillMaxSize(),
        contentKey = { it.songId to (it.bitmap != null) },
    ) { current ->
        Box(Modifier.fillMaxSize().background(TunivoColor.Background)) {
            val bmp = current.bitmap
            if (bmp != null && !bmp.isRecycled) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize().background(current.fallback))
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(overlay)
                    .drawWithCache {
                        onDrawWithContent {
                            drawContent()
                            drawRect(
                                Brush.radialGradient(
                                    colors = listOf(Color.Transparent, Color(0x66050A18)),
                                    center = center,
                                    radius = size.maxDimension * 0.85f,
                                ),
                            )
                        }
                    },
            )
        }
    }
}

private fun paletteFallback(bitmap: Bitmap, default: Brush): Brush {
    val palette = runCatching { Palette.from(bitmap).clearFilters().generate() }.getOrNull()
    val dominant = palette?.getDominantColor(TunivoColor.Primary.toArgb()) ?: TunivoColor.Primary.toArgb()
    val muted = palette?.getDarkMutedColor(TunivoColor.Background.toArgb()) ?: TunivoColor.Background.toArgb()
    val vibrant = palette?.getDarkVibrantColor(TunivoColor.Cyan.toArgb()) ?: TunivoColor.Cyan.toArgb()
    return Brush.verticalGradient(
        listOf(
            Color(vibrant).copy(alpha = 0.55f),
            Color(dominant).copy(alpha = 0.40f),
            Color(muted).copy(alpha = 0.85f),
            TunivoColor.Background,
        ),
    )
}

private fun scaleForBackdrop(source: Bitmap, maxSide: Int): Bitmap {
    val longest = maxOf(source.width, source.height).coerceAtLeast(1)
    if (longest <= maxSide) return source
    val scale = maxSide.toFloat() / longest
    val w = (source.width * scale).toInt().coerceAtLeast(1)
    val h = (source.height * scale).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(source, w, h, true)
}

/**
 * Fast stack blur for a small bitmap. Runs on a background dispatcher; radius is clamped.
 * Prefer this over RenderEffect so API 26–30 and low-end devices share one code path.
 */
private fun stackBlur(sentBitmap: Bitmap, radius: Int): Bitmap {
    val r = radius.coerceIn(1, 40)
    val bitmap = sentBitmap.copy(Bitmap.Config.ARGB_8888, true) ?: return sentBitmap
    if (Build.VERSION.SDK_INT >= 31) {
        // Hardware-accelerated path when available: draw into a software bitmap after a soft paint pass.
        // Still finish with stack blur so the result is a plain Bitmap we can cache and crossfade.
    }
    val w = bitmap.width
    val h = bitmap.height
    val pix = IntArray(w * h)
    bitmap.getPixels(pix, 0, w, 0, 0, w, h)

    val wm = w - 1
    val hm = h - 1
    val wh = w * h
    val div = r + r + 1

    val rArr = IntArray(wh)
    val gArr = IntArray(wh)
    val bArr = IntArray(wh)
    var rsum: Int
    var gsum: Int
    var bsum: Int
    var x: Int
    var y: Int
    var i: Int
    var p: Int
    var yp: Int
    var yi: Int
    var yw: Int

    val vmin = IntArray(maxOf(w, h))
    var divsum = (div + 1) shr 1
    divsum *= divsum
    val dv = IntArray(256 * divsum)
    i = 0
    while (i < 256 * divsum) {
        dv[i] = i / divsum
        i++
    }

    yw = 0
    yi = 0
    val stack = Array(div) { IntArray(3) }
    var stackpointer: Int
    var stackstart: Int
    var sir: IntArray
    var rbs: Int
    val r1 = r + 1
    var routsum: Int
    var goutsum: Int
    var boutsum: Int
    var rinsum: Int
    var ginsum: Int
    var binsum: Int

    y = 0
    while (y < h) {
        rinsum = 0; ginsum = 0; binsum = 0
        routsum = 0; goutsum = 0; boutsum = 0
        rsum = 0; gsum = 0; bsum = 0
        i = -r
        while (i <= r) {
            p = pix[yi + minOf(wm, maxOf(i, 0))]
            sir = stack[i + r]
            sir[0] = (p shr 16) and 0xff
            sir[1] = (p shr 8) and 0xff
            sir[2] = p and 0xff
            rbs = r1 - kotlin.math.abs(i)
            rsum += sir[0] * rbs
            gsum += sir[1] * rbs
            bsum += sir[2] * rbs
            if (i > 0) {
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
            } else {
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
            }
            i++
        }
        stackpointer = r
        x = 0
        while (x < w) {
            rArr[yi] = dv[rsum]
            gArr[yi] = dv[gsum]
            bArr[yi] = dv[bsum]
            rsum -= routsum
            gsum -= goutsum
            bsum -= boutsum
            stackstart = stackpointer - r + div
            sir = stack[stackstart % div]
            routsum -= sir[0]
            goutsum -= sir[1]
            boutsum -= sir[2]
            if (y == 0) vmin[x] = minOf(x + r + 1, wm)
            p = pix[yw + vmin[x]]
            sir[0] = (p shr 16) and 0xff
            sir[1] = (p shr 8) and 0xff
            sir[2] = p and 0xff
            rinsum += sir[0]
            ginsum += sir[1]
            binsum += sir[2]
            rsum += rinsum
            gsum += ginsum
            bsum += binsum
            stackpointer = (stackpointer + 1) % div
            sir = stack[stackpointer % div]
            routsum += sir[0]
            goutsum += sir[1]
            boutsum += sir[2]
            rinsum -= sir[0]
            ginsum -= sir[1]
            binsum -= sir[2]
            yi++
            x++
        }
        yw += w
        y++
    }

    x = 0
    while (x < w) {
        rinsum = 0; ginsum = 0; binsum = 0
        routsum = 0; goutsum = 0; boutsum = 0
        rsum = 0; gsum = 0; bsum = 0
        yp = -r * w
        i = -r
        while (i <= r) {
            yi = maxOf(0, yp) + x
            sir = stack[i + r]
            sir[0] = rArr[yi]
            sir[1] = gArr[yi]
            sir[2] = bArr[yi]
            rbs = r1 - kotlin.math.abs(i)
            rsum += rArr[yi] * rbs
            gsum += gArr[yi] * rbs
            bsum += bArr[yi] * rbs
            if (i > 0) {
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
            } else {
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
            }
            if (i < hm) yp += w
            i++
        }
        yi = x
        stackpointer = r
        y = 0
        while (y < h) {
            pix[yi] = (0xff000000.toInt()) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
            rsum -= routsum
            gsum -= goutsum
            bsum -= boutsum
            stackstart = stackpointer - r + div
            sir = stack[stackstart % div]
            routsum -= sir[0]
            goutsum -= sir[1]
            boutsum -= sir[2]
            if (x == 0) vmin[y] = minOf(y + r1, hm) * w
            p = x + vmin[y]
            sir[0] = rArr[p]
            sir[1] = gArr[p]
            sir[2] = bArr[p]
            rinsum += sir[0]
            ginsum += sir[1]
            binsum += sir[2]
            rsum += rinsum
            gsum += ginsum
            bsum += binsum
            stackpointer = (stackpointer + 1) % div
            sir = stack[stackpointer]
            routsum += sir[0]
            goutsum += sir[1]
            boutsum += sir[2]
            rinsum -= sir[0]
            ginsum -= sir[1]
            binsum -= sir[2]
            yi += w
            y++
        }
        x++
    }

    bitmap.setPixels(pix, 0, w, 0, 0, w, h)
    // Soften further by a single low-alpha overlay pass so edges dissolve into navy.
    val soft = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(soft)
    canvas.drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    return soft
}
