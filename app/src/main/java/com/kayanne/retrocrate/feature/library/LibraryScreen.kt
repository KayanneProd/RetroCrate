package com.kayanne.retrocrate.feature.library

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.style
import com.kayanne.retrocrate.core.ui.AmbientBackdrop
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.GameCapsule
import com.kayanne.retrocrate.core.ui.crateFocus
import com.kayanne.retrocrate.core.ui.packShelfRows
import com.kayanne.retrocrate.core.ui.CoverStrip
import com.kayanne.retrocrate.feature.browse.SeriesProgress
import androidx.compose.foundation.layout.width
import androidx.compose.ui.focus.onFocusChanged
import com.kayanne.retrocrate.domain.model.Game
import com.kayanne.retrocrate.domain.model.Platform

enum class LibraryTab(val label: String) { ON_DEVICE("On device"), WISHLIST("Wishlist"), COLLECTIONS("Collections") }
enum class LibrarySort(val label: String) { RECENT("Recently added"), TITLE("A–Z") }

private val ShelfHeight = 140.dp
private val ShelfGap = 20.dp
private val Edge = 40.dp

@Composable
fun LibraryScreen(
    contentPadding: PaddingValues,
    onOpenGame: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenCollection: (String) -> Unit,
    onBrowseCollections: () -> Unit,
    viewModel: LibraryViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(LibraryTab.ON_DEVICE) }
    var platform by rememberSaveable { mutableStateOf<Platform?>(null) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENT) }

    LaunchedEffect(uiState.configuredPlatforms) { viewModel.refresh(context) }

    LibraryContent(
        state = uiState,
        tab = tab,
        onTab = { tab = it; platform = null },
        platform = platform,
        onPlatform = { platform = it },
        sort = sort,
        onSort = { sort = it },
        contentPadding = contentPadding,
        onOpenGame = onOpenGame,
        onOpenFile = { file ->
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(file.uri), "application/octet-stream")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(Intent.createChooser(intent, "Open with")) }
        },
        onOpenSettings = onOpenSettings,
        onOpenHome = onOpenHome,
        onOpenCollection = onOpenCollection,
        onBrowseCollections = onBrowseCollections,
    )
}

