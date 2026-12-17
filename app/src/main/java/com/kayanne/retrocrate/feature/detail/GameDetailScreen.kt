package com.kayanne.retrocrate.feature.detail

import com.kayanne.retrocrate.core.ui.scrollsToEndOnDown
import com.kayanne.retrocrate.core.ui.scrollsToTopOnFocus
import android.net.Uri
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.allowHardware
import coil3.BitmapImage
import androidx.compose.ui.graphics.painter.ColorPainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.crateSpring
import com.kayanne.retrocrate.core.designsystem.style
import com.kayanne.retrocrate.core.ui.AmbientBackdrop
import com.kayanne.retrocrate.core.ui.BackButton
import com.kayanne.retrocrate.core.ui.BoxArt
import com.kayanne.retrocrate.core.ui.ButtonGlyph
import com.kayanne.retrocrate.core.ui.ControllerHints
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.CrateButtonStyle
import com.kayanne.retrocrate.core.ui.CrateIconButton
import com.kayanne.retrocrate.core.ui.EmptyState
import com.kayanne.retrocrate.core.ui.GameMeta
import com.kayanne.retrocrate.core.ui.Hint
import com.kayanne.retrocrate.core.ui.PlatformChip
import com.kayanne.retrocrate.core.ui.UiSounds
import com.kayanne.retrocrate.core.ui.crateFocus
import com.kayanne.retrocrate.data.persistence.SettingsStore
import com.kayanne.retrocrate.domain.model.DownloadState
import com.kayanne.retrocrate.domain.model.Game
import kotlinx.coroutines.launch

/**
 * The game page — the store's product page. One primary action (Install, the green button), with
 * the download's whole life shown inside it: queued → preparing → progress → "On your device".
 * Backdrop is the game's own screen. X toggles the wishlist; B goes back.
 */
