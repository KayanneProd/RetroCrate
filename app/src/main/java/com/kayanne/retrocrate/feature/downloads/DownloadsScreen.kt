package com.kayanne.retrocrate.feature.downloads

import com.kayanne.retrocrate.core.ui.scrollsToEndOnDown
import com.kayanne.retrocrate.core.ui.scrollsToTopOnFocus
import com.kayanne.retrocrate.data.download.DownloadKeys
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.style
import com.kayanne.retrocrate.core.ui.AmbientBackdrop
import com.kayanne.retrocrate.core.ui.BackButton
import com.kayanne.retrocrate.core.ui.BoxArt
import com.kayanne.retrocrate.core.ui.ControllerHints
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.CrateIconButton
import com.kayanne.retrocrate.core.ui.Hint
import com.kayanne.retrocrate.core.ui.crateFocus
import com.kayanne.retrocrate.domain.model.DownloadState
import com.kayanne.retrocrate.domain.model.Game

/**
 * Downloads: what's happening now (one big card), what's next, and what's finished and ready for
 * your launcher. Every row opens its game; failures offer the fix right there.
 */
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenGame: (gameId: String, install: Boolean) -> Unit,
    viewModel: DownloadsViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Rows for an update or DLC open their game's page.
    DownloadsContent(uiState, onBack, { key, install -> onOpenGame(DownloadKeys.gameId(key), install) }, onCancel = viewModel::cancel)
}

/** Stateless body; internal so the render test can draw it with sample data. */
@Composable
internal fun DownloadsContent(
    state: DownloadsUiState,
    onBack: () -> Unit,
    onOpenGame: (gameId: String, install: Boolean) -> Unit,
    onCancel: (gameId: String) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(CrateColors.Bg)) {
        AmbientBackdrop(imageUrl = state.current?.game?.boxArtUrl, sharp = false)

        val pageScroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .scrollsToEndOnDown(pageScroll)
                .verticalScroll(pageScroll)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 40.dp, end = 40.dp, top = 64.dp, bottom = 72.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Text(
                "Downloads",
                style = MaterialTheme.typography.displaySmall,
                color = CrateColors.Text,
                modifier = Modifier.semantics { heading() },
            )
            if (state.current == null && state.upNext.isEmpty() && state.finished.isEmpty()) {
                Empty()
                return@Column
            }
            state.current?.let { CurrentCard(it, onStop = { onCancel(it.game.id) }, onOpen = { onOpenGame(it.game.id, false) }) }

            Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                if (state.upNext.isNotEmpty()) {
                    Section("Up next", Modifier.weight(1f)) {
                        state.upNext.forEach { row ->
                            UpNextRow(
                                row = row,
                                onOpen = { onOpenGame(row.game.id, false) },
                                onRetry = { onOpenGame(row.game.id, true) },
                                onRemove = { onCancel(row.game.id) },
                            )
                        }
                    }
                }
                if (state.finished.isNotEmpty()) {
                    Section("Finished", Modifier.weight(1f)) {
                        state.finished.forEach { row -> FinishedRowItem(row, onOpen = { onOpenGame(row.game.id, false) }) }
                    }
                }
            }
        }

        BackButton(onBack = onBack, modifier = Modifier.align(Alignment.TopStart).scrollsToTopOnFocus(pageScroll))
        ControllerHints(
            hints = listOf(Hint("A", "Select"), Hint("B", "Back")),
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars),
        )
    }
}