/** Stateless body, internal so the render test can draw it with sample data. */
@Composable
internal fun LibraryContent(
    state: LibraryUiState,
    tab: LibraryTab,
    onTab: (LibraryTab) -> Unit,
    platform: Platform?,
    onPlatform: (Platform?) -> Unit,
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
    contentPadding: PaddingValues,
    onOpenGame: (String) -> Unit,
    onOpenFile: (LibraryFile) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenCollection: (String) -> Unit = {},
    onBrowseCollections: () -> Unit = {},
) {
    // (game, when it joined this list) — one shape for both tabs so sort and filter are shared.
    val all: List<Pair<Game, Long>> = when (tab) {
        LibraryTab.ON_DEVICE -> state.onDevice.map { it.game to it.addedAt }
        LibraryTab.WISHLIST -> state.wishlist.mapIndexed { i, g -> g to -i.toLong() } // already newest-first
        LibraryTab.COLLECTIONS -> emptyList()
    }
    val platforms = all.groupingBy { it.first.platform }.eachCount().entries.sortedByDescending { it.value }
    val activePlatform = platform?.takeIf { p -> platforms.any { it.key == p } }
    val shown = all
        .filter { activePlatform == null || it.first.platform == activePlatform }
        .let { list ->
            when (sort) {
                LibrarySort.RECENT -> list.sortedByDescending { it.second }
                LibrarySort.TITLE -> list.sortedBy { it.first.title.lowercase() }
            }
        }
        .map { it.first }
    val otherFiles = if (tab == LibraryTab.ON_DEVICE) {
        state.otherFiles.filter { activePlatform == null || it.platform == activePlatform }
    } else emptyList()

    var focusedArt by remember { mutableStateOf<String?>(null) }
    val layoutDirection = LocalLayoutDirection.current

    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(imageUrl = focusedArt, sharp = false)

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val shelfWidth = maxWidth - Edge * 2 -
                contentPadding.calculateStartPadding(layoutDirection) - contentPadding.calculateEndPadding(layoutDirection)
            val rows = remember(shown, shelfWidth) { packShelfRows(shown, ShelfHeight, ShelfGap, shelfWidth) }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = contentPadding.calculateStartPadding(layoutDirection),
                    end = contentPadding.calculateEndPadding(layoutDirection),
                    top = contentPadding.calculateTopPadding() + 16.dp,
                    bottom = contentPadding.calculateBottomPadding() + 72.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(ShelfGap),
            ) {
                item(key = "header") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Edge),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LibraryTab.entries.forEach { t ->
                            val count = when (t) {
                                LibraryTab.ON_DEVICE -> state.onDevice.size
                                LibraryTab.WISHLIST -> state.wishlist.size
                                LibraryTab.COLLECTIONS -> state.collections.size
                            }
                            TabPill(t.label, count, selected = t == tab, onClick = { onTab(t) })
                        }
                        Spacer(Modifier.weight(1f))
                        if (all.size > 1) {
                            SortControl(sort, onClick = { onSort(LibrarySort.entries[(sort.ordinal + 1) % LibrarySort.entries.size]) })
                        }
                    }
                }
                if (platforms.size > 1) {
                    item(key = "platforms") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = Edge, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilterPill("All", all.size, null, selected = activePlatform == null, onClick = { onPlatform(null) })
                            platforms.forEach { (p, n) ->
                                FilterPill(p.style.short, n, p.style.accent, selected = p == activePlatform, onClick = { onPlatform(p) }, a11yLabel = p.displayName)
                            }
                        }
                    }
                }

                if (tab == LibraryTab.COLLECTIONS) {
                    if (state.collections.isEmpty()) {
                        item(key = "empty-collections") { EmptyCollections(onBrowseCollections) }
                    }
                    val perRow = ((shelfWidth + ShelfGap) / (CollectionCardWidth + ShelfGap)).toInt().coerceAtLeast(1)
                    items(state.collections.chunked(perRow), key = { row -> row.joinToString("|") { it.collection.id } }) { row ->
                        Row(Modifier.padding(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(ShelfGap)) {
                            row.forEach { saved ->
                                SavedCollectionCard(
                                    saved = saved,
                                    onClick = { onOpenCollection(saved.collection.id) },
                                    onFocused = { focusedArt = saved.collection.coverArtUrls.firstOrNull() },
                                )
                            }
                        }
                    }
                } else if (shown.isEmpty() && otherFiles.isEmpty()) {
                    item(key = "empty") { EmptyShelf(tab, state, onOpenSettings, onOpenHome) }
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
                if (otherFiles.isNotEmpty()) {
                    item(key = "other-header") {
                        Column(Modifier.padding(start = Edge, end = Edge, top = 12.dp)) {
                            Text(
                                "Other files in your folders",
                                style = MaterialTheme.typography.titleMedium,
                                color = CrateColors.Text,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                "Things RetroCrate didn't download, or can't match to a game.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CrateColors.TextSecondary,
                            )
                        }
                    }
                    items(otherFiles, key = { it.uri }) { file ->
                        FileRow(file, onClick = { onOpenFile(file) }, modifier = Modifier.padding(horizontal = Edge))
                    }
                }
            }
        }
    }
}

@Composable
private fun TabPill(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    // Selected is a solid light pill (shape + fill, not colour alone); text inverts for 17:1.
    val fg = if (selected) CrateColors.Bg else CrateColors.TextSecondary
    Row(
        modifier = Modifier
            .crateFocus(shape = CircleShape, interactionSource = interaction, scaleOnFocus = 1.04f)
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (selected) CrateColors.Text else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = "$label, $count games"
            }
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = fg)
        Text(count.toString(), style = MaterialTheme.typography.titleSmall, color = if (selected) CrateColors.Bg.copy(alpha = 0.7f) else CrateColors.TextTertiary)
    }
}

