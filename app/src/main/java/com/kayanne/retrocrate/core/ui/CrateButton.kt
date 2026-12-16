package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kayanne.retrocrate.core.designsystem.CrateColors

enum class CrateButtonStyle {
    /** The one primary action: Install. Green, reserved. Gives a confirm haptic. */
    Go,
    /** Everything else. Quiet raised pill. */
    Secondary,
}

/**
 * Pill button with the Crate focus ring. [detail] is a quieter trailing note (e.g. "4 MB").
 * Height is 48 dp (56 dp when [large]) — DESIGN.md target sizes.
 */
@Composable
fun CrateButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: CrateButtonStyle = CrateButtonStyle.Secondary,
    icon: ImageVector? = null,
    detail: String? = null,
    large: Boolean = false,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val (background, content) = colorsFor(style)
    Row(
        modifier = modifier
            .crateFocus(shape = CircleShape, glow = if (style == CrateButtonStyle.Go) CrateColors.GoLight else CrateColors.Focus, interactionSource = interaction)
            .defaultMinSize(minHeight = if (large) 56.dp else 48.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
            ) {
                if (style == CrateButtonStyle.Go) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    UiSounds.play(UiSounds.Sound.Install)
                }
                onClick()
            }
            .alpha(if (enabled) 1f else 0.5f)
            .padding(horizontal = if (large) 28.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(if (large) 24.dp else 20.dp))
        }
        val labelStyle = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge
        Text(
            text = text,
            style = labelStyle,
            color = content,
            modifier = Modifier.opticalCenter(labelStyle),
        )
        if (detail != null) {
            Text(
                text = detail,
                style = MaterialTheme.typography.labelMedium,
                color = content.copy(alpha = 0.72f),
                modifier = Modifier.opticalCenter(labelStyle),
            )
        }
    }
}

/** Round icon-only button (wishlist, close…). [label] is required: it's the TalkBack name. */
@Composable
fun CrateIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = CrateColors.Text,
    large: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .crateFocus(shape = CircleShape, interactionSource = interaction)
            .size(if (large) 56.dp else 48.dp)
            .clip(CircleShape)
            .background(CrateColors.SurfaceHigh.copy(alpha = 0.9f))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

private fun colorsFor(style: CrateButtonStyle): Pair<Brush, Color> = when (style) {
    CrateButtonStyle.Go -> CrateColors.Go to CrateColors.OnGo
    CrateButtonStyle.Secondary -> SolidColor(CrateColors.SurfaceHigh.copy(alpha = 0.9f)) to CrateColors.Text
}
