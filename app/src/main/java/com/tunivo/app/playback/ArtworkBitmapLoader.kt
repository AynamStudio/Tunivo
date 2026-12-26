package com.tunivo.app.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.BitmapLoader
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.tunivo.app.library.ArtworkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Lets the media notification and lock screen reuse TUNIVO's artwork cache instead of a second one. */
@OptIn(UnstableApi::class)
class ArtworkBitmapLoader(
    private val artwork: ArtworkManager,
    private val scope: CoroutineScope,
) : BitmapLoader {

    override fun supportsMimeType(mimeType: String): Boolean = true

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        scope.launch {
            val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size)
            if (bitmap != null) future.set(bitmap) else future.setException(IllegalArgumentException("Undecodable artwork"))
        }
        return future
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        val songId = uri.takeIf { it.scheme == MediaItems.ART_SCHEME }?.host?.toLongOrNull()
        if (songId == null) {
            future.setException(IllegalArgumentException("Unsupported artwork uri"))
            return future
        }
        scope.launch {
            val bitmap = artwork.load(songId, ArtworkManager.Size.LARGE)
            if (bitmap != null) future.set(bitmap) else future.setException(IllegalStateException("No artwork"))
        }
        return future
    }
}
