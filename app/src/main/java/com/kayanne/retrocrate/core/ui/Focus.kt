package com.kayanne.retrocrate.core.ui

import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.CrateMotion
import com.kayanne.retrocrate.core.designsystem.crateSpring

/**
 * The Crate focus treatment (DESIGN.md §1): when focused by D-pad, the element lifts (scale 1.06),
 * gets a thick light ring outside its shape and a glow tinted by [glow] (usually the art's color).
 * Pressing squishes it to 0.97. With "Remove animations" on, the changes are instant.
 *
 * Place this **before** `clickable`/`focusable` in the chain so it observes their focus.
 */
fun Modifier.crateFocus(
    shape: Shape = RoundedCornerShape(10.dp),
    glow: Color = CrateColors.Focus,
    interactionSource: MutableInteractionSource? = null,
    ringGap: Dp = 4.dp,
    scaleOnFocus: Float = CrateMotion.FocusScale,
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val pressed = interactionSource?.collectIsPressedAsState()?.value ?: false
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> CrateMotion.PressScale
            focused -> scaleOnFocus
            else -> 1f
        },
        animationSpec = crateSpring(),
        label = "focusScale",
    )
    val ring by animateFloatAsState(if (focused) 1f else 0f, crateSpring(), label = "focusRing")
    val glowPaint = remember { Paint() }

    this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            if (ring > 0f) {
                val gap = ringGap.toPx()
                val stroke = 3.dp.toPx()
                val outer = Size(size.width + gap * 2, size.height + gap * 2)
                val outline = shape.createOutline(outer, layoutDirection, this)
                translate(-gap, -gap) {
                    // Glow: the art's color, blurred, behind everything.
                    drawIntoCanvas { canvas ->
                        glowPaint.asFrameworkPaint().apply {
                            isAntiAlias = true
                            color = glow.copy(alpha = 0.75f * ring).toArgb()
                            maskFilter = BlurMaskFilter(18.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
                        }
                        val path = androidx.compose.ui.graphics.Path().apply { addOutline(outline) }
                        canvas.translate(0f, 6.dp.toPx())
                        canvas.drawPath(path, glowPaint)
                        canvas.translate(0f, -6.dp.toPx())
                    }
                }
                drawContent()
                translate(-gap, -gap) {
                    drawOutline(outline, CrateColors.Text.copy(alpha = ring), style = Stroke(stroke))
                }
            } else {
                drawContent()
            }
        }
}
