package com.kayanne.retrocrate.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.kayanne.retrocrate.R

// Barlow (OFL) is the single family — DESIGN.md §2. Semi Condensed for display/titles, regular
// Barlow for UI and body. Scale: 34 / 26 / 20 / 17 / 15 / 13 / 11 sp.
val Barlow = FontFamily(
    Font(R.font.barlow_regular, FontWeight.Normal),
    Font(R.font.barlow_medium, FontWeight.Medium),
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_bold, FontWeight.Bold),
)

val BarlowDisplay = FontFamily(
    Font(R.font.barlow_semicondensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_semicondensed_bold, FontWeight.Bold),
)

// Extra line height split evenly above and below. The default splits it by ascent:descent, which
// with Barlow's tall ascent pushes every label down.
private val CenteredLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

private fun display(size: Int, line: Int) = TextStyle(
    fontFamily = BarlowDisplay,
    fontWeight = FontWeight.Bold,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = (-0.01).em,
    lineHeightStyle = CenteredLines,
)

private fun ui(size: Number, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = Barlow,
    fontWeight = weight,
    fontSize = size.toFloat().sp,
    lineHeight = line.sp,
    letterSpacing = tracking.em,
    lineHeightStyle = CenteredLines,
)

val Typography = Typography(
    displayLarge = display(48, 52),
    displayMedium = display(40, 44),
    displaySmall = display(34, 38),
    headlineLarge = display(34, 38),
    headlineMedium = display(26, 30),
    headlineSmall = display(22, 26),
    titleLarge = ui(20, 26, FontWeight.Bold),
    titleMedium = ui(17, 22, FontWeight.Bold),
    titleSmall = ui(15, 20, FontWeight.SemiBold),
    bodyLarge = ui(17, 24, FontWeight.Normal),
    bodyMedium = ui(15, 21, FontWeight.Normal),
    bodySmall = ui(13, 18, FontWeight.Medium),
    labelLarge = ui(15, 20, FontWeight.Bold),
    labelMedium = ui(13, 16, FontWeight.SemiBold),
    labelSmall = ui(11, 14, FontWeight.Bold, tracking = 0.08),
)
