package com.kayanne.retrocrate.navigation

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.kayanne.retrocrate.core.ui.LocalTopBarFocused
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.ui.opticalCenter
import com.kayanne.retrocrate.core.ui.ButtonGlyph
import com.kayanne.retrocrate.core.ui.ControllerHints
import com.kayanne.retrocrate.core.ui.Hint
import com.kayanne.retrocrate.core.ui.StatusCluster
import com.kayanne.retrocrate.core.ui.UiSounds
import com.kayanne.retrocrate.core.ui.crateFocus
import com.kayanne.retrocrate.data.download.DownloadCoordinator
import com.kayanne.retrocrate.data.repository.GameCatalogRepository
import com.kayanne.retrocrate.domain.model.DownloadState
import com.kayanne.retrocrate.feature.browse.BrowseScreen
import com.kayanne.retrocrate.feature.collections.CollectionsScreen
import com.kayanne.retrocrate.feature.detail.GameDetailScreen
import com.kayanne.retrocrate.feature.downloads.DownloadsScreen
import com.kayanne.retrocrate.feature.home.HomeScreen
import com.kayanne.retrocrate.feature.library.LibraryScreen
import com.kayanne.retrocrate.feature.search.SearchScreen
import com.kayanne.retrocrate.feature.settings.SettingsScreen

private val TopBarHeight = 56.dp
private val HintBarHeight = 40.dp

@Composable
fun RetroCrateApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val topLevel = currentDestination.topLevel()

    DownloadChimes()
    // Set by the Y shortcut, cleared by Search once its field has focus.
    var focusSearchField by remember { mutableStateOf(false) }

    AppChrome(
        topLevel = topLevel,
        onNavigateTop = { navController.navigateTopLevel(it) },
        onSearchShortcut = {
            focusSearchField = true
            navController.navigateTopLevel(TopLevelDestination.SEARCH)
        },
        onOpenDownloads = { navController.navigate(DownloadsRoute) },
    ) { contentPadding ->
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            modifier = Modifier.fillMaxSize(),
        ) {
            composable<HomeRoute> {
                HomeScreen(
                    contentPadding = contentPadding,
                    onOpenGame = { gameId -> navController.navigate(GameDetailRoute(gameId)) },
                    onInstallGame = { gameId -> navController.navigate(GameDetailRoute(gameId, install = true)) },
                    onOpenBrowse = { kind, value -> navController.navigate(BrowseRoute(kind, value)) },
                    onOpenCollections = { navController.navigate(CollectionsRoute) },
                )
            }
            composable<BrowseRoute> {
                BrowseScreen(
                    onBack = { navController.popBackStack() },
                    onOpenGame = { gameId -> navController.navigate(GameDetailRoute(gameId)) },
                )
            }
            composable<CollectionsRoute> {
                CollectionsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenCollection = { keyword -> navController.navigate(BrowseRoute("collection", keyword)) },
                )
            }
            composable<LibraryRoute> {
                LibraryScreen(
                    contentPadding = contentPadding,
                    onOpenGame = { gameId -> navController.navigate(GameDetailRoute(gameId)) },
                    onOpenSettings = { navController.navigateTopLevel(TopLevelDestination.SETTINGS) },
                    onOpenHome = { navController.navigateTopLevel(TopLevelDestination.HOME) },
                    onOpenCollection = { id -> navController.navigate(BrowseRoute("collection", id)) },
                    onBrowseCollections = { navController.navigate(CollectionsRoute) },
                )
            }
            composable<SearchRoute> {
                SearchScreen(
                    contentPadding = contentPadding,
                    onOpenGame = { gameId -> navController.navigate(GameDetailRoute(gameId)) },
                    onOpenCollection = { keyword -> navController.navigate(BrowseRoute("collection", keyword)) },
                    focusField = focusSearchField,
                    onFieldFocused = { focusSearchField = false },
                )
            }
            composable<SettingsRoute> {
                SettingsScreen(contentPadding = contentPadding)
            }
            composable<DownloadsRoute> {
                DownloadsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenGame = { id, install -> navController.navigate(GameDetailRoute(id, install)) },
                )
            }
            composable<GameDetailRoute> {
                GameDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDownloads = { navController.navigate(DownloadsRoute) },
                )
            }
        }

    }
}

/**
 * The app frame around every screen: the top bar and controller hints on top-level screens, and
 * the controller shortcuts and navigation sounds for all of them. [content] gets the padding that
 * keeps it clear of the bars. Separate from the NavHost so tests can render it around a screen.
 */
