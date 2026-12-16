package com.kayanne.retrocrate.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.kayanne.retrocrate.core.ui.dpadLeavesTextField
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.kayanne.retrocrate.core.ui.ShelfScroll
import com.kayanne.retrocrate.core.ui.scrollsToTopOnFocus
import com.kayanne.retrocrate.core.ui.ScrollToTopWithTopBar
import com.kayanne.retrocrate.core.ui.scrollsToEndOnDown
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.style
import com.kayanne.retrocrate.core.ui.AmbientBackdrop
import com.kayanne.retrocrate.core.ui.fadingEdges
import com.kayanne.retrocrate.core.ui.CoverStrip
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.CrateIconButton
import com.kayanne.retrocrate.core.ui.FilterPill
import com.kayanne.retrocrate.core.ui.GameCapsule
import com.kayanne.retrocrate.core.ui.crateFocus
import com.kayanne.retrocrate.core.ui.packShelfRows
import com.kayanne.retrocrate.data.repository.SwitchSyncState
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.GameCollection

private val ShelfHeight = 140.dp
private val ShelfGap = 20.dp
private val Edge = 40.dp

@Composable
fun SearchScreen(
    contentPadding: PaddingValues,
    onOpenGame: (String) -> Unit,
    onOpenCollection: (String) -> Unit,
    focusField: Boolean = false,
    onFieldFocused: () -> Unit = {},
    viewModel: SearchViewModel = viewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    SearchContent(
        query = query,
        state = uiState,
        recentSearches = recentSearches,
        contentPadding = contentPadding,
        focusField = focusField,
        onFieldFocused = onFieldFocused,
        actions = SearchActions(
            onQueryChange = viewModel::onQueryChange,
            onSearch = viewModel::onSearch,
            onClear = viewModel::onClear,
            onRecent = viewModel::onRecentSelected,
            onClearRecent = viewModel::onClearRecent,
            onPlatform = viewModel::onPlatformToggle,
            onGenre = viewModel::onGenreToggle,
            onSearchSources = viewModel::onSearchSources,
            onRetrySync = viewModel::onRetrySwitchSync,
            onOpenGame = { id -> viewModel.onResultOpened(); onOpenGame(id) },
            onOpenCollection = onOpenCollection,
        ),
    )
}

internal data class SearchActions(
    val onQueryChange: (String) -> Unit = {},
    val onSearch: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onRecent: (String) -> Unit = {},
    val onClearRecent: () -> Unit = {},
    val onPlatform: (com.kayanne.retrocrate.domain.model.Platform) -> Unit = {},
    val onGenre: (String) -> Unit = {},
    val onSearchSources: () -> Unit = {},
    val onRetrySync: () -> Unit = {},
    val onOpenGame: (String) -> Unit = {},
    val onOpenCollection: (String) -> Unit = {},
)