@Composable
fun GameDetailScreen(
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    viewModel: GameDetailViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val picker by viewModel.picker.collectAsStateWithLifecycle()
    val isWishlisted by viewModel.isWishlisted.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val pageScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Index of the screenshot being viewed fullscreen (null = viewer closed).
    var screenshotViewerIndex by remember { mutableStateOf<Int?>(null) }

    // SAF folder picker — launched when Install is pressed for a platform that has no folder
    // configured yet. Saves the picked URI as that platform's folder, then starts the install.
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri != null) {
            val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            scope.launch {
                val game = (uiState as? GameDetailUiState.Loaded)?.game
                if (game != null) {
                    SettingsStore.setPlatformFolder(game.platform, uri.toString())
                    viewModel.onDownloadClicked()
                }
            }
        }
    }

    // Install: ask for the platform's folder first if it has none, then open the source picker.
    val startInstall: (Game) -> Unit = { game ->
        scope.launch {
            val storedUri = SettingsStore.folderFor(game.platform)
            if (storedUri.isNullOrBlank()) folderPicker.launch(null) else viewModel.onDownloadClicked()
        }
    }
    val loadedGame = (uiState as? GameDetailUiState.Loaded)?.game
    LaunchedEffect(loadedGame?.id) {
        if (loadedGame != null && viewModel.consumeAutoInstall()) startInstall(loadedGame)
    }

    // Failures get a snackbar with the specific reason (success shows in the button itself).
    LaunchedEffect(uiState) {
        val download = (uiState as? GameDetailUiState.Loaded)?.downloadState
        if (download is DownloadState.Failed) snackbarHostState.showSnackbar(download.reason)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CrateColors.Bg)
            .onPreviewKeyEvent { event ->
                // X = wishlist, as the hint bar says. Only when no sheet or dialog is on top.
                if (event.type == KeyEventType.KeyDown &&
                    event.key.nativeKeyCode == AndroidKeyEvent.KEYCODE_BUTTON_X &&
                    loadedGame != null && picker is DownloadPicker.Hidden
                ) {
                    UiSounds.play(UiSounds.Sound.Select)
                    viewModel.onToggleWishlist()
                    true
                } else {
                    false
                }
            },
    ) {
        when (val state = uiState) {
            GameDetailUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = CrateColors.Focus)
            }
            is GameDetailUiState.NotFound -> EmptyState(
                title = "Game not found",
                description = "We couldn't find game \"${state.gameId}\" in the catalog.",
            )
            is GameDetailUiState.Error -> EmptyState(
                title = "Couldn't load the catalog",
                description = state.message,
            )
            is GameDetailUiState.Loaded -> GamePage(
                state = state,
                isWishlisted = isWishlisted,
                onInstall = { startInstall(state.game) },
                onStop = viewModel::onCancelDownload,
                onToggleWishlist = viewModel::onToggleWishlist,
                onOpenDownloads = onOpenDownloads,
                onOpenUrl = { url ->
                    runCatching {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)))
                    }
                },
                onScreenshotClick = { index -> screenshotViewerIndex = index },
                onScreenshotUnusable = viewModel::onScreenshotUnusable,
                onMoreDownloads = viewModel::onMoreDownloads,
                onCancelExtra = viewModel::onCancelExtra,
                pageScroll = pageScroll,
            )
        }

        BackButton(onBack = onBack, modifier = Modifier.align(Alignment.TopStart).scrollsToTopOnFocus(pageScroll))
        ControllerHints(
            hints = listOf(Hint("A", "Select"), Hint("X", if (isWishlisted) "Unwishlist" else "Wishlist"), Hint("B", "Back")),
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars),
        )
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp))
    }

    DownloadSourceSheet(
        state = picker,
        onAuto = { viewModel.onAuto(context) },
        onSourceSelected = viewModel::onSourceSelected,
        onCandidateSelected = { viewModel.onCandidateSelected(it, context) },
        onNxbrewGameSelected = viewModel::onNxbrewGameSelected,
        onNxbrewFileSelected = viewModel::onNxbrewFileSelected,
        onAvailabilitySelected = viewModel::onAvailabilitySelected,
        onTestSpeeds = viewModel::onTestSpeeds,
        onBack = viewModel::onBackToSources,
        onBackFromFiles = viewModel::onBackFromNxbrewFiles,
        onDismiss = viewModel::onDismissPicker,
        gameTitle = loadedGame?.title,
    )

    (picker as? DownloadPicker.Unlock)?.let { unlock ->
        // Keyed on the link so each volume's ad page gets a fresh WebView.
        androidx.compose.runtime.key(unlock.current) {
            LinkUnlockDialog(
                shortenerUrl = unlock.current,
                step = unlock.step,
                steps = unlock.steps,
                onCaptured = { url -> viewModel.onHosterCaptured(url, context) },
                onDismiss = viewModel::onUnlockCancelled,
            )
        }
    }

    (picker as? DownloadPicker.WebPage)?.let { page ->
        SourcePageDialog(
            pageUrl = page.pageUrl,
            sourceName = page.candidate.sourceName,
            onDownload = { url, headers -> viewModel.onWebPageDownload(url, headers, context) },
            onDismiss = viewModel::onBackToSources,
        )
    }

    val loaded = uiState as? GameDetailUiState.Loaded
    val viewerIndex = screenshotViewerIndex
    if (viewerIndex != null && loaded != null && loaded.screenshots.isNotEmpty()) {
        ScreenshotViewer(
            screenshots = loaded.screenshots,
            initialIndex = viewerIndex.coerceIn(0, loaded.screenshots.lastIndex),
            title = loaded.game.title,
            onDismiss = { screenshotViewerIndex = null },
        )
    }
}