@Composable
internal fun AppChrome(
    topLevel: TopLevelDestination?,
    onNavigateTop: (TopLevelDestination) -> Unit,
    onOpenDownloads: () -> Unit,
    onSearchShortcut: () -> Unit = { onNavigateTop(TopLevelDestination.SEARCH) },
    content: @Composable (PaddingValues) -> Unit,
) {
    // Top-level screens draw under the (translucent) top bar so the backdrop runs edge to edge;
    // this padding tells them where their content starts — and where the hint bar begins.
    val statusTop = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val contentPadding = PaddingValues(top = statusTop + TopBarHeight, bottom = navBottom + HintBarHeight)
    var topBarFocused by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CrateColors.Bg)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = event.key.nativeKeyCode
                val firstPress = event.nativeKeyEvent.repeatCount == 0
                // Navigation sounds — observe only, never consume.
                when (code) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                    -> UiSounds.onNavigate()
                    AndroidKeyEvent.KEYCODE_BUTTON_A, AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER,
                    -> if (firstPress) UiSounds.play(UiSounds.Sound.Select)
                    AndroidKeyEvent.KEYCODE_BUTTON_B, AndroidKeyEvent.KEYCODE_BACK,
                    -> if (firstPress) UiSounds.play(UiSounds.Sound.Back)
                }
                // Shoulder buttons switch tabs; Y jumps to Search — DESIGN.md §1 Usability.
                if (topLevel == null || !firstPress) return@onPreviewKeyEvent false
                val tabs = TopLevelDestination.entries
                when (code) {
                    AndroidKeyEvent.KEYCODE_BUTTON_L1 -> onNavigateTop(tabs[(topLevel.ordinal - 1 + tabs.size) % tabs.size])
                    AndroidKeyEvent.KEYCODE_BUTTON_R1 -> onNavigateTop(tabs[(topLevel.ordinal + 1) % tabs.size])
                    AndroidKeyEvent.KEYCODE_BUTTON_Y -> onSearchShortcut()
                    else -> return@onPreviewKeyEvent false
                }
                UiSounds.play(UiSounds.Sound.Tab)
                true
            },
    ) {
        CompositionLocalProvider(LocalTopBarFocused provides topBarFocused) {
            content(contentPadding)
        }

        if (topLevel != null) {
            CrateTopBar(
                current = topLevel,
                onNavigate = onNavigateTop,
                onOpenDownloads = onOpenDownloads,
                modifier = Modifier.align(Alignment.TopStart).onFocusChanged { topBarFocused = it.hasFocus },
            )
            ControllerHints(
                hints = listOf(Hint("A", "Select"), Hint("Y", "Search"), Hint("L1", "Prev tab"), Hint("R1", "Next tab")),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            )
        }
    }
}

/** The payoff moment: a chime when a download lands on the device, a low tone when one fails. */
@Composable
private fun DownloadChimes() {
    LaunchedEffect(Unit) {
        var previous = DownloadCoordinator.downloads.value
        DownloadCoordinator.downloads.collect { now ->
            now.forEach { (id, state) ->
                val before = previous[id]
                if (state is DownloadState.Completed && before !is DownloadState.Completed && before != null) {
                    UiSounds.play(UiSounds.Sound.Complete)
                } else if (state is DownloadState.Failed && before !is DownloadState.Failed && before != null) {
                    UiSounds.play(UiSounds.Sound.Error)
                }
            }
            previous = now
        }
    }
}

private fun NavHostController.navigateTopLevel(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(graph.startDestinationId) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
internal fun CrateTopBar(
    current: TopLevelDestination,
    onNavigate: (TopLevelDestination) -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(CrateColors.Bg.copy(alpha = 0.92f), CrateColors.Bg.copy(alpha = 0f))))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .height(TopBarHeight)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Wordmark()
        Spacer(Modifier.width(24.dp))
        ButtonGlyph("L1")
        Row(Modifier.selectableGroup().padding(horizontal = 6.dp)) {
            TopLevelDestination.entries.forEach { destination ->
                TopTab(destination.label, selected = destination == current, onClick = { onNavigate(destination) })
            }
        }
        ButtonGlyph("R1")
        Spacer(Modifier.weight(1f))
        StatusCluster()
        Spacer(Modifier.width(16.dp))
        DownloadPill(onClick = onOpenDownloads)
    }
}

