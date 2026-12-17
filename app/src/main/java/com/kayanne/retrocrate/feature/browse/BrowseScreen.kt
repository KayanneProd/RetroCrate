package com.kayanne.retrocrate.feature.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import com.kayanne.retrocrate.core.ui.scrollsToTopOnFocus
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.East
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.ui.AmbientBackdrop
import com.kayanne.retrocrate.core.ui.BackButton
import com.kayanne.retrocrate.core.ui.ControllerHints
import com.kayanne.retrocrate.core.ui.fadingEdges
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.GameCapsule
import com.kayanne.retrocrate.core.ui.Hint
import com.kayanne.retrocrate.core.ui.packShelfRows

private val ShelfHeight = 140.dp
private val ShelfGap = 20.dp
private val Edge = 40.dp

@Composable
fun BrowseScreen(
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
    viewModel: BrowseViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    BrowseContent(uiState, onBack, onOpenGame, onToggleSaved = viewModel::onToggleSaved)
}

/** A shelf page: a platform, a genre, New arrivals, or a series collection. */
@Composable
internal fun BrowseContent(
    state: BrowseUiState,
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
    onToggleSaved: () -> Unit,
) {
    var focusedArt by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    Box(Modifier.fillMaxSize().background(CrateColors.Bg)) {
        AmbientBackdrop(imageUrl = focusedArt ?: state.games.firstOrNull()?.boxArtUrl, sharp = false)

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val rows = remember(state.games, maxWidth) {
                packShelfRows(state.games, ShelfHeight, ShelfGap, maxWidth - Edge * 2)
            }
            LazyColumn(
                state = listState,
                // Starts below the back button (see fadingEdges) and runs on under the hint bar.
                modifier = Modifier.fillMaxSize().padding(top = 56.dp).fadingEdges(bottom = 0.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 72.dp),
                verticalArrangement = Arrangement.spacedBy(ShelfGap),
            ) {
                item(key = "header") {
                    Header(state, onOpenGame, onToggleSaved, Modifier.padding(horizontal = Edge).padding(bottom = 8.dp))
                }
                if (state.loaded && state.games.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            "No games here yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CrateColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = Edge, vertical = 32.dp),
                        )
                    }
                }
                items(rows, key = { row -> row.joinToString("|") { it.id } }) { row ->
                    Row(
                        modifier = Modifier.padding(horizontal = Edge),
                        horizontalArrangement = Arrangement.spacedBy(ShelfGap),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        row.forEach { game ->
                            GameCapsule(
                                game = game,
                                onClick = { onOpenGame(game.id) },
                                height = ShelfHeight,
                                onFocused = { focusedArt = it.boxArtUrl },
                            )
                        }
                    }
                }
            }
        }

        BackButton(onBack = onBack, modifier = Modifier.align(Alignment.TopStart).scrollsToTopOnFocus(listState))
        ControllerHints(
            hints = listOf(Hint("A", "Select"), Hint("B", "Back")),
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars),
        )
    }
}

@Composable
private fun Header(
    state: BrowseUiState,
    onOpenGame: (String) -> Unit,
    onToggleSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCollection = state.collectionId != null
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column {
            Text(
                state.title.ifBlank { "Browse" },
                style = MaterialTheme.typography.displaySmall,
                color = CrateColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            val count = "${state.games.size} game${if (state.games.size == 1) "" else "s"}"
            Text(
                when {
                    !state.loaded -> "Loading…"
                    isCollection -> "$count · in release order"
                    else -> count
                },
                style = MaterialTheme.typography.bodyMedium,
                color = CrateColors.TextSecondary,
            )
        }
        if (isCollection && state.games.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CrateButton(
                    text = if (state.isSaved) "Saved to Library" else "Save to Library",
                    icon = if (state.isSaved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                    onClick = onToggleSaved,
                )
                state.nextToGet?.let { next ->
                    CrateButton(
                        text = next.title,
                        detail = "Next to get",
                        icon = Icons.Rounded.East,
                        onClick = { onOpenGame(next.id) },
                    )
                }
                SeriesProgress(state.ownedCount, state.games.size, Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** "3 of 12 on your device" with a slim bar — what you've grabbed of the series, nothing more. */
@Composable
internal fun SeriesProgress(owned: Int, total: Int, modifier: Modifier = Modifier) {
    val fraction = if (total > 0) owned.toFloat() / total else 0f
    val label = if (owned == total && total > 0) "All $total on your device" else "$owned of $total on your device"
    Column(
        modifier.semantics(mergeDescendants = true) {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = CrateColors.Text)
        Box(Modifier.width(200.dp).height(6.dp).clip(CircleShape).background(CrateColors.SurfaceHigh)) {
            if (owned > 0) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(CircleShape).background(CrateColors.GoHorizontal))
            }
        }
    }
}
