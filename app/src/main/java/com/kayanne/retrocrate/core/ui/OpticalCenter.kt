package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import kotlin.math.roundToInt

/**
 * Barlow's ascent (1.0 em) is far taller than its capitals (0.7 em) and its descent is short
 * (0.2 em), so a one-line label centred by its line box sits visibly low in a pill or button.
 * This lifts it by the difference (≈0.07 em) so the letters, not the box, are centred.
 */
fun Modifier.opticalCenter(fontSize: TextUnit): Modifier =
    offset { IntOffset(0, -(fontSize.toPx() * 0.07f).roundToInt()) }

fun Modifier.opticalCenter(style: TextStyle): Modifier = opticalCenter(style.fontSize)