@Composable
private fun CurrentCard(row: DownloadRow, onStop: () -> Unit, onOpen: () -> Unit) {
    val state = row.state
    val done = (state as? DownloadState.InProgress)?.bytesDone
    val total = (state as? DownloadState.InProgress)?.bytesTotal ?: row.info?.totalBytes
    val fraction: Float? = when (state) {
        is DownloadState.InProgress -> total?.takeIf { it > 0 }?.let { (done ?: 0L).toFloat() / it }
        is DownloadState.Preparing -> state.progress
        else -> null
    }?.coerceIn(0f, 1f)
    val rate = rememberTransferRate(row.game.id, done)
    val overline = when (state) {
        is DownloadState.Preparing -> state.message
        is DownloadState.InProgress -> state.source?.let { "Downloading from $it" } ?: "Downloading"
        else -> "Downloading"
    }
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CrateColors.Surface.copy(alpha = 0.92f))
            .padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        Thumb(
            row.game,
            height = 120.dp,
            modifier = Modifier
                .crateFocus(interactionSource = interaction)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpen)
                .semantics { contentDescription = "${row.game.title}, open game page" },
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                overline.uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
                color = CrateColors.GoLight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.game.title,
                style = MaterialTheme.typography.headlineMedium,
                color = CrateColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ProgressTrack(fraction, label = "${row.game.title} download")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = buildAnnotatedString {
                        if (done != null) {
                            withStyle(SpanStyle(color = CrateColors.Text, fontWeight = FontWeight.SemiBold)) { append(formatBytes(done)) }
                            total?.let { append(" of " + formatBytes(it)) }
                            rate?.let { append(" · " + formatBytes(it.toLong()) + "/s") }
                        } else {
                            fraction?.let { append("${(it * 100).toInt()}%") }
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = CrateColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                val left = if (rate != null && done != null && total != null) timeLeft((total - done) / rate) else null
                if (left != null) Text(left, style = MaterialTheme.typography.bodyMedium, color = CrateColors.TextSecondary)
            }
        }
        CrateButton(text = "Stop", icon = Icons.Rounded.Stop, onClick = onStop, large = true)
    }
}

@Composable
private fun ProgressTrack(fraction: Float?, label: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(CircleShape)
            .background(CrateColors.SurfaceHigh)
            .semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
                if (fraction != null) progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            },
    ) {
        if (fraction != null) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceAtLeast(0.02f)).clip(CircleShape).background(CrateColors.GoHorizontal))
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                color = CrateColors.GoLight,
                trackColor = CrateColors.SurfaceHigh,
            )
        }
    }
}

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
            color = CrateColors.TextSecondary,
            modifier = Modifier.padding(bottom = 6.dp).semantics { heading() },
        )
        content()
    }
}

