package com.kayanne.retrocrate.feature.detail

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.reduceMotion
import com.kayanne.retrocrate.core.ui.ControllerHints
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.Hint
import com.kayanne.retrocrate.core.ui.UiSounds
import androidx.compose.material.icons.rounded.Speed
import com.kayanne.retrocrate.core.ui.crateFocus
import com.kayanne.retrocrate.data.source.DownloadCandidate
import com.kayanne.retrocrate.data.source.ddl.NxbrewFile
import com.kayanne.retrocrate.data.source.ddl.NxbrewGame

/**
 * "Where should this come from?" A panel that slides in from the right over the game page (Big
 * Picture-style), so the game stays in view. Steps: Auto or a source → that source's files (→ for
 * NXBrew, which game → which file). B always goes back one step, and closes from the first.
 */
@Composable
fun DownloadSourceSheet(
    state: DownloadPicker,
    onAuto: () -> Unit,
    onSourceSelected: (String) -> Unit,
    onCandidateSelected: (DownloadCandidate) -> Unit,
    onNxbrewGameSelected: (NxbrewGame) -> Unit,
    onNxbrewFileSelected: (NxbrewFile) -> Unit,
    onAvailabilitySelected: (String) -> Unit = {},
    onTestSpeeds: () -> Unit = {},
    onBack: () -> Unit,
    onBackFromFiles: () -> Unit,
    onDismiss: () -> Unit,
    gameTitle: String? = null,
) {
    // Hidden shows nothing; Unlock is its own full-screen WebView dialog.
    if (state is DownloadPicker.Hidden || state is DownloadPicker.Unlock || state is DownloadPicker.WebPage) return
    val stepBack: () -> Unit = when (state) {
        is DownloadPicker.Candidates, is DownloadPicker.Empty, is DownloadPicker.NxbrewGames,
        is DownloadPicker.Availability -> onBack
        is DownloadPicker.NxbrewFiles -> onBackFromFiles
        else -> onDismiss
    }
    Dialog(
        onDismissRequest = stepBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        SourceSheetContent(
            state = state,
            gameTitle = gameTitle,
            onAuto = onAuto,
            onSourceSelected = onSourceSelected,
            onCandidateSelected = onCandidateSelected,
            onNxbrewGameSelected = onNxbrewGameSelected,
            onNxbrewFileSelected = onNxbrewFileSelected,
            onAvailabilitySelected = onAvailabilitySelected,
            onTestSpeeds = onTestSpeeds,
            onStepBack = stepBack,
            onDismiss = onDismiss,
        )
    }
}

/** Everything inside the dialog window: the dimmed scrim and the panel. Internal for tests. */
@Composable
internal fun SourceSheetContent(
    state: DownloadPicker,
    gameTitle: String?,
    onAuto: () -> Unit,
    onSourceSelected: (String) -> Unit,
    onCandidateSelected: (DownloadCandidate) -> Unit,
    onNxbrewGameSelected: (NxbrewGame) -> Unit,
    onNxbrewFileSelected: (NxbrewFile) -> Unit,
    onStepBack: () -> Unit,
    onDismiss: () -> Unit,
    onAvailabilitySelected: (String) -> Unit = {},
    onTestSpeeds: () -> Unit = {},
) {
    val reduce = reduceMotion()
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            // Tap outside to close. A tap handler, not clickable: a clickable scrim takes D-pad
            // focus, and from a full-screen box no direction leads anywhere.
            .pointerInput(Unit) { detectTapGestures { onDismiss() } }
            // The dialog is its own window, so the app-level sound hook can't hear it: echo it here.
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) {
                    when (e.key.nativeKeyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> UiSounds.onNavigate()
                        AndroidKeyEvent.KEYCODE_BUTTON_A, AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER ->
                            UiSounds.play(UiSounds.Sound.Select)
                        AndroidKeyEvent.KEYCODE_BUTTON_B, AndroidKeyEvent.KEYCODE_BACK -> UiSounds.play(UiSounds.Sound.Back)
                    }
                }
                false
            },
    ) {
        AnimatedVisibility(
            visibleState = shown,
            enter = if (reduce) fadeIn() else slideInHorizontally { it / 3 } + fadeIn(),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            SourcePanel(
                state = state,
                gameTitle = gameTitle,
                onAuto = onAuto,
                onSourceSelected = onSourceSelected,
                onCandidateSelected = onCandidateSelected,
                onNxbrewGameSelected = onNxbrewGameSelected,
                onNxbrewFileSelected = onNxbrewFileSelected,
                onStepBack = onStepBack,
                onAvailabilitySelected = onAvailabilitySelected,
                onTestSpeeds = onTestSpeeds,
            )
        }
    }
}