/** The page body. Internal so the screenshot render test can draw it without a ViewModel. */
@Composable
internal fun GamePage(
    state: GameDetailUiState.Loaded,
    isWishlisted: Boolean,
    onInstall: () -> Unit,
    onStop: () -> Unit,
    onToggleWishlist: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onScreenshotClick: (Int) -> Unit,
    onScreenshotUnusable: (String) -> Unit = {},
    pageScroll: ScrollState = rememberScrollState(),
    onMoreDownloads: () -> Unit = {},
    onCancelExtra: (String) -> Unit = {},
) {
    val game = state.game
    val installFocus = remember { FocusRequester() }
    // Controller users land on the primary action.
    LaunchedEffect(game.id) { runCatching { installFocus.requestFocus() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The box art scales with the screen's height (a third of it, at most 150dp), so a short
        // phone screen still shows the Install button without scrolling.
        val artHeight = minOf(150.dp, maxHeight * 0.32f)
        // The first shot is usually the title screen: the most iconic, least HUD noise.
        val backdrop = state.screenshots.firstOrNull() ?: game.heroArtUrl
        AmbientBackdrop(imageUrl = backdrop ?: game.boxArtUrl, sharp = backdrop != null)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                // The scroll area starts below the Back button: if it ran under it, D-pad Down from
                // Back would find nothing "below" and focus would stay stuck on Back.
                .padding(top = 60.dp)
                .scrollsToEndOnDown(pageScroll)
                .verticalScroll(pageScroll)
                .padding(start = 40.dp, top = 4.dp, bottom = 56.dp), // no end padding: the media shelf bleeds off the edge
        ) {
            Box(Modifier.padding(end = 40.dp)) { Header(game, artHeight) }
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InstallControl(
                    state = state.downloadState,
                    onInstall = onInstall,
                    onStop = onStop,
                    onOpenDownloads = onOpenDownloads,
                    modifier = Modifier.focusRequester(installFocus),
                )
                CrateIconButton(
                    icon = if (isWishlisted) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    label = if (isWishlisted) "Remove from wishlist" else "Add to wishlist",
                    tint = if (isWishlisted) CrateColors.Wish else CrateColors.Text,
                    onClick = onToggleWishlist,
                    large = true,
                )
                state.moreDownloadsLabel?.let { label ->
                    CrateButton(text = label, icon = Icons.Rounded.Add, large = true, onClick = onMoreDownloads)
                }
                // Where it comes from and where it lands matter before you commit, not during.
                if (state.downloadState.phase() != Phase.Active) {
                    SourceNote(state, modifier = Modifier.padding(start = 6.dp))
                }
            }
            // Where it's coming from, under the progress bar. Kept out of the row above so the
            // buttons beside the bar stay on one line with it.
            (state.downloadState as? DownloadState.InProgress)?.source?.let { source ->
                Text(
                    "From $source",
                    style = MaterialTheme.typography.labelMedium,
                    color = CrateColors.TextSecondary,
                    modifier = Modifier.padding(start = 24.dp, top = 6.dp),
                )
            }
            if (state.extras.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                ExtraDownloads(state.extras, onCancel = onCancelExtra, modifier = Modifier.padding(end = 40.dp))
            }
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                About(game, modifier = Modifier.weight(0.45f))
                Media(
                    title = game.title,
                    screenshots = state.screenshots,
                    trailerUrl = state.trailerUrl,
                    onOpenUrl = onOpenUrl,
                    onScreenshotClick = onScreenshotClick,
                    onUnusable = onScreenshotUnusable,
                    modifier = Modifier.weight(0.55f),
                )
            }
        }
    }
}

@Composable
private fun Header(game: Game, artHeight: androidx.compose.ui.unit.Dp) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        // The box, in its real shape.
        Box(
            Modifier
                .height(artHeight)
                .aspectRatio(game.platform.style.boxRatio)
                .clip(RoundedCornerShape(10.dp))
                .background(CrateColors.Surface)
                .semantics { contentDescription = "${game.title} box art" },
        ) { BoxArt(game) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PlatformChip(game.platform)
            Text(
                text = game.title,
                style = MaterialTheme.typography.displayMedium,
                color = CrateColors.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            GameMeta(game, showPlatform = false)
        }
    }
}

/**
 * Install, and everything after it, in one place. The pill's fill *is* the progress bar, so the
 * eye never leaves the primary action. Stop sits beside it while active.
 */
@Composable
private fun InstallControl(
    state: DownloadState,
    onInstall: () -> Unit,
    onStop: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val phase = state.phase()
    // Install becomes the progress pill (and later "On your device"): the button that held the
    // D-pad selection goes away, and the selection would go with it, leaving the controller on
    // nothing. When this control had the selection, it moves to whatever replaces the button.
    var holdsFocus by remember { mutableStateOf(false) }
    val requesters = remember { mutableMapOf<Phase, FocusRequester>() }
    fun requesterFor(p: Phase) = requesters.getOrPut(p) { FocusRequester() }
    LaunchedEffect(phase) {
        if (holdsFocus) {
            withFrameNanos { } // the new content is laid out and can take focus
            runCatching { requesterFor(phase).requestFocus() }
        }
    }
    AnimatedContent(
        targetState = phase,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "install",
        modifier = modifier.onFocusChanged { holdsFocus = it.hasFocus },
    ) { phase ->
        val take = Modifier.focusRequester(requesterFor(phase))
        when (phase) {
            Phase.Idle -> CrateButton(
                text = "Install",
                icon = Icons.Rounded.Download,
                style = CrateButtonStyle.Go,
                large = true,
                onClick = onInstall,
                modifier = take,
            )
            Phase.Failed -> CrateButton(
                text = "Try again",
                icon = Icons.Rounded.Refresh,
                style = CrateButtonStyle.Go,
                large = true,
                onClick = onInstall,
                modifier = take,
            )
            Phase.Done -> CrateButton(
                text = "On your device",
                icon = Icons.Rounded.Check,
                detail = "Ready for your launcher",
                large = true,
                onClick = onOpenDownloads,
                modifier = take,
            )
            Phase.Active -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgressPill(state, onClick = onOpenDownloads, modifier = take)
                CrateIconButton(icon = Icons.Rounded.Stop, label = "Stop download", onClick = onStop, large = true)
            }
        }
    }
}