/** Stateless body; internal so the render test can draw it with sample data. */
@Composable
internal fun SearchContent(
    query: String,
    state: SearchUiState,
    recentSearches: List<String>,
    contentPadding: PaddingValues,
    actions: SearchActions,
    focusField: Boolean = false,
    onFieldFocused: () -> Unit = {},
) {
    var focusedArt by remember { mutableStateOf<String?>(null) }
    val layoutDirection = LocalLayoutDirection.current
    val liveResults = (state.liveSearch as? LiveSearchState.Loaded)?.results.orEmpty()

    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(imageUrl = focusedArt, sharp = false)

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val shelfWidth = maxWidth - Edge * 2 -
                contentPadding.calculateStartPadding(layoutDirection) - contentPadding.calculateEndPadding(layoutDirection)
            val rows = remember(state.results, shelfWidth) { packShelfRows(state.results, ShelfHeight, ShelfGap, shelfWidth) }
            val liveRows = remember(liveResults, shelfWidth) { packShelfRows(liveResults, ShelfHeight, ShelfGap, shelfWidth) }
            val onFocused: (Game) -> Unit = { focusedArt = it.boxArtUrl }

            val listState = rememberLazyListState()
            ScrollToTopWithTopBar(listState)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = contentPadding.calculateTopPadding())
                    // Runs on under the hint bar, whose fade sits over it (as in beta 1).
                    .fadingEdges(bottom = 0.dp)
                    .scrollsToEndOnDown(listState),
                contentPadding = PaddingValues(
                    start = contentPadding.calculateStartPadding(layoutDirection),
                    end = contentPadding.calculateEndPadding(layoutDirection),
                    top = 16.dp,
                    bottom = contentPadding.calculateBottomPadding() + 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "field") {
                    SearchField(
                        query = query,
                        catalogSize = state.catalogSize,
                        onQueryChange = actions.onQueryChange,
                        onSearch = actions.onSearch,
                        onClear = actions.onClear,
                        focusField = focusField,
                        onFieldFocused = onFieldFocused,
                        modifier = Modifier.scrollsToTopOnFocus(listState).padding(horizontal = Edge),
                    )
                }
                if (state.availablePlatforms.size > 1 || state.availableGenres.isNotEmpty()) {
                    // Systems, then genres, in one row: one D-pad lane for every filter.
                    item(key = "filters") {
                        ShelfScroll(edge = Edge) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = Edge, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (state.availablePlatforms.size > 1) {
                                    items(state.availablePlatforms, key = { it.name }) { p ->
                                        FilterPill(
                                            label = p.style.short,
                                            count = null,
                                            accent = p.style.accent,
                                            selected = p == state.selectedPlatform,
                                            onClick = { actions.onPlatform(p) },
                                            a11yLabel = p.displayName,
                                        )
                                    }
                                }
                                if (state.availablePlatforms.size > 1 && state.availableGenres.isNotEmpty()) {
                                    item(key = "divider") {
                                        Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(24.dp).background(CrateColors.Outline))
                                    }
                                }
                                items(state.availableGenres, key = { "g:$it" }) { g ->
                                    FilterPill(label = g, count = null, selected = g == state.selectedGenre, onClick = { actions.onGenre(g) })
                                }
                            }
                        }
                    }
                }
                if (state.switchSync is SwitchSyncState.Updating || state.switchSync is SwitchSyncState.Failed) {
                    item(key = "sync") { SyncBanner(state.switchSync, actions.onRetrySync, Modifier.padding(horizontal = Edge)) }
                }

                if (!state.hasFilter) {
                    if (recentSearches.isNotEmpty()) {
                        item(key = "recent") { Recent(recentSearches, actions.onRecent, actions.onClearRecent) }
                    }
                    item(key = "hint") { StartHint(state, Modifier.padding(horizontal = Edge, vertical = 8.dp)) }
                    return@LazyColumn
                }

                item(key = "status") { ResultStatus(state, Modifier.padding(horizontal = Edge)) }

                if (state.collections.isNotEmpty()) {
                    item(key = "collections") {
                        Column {
                            ShelfScroll(edge = Edge) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = Edge, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(ShelfGap),
                                ) {
                                    items(state.collections, key = { it.id }) { c ->
                                        CollectionTile(c, onClick = { actions.onOpenCollection(c.id) }, onFocused = { focusedArt = c.coverArtUrls.firstOrNull() })
                                    }
                                }
                            }
                        }
                    }
                }
                items(rows, key = { row -> "r:" + row.joinToString("|") { it.id } }) { row -> ShelfRow(row, actions.onOpenGame, onFocused) }

                if (query.isNotBlank() && state.submittedQuery.isNotBlank()) {
                    item(key = "sources") {
                        SourceSearch(state.submittedQuery, state.liveSearch, actions.onSearchSources, Modifier.padding(horizontal = Edge, vertical = 8.dp))
                    }
                    if (liveRows.isNotEmpty()) {
                        item(key = "live-label") { SectionLabel("From sources", Modifier.padding(horizontal = Edge)) }
                        items(liveRows, key = { row -> "l:" + row.joinToString("|") { it.id } }) { row -> ShelfRow(row, actions.onOpenGame, onFocused) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfRow(row: List<Game>, onOpenGame: (String) -> Unit, onFocused: (Game) -> Unit) {
    Row(
        modifier = Modifier.padding(horizontal = Edge),
        horizontalArrangement = Arrangement.spacedBy(ShelfGap),
        verticalAlignment = Alignment.Bottom,
    ) {
        row.forEach { game ->
            GameCapsule(game = game, onClick = { onOpenGame(game.id) }, height = ShelfHeight, onFocused = onFocused)
        }
    }
}

/**
 * The search field: one big, obvious target. A (or a tap) opens the keyboard; Enter searches —
 * ranking runs on submit, not per keystroke, so typing stays smooth on big catalogs.
 */
@Composable
private fun SearchField(
    query: String,
    catalogSize: Int,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    focusField: Boolean = false,
    onFieldFocused: () -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    // Y lands here ready to type: the field takes focus and the keyboard comes up, in one press.
    LaunchedEffect(focusField) {
        if (focusField) {
            fieldFocus.requestFocus()
            keyboard?.show()
            onFieldFocused()
        }
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .crateFocus(shape = shape, scaleOnFocus = 1f)
            .height(54.dp)
            .clip(shape)
            .background(if (focused) CrateColors.SurfaceHigh else CrateColors.SurfaceRaised)
            .padding(start = 20.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = CrateColors.TextSecondary, modifier = Modifier.size(26.dp))
        // The caret is tracked here so the D-pad knows when it's at an end and can leave the field.
        var field by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
        val shown = if (field.text == query) field else TextFieldValue(query, TextRange(query.length))
        BasicTextField(
            value = shown,
            onValueChange = { field = it; if (it.text != query) onQueryChange(it.text) },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleLarge.copy(color = CrateColors.Text),
            cursorBrush = SolidColor(CrateColors.Focus),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch(); keyboard?.hide() }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(fieldFocus)
                .onFocusChanged { focused = it.isFocused }
                .dpadLeavesTextField(text = { shown.text }, selection = { shown.selection })
                .semantics { contentDescription = "Search games" },
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            if (catalogSize > 0) "Search %,d games".format(catalogSize) else "Search games",
                            style = MaterialTheme.typography.titleLarge,
                            color = CrateColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            CrateIconButton(icon = Icons.Rounded.Close, label = "Clear search", onClick = onClear)
        } else {
            Text("Enter to search", style = MaterialTheme.typography.labelMedium, color = CrateColors.TextTertiary, modifier = Modifier.padding(end = 14.dp))
        }
    }
}

@Composable
private fun Recent(recent: List<String>, onRecent: (String) -> Unit, onClear: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Recent", Modifier.padding(horizontal = Edge))
        ShelfScroll(edge = Edge) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = Edge, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(recent, key = { it }) { q ->
                    FilterPill(label = q, count = null, onClick = { onRecent(q) }, role = Role.Button, a11yLabel = "Search for $q")
                }
                item(key = "clear") {
                    FilterPill(label = "Clear history", count = null, onClick = onClear, role = Role.Button)
                }
            }
        }
    }
}

