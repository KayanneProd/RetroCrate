package com.kayanne.retrocrate.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.kayanne.retrocrate.core.ui.ShelfScroll
import com.kayanne.retrocrate.core.ui.scrollsToTopOnFocus
import com.kayanne.retrocrate.core.ui.ScrollToTopWithTopBar
import com.kayanne.retrocrate.core.ui.scrollsToEndOnDown
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.ui.AmbientBackdrop
import com.kayanne.retrocrate.core.ui.fadingEdges
import com.kayanne.retrocrate.core.ui.CategoryCard
import com.kayanne.retrocrate.core.ui.CategoryVisuals
import com.kayanne.retrocrate.core.ui.CollectionCard
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.GameRail
import com.kayanne.retrocrate.core.ui.SectionHeader
import com.kayanne.retrocrate.data.repository.LoadStatus
import com.kayanne.retrocrate.data.repository.SwitchSyncState
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.GameCollection

/**
 * Home: a featured spotlight over the game's own screenshot, then shelves to browse. The backdrop
 * follows whatever you're on — the featured game's screenshot (pixel-crisp), or the focused box on
 * a shelf (soft blur). RetroCrate is a store, not a launcher: everything here leads to a download.
 */
@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenGame: (String) -> Unit,
    onInstallGame: (String) -> Unit,
    onOpenBrowse: (kind: String, value: String) -> Unit,
    onOpenCollections: () -> Unit,
    viewModel: HomeViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // New featured set each time Home becomes visible, so the spotlight stays fresh.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    var backdrop by remember { mutableStateOf<Backdrop?>(null) }

    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(imageUrl = backdrop?.url, sharp = backdrop?.sharp ?: true)
        when {
            // Idle counts too: the cached catalog is still being read and there's no saved Home yet.
            (uiState.status is LoadStatus.Loading || uiState.status is LoadStatus.Idle) && uiState.featured.isEmpty() ->
                LoadingState(contentPadding)
            uiState.status is LoadStatus.Error && uiState.featured.isEmpty() -> ErrorState(
                message = (uiState.status as LoadStatus.Error).message,
                onRetry = viewModel::refresh,
            )
            else -> HomeContent(
                uiState = uiState,
                contentPadding = contentPadding,
                onOpenGame = onOpenGame,
                onInstallGame = onInstallGame,
                onOpenBrowse = onOpenBrowse,
                onOpenCollections = onOpenCollections,
                onHeroGame = { backdrop = Backdrop(it.screenshots.firstOrNull() ?: it.heroArtUrl, sharp = true).orBox(it) },
                onShelfGame = { backdrop = Backdrop(it.boxArtUrl, sharp = false) },
            )
        }
    }
}

private data class Backdrop(val url: String?, val sharp: Boolean) {
    fun orBox(game: Game) = if (url != null) this else Backdrop(game.boxArtUrl, sharp = false)
}

private val CompactBelow = 460.dp

