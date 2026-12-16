package com.kayanne.retrocrate.core.ui

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.reduceMotion

/**
 * The screen's mood, taken from the focused game (DESIGN.md §1 Delight). [sharp] (a hero
 * screenshot): pixel-crisp on the right, fading out on the left where the hero text sits.
 * Otherwise a soft blur of the art across the whole screen under an even dim. Either way, with a
 * wash of the art's own most vivid color. [onAmbient] reports that color so focus glows can
 * match it.
 */
@Composable
fun AmbientBackdrop(
    imageUrl: String?,
    modifier: Modifier = Modifier,
    sharp: Boolean = true,
    onAmbient: (Color) -> Unit = {},
) {
    var ambient by remember { mutableStateOf(CrateColors.Focus) }
    val animatedAmbient by animateColorAsState(ambient, tween(if (reduceMotion()) 0 else 600), label = "ambient")
    val context = LocalContext.current

    Box(modifier.fillMaxSize().background(CrateColors.Bg)) {
        Crossfade(
            targetState = imageUrl,
            animationSpec = tween(if (reduceMotion()) 0 else 450),
            label = "backdrop",
            modifier = Modifier.fillMaxSize(),
        ) { url ->
            if (url != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(url).allowHardware(false).build(),
                    contentDescription = null, // decorative: the title is read elsewhere
                    contentScale = ContentScale.Crop,
                    filterQuality = if (sharp) FilterQuality.None else FilterQuality.Low,
                    onSuccess = { state ->
                        val color = state.result.image.toBitmap().vividColor()
                        if (color != null) {
                            ambient = color
                            onAmbient(color)
                        }
                    },
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(if (sharp) 0.72f else 1f)
                        .then(if (sharp) Modifier else Modifier.blur(28.dp)),
                    alpha = if (sharp) 0.9f else 0.55f,
                )
            }
        }
        Scrims(animatedAmbient, sharp)
    }
}

@Composable
private fun BoxScope.Scrims(ambient: Color, sharp: Boolean) {
    Box(
        Modifier.matchParentSize().background(
            if (sharp) {
                // Left-to-right fade keeps the hero text on the left above 4.5:1 regardless of the art.
                Brush.horizontalGradient(
                    0.0f to CrateColors.Bg,
                    0.2f to CrateColors.Bg,
                    0.45f to CrateColors.Bg.copy(alpha = 0.82f),
                    0.72f to CrateColors.Bg.copy(alpha = 0.25f),
                    1.0f to CrateColors.Bg.copy(alpha = 0.45f),
                )
            } else {
                // Blurred art at 55% is already dark; an even dim keeps text legible everywhere.
                Brush.horizontalGradient(0f to CrateColors.Bg.copy(alpha = 0.5f), 1f to CrateColors.Bg.copy(alpha = 0.3f))
            },
        ),
    )
    Box(
        Modifier.matchParentSize().background(
            Brush.verticalGradient(0.45f to Color.Transparent, 1f to CrateColors.Bg),
        ),
    )
    Box(
        Modifier.matchParentSize().background(
            Brush.radialGradient(
                listOf(ambient.copy(alpha = 0.32f), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY, 0f),
                radius = 1400f,
            ),
        ),
    )
}

/**
 * The art's most vivid common color: bucket a 32×32 sample, score by saturation × frequency,
 * skip near-black and near-white. Cheap (1k pixels), no Palette dependency.
 */
internal fun Bitmap.vividColor(): Color? {
    val small = Bitmap.createScaledBitmap(this, 32, 32, true)
    val counts = HashMap<Int, Int>()
    val hsv = FloatArray(3)
    for (y in 0 until 32) for (x in 0 until 32) {
        val p = small.getPixel(x, y)
        val key = ((p shr 16 and 0xE0) shl 16) or ((p shr 8 and 0xE0) shl 8) or (p and 0xE0)
        counts[key] = (counts[key] ?: 0) + 1
    }
    if (small !== this) small.recycle()
    var best: Int? = null
    var bestScore = 0.0
    for ((key, n) in counts) {
        val rgb = key or 0x101010
        android.graphics.Color.colorToHSV(rgb, hsv)
        val (s, v) = hsv[1] to hsv[2]
        if (v < 0.25f || (s < 0.2f && v > 0.85f)) continue
        val score = n * Math.pow(s.toDouble(), 1.5)
        if (score > bestScore) { bestScore = score; best = rgb }
    }
    return best?.let { Color(it or (0xFF shl 24)) }
}
