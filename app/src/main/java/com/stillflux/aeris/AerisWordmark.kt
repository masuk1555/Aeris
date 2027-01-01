package com.stillflux.aeris

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Aeris uses its original wordmark only in the dashboard header and attribution
 * lockup. This is a native vector, not an extra font or raster image.
 */
@Composable
internal fun AerisWordmark(
    height: Dp = 30.dp,
    color: Color = LocalContentColor.current,
    description: String? = "Aeris",
    modifier: Modifier = Modifier
) {
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.35f)
    val markHeight = height * scale
    Image(
        painter = painterResource(R.drawable.aeris_wordmark),
        contentDescription = description,
        modifier = modifier.size(width = markHeight * (146f / 47f), height = markHeight),
        alignment = Alignment.CenterStart,
        colorFilter = ColorFilter.tint(color),
        contentScale = ContentScale.Fit
    )
}
