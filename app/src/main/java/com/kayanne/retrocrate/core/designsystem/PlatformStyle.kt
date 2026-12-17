package com.kayanne.retrocrate.core.designsystem

import androidx.compose.ui.graphics.Color
import com.kayanne.retrocrate.domain.model.Platform

// Per-platform identity: one accent (chips, tiles, art fallbacks), a short label for capsule tags,
// and the real shape of that platform's retail box so shelves show boxes as they are, not cropped.
data class PlatformStyle(val accent: Color, val short: String, val boxRatio: Float)

private const val WIDE = 1.43f   // US SNES / N64 / Wii U-style landscape boxes
private const val SQUARE = 1.0f  // jewel cases, GBA/GB cartridge boxes
private const val TALL = 0.71f   // Genesis clamshells, DVD keep cases
private const val DS = 0.9f      // DS / 3DS cases
private const val BLU_RAY = 0.8f  // PS3 Blu-ray cases

private val NINTENDO_RED = Color(0xFFFF6B6B)
private val SNES = Color(0xFFB39DFF)
private val N64 = Color(0xFF3DDC84)
private val HANDHELD = Color(0xFFFF7AB6)
private val SEGA = Color(0xFF4F8DFF)
private val SONY = Color(0xFFC9D2DE)
private val SONY_TEAL = Color(0xFF2FD3E0)
private val ATARI = Color(0xFFFF9F43)
private val OTHER = Color(0xFFFFC83D)
private val XBOX_GREEN = Color(0xFF5DC21E)

val Platform.style: PlatformStyle
    get() = when (this) {
        Platform.NES -> PlatformStyle(NINTENDO_RED, "NES", TALL)
        Platform.SNES -> PlatformStyle(SNES, "SNES", WIDE)
        Platform.N64 -> PlatformStyle(N64, "N64", WIDE)
        Platform.GAMECUBE -> PlatformStyle(SNES, "GCN", TALL)
        Platform.WII -> PlatformStyle(Color(0xFF9FE7FF), "WII", TALL)
        Platform.WII_U -> PlatformStyle(Color(0xFF29B6F6), "WII U", TALL)
        Platform.SWITCH -> PlatformStyle(NINTENDO_RED, "SWITCH", 0.62f)
        Platform.SWITCH_2 -> PlatformStyle(Color(0xFFFF4757), "SWITCH 2", 0.62f)
        Platform.GAME_BOY -> PlatformStyle(Color(0xFFB5C99A), "GB", SQUARE)
        Platform.GAME_BOY_COLOR -> PlatformStyle(Color(0xFFFFD166), "GBC", SQUARE)
        Platform.GAME_BOY_ADVANCE -> PlatformStyle(HANDHELD, "GBA", SQUARE)
        Platform.VIRTUAL_BOY -> PlatformStyle(Color(0xFFFF4D4D), "VB", SQUARE)
        Platform.NINTENDO_DS -> PlatformStyle(Color(0xFFDDE3EA), "DS", DS)
        Platform.NINTENDO_3DS -> PlatformStyle(NINTENDO_RED, "3DS", DS)
        Platform.GENESIS -> PlatformStyle(SEGA, "GEN", TALL)
        Platform.SEGA_MASTER_SYSTEM -> PlatformStyle(SEGA, "SMS", TALL)
        Platform.GAME_GEAR -> PlatformStyle(SEGA, "GG", TALL)
        Platform.SEGA_CD -> PlatformStyle(SEGA, "SCD", SQUARE)
        Platform.SEGA_32X -> PlatformStyle(SEGA, "32X", TALL)
        Platform.SATURN -> PlatformStyle(SEGA, "SAT", TALL)
        Platform.DREAMCAST -> PlatformStyle(Color(0xFFFF8A3D), "DC", SQUARE)
        Platform.TURBOGRAFX_16 -> PlatformStyle(OTHER, "TG16", TALL)
        Platform.ATARI_2600 -> PlatformStyle(ATARI, "2600", TALL)
        Platform.ATARI_5200 -> PlatformStyle(ATARI, "5200", TALL)
        Platform.ATARI_7800 -> PlatformStyle(ATARI, "7800", TALL)
        Platform.ATARI_LYNX -> PlatformStyle(ATARI, "LYNX", TALL)
        Platform.ATARI_JAGUAR -> PlatformStyle(ATARI, "JAG", TALL)
        Platform.THREEDO -> PlatformStyle(OTHER, "3DO", SQUARE)
        Platform.PS1 -> PlatformStyle(SONY, "PS1", SQUARE)
        Platform.PS2 -> PlatformStyle(SONY_TEAL, "PS2", TALL)
        Platform.PS3 -> PlatformStyle(SONY, "PS3", BLU_RAY)
        Platform.PSP -> PlatformStyle(SONY, "PSP", 0.58f)
        Platform.PS_VITA -> PlatformStyle(SONY_TEAL, "VITA", 0.83f)
        Platform.XBOX_360 -> PlatformStyle(XBOX_GREEN, "X360", TALL)
    }