/**
 * This game's updates, DLC and other versions, one quiet line each, so it's clear what's already
 * on the device and what's still coming. A running one can be stopped; a failed one dismissed.
 */
@Composable
private fun ExtraDownloads(extras: List<ExtraDownload>, onCancel: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "ALSO FOR THIS GAME",
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
            color = CrateColors.TextSecondary,
        )
        extras.forEach { extra -> ExtraRow(extra, onCancel = { onCancel(extra.key) }) }
    }
}

@Composable
private fun ExtraRow(extra: ExtraDownload, onCancel: () -> Unit) {
    val state = extra.state
    val (icon, tint, status) = when (state) {
        is DownloadState.Completed -> Triple(Icons.Rounded.Check, CrateColors.GoLight, "On your device")
        is DownloadState.Failed -> Triple(Icons.Rounded.ErrorOutline, CrateColors.Danger, state.reason)
        is DownloadState.Queued -> Triple(Icons.Rounded.Download, CrateColors.TextSecondary, queuedLabel(state))
        is DownloadState.Preparing -> Triple(Icons.Rounded.Download, CrateColors.TextSecondary, state.message)
        is DownloadState.InProgress -> Triple(
            Icons.Rounded.Download,
            CrateColors.TextSecondary,
            buildString {
                state.bytesTotal?.takeIf { it > 0 }?.let { append((state.bytesDone * 100 / it).toInt()).append("%  ·  ") }
                append(formatBytes(state.bytesDone))
                state.bytesTotal?.let { append(" of ").append(formatBytes(it)) }
            },
        )
        DownloadState.NotStarted -> Triple(Icons.Rounded.Download, CrateColors.TextSecondary, "")
    }
    // The bar is as long as what it says; Stop (or Dismiss) sits beside it, as it does beside the
    // game's own progress bar.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .clip(RoundedCornerShape(12.dp))
                .background(CrateColors.Surface.copy(alpha = 0.72f))
                .padding(horizontal = 14.dp)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            Text(
                extra.label,
                style = MaterialTheme.typography.titleSmall,
                color = CrateColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (status.isNotEmpty()) {
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state is DownloadState.Failed) CrateColors.Danger else CrateColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        when (state) {
            is DownloadState.Queued, is DownloadState.Preparing, is DownloadState.InProgress ->
                CrateIconButton(icon = Icons.Rounded.Stop, label = "Stop ${extra.label}", onClick = onCancel)
            is DownloadState.Failed ->
                CrateIconButton(icon = Icons.Rounded.Close, label = "Dismiss ${extra.label}", onClick = onCancel)
            else -> Unit
        }
    }
}

// Downloads run one at a time: say where this one is in line.
private fun queuedLabel(state: DownloadState.Queued): String =
    if (state.position <= 1) "Queued · up next" else "Queued · #${state.position} in line"

private enum class Phase { Idle, Active, Done, Failed }

private fun DownloadState.phase() = when (this) {
    DownloadState.NotStarted -> Phase.Idle
    is DownloadState.Queued, is DownloadState.Preparing, is DownloadState.InProgress -> Phase.Active
    is DownloadState.Completed -> Phase.Done
    is DownloadState.Failed -> Phase.Failed
}

