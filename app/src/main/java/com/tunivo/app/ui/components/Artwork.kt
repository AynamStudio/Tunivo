package com.tunivo.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tunivo.app.library.ArtworkManager
import com.tunivo.app.ui.LocalContainer
import com.tunivo.app.ui.theme.LocalExtras

/** Lazily loaded cover art with a lightweight vector placeholder; never decodes full-size images. */
@Composable
fun ArtworkImage(
    songId: Long?,
    modifier: Modifier = Modifier,
    size: ArtworkManager.Size = ArtworkManager.Size.SMALL,
    corner: Dp = 12.dp,
) {
    val artwork = LocalContainer.current.artwork
    var bitmap by remember(songId, size) { mutableStateOf(songId?.let { artwork.peek(it, size) }) }
    LaunchedEffect(songId, size) {
        if (songId != null && bitmap == null) bitmap = artwork.load(songId, size)
    }
    val shape = RoundedCornerShape(corner)
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape),
        )
    } else {
        Box(
            modifier = modifier.clip(shape).background(LocalExtras.current.raised),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxSize(0.45f),
            )
        }
    }
}

@Composable
fun SquareArtwork(songId: Long?, dimension: Dp, corner: Dp = 12.dp, size: ArtworkManager.Size = ArtworkManager.Size.SMALL) {
    ArtworkImage(songId, Modifier.size(dimension), size, corner)
}
