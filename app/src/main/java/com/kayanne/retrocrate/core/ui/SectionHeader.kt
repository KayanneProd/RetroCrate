package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kayanne.retrocrate.core.designsystem.CrateColors

/** Rail title + optional quiet subtitle and "See all". Marked as a heading for TalkBack navigation. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onSeeAllClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 40.dp, end = 24.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = CrateColors.Text,
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = CrateColors.TextTertiary)
        }
        if (onSeeAllClick != null) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                val interaction = remember { MutableInteractionSource() }
                Text(
                    text = "See all",
                    style = MaterialTheme.typography.labelMedium,
                    color = CrateColors.Focus,
                    modifier = Modifier
                        .crateFocus(shape = CircleShape, interactionSource = interaction)
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(interactionSource = interaction, indication = null, onClick = onSeeAllClick)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                )
            }
        }
    }
}
