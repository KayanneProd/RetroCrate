package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kayanne.retrocrate.domain.model.Game

/**
 * A shelf of boxes. Boxes keep their real shapes and sit on a common baseline. Vertical padding
 * leaves room for the focus lift and ring so they're never clipped.
 */
@Composable
fun GameRail(
    title: String,
    games: List<Game>,
    onGameClick: (Game) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    capsuleHeight: Dp = 140.dp,
    onSeeAllClick: (() -> Unit)? = null,
    onGameFocused: ((Game) -> Unit)? = null,
) {
    Column(modifier = modifier) {
        SectionHeader(title = title, subtitle = subtitle, onSeeAllClick = onSeeAllClick)
        ShelfScroll(edge = 40.dp) {
            LazyRow(
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                items(items = games, key = { it.id }) { game ->
                    GameCapsule(
                        game = game,
                        onClick = { onGameClick(game) },
                        height = capsuleHeight,
                        onFocused = onGameFocused,
                    )
                }
            }
        }
    }
}
