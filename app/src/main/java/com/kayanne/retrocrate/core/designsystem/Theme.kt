package com.kayanne.retrocrate.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

// Material 3 is the plumbing; Crate is the look. Every M3 role maps onto a Crate token so stock
// components (dialogs, text fields, snackbars) still land on-palette.
private val CrateColorScheme = darkColorScheme(
    primary = CrateColors.Focus,
    onPrimary = CrateColors.Bg,
    primaryContainer = CrateColors.FocusContainer,
    onPrimaryContainer = CrateColors.Text,

    secondary = CrateColors.GoLight,
    onSecondary = CrateColors.OnGo,
    secondaryContainer = CrateColors.SurfaceHigh,
    onSecondaryContainer = CrateColors.Text,

    tertiary = CrateColors.Gold,
    onTertiary = CrateColors.Bg,

    background = CrateColors.Bg,
    onBackground = CrateColors.Text,
    surface = CrateColors.Bg,
    onSurface = CrateColors.Text,
    surfaceVariant = CrateColors.Surface,
    onSurfaceVariant = CrateColors.TextSecondary,
    surfaceContainerLowest = CrateColors.Bg,
    surfaceContainerLow = CrateColors.Surface,
    surfaceContainer = CrateColors.Surface,
    surfaceContainerHigh = CrateColors.SurfaceRaised,
    surfaceContainerHighest = CrateColors.SurfaceHigh,
    surfaceTint = CrateColors.Bg,
    inverseSurface = CrateColors.Text,
    inverseOnSurface = CrateColors.Bg,

    outline = CrateColors.Outline,
    outlineVariant = CrateColors.Outline,

    error = CrateColors.Danger,
    onError = CrateColors.Bg,
    errorContainer = CrateColors.DangerContainer,
    onErrorContainer = CrateColors.Text,
)

private val CrateShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(14.dp),
)

@Composable
fun RetroCrateTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = CrateColorScheme,
        typography = Typography,
        shapes = CrateShapes,
        content = content,
    )
}