@Composable
private fun StartHint(state: SearchUiState, modifier: Modifier = Modifier) {
    val systems = state.availablePlatforms.size
    Column(modifier.widthIn(max = 620.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            buildString {
                append("%,d games".format(state.catalogSize))
                if (systems > 1) append(" across $systems systems")
                append(".")
            },
            style = MaterialTheme.typography.titleMedium,
            color = CrateColors.Text,
        )
        Text(
            "Type a name and press Enter, or pick a system or genre to browse. Can't find something? You can search the download sources too.",
            style = MaterialTheme.typography.bodyMedium,
            color = CrateColors.TextSecondary,
        )
    }
}

@Composable
private fun ResultStatus(state: SearchUiState, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.searching) {
            CircularProgressIndicator(color = CrateColors.Focus, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Text("Searching…", style = MaterialTheme.typography.titleMedium, color = CrateColors.TextSecondary)
            return@Row
        }
        val n = state.results.size
        val scope = buildList {
            state.selectedPlatform?.let { add("on ${it.displayName}") }
            state.selectedGenre?.let { add("in $it") }
        }.joinToString(" ")
        val text = when {
            n == 0 && state.collections.isEmpty() -> buildString {
                append("Nothing in the catalog")
                if (state.submittedQuery.isNotBlank()) append(" for “${state.submittedQuery}”")
                if (scope.isNotEmpty()) append(" ").append(scope)
            }
            else -> buildString {
                append(if (n >= 120) "Top 120 games" else "$n game${if (n == 1) "" else "s"}")
                if (state.submittedQuery.isNotBlank()) append(" for “${state.submittedQuery}”")
                if (scope.isNotEmpty()) append(" ").append(scope)
            }
        }
        Text(text, style = MaterialTheme.typography.titleMedium, color = CrateColors.Text, modifier = Modifier.semantics { heading() })
    }
}

