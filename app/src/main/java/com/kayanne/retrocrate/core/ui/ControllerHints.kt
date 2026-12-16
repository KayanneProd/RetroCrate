package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayanne.retrocrate.core.designsystem.CrateColors

/** One "press this to do that" hint. [button] is the face label: A, B, X, Y, L1, R1… */
data class Hint(val button: String, val action: String)

/**
 * The controller-hint bar at the bottom of controller-driven screens (DESIGN.md §1 Usability:
 * shown, not memorized). Hidden from TalkBack — the actions are reachable as normal buttons.
 */
@Composable
fun ControllerHints(hints: List<Hint>, modifier: Modifier = Modifier, fade: Boolean = true) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            // The fade keeps hints legible over scrolling content; skip it on a solid panel.
            .then(if (fade) Modifier.background(Brush.verticalGradient(0f to CrateColors.Bg.copy(alpha = 0f), 0.6f to CrateColors.Bg.copy(alpha = 0.96f))) else Modifier)
            .padding(horizontal = 24.dp)
            .clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEach { hint ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ButtonGlyph(hint.button)
                Text(hint.action, style = MaterialTheme.typography.labelMedium, color = CrateColors.TextSecondary, modifier = Modifier.opticalCenter(MaterialTheme.typography.labelMedium))
            }
        }
    }
}

@Composable
fun ButtonGlyph(label: String, modifier: Modifier = Modifier) {
    val shoulder = label.length > 1
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 20.dp)
            .height(20.dp)
            .clip(if (shoulder) RoundedCornerShape(6.dp) else CircleShape)
            .background(CrateColors.Text)
            .padding(horizontal = if (shoulder) 5.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = CrateColors.Bg, fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.opticalCenter(11.sp))
    }
}