@Composable
private fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // The crate mark: a lidded box in the focus color. Decorative — the wordmark is read instead.
        Box(
            Modifier
                .size(width = 22.dp, height = 18.dp)
                .drawBehind {
                    val r = CornerRadius(3.dp.toPx())
                    drawRoundRect(CrateColors.Focus, cornerRadius = r)
                    drawRoundRect(CrateColors.Text.copy(alpha = 0.55f), size = Size(size.width, size.height * 0.33f), cornerRadius = r)
                    drawRoundRect(
                        CrateColors.Bg,
                        topLeft = Offset(size.width * 0.33f, size.height * 0.52f),
                        size = Size(size.width * 0.34f, size.height * 0.2f),
                        cornerRadius = CornerRadius(size.height),
                    )
                },
        )
        Text(
            "RETROCRATE",
            modifier = Modifier.opticalCenter(MaterialTheme.typography.labelLarge),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.6.sp,
            color = CrateColors.Text,
        )
    }
}

@Composable
private fun TopTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .height(48.dp)
            .crateFocus(shape = RoundedCornerShape(12.dp), interactionSource = interaction, scaleOnFocus = 1.04f)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .drawBehind {
                // Selected underline, inset to the label. Drawn, so it can't affect the tab's size.
                if (selected) {
                    val inset = 14.dp.toPx()
                    val h = 3.dp.toPx()
                    drawRoundRect(
                        CrateColors.Focus,
                        topLeft = Offset(inset, size.height - 7.dp.toPx() - h),
                        size = Size(size.width - inset * 2, h),
                        cornerRadius = CornerRadius(h),
                    )
                }
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) CrateColors.Text else CrateColors.TextSecondary,
            modifier = Modifier.opticalCenter(MaterialTheme.typography.titleSmall),
        )
    }
}

/**
 * Live download status that doubles as the way into Downloads. Shows the active game and percent
 * with a ring; when idle it's a quiet download icon.
 */
@Composable
private fun DownloadPill(onClick: () -> Unit) {
    val downloads by DownloadCoordinator.downloads.collectAsStateWithLifecycle()
    val active = downloads.entries.firstOrNull { it.value is DownloadState.InProgress }
        ?: downloads.entries.firstOrNull { it.value is DownloadState.Preparing }
        ?: downloads.entries.firstOrNull { it.value is DownloadState.Queued }
    val queued = downloads.values.count { it is DownloadState.Queued || it is DownloadState.InProgress || it is DownloadState.Preparing }
    val game by remember(active?.key) {
        active?.key?.let { GameCatalogRepository.observeGame(com.kayanne.retrocrate.data.download.DownloadKeys.gameId(it)) }
            ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsStateWithLifecycle(null)

    val progress: Float? = when (val s = active?.value) {
        is DownloadState.InProgress -> s.bytesTotal?.takeIf { it > 0 }?.let { s.bytesDone.toFloat() / it }
        is DownloadState.Preparing -> s.progress
        else -> null
    }
    val status = when (active?.value) {
        is DownloadState.InProgress -> progress?.let { "${(it * 100).toInt()}%" } ?: "Downloading"
        is DownloadState.Preparing -> "Preparing"
        is DownloadState.Queued -> "Queued"
        else -> null
    }
    val label = if (active == null) "Downloads" else listOfNotNull(game?.title, status).joinToString(" · ")
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .crateFocus(shape = CircleShape, interactionSource = interaction, scaleOnFocus = 1.04f)
            .height(40.dp)
            .clip(CircleShape)
            .background(CrateColors.SurfaceRaised.copy(alpha = 0.9f))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (active == null) "Downloads" else "Downloads: $label, $queued active" }
            .padding(start = 10.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (active != null) {
                if (progress != null) {
                    CircularProgressIndicator(
                        progress = { progress },
                        color = CrateColors.GoLight,
                        trackColor = CrateColors.SurfaceHigh,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    CircularProgressIndicator(color = CrateColors.GoLight, trackColor = CrateColors.SurfaceHigh, strokeWidth = 3.dp, modifier = Modifier.size(20.dp))
                }
            } else {
                Icon(Icons.Rounded.Download, null, tint = CrateColors.TextSecondary, modifier = Modifier.size(20.dp))
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = CrateColors.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(IntrinsicLabelWidth(label)).opticalCenter(MaterialTheme.typography.labelMedium),
        )
    }
}

// Cap the pill so a long title can't push the tabs off a 6" screen; short labels stay snug.
private fun IntrinsicLabelWidth(label: String) = (label.length * 7.5f).coerceIn(60f, 170f).dp

private fun NavDestination?.topLevel(): TopLevelDestination? {
    if (this == null) return null
    return TopLevelDestination.entries.firstOrNull { dest -> hierarchy.any { it.hasRoute(dest.route::class) } }
}