/** Escalation for anything the catalog doesn't list: an explicit, user-triggered source search. */
@Composable
private fun SourceSearch(query: String, live: LiveSearchState, onSearchSources: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        when (live) {
            LiveSearchState.Loading -> {
                CircularProgressIndicator(color = CrateColors.Focus, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Text("Searching the sources…", style = MaterialTheme.typography.bodyMedium, color = CrateColors.TextSecondary)
            }
            is LiveSearchState.Loaded -> Unit
            else -> {
                CrateButton(
                    text = if (live == LiveSearchState.Error) "Try the sources again" else "Search sources for “$query”",
                    icon = if (live == LiveSearchState.Error) Icons.Rounded.Refresh else Icons.Rounded.TravelExplore,
                    onClick = onSearchSources,
                )
                val note = when (live) {
                    LiveSearchState.Empty -> "The sources had nothing more for this."
                    LiveSearchState.Error -> "Couldn't reach the sources. Check your connection."
                    else -> "Looks beyond the catalog, straight at the download sites."
                }
                Text(note, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun SyncBanner(sync: SwitchSyncState, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CrateColors.Surface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (sync) {
            is SwitchSyncState.Updating -> {
                CircularProgressIndicator(color = CrateColors.Focus, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Text("Updating the Switch library — new games will appear as it finishes.", style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary)
            }
            is SwitchSyncState.Failed -> {
                Text(sync.message, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary, modifier = Modifier.weight(1f))
                CrateButton(text = "Retry", icon = Icons.Rounded.Refresh, onClick = onRetry)
            }
            else -> Unit
        }
    }
}

/** A collection match, compact so games stay above the fold: covers, name, "Collection · N games". */
@Composable
private fun CollectionTile(collection: GameCollection, onClick: () -> Unit, onFocused: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .width(300.dp)
            .height(68.dp)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .crateFocus(shape = shape, interactionSource = interaction)
            .clip(shape)
            .background(CrateColors.Surface)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${collection.name} collection, ${collection.size} games" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverStrip(collection.coverArtUrls.take(2), Modifier.width(108.dp).fillMaxHeight())
        Column(Modifier.padding(horizontal = 14.dp)) {
            Text(collection.name, style = MaterialTheme.typography.titleSmall, color = CrateColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Collection · ${collection.size} games", style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary)
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (text == "Recent") Icon(Icons.Rounded.History, null, tint = CrateColors.TextSecondary, modifier = Modifier.size(16.dp))
        Text(
            text.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
            color = CrateColors.TextSecondary,
            modifier = Modifier.semantics { heading() },
        )
    }
}
