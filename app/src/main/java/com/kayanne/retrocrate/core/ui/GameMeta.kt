package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.style
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform

/** Pill naming a platform, with its accent dot (the name carries meaning; the dot is a bonus). */
@Composable
fun PlatformChip(platform: Platform, modifier: Modifier = Modifier, label: String = platform.displayName) {
    Row(
        modifier = modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(CrateColors.SurfaceHigh.copy(alpha = 0.85f))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(platform.style.accent))
        Text(label, style = MaterialTheme.typography.labelMedium, color = CrateColors.Text)
    }
}

/** "Super Nintendo · 1995 · RPG · Square" — platform chip, then quiet dot-separated facts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameMeta(game: Game, modifier: Modifier = Modifier, showPlatform: Boolean = true) {
    val facts = listOfNotNull(
        game.releaseYear?.toString(),
        game.genres.firstOrNull(),
        game.developer ?: game.publisher,
    )
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (showPlatform) PlatformChip(game.platform)
        facts.forEachIndexed { i, fact ->
            if (i > 0) Box(Modifier.align(Alignment.CenterVertically).size(3.dp).clip(CircleShape).background(CrateColors.TextTertiary))
            Text(fact, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary)
        }
    }
}
