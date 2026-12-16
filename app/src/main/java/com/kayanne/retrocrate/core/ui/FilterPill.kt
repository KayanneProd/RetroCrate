package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kayanne.retrocrate.core.designsystem.CrateColors

/**
 * A filter pill: optional accent dot, label, optional count. Selected = raised fill + light outline
 * (shape change, not colour alone), announced as selected.
 */
@Composable
fun FilterPill(
    label: String,
    count: Int?,
    accent: Color? = null,
    selected: Boolean = false,
    onClick: () -> Unit,
    a11yLabel: String = label,
    role: Role = Role.Tab,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .crateFocus(shape = CircleShape, interactionSource = interaction, scaleOnFocus = 1.04f)
            .height(40.dp)
            .clip(CircleShape)
            .background(if (selected) CrateColors.SurfaceHigh else CrateColors.Surface.copy(alpha = 0.8f))
            .then(if (selected) Modifier.border(1.5.dp, CrateColors.Text, CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, role = role, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = if (count != null) "$a11yLabel, $count" else a11yLabel
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (accent != null) Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) CrateColors.Text else CrateColors.TextSecondary, modifier = Modifier.opticalCenter(MaterialTheme.typography.labelLarge))
        if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = CrateColors.TextTertiary, modifier = Modifier.opticalCenter(MaterialTheme.typography.labelLarge))
    }
}