/** The panel itself. Internal so the render test can draw it without a Dialog window. */
@Composable
internal fun SourcePanel(
    state: DownloadPicker,
    gameTitle: String?,
    onAuto: () -> Unit,
    onSourceSelected: (String) -> Unit,
    onCandidateSelected: (DownloadCandidate) -> Unit,
    onNxbrewGameSelected: (NxbrewGame) -> Unit,
    onNxbrewFileSelected: (NxbrewFile) -> Unit,
    onStepBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAvailabilitySelected: (String) -> Unit = {},
    onTestSpeeds: () -> Unit = {},
) {
    val first = remember { FocusRequester() }
    // Each step lands focus on its first choice, so A always does the obvious thing.
    LaunchedEffect(state::class, (state as? DownloadPicker.NxbrewFiles)?.game) { runCatching { first.requestFocus() } }
    val isFirstStep = state is DownloadPicker.Sources || state is DownloadPicker.Loading

    Column(
        modifier
            // At most 480dp, never wider than the screen it's on.
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .fillMaxHeight()
            .background(CrateColors.Surface)
            .pointerInput(Unit) { detectTapGestures { } } // eat taps so they don't reach the scrim (not focusable)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(start = 28.dp, end = 28.dp, top = 24.dp)
            .semantics { paneTitle = "Choose a download source" },
    ) {
        if (gameTitle != null) {
            Text(
                if ((state as? DownloadPicker.Sources)?.extra == true) "MORE DOWNLOADS" else "INSTALL",
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
                color = CrateColors.GoLight,
            )
            Text(gameTitle, style = MaterialTheme.typography.titleMedium, color = CrateColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.weight(1f)) {
            when (state) {
                is DownloadPicker.Hidden, is DownloadPicker.Unlock, is DownloadPicker.WebPage -> Unit
                is DownloadPicker.Sources -> SourcesStep(state.sources, state.hint, onAuto, onSourceSelected, first, extra = state.extra)
                is DownloadPicker.Loading -> LoadingStep(state.source, first, onStepBack)
                is DownloadPicker.Candidates -> CandidatesStep(state.source, state.items, onCandidateSelected, onStepBack, first)
                is DownloadPicker.NxbrewGames -> NxbrewGamesStep(state.games, onNxbrewGameSelected, onStepBack, first, state.hint)
                is DownloadPicker.NxbrewFiles -> NxbrewFilesStep(state.game, state.files, onNxbrewFileSelected, onStepBack, first, state.hint)
                is DownloadPicker.Empty -> EmptyStep(state.source, state.unreachable, onStepBack, first)
                is DownloadPicker.Availability -> AvailabilityStep(state, onAvailabilitySelected, onTestSpeeds, onStepBack, first)
            }
        }
        ControllerHints(
            hints = listOf(Hint("A", "Select"), Hint("B", if (isFirstStep) "Close" else "Back")),
            modifier = Modifier.align(Alignment.End),
            fade = false,
        )
    }
}

@Composable
private fun SourcesStep(
    sources: List<String>,
    hint: String?,
    onAuto: () -> Unit,
    onSourceSelected: (String) -> Unit,
    first: FocusRequester,
    extra: Boolean = false,
) {
    if (extra) {
        // Updates, DLC, another version: there's no "best match" for those, so no Auto — pick the file.
        StepTitle("What else?")
        Text(
            "Updates, DLC or another version. It downloads alongside the game, not instead of it.",
            style = MaterialTheme.typography.bodySmall,
            color = CrateColors.TextSecondary,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
        )
    } else {
        StepTitle("Where from?")
        Spacer(Modifier.height(14.dp))
        AutoRow(onAuto, Modifier.focusRequester(first))
        Spacer(Modifier.height(22.dp))
        Label("Or pick a source")
        Spacer(Modifier.height(8.dp))
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        sources.forEachIndexed { i, source ->
            item(key = source) {
                ChoiceRow(
                    onClick = { onSourceSelected(source) },
                    a11y = "$source, see its files",
                    modifier = if (extra && i == 0) Modifier.focusRequester(first) else Modifier,
                ) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = CrateColors.TextSecondary, modifier = Modifier.width(20.dp))
                    Text(source, style = MaterialTheme.typography.titleSmall, color = CrateColors.Text, modifier = Modifier.weight(1f))
                    Chevron()
                }
            }
        }
        if (hint != null) {
            item(key = "hint") {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/**
 * Auto's list: every source, filling in as each answers. A found source is a row to pick; one
 * still checking shows a spinner; one without the game is dimmed and can't be picked. Speeds are
 * shown when known (measured now, or "earlier" from past downloads), and the fastest is marked.
 */
@Composable
private fun AvailabilityStep(
    state: DownloadPicker.Availability,
    onSelect: (String) -> Unit,
    onTestSpeeds: () -> Unit,
    onStepBack: () -> Unit,
    first: FocusRequester,
) {
    val checking = state.checks.count { it.status == SourceCheck.Status.CHECKING }
    // The selection starts on Back (rows still checking can't be picked) and moves to the first
    // source that has the game as soon as one answers.
    val firstFound = state.checks.firstOrNull { it.status == SourceCheck.Status.FOUND }?.source
    val foundFocus = remember { FocusRequester() }
    LaunchedEffect(firstFound != null) { if (firstFound != null) runCatching { foundFocus.requestFocus() } }
    BackHeader(
        "Where from?",
        if (checking > 0) "Checking every source for this game…" else "Pick where to download from.",
        onStepBack,
        backModifier = Modifier.focusRequester(first),
    )
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
        state.checks.forEach { check ->
            item(key = check.source) {
                CheckRow(check, fastest = state.fastest == check.source, onSelect, if (check.source == firstFound) Modifier.focusRequester(foundFocus) else Modifier)
            }
        }
        item(key = "test") {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CrateButton(
                    text = if (state.testing) "Testing…" else "Test speeds",
                    icon = Icons.Rounded.Speed,
                    onClick = onTestSpeeds,
                    enabled = state.anyTestable && !state.testing,
                )
                Text(
                    "A speed test downloads a few seconds of the file from each source. NXBrew can't be tested: " +
                        "its files open through an ad page first. Vimm's Lair allows one download at a time, so its " +
                        "speed comes from your past downloads.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CrateColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun CheckRow(check: SourceCheck, fastest: Boolean, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val found = check.status == SourceCheck.Status.FOUND
    // Didn't answer: may still have it, so it stays a choice that asks again.
    val retry = check.status == SourceCheck.Status.UNREACHABLE
    val detail = when (check.status) {
        SourceCheck.Status.CHECKING -> "Checking…"
        SourceCheck.Status.UNREACHABLE -> "Didn't answer in time · Select to try again"
        SourceCheck.Status.NOT_FOUND -> check.note ?: "Doesn't have it"
        SourceCheck.Status.FOUND -> listOfNotNull(
            check.sizeBytes?.let(::formatBytes),
            when {
                check.testing -> "testing…"
                check.speed != null -> formatSpeed(check.speed) + if (check.speedFromPast) " earlier" else ""
                else -> null
            },
            check.note,
        ).joinToString(" · ").ifEmpty { "Has it" }
    }
    val content: @Composable RowScope.() -> Unit = {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(check.source, style = MaterialTheme.typography.titleSmall, color = if (found || retry) CrateColors.Text else CrateColors.TextTertiary)
                if (fastest) Text("FASTEST", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp), color = CrateColors.GoLight)
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = if (found || retry) CrateColors.TextSecondary else CrateColors.TextTertiary)
        }
        when {
            check.status == SourceCheck.Status.CHECKING || check.testing ->
                CircularProgressIndicator(color = CrateColors.Focus, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            found -> Chevron()
        }
    }
    if (found || retry) {
        ChoiceRow(onClick = { onSelect(check.source) }, a11y = "${check.source}, $detail", modifier = modifier, content = content)
    } else {
        // Not a choice (yet): no focus stop, so the D-pad skips straight to the sources that have it.
        Row(
            modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp)
                .semantics(mergeDescendants = true) { contentDescription = "${check.source}, $detail" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

private fun formatSpeed(bytesPerSecond: Double): String =
    if (bytesPerSecond >= 1_000_000) "%.1f MB/s".format(bytesPerSecond / 1_000_000) else "${(bytesPerSecond / 1_000).toInt()} KB/s"

/** Auto is the commit action, so it wears the green. */
@Composable
private fun AutoRow(onAuto: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .crateFocus(shape = shape, glow = CrateColors.GoLight, interactionSource = interaction, scaleOnFocus = 1.02f)
            .heightIn(min = 72.dp)
            .clip(shape)
            .background(CrateColors.Go)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                UiSounds.play(UiSounds.Sound.Install)
                onAuto()
            }
            .semantics(mergeDescendants = true) { contentDescription = "Check every source. Shows which ones have this game, so you can pick one." }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Rounded.Bolt, null, tint = CrateColors.OnGo, modifier = Modifier.size(26.dp))
        Column {
            Text("Check every source", style = MaterialTheme.typography.titleMedium, color = CrateColors.OnGo)
            Text("See which have this game, test their speed, pick one", style = MaterialTheme.typography.bodySmall, color = CrateColors.OnGo)
        }
    }
}

@Composable
private fun LoadingStep(source: String, first: FocusRequester, onStepBack: () -> Unit) {
    StepTitle("Searching $source…")
    Spacer(Modifier.height(24.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CircularProgressIndicator(color = CrateColors.Focus, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
        Text("Looking for files that match this game.", style = MaterialTheme.typography.bodyMedium, color = CrateColors.TextSecondary)
    }
    Spacer(Modifier.height(24.dp))
    CrateButton(text = "Cancel", onClick = onStepBack, modifier = Modifier.focusRequester(first))
}

@Composable
private fun CandidatesStep(
    source: String,
    items: List<DownloadCandidate>,
    onCandidateSelected: (DownloadCandidate) -> Unit,
    onStepBack: () -> Unit,
    first: FocusRequester,
) {
    BackHeader(source, "${items.size} file${if (items.size == 1) "" else "s"} — pick one", onStepBack)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
        items.forEachIndexed { i, candidate ->
            item(key = candidate.id) {
                val meta = listOfNotNull(candidate.region, candidate.sizeBytes?.let(::formatBytes), candidate.extra).joinToString(" · ")
                ChoiceRow(
                    onClick = { onCandidateSelected(candidate) },
                    a11y = "${candidate.label}. $meta",
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(candidate.label, style = MaterialTheme.typography.titleSmall, color = CrateColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NxbrewGamesStep(
    games: List<NxbrewGame>,
    onGameSelected: (NxbrewGame) -> Unit,
    onStepBack: () -> Unit,
    first: FocusRequester,
    hint: String? = null,
) {
    // [hint]: why this step opened by itself (Auto found no direct source).
    BackHeader("Which game?", hint ?: "NXBrew listed more than one match.", onStepBack)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
        games.forEachIndexed { i, game ->
            item(key = game.pageUrl) {
                ChoiceRow(
                    onClick = { onGameSelected(game) },
                    a11y = game.title,
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                ) {
                    Text(game.title, style = MaterialTheme.typography.titleSmall, color = CrateColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Chevron()
                }
            }
        }
    }
}

@Composable
private fun NxbrewFilesStep(
    game: NxbrewGame,
    files: List<NxbrewFile>,
    onFileSelected: (NxbrewFile) -> Unit,
    onStepBack: () -> Unit,
    first: FocusRequester,
    hint: String? = null,
) {
    val about = "Base game, an update, or DLC. Each opens an ad page, then unlocks through debrid."
    BackHeader(game.title, hint?.let { "$it $about" } ?: about, onStepBack)
    // Only worth showing the region per group when the page actually offers more than one.
    val showRegion = files.map { it.region }.distinct().size > 1
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
        // Files arrive pre-sorted (Base → Updates → DLC, hosts within): a running header per variant.
        var lastKey: Pair<String?, String>? = null
        files.forEachIndexed { i, file ->
            val key = file.region to file.variantLabel
            if (key != lastKey) {
                lastKey = key
                val header = if (showRegion && file.region != null) "${file.region} · ${file.variantLabel}" else file.variantLabel
                item(key = "hdr-${file.region}-${file.variantLabel}") { Label(header, Modifier.padding(top = 10.dp, bottom = 2.dp)) }
            }
            item(key = "${file.region}-${file.variantLabel}-${file.host}") {
                ChoiceRow(
                    onClick = { onFileSelected(file) },
                    a11y = "${file.variantLabel} from ${file.host}",
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                ) {
                    Text(file.host, style = MaterialTheme.typography.titleSmall, color = CrateColors.Text, modifier = Modifier.weight(1f))
                    Chevron()
                }
            }
        }
    }
}

@Composable
private fun EmptyStep(source: String, unreachable: Boolean, onStepBack: () -> Unit, first: FocusRequester) {
    StepTitle(if (unreachable) "Couldn't reach $source" else "Nothing on $source")
    Spacer(Modifier.height(10.dp))
    Text(
        if (unreachable) "$source didn't answer in time, so it may still have this game. Its server is slow at times: try again in a minute, or pick another source."
        else "$source doesn't have a file for this game. Another source might.",
        style = MaterialTheme.typography.bodyMedium,
        color = CrateColors.TextSecondary,
    )
    Spacer(Modifier.height(20.dp))
    CrateButton(text = "Try another source", icon = Icons.AutoMirrored.Rounded.ArrowBack, onClick = onStepBack, modifier = Modifier.focusRequester(first))
}

@Composable
private fun BackHeader(title: String, subtitle: String?, onStepBack: () -> Unit, backModifier: Modifier = Modifier) = Column {
    val interaction = remember { MutableInteractionSource() }
    Row(
        backModifier
            .crateFocus(shape = RoundedCornerShape(10.dp), interactionSource = interaction, scaleOnFocus = 1.02f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onStepBack)
            .semantics(mergeDescendants = true) { contentDescription = "Back. $title" }
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = CrateColors.TextSecondary, modifier = Modifier.size(22.dp))
        StepTitle(title)
    }
    if (subtitle != null) {
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CrateColors.TextSecondary, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
    }
}

@Composable
private fun StepTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        color = CrateColors.Text,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
        color = CrateColors.TextSecondary,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun ChoiceRow(onClick: () -> Unit, a11y: String, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .crateFocus(shape = shape, interactionSource = interaction, scaleOnFocus = 1.02f)
            .heightIn(min = 60.dp)
            .clip(shape)
            .background(CrateColors.SurfaceRaised)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = a11y }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun Chevron() {
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = CrateColors.TextSecondary)
}
