package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.kayanne.retrocrate.core.designsystem.BarlowDisplay
import com.kayanne.retrocrate.core.designsystem.CrateColors
import com.kayanne.retrocrate.core.designsystem.style
import com.kayanne.retrocrate.data.persistence.DownloadHistoryStore
import com.kayanne.retrocrate.data.persistence.LibraryStore
import com.kayanne.retrocrate.domain.model.Game

private val CapsuleShape = RoundedCornerShape(10.dp)

/**
 * A game's box on the shelf. On a shelf (default) the height is fixed and the width follows the
 * platform's real box shape, so SNES boxes are wide and Genesis boxes tall — nothing gets cropped
 * into a generic 3:4. In a grid ([fillWidth]) every cell is square and the box sits whole inside a
 * blurred wash of itself.
 *
 * Shows a green check when the game is on the device and a heart when it's wishlisted; when focused,
 * the title slides in over a scrim (TalkBack always gets the full name).
 */
@Composable
fun GameCapsule(
    game: Game,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp,
    fillWidth: Boolean = false,
    onFocused: ((Game) -> Unit)? = null,
) {
    val style = game.platform.style
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val onDevice by DownloadHistoryStore.history.collectAsStateWithLifecycle()
    val wishlist by LibraryStore.wishlist.collectAsStateWithLifecycle()
    val isOnDevice = onDevice.any { it.gameId == game.id }
    val isWishlisted = game.id in wishlist

    val sizing = if (fillWidth) {
        Modifier.fillMaxWidth().aspectRatio(1f)
    } else {
        Modifier.height(height).width(height * style.boxRatio)
    }
    val description = buildString {
        append(game.title).append(", ").append(game.platform.displayName)
        game.releaseYear?.let { append(", ").append(it) }
        if (isOnDevice) append(", on device")
        if (isWishlisted) append(", wishlisted")
    }

    Box(
        modifier = modifier
            .then(sizing)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused?.invoke(game)
            }
            .crateFocus(shape = CapsuleShape, glow = style.accent, interactionSource = interaction)
            .clip(CapsuleShape)
            .background(CrateColors.Surface)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        BoxArt(game = game, fit = fillWidth)

        // Platform tag — shape + text, never color alone.
        Text(
            text = style.short,
            style = MaterialTheme.typography.labelSmall,
            color = style.accent,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(CrateColors.Bg.copy(alpha = 0.8f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        when {
            isOnDevice -> Badge(Modifier.align(Alignment.TopEnd)) {
                Icon(Icons.Rounded.Check, null, tint = CrateColors.OnGo, modifier = Modifier.size(14.dp))
            }
            isWishlisted -> Badge(Modifier.align(Alignment.TopEnd), go = false) {
                Icon(Icons.Rounded.Favorite, null, tint = CrateColors.Wish, modifier = Modifier.size(13.dp))
            }
        }
        if (focused) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, CrateColors.Bg.copy(alpha = 0.92f))))
                    .padding(start = 10.dp, end = 10.dp, top = 28.dp, bottom = 30.dp),
            ) {
                Text(
                    text = game.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = CrateColors.Text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Badge(modifier: Modifier, go: Boolean = true, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .padding(6.dp)
            .size(22.dp)
            .clip(CircleShape)
            .background(if (go) CrateColors.Go else Brush.linearGradient(listOf(CrateColors.SurfaceHigh, CrateColors.SurfaceHigh))),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Box art, or a typographic fallback tinted with the platform color — never a gray placeholder. */
@Composable
fun BoxArt(game: Game, modifier: Modifier = Modifier, fit: Boolean = false) {
    val accent = game.platform.style.accent
    var failed by remember(game.boxArtUrl) { mutableStateOf(game.boxArtUrl == null) }
    Box(modifier.fillMaxSize()) {
        if (failed) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.45f), CrateColors.Surface))),
                contentAlignment = Alignment.Center,
            ) {
                // Auto-sized so long titles in narrow (tall) boxes shrink instead of breaking
                // mid-word; bottom padding keeps clear of the platform tag.
                BasicText(
                    text = game.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = BarlowDisplay, color = CrateColors.Text),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 18.sp, stepSize = 1.sp),
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 32.dp),
                )
            }
        } else {
            val request = ImageRequest.Builder(LocalContext.current).data(game.boxArtUrl).crossfade(true).build()
            if (fit) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().blur(18.dp),
                    alpha = 0.55f,
                )
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