@Composable
private fun FilterPill(
    label: String,
    count: Int,
    accent: Color?,
    selected: Boolean,
    onClick: () -> Unit,
    a11yLabel: String = label,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .crateFocus(shape = CircleShape, interactionSource = interaction, scaleOnFocus = 1.04f)
            .height(40.dp)
            .clip(CircleShape)
            .background(if (selected) CrateColors.SurfaceHigh else CrateColors.Surface.copy(alpha = 0.8f))
            .then(if (selected) Modifier.border(1.5.dp, CrateColors.Text, CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = "$a11yLabel, $count"
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (accent != null) Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) CrateColors.Text else CrateColors.TextSecondary)
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = CrateColors.TextTertiary)
    }
}

@Composable
private fun SortControl(sort: LibrarySort, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .crateFocus(shape = CircleShape, interactionSource = interaction, scaleOnFocus = 1.04f)
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "Sort"
                stateDescription = sort.label
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.Sort, null, tint = CrateColors.TextSecondary, modifier = Modifier.size(22.dp))
        Text(sort.label, style = MaterialTheme.typography.titleSmall, color = CrateColors.TextSecondary)
    }
}

@Composable
private fun FileRow(file: LibraryFile, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .crateFocus(interactionSource = interaction, scaleOnFocus = 1.01f)
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CrateColors.Surface)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(file.platform.style.accent))
        Text(
            file.name,
            style = MaterialTheme.typography.bodyMedium,
            color = CrateColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${file.platform.style.short} · ${formatSize(file.sizeBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = CrateColors.TextSecondary,
        )
        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = CrateColors.TextSecondary, modifier = Modifier.size(20.dp))
    }
}

private val CollectionCardWidth = 272.dp

/** A saved series: cover collage, name, and how much of it is on your device. */
@Composable
private fun SavedCollectionCard(saved: SavedCollection, onClick: () -> Unit, onFocused: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .width(CollectionCardWidth)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .crateFocus(interactionSource = interaction, shape = RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(CrateColors.Surface)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        CoverStrip(saved.collection.coverArtUrls.take(3), Modifier.fillMaxWidth().height(128.dp))
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                saved.collection.name,
                style = MaterialTheme.typography.titleMedium,
                color = CrateColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SeriesProgress(saved.owned, saved.total)
        }
    }
}

@Composable
private fun EmptyCollections(onBrowseCollections: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("No saved collections", style = MaterialTheme.typography.headlineSmall, color = CrateColors.Text)
        Text(
            "Working through a series? Save its collection and it lives here, showing how much of it you have.",
            style = MaterialTheme.typography.bodyMedium,
            color = CrateColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 460.dp),
        )
        Spacer(Modifier.height(6.dp))
        CrateButton(text = "Browse collections", onClick = onBrowseCollections)
    }
}

@Composable
private fun EmptyShelf(tab: LibraryTab, state: LibraryUiState, onOpenSettings: () -> Unit, onOpenHome: () -> Unit) {
    val (title, body, action) = when {
        tab == LibraryTab.WISHLIST -> Triple(
            "Nothing on your wishlist",
            "Press X on any game page to save it for later.",
            "Browse the store" to onOpenHome,
        )
        state.configuredPlatforms.isEmpty() -> Triple(
            "Nothing installed yet",
            "Choose where each system's games are saved, then install something. It'll be ready for your launcher.",
            "Choose folders" to onOpenSettings,
        )
        !state.scanned -> Triple("Checking your folders…", "", null)
        else -> Triple(
            "Nothing installed yet",
            "Games you install land here, ready for your launcher.",
            "Browse the store" to onOpenHome,
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = CrateColors.Text, textAlign = TextAlign.Center)
        if (body.isNotEmpty()) {
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = CrateColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 460.dp),
            )
        }
        if (action != null) {
            Spacer(Modifier.height(6.dp))
            CrateButton(text = action.first, onClick = action.second)
        }
    }
}

private fun formatSize(bytes: Long): String {
    val mb = bytes / 1024.0 / 1024.0
    return when {
        mb < 1.0 -> "${bytes / 1024} KB"
        mb < 1024.0 -> "%.1f MB".format(mb)
        else -> "%.2f GB".format(mb / 1024.0)
    }
}