@Composable
internal fun HomeContent(
    uiState: HomeUiState,
    contentPadding: PaddingValues,
    onOpenGame: (String) -> Unit,
    onInstallGame: (String) -> Unit,
    onOpenBrowse: (kind: String, value: String) -> Unit,
    onOpenCollections: () -> Unit,
    onHeroGame: (Game) -> Unit,
    onShelfGame: (Game) -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        // A short viewport (the Thor's 6" screen) gets the compact spotlight and shelves.
        val compact = maxHeight - contentPadding.calculateBottomPadding() < CompactBelow
        val railHeight = if (compact) 124.dp else 140.dp
        val listState = rememberLazyListState()
        ScrollToTopWithTopBar(listState)
        LazyColumn(
            state = listState,
            // Runs on under the hint bar, whose fade sits over it.
            modifier = Modifier.fillMaxSize().fadingEdges(bottom = 0.dp).scrollsToEndOnDown(listState),
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Always present so the spotlight fills in place rather than being prepended later.
            item("hero") {
                HeroSpotlight(
                    featured = uiState.featured,
                    onInstall = { onInstallGame(it.id) },
                    onDetails = { onOpenGame(it.id) },
                    onCurrent = onHeroGame,
                    compact = compact,
                    modifier = Modifier.scrollsToTopOnFocus(listState).padding(bottom = if (compact) 12.dp else 20.dp),
                )
            }
            if (uiState.switchSync is SwitchSyncState.Updating) {
                item("updating-notice") { UpdatingNotice() }
            }
            if (uiState.newArrivals.isNotEmpty()) {
                item("new-arrivals") {
                    GameRail(
                        title = "New arrivals",
                        subtitle = "Newest releases in the catalog",
                        games = uiState.newArrivals,
                        onGameClick = { onOpenGame(it.id) },
                        onGameFocused = onShelfGame,
                        capsuleHeight = railHeight,
                        onSeeAllClick = { onOpenBrowse("new", "New Arrivals") },
                    )
                }
            }
            if (uiState.popular.isNotEmpty()) {
                item("popular") {
                    GameRail(
                        title = "Popular now",
                        subtitle = "Recent games people are looking up this month",
                        games = uiState.popular,
                        onGameClick = { onOpenGame(it.id) },
                        onGameFocused = onShelfGame,
                        capsuleHeight = railHeight,
                    )
                }
            }
            if (uiState.trendingClassics.isNotEmpty()) {
                item("trending-classics") {
                    GameRail(
                        title = "Trending classics",
                        subtitle = "Older games getting attention right now",
                        games = uiState.trendingClassics,
                        onGameClick = { onOpenGame(it.id) },
                        onGameFocused = onShelfGame,
                        capsuleHeight = railHeight,
                    )
                }
            }
            if (uiState.collections.isNotEmpty()) {
                item("collections") {
                    CollectionRail(
                        collections = uiState.collections,
                        onOpenCollection = { onOpenBrowse("collection", it) },
                        onSeeAll = onOpenCollections,
                    )
                }
            }
            if (uiState.platforms.isNotEmpty()) {
                item("platform-cards") {
                    CategoryRow(
                        title = "Browse by platform",
                        cards = uiState.platforms.map { platform ->
                            CategoryCardData(
                                label = platform.displayName,
                                icon = CategoryVisuals.platformIcon(platform),
                                accent = CategoryVisuals.accentFor(platform.name),
                                onClick = { onOpenBrowse("platform", platform.name) },
                            )
                        },
                    )
                }
            }
            if (uiState.genres.isNotEmpty()) {
                item("genre-cards") {
                    CategoryRow(
                        title = "Browse by genre",
                        cards = uiState.genres.map { genre ->
                            CategoryCardData(
                                label = genre,
                                icon = CategoryVisuals.genreIcon(genre),
                                accent = CategoryVisuals.accentFor(genre),
                                onClick = { onOpenBrowse("genre", genre) },
                            )
                        },
                    )
                }
            }
            if (uiState.discover.isNotEmpty()) {
                item("discover") {
                    GameRail(
                        title = "Discover",
                        subtitle = "A random dig through the crate",
                        games = uiState.discover,
                        onGameClick = { onOpenGame(it.id) },
                        onGameFocused = onShelfGame,
                        capsuleHeight = railHeight,
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingState(contentPadding: PaddingValues) {
    Box(Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = CrateColors.Focus)
            Spacer(Modifier.height(12.dp))
            Text("Opening the crate…", style = MaterialTheme.typography.bodyMedium, color = CrateColors.TextSecondary)
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            Text("Couldn't load the catalog", style = MaterialTheme.typography.titleLarge, color = CrateColors.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = CrateColors.TextSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            CrateButton(text = "Try again", icon = Icons.Rounded.Refresh, onClick = onRetry)
        }
    }
}

// Shown while the live Switch library downloads for the first time, so a thin "New arrivals"
// reads as "still loading" rather than "this is wrong".
@Composable
private fun UpdatingNotice() {
    Row(
        modifier = Modifier.padding(horizontal = 40.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(strokeWidth = 2.dp, color = CrateColors.Focus, modifier = Modifier.size(16.dp))
        Text(
            "Updating the Switch catalog…",
            style = MaterialTheme.typography.bodySmall,
            color = CrateColors.TextSecondary,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

private data class CategoryCardData(
    val label: String,
    val icon: ImageVector,
    val accent: Color,
    val onClick: () -> Unit,
)

@Composable
private fun CollectionRail(
    collections: List<GameCollection>,
    onOpenCollection: (String) -> Unit,
    onSeeAll: () -> Unit,
) {
    Column {
        SectionHeader(title = "Collections", subtitle = "Series and franchises", onSeeAllClick = onSeeAll)
        ShelfScroll(edge = 40.dp) {
            LazyRow(
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(collections, key = { it.id }) { collection ->
                    CollectionCard(collection = collection, onClick = { onOpenCollection(collection.id) }, width = 200.dp)
                }
            }
        }
    }
}

@Composable
private fun CategoryRow(title: String, cards: List<CategoryCardData>) {
    Column {
        SectionHeader(title = title)
        ShelfScroll(edge = 40.dp) {
            LazyRow(
                contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(cards, key = { it.label }) { card ->
                    CategoryCard(label = card.label, icon = card.icon, accent = card.accent, onClick = card.onClick)
                }
            }
        }
    }
}