/** A focusable row: art + title + one quiet line, with an optional trailing control. */
@Composable
private fun ListRow(
    game: Game,
    subtitle: String,
    onOpen: () -> Unit,
    a11y: String,
    subtitleColor: androidx.compose.ui.graphics.Color = CrateColors.TextSecondary,
    trailing: @Composable () -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .crateFocus(interactionSource = interaction, scaleOnFocus = 1.02f)
                .heightIn(min = 72.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpen)
                .semantics(mergeDescendants = true) { contentDescription = a11y }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Fixed slot so titles line up whatever the box shape (wide SNES, tall PS2).
            Box(Modifier.size(width = 88.dp, height = 60.dp), contentAlignment = Alignment.Center) {
                Thumb(game, height = minOf(60.dp, 88.dp / game.platform.style.boxRatio))
            }
            Column(Modifier.weight(1f)) {
                Text(game.title, style = MaterialTheme.typography.titleMedium, color = CrateColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

@Composable
private fun UpNextRow(row: DownloadRow, onOpen: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit) {
    val size = row.info?.totalBytes?.let(::formatBytes)
    val facts = listOfNotNull(row.game.platform.style.short, size)
    when (val s = row.state) {
        is DownloadState.Failed -> ListRow(
            game = row.game,
            subtitle = s.reason,
            subtitleColor = CrateColors.Danger,
            onOpen = onOpen,
            a11y = "${row.game.title}, failed: ${s.reason}",
        ) {
            CrateButton(text = "Try again", icon = Icons.Rounded.Refresh, onClick = onRetry)
            CrateIconButton(icon = Icons.Rounded.Close, label = "Dismiss ${row.game.title}", onClick = onRemove)
        }
        is DownloadState.Queued -> ListRow(
            game = row.game,
            subtitle = (facts + "Waiting").joinToString(" · "),
            onOpen = onOpen,
            a11y = "${row.game.title}, number ${s.position} in the queue",
        ) {
            Text(
                "#${s.position}",
                style = MaterialTheme.typography.titleSmall,
                color = CrateColors.Text,
                modifier = Modifier.clip(CircleShape).background(CrateColors.SurfaceHigh).padding(horizontal = 14.dp, vertical = 8.dp),
            )
            CrateIconButton(icon = Icons.Rounded.Close, label = "Remove ${row.game.title} from the queue", onClick = onRemove)
        }
        else -> {
            val status = when (s) {
                is DownloadState.InProgress -> (s.bytesTotal?.takeIf { it > 0 }?.let { "${(s.bytesDone * 100 / it)}%" } ?: formatBytes(s.bytesDone)) +
                    (s.source?.let { " from $it" } ?: "")
                is DownloadState.Preparing -> s.message
                else -> ""
            }
            ListRow(row.game, (facts + status).joinToString(" · "), onOpen, a11y = "${row.game.title}, $status") {
                CrateIconButton(icon = Icons.Rounded.Stop, label = "Stop ${row.game.title}", onClick = onRemove)
            }
        }
    }
}

@Composable
private fun FinishedRowItem(row: FinishedRow, onOpen: () -> Unit) {
    val e = row.entry
    val folder = row.folderUri?.let { Uri.parse(it).lastPathSegment?.substringAfter(':')?.ifBlank { null } }
    val subtitle = listOfNotNull(
        row.game.platform.style.short,
        e.sizeBytes?.let(::formatBytes),
        folder?.let { "in $it" },
        DateUtils.getRelativeTimeSpanString(e.completedAt, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString(),
    ).joinToString(" · ")
    ListRow(row.game, subtitle, onOpen, a11y = "${row.game.title}, ready for your launcher. $subtitle") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = CrateColors.GoLight, modifier = Modifier.size(20.dp))
            Text("Ready", style = MaterialTheme.typography.labelLarge, color = CrateColors.GoLight)
        }
    }
}

@Composable
private fun Thumb(game: Game, height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(height)
            .aspectRatio(game.platform.style.boxRatio)
            .clip(RoundedCornerShape(8.dp))
            .background(CrateColors.SurfaceRaised),
    ) { BoxArt(game) }
}

@Composable
private fun Empty() {
    Column(
        Modifier.fillMaxWidth().padding(top = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Nothing downloading", style = MaterialTheme.typography.headlineSmall, color = CrateColors.Text)
        Text(
            "Games you install show up here while they download, then stay listed once they're ready for your launcher.",
            style = MaterialTheme.typography.bodyMedium,
            color = CrateColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 480.dp),
        )
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * Bytes per second, measured here from progress updates over the last ~8 s. Null until there's
 * enough signal to be honest about it (a guessed speed is worse than none).
 */
@Composable
private fun rememberTransferRate(key: String, bytesDone: Long?): Double? {
    val samples = remember(key) { ArrayDeque<Pair<Long, Long>>() }
    LaunchedEffect(key, bytesDone) {
        if (bytesDone == null) return@LaunchedEffect
        val now = System.nanoTime()
        samples.addLast(now to bytesDone)
        while (samples.size > 2 && now - samples.first().first > 8_000_000_000L) samples.removeFirst()
    }
    if (bytesDone == null || samples.size < 3) return null
    val (t0, b0) = samples.first()
    val (t1, b1) = samples.last()
    val seconds = (t1 - t0) / 1e9
    if (seconds < 2.0 || b1 <= b0) return null
    return (b1 - b0) / seconds
}

private fun timeLeft(seconds: Double): String = when {
    seconds < 60 -> "Less than a minute left"
    seconds < 90 -> "About a minute left"
    seconds < 3600 -> "About ${(seconds / 60).toInt()} minutes left"
    else -> "About %.1f hours left".format(seconds / 3600)
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.0f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