@Composable
private fun ProgressPill(state: DownloadState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val fraction: Float? = when (state) {
        is DownloadState.InProgress -> state.bytesTotal?.takeIf { it > 0 }?.let { state.bytesDone.toFloat() / it }
        is DownloadState.Preparing -> state.progress
        else -> null
    }
    val label = when (state) {
        is DownloadState.Queued -> queuedLabel(state)
        is DownloadState.Preparing -> state.message + (fraction?.let { " · ${(it * 100).toInt()}%" } ?: "")
        is DownloadState.InProgress -> buildString {
            fraction?.let { append((it * 100).toInt()).append("%  ·  ") }
            append(formatBytes(state.bytesDone))
            state.bytesTotal?.let { append(" of ").append(formatBytes(it)) }
        }
        else -> ""
    }
    val animated by animateFloatAsState(fraction ?: 0f, crateSpring(), label = "progress")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .crateFocus(shape = CircleShape, glow = CrateColors.GoLight, interactionSource = interaction)
            .height(56.dp)
            .width(320.dp)
            .clip(CircleShape)
            .background(CrateColors.SurfaceHigh)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                progressBarRangeInfo = ProgressBarRangeInfo(fraction ?: 0f, 0f..1f)
                contentDescription = "$label. Opens Downloads."
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (fraction != null) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(animated.coerceIn(0.04f, 1f)).background(CrateColors.GoHorizontal))
        }
        Row(
            modifier = Modifier.padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (fraction == null) {
                CircularProgressIndicator(color = CrateColors.GoLight, strokeWidth = 2.5.dp, modifier = Modifier.size(18.dp))
            }
            // Dark text once the fill is under it, light over the track — always ≥ 4.5:1.
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if ((fraction ?: 0f) > 0.5f) CrateColors.OnGo else CrateColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** "From Vimm's Lair · 1 more source" + where the file will land. */
@Composable
private fun SourceNote(state: GameDetailUiState.Loaded, modifier: Modifier = Modifier) {
    val folderUri by remember(state.game.platform) {
        SettingsStore.observeFolder(state.game.platform)
    }.collectAsStateWithLifecycle(null)
    val folder = folderUri?.let(::friendlyFolder)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val first = state.sourceNames.firstOrNull()
        if (first != null) {
            val others = state.sourceNames.size - 1
            Text(
                text = "From $first" + if (others > 0) " · $others more source${if (others > 1) "s" else ""}" else "",
                style = MaterialTheme.typography.labelMedium,
                color = CrateColors.Text,
            )
        }
        Text(
            text = folder?.let { "Saves to $it" } ?: "You'll pick a folder the first time",
            style = MaterialTheme.typography.bodySmall,
            color = CrateColors.TextSecondary,
        )
    }
}

@Composable
private fun About(game: Game, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!game.description.isNullOrBlank()) {
            Text(
                text = game.description,
                style = MaterialTheme.typography.bodyMedium,
                color = CrateColors.TextSecondary,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val source = game.sources.firstOrNull()
        val facts = listOfNotNull(
            game.publisher?.takeIf { it != game.developer }?.let { "Publisher" to it },
            source?.region?.let { "Region" to it },
            source?.sizeBytes?.let { "Size" to formatBytes(it) },
            game.genres.drop(1).takeIf { it.isNotEmpty() }?.let { "Also" to it.joinToString(", ") },
        )
        if (facts.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { facts.forEach { (k, v) ->
            Row {
                Text(k, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextTertiary, modifier = Modifier.width(88.dp))
                Text(v, style = MaterialTheme.typography.bodySmall, color = CrateColors.Text)
            }
        } }
    }
}

@Composable
private fun Media(
    title: String,
    screenshots: List<String>,
    trailerUrl: String,
    onOpenUrl: (String) -> Unit,
    onScreenshotClick: (Int) -> Unit,
    onUnusable: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (screenshots.isEmpty() && trailerUrl.isBlank()) return
    Box(modifier) {
            // The selected shot grows and wears a ring, which needs room on every side or the row
            // cuts it off. The row reaches into the gap on its left for that room, so the first shot
            // still lines up where it did.
            LazyRow(
                modifier = Modifier.offset(x = -FocusRoom),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(start = FocusRoom + 4.dp, end = 40.dp, top = 12.dp, bottom = 12.dp),
            ) {
                itemsIndexed(screenshots, key = { _, url -> url }) { index, url ->
                    val interaction = remember { MutableInteractionSource() }
                    AsyncImage(
                        // Software bitmaps, so a loaded shot can be checked for being blank.
                        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).allowHardware(false).build(),
                        contentDescription = "$title screenshot ${index + 1}",
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.None, // keep the pixels crisp
                        // While it loads the tile is a quiet card, not a black hole that reads as broken.
                        placeholder = ColorPainter(CrateColors.SurfaceRaised),
                        onError = { onUnusable(url) },
                        onSuccess = { state ->
                            if (isBlankImage((state.result.image as? BitmapImage)?.bitmap)) onUnusable(url)
                        },
                        modifier = Modifier
                            .height(140.dp)
                            .aspectRatio(4f / 3f)
                            .crateFocus(interactionSource = interaction)
                            .clip(RoundedCornerShape(10.dp))
                            .background(CrateColors.SurfaceRaised)
                            .clickable(interactionSource = interaction, indication = null, role = Role.Image) { onScreenshotClick(index) },
                    )
                }
                if (trailerUrl.isNotBlank()) item(key = "trailer") { TrailerTile(onClick = { onOpenUrl(trailerUrl) }) }
            }
    }
}

