package com.tunivo.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

object TunivoShapes {
    val control = RoundedCornerShape(10.dp)
    /** Solid wells for player secondary controls. */
    val iconButton = RoundedCornerShape(14.dp)
    val button = RoundedCornerShape(14.dp)
    val input = RoundedCornerShape(16.dp)
    val songCard = RoundedCornerShape(16.dp)
    val artwork = RoundedCornerShape(14.dp)
    /** List / mini-player thumbs — reference ~12dp. */
    val artworkSmall = RoundedCornerShape(12.dp)
    val artworkLarge = RoundedCornerShape(22.dp)
    val featureCard = RoundedCornerShape(16.dp)
    val glass = RoundedCornerShape(16.dp)
    val bottomBar = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val modal = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    /** Now Playing hero artwork. */
    val playerArtwork = RoundedCornerShape(22.dp)
    val miniPlayer = RoundedCornerShape(16.dp)
    val pill = RoundedCornerShape(999.dp)
    val continueCard = RoundedCornerShape(18.dp)
    val roomCard = RoundedCornerShape(18.dp)
    val shelfCard = RoundedCornerShape(16.dp)

    val material = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(24.dp),
    )
}
