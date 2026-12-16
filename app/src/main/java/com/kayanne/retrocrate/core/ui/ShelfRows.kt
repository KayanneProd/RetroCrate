package com.kayanne.retrocrate.core.ui

import androidx.compose.ui.unit.Dp
import com.kayanne.retrocrate.core.designsystem.style
import com.kayanne.retrocrate.domain.model.Game

/**
 * Greedy row packing for a shelf of real-shaped boxes (wide SNES, tall PS2…): each row takes as
 * many boxes as fit in [width] at [height], so every box keeps its true shape. Lazy-list friendly.
 */
fun packShelfRows(games: List<Game>, height: Dp, gap: Dp, width: Dp): List<List<Game>> {
    val rows = mutableListOf<MutableList<Game>>()
    var used = Dp(0f)
    games.forEach { game ->
        val w = height * game.platform.style.boxRatio
        val row = rows.lastOrNull()
        if (row == null || used + gap + w > width) {
            rows += mutableListOf(game)
            used = w
        } else {
            row += game
            used += gap + w
        }
    }
    return rows
}