private val FocusRoom = 14.dp

/**
 * True when a picture carries nothing to look at: almost black, or one flat colour all over (a
 * placeholder frame). Checked on a grid of samples, so it costs next to nothing.
 */
internal fun isBlankImage(bitmap: android.graphics.Bitmap?): Boolean {
    if (bitmap == null || bitmap.width == 0 || bitmap.height == 0) return false
    if (bitmap.config == android.graphics.Bitmap.Config.HARDWARE) return false
    val steps = 12
    var lo = 255
    var hi = 0
    for (i in 0 until steps) for (j in 0 until steps) {
        val x = (bitmap.width - 1) * i / (steps - 1)
        val y = (bitmap.height - 1) * j / (steps - 1)
        val c = bitmap.getPixel(x, y)
        val luma = (299 * ((c shr 16) and 0xFF) + 587 * ((c shr 8) and 0xFF) + 114 * (c and 0xFF)) / 1000
        if (luma < lo) lo = luma
        if (luma > hi) hi = luma
    }
    return hi < 24 || hi - lo < 6
}

/** The trailer sits at the end of the media shelf, the same size as a shot, so it reads as media. */
@Composable
private fun TrailerTile(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .height(140.dp)
            .aspectRatio(4f / 3f)
            .crateFocus(interactionSource = interaction)
            .clip(RoundedCornerShape(10.dp))
            .background(CrateColors.SurfaceRaised)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Watch trailer. Opens YouTube." },
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.PlayCircle, null, tint = CrateColors.Text, modifier = Modifier.size(40.dp))
        Text("Watch trailer", style = MaterialTheme.typography.labelLarge, color = CrateColors.Text)
    }
}

// Fullscreen screenshot viewer. Left/right (D-pad or swipe) between shots; B, back or Close dismisses.
@Composable
private fun ScreenshotViewer(
    screenshots: List<String>,
    initialIndex: Int,
    title: String,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { screenshots.size })
        val scope = rememberCoroutineScope()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val delta = when (e.key.nativeKeyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> -1
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> 1
                        else -> return@onPreviewKeyEvent false
                    }
                    UiSounds.onNavigate()
                    scope.launch {
                        pagerState.animateScrollToPage((pagerState.currentPage + delta).coerceIn(0, screenshots.lastIndex))
                    }
                    true
                },
        ) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(screenshots[page]).crossfade(true).build(),
                    contentDescription = "$title screenshot ${page + 1} of ${screenshots.size}",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            CrateIconButton(
                icon = Icons.Rounded.Close,
                label = "Close",
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
            )
            if (screenshots.size > 1) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${screenshots.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = CrateColors.Text,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(24.dp)
                        .clip(CircleShape)
                        .background(CrateColors.Bg.copy(alpha = 0.7f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** "content://…/tree/primary%3AROMs%2Fsnes" → "ROMs/snes". */
private fun friendlyFolder(uri: String): String =
    Uri.parse(uri).lastPathSegment?.substringAfter(':')?.ifBlank { null } ?: "your chosen folder"

internal fun formatBytes(bytes: Long): String {
    val mb = bytes / 1024.0 / 1024.0
    return when {
        mb < 1.0 -> "${bytes / 1024} KB"
        mb < 1024.0 -> "%.1f MB".format(mb)
        else -> "%.2f GB".format(mb / 1024.0)
    }
}
