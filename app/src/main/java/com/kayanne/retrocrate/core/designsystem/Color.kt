package com.kayanne.retrocrate.core.designsystem

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// "Crate" palette — DESIGN.md §2. Dark only, tuned for the AYN Thor's AMOLED panel.
// Contrast figures are WCAG ratios against CrateBg; keep them true when changing values.
object CrateColors {
    // Surfaces (near-black, not #000, to avoid OLED smearing while scrolling)
    val Bg = Color(0xFF0A0C10)
    val Surface = Color(0xFF12161D)
    val SurfaceRaised = Color(0xFF1A1F28)
    val SurfaceHigh = Color(0xFF242B36)
    val Outline = Color(0xFF2C3440)

    // Text
    val Text = Color(0xFFEEF2F6)          // 17.4:1
    val TextSecondary = Color(0xFFA3ADBA) // 8.6:1
    val TextTertiary = Color(0xFF738091)  // 4.9:1 — bg/surface only, never raised surfaces

    // Accents
    val Focus = Color(0xFF66C0F4)         // focus ring, selection, links
    val FocusContainer = Color(0xFF173A4F)
    val GoLight = Color(0xFFA4E400)       // the Install gradient. Nothing else is green.
    val GoDark = Color(0xFF5BA300)
    val OnGo = Color(0xFF0B1400)          // 12.3:1 on GoLight, 6.0:1 on GoDark
    val Gold = Color(0xFFFFC83D)          // featured, verified
    val Wish = Color(0xFFFF7A9A)          // wishlist heart
    val Danger = Color(0xFFFF5A5F)
    val DangerContainer = Color(0xFF4A1518)

    val Go: Brush = Brush.verticalGradient(listOf(GoLight, GoDark))
    val GoHorizontal: Brush = Brush.horizontalGradient(listOf(GoDark, GoLight))
}
