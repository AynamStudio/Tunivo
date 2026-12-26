package com.tunivo.app.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import com.tunivo.app.R

/**
 * Bundled offline fallback covers for local songs that have no embedded / MediaStore art.
 * Visual assets only — never invent tracks, albums or playlists.
 * Assignment is a stable hash of albumId (preferred) or songId so the same track
 * always maps to the same cover across restarts and rescans.
 */
enum class ArtworkPreset(
    val label: String,
    @param:DrawableRes val drawableRes: Int,
) {
    OCEAN_BLUE("Ocean Blue", R.drawable.artwork_ocean_blue),
    DESERT_SUNSET("Desert Sunset", R.drawable.artwork_desert_sunset),
    CITY_DREAMS("City Dreams", R.drawable.artwork_city_dreams),
    MIDNIGHT_MOUNTAINS("Midnight Mountains", R.drawable.artwork_midnight_mountains),
    ;

    companion object {
        /** Deterministic index in [0, size) from a stable MediaStore id. */
        fun forKey(stableId: Long): ArtworkPreset {
            val n = entries.size
            val idx = (((stableId % n) + n) % n).toInt()
            return entries[idx]
        }
    }
}

object ArtworkPresetBitmaps {
    private val cache = HashMap<Int, Bitmap>()

    @Synchronized
    fun load(context: Context, preset: ArtworkPreset, maxSide: Int): Bitmap =
        loadDrawable(context, preset.drawableRes, maxSide)

    @Synchronized
    fun loadDrawable(context: Context, @DrawableRes drawableRes: Int, maxSide: Int): Bitmap {
        val key = drawableRes * 31 + maxSide
        cache[key]?.let { return it }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, drawableRes, opts)
        val longest = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
        val sample = ArtworkManager.sampleSize(longest, maxSide)
        val decoded = BitmapFactory.decodeResource(
            context.resources,
            drawableRes,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: error("Missing artwork drawable $drawableRes")
        val scaled = if (maxOf(decoded.width, decoded.height) > maxSide) {
            val s = maxSide.toFloat() / maxOf(decoded.width, decoded.height)
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * s).toInt().coerceAtLeast(1),
                (decoded.height * s).toInt().coerceAtLeast(1),
                true,
            ).also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }
        cache[key] = scaled
        return scaled
    }

    @Synchronized
    fun clear() = cache.clear()
}
