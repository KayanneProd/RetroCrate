package com.kayanne.retrocrate.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.reduceMotion
import com.kayanne.retrocrate.core.ui.CrateButton
import com.kayanne.retrocrate.core.ui.CrateButtonStyle
import com.kayanne.retrocrate.core.ui.CrateIconButton
import com.kayanne.retrocrate.core.ui.GameMeta
import com.kayanne.retrocrate.data.persistence.LibraryStore
import com.kayanne.retrocrate.domain.model.Game
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ADVANCE_MS = 8_000L

/**
 * Home's featured game: big title, meta, a short pitch, and Install / Details / Wishlist. Advances
 * every 8 s — but never while the user is focused on it (don't move content out from under them),
 * and swipeable by touch. Reports the current game so the backdrop can follow it.
 */
@Composable
fun HeroSpotlight(
    featured: List<Game>,
    onInstall: (Game) -> Unit,
    onDetails: (Game) -> Unit,
    onCurrent: (Game) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (featured.isEmpty()) return
    var index by remember(featured) { mutableIntStateOf(0) }
    var hasFocus by remember { mutableStateOf(false) }
    val game = featured[index.coerceIn(featured.indices)]
    val wishlist by LibraryStore.wishlist.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val reduce = reduceMotion()

    LaunchedEffect(game.id) { onCurrent(game) }
    LaunchedEffect(featured, hasFocus, index) {
        if (hasFocus || featured.size < 2) return@LaunchedEffect
        delay(ADVANCE_MS)
        index = (index + 1) % featured.size
    }

    Column(
        modifier = modifier
            .padding(start = 40.dp, top = if (compact) 12.dp else 20.dp)
            .widthIn(max = 470.dp)
            .onFocusChanged { hasFocus = it.hasFocus }
            .pointerInput(featured) {
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragged < -80) index = (index + 1) % featured.size
                        if (dragged > 80) index = (index - 1 + featured.size) % featured.size
                        dragged = 0f
                    },
                ) { _, amount -> dragged += amount }
            },
    ) {
        AnimatedContent(
            targetState = game,
            transitionSpec = {
                if (reduce) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else (fadeIn(tween(350)) + slideInHorizontally(tween(350)) { it / 12 }) togetherWith fadeOut(tween(200))
            },
            label = "hero",
        ) { shown ->
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = CrateColors.Gold, modifier = Modifier.size(15.dp))
                    Text("Featured", style = MaterialTheme.typography.labelMedium, color = CrateColors.Gold)
                }
                // Compact (a 6" handheld): one-line title and pitch, tighter rhythm, so the first
                // shelf still shows below the spotlight.
                Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
                Text(
                    text = shown.title,
                    style = if (compact) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displayLarge,
                    color = CrateColors.Text,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
                GameMeta(shown)
                val pitch = shown.description
                if (!pitch.isNullOrBlank()) {
                    Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
                    Text(
                        text = pitch,
                        style = MaterialTheme.typography.bodyMedium,
                        color = CrateColors.TextSecondary,
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(if (compact) 14.dp else 18.dp))
        // D-pad paging: Left past Install shows the previous game, Right past the heart the next.
        var focusedButton by remember { mutableIntStateOf(-1) }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || featured.size < 2) return@onPreviewKeyEvent false
                when {
                    e.key == Key.DirectionLeft && focusedButton == 0 -> { index = (index - 1 + featured.size) % featured.size; true }
                    e.key == Key.DirectionRight && focusedButton == 2 -> { index = (index + 1) % featured.size; true }
                    else -> false
                }
            },
        ) {
            CrateButton(
                text = "Install",
                icon = Icons.Rounded.Download,
                style = CrateButtonStyle.Go,
                onClick = { onInstall(game) },
                modifier = Modifier.onFocusChanged { if (it.hasFocus) focusedButton = 0 },
            )
            CrateButton(
                text = "Details",
                icon = Icons.Outlined.Info,
                onClick = { onDetails(game) },
                modifier = Modifier.onFocusChanged { if (it.hasFocus) focusedButton = 1 },
            )
            val wished = game.id in wishlist
            CrateIconButton(
                icon = if (wished) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                label = if (wished) "Remove ${game.title} from wishlist" else "Add ${game.title} to wishlist",
                tint = if (wished) CrateColors.Wish else CrateColors.Text,
                onClick = { scope.launch { LibraryStore.toggle(game.id) } },
                modifier = Modifier.onFocusChanged { if (it.hasFocus) focusedButton = 2 },
            )
        }
        Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
        PagerBars(count = featured.size, current = index, showArrows = hasFocus && featured.size > 1)
    }
}

@Composable
private fun PagerBars(count: Int, current: Int, showArrows: Boolean) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics { contentDescription = "Featured ${current + 1} of $count" },
    ) {
        // While the spotlight has focus: a quiet cue that left/right pages through it. Space is
        // after the bars and always reserved, so nothing shifts when it appears.
        val arrowAlpha by animateFloatAsState(if (showArrows) 1f else 0f, label = "arrows")
        repeat(count.coerceAtMost(8)) { i ->
            val on = i == current
            val width by animateFloatAsState(if (on) 40f else 16f, label = "bar")
            Box(
                Modifier
                    .width(width.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(CrateColors.Text.copy(alpha = if (on) 1f else 0.22f)),
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Rounded.ChevronLeft, null, tint = CrateColors.TextSecondary.copy(alpha = arrowAlpha), modifier = Modifier.size(16.dp))
        Icon(Icons.Rounded.ChevronRight, null, tint = CrateColors.TextSecondary.copy(alpha = arrowAlpha), modifier = Modifier.size(16.dp))
    }
}
