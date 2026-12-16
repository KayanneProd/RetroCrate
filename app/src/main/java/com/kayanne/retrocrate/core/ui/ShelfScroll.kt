package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How a shelf scrolls to the box the D-pad lands on: the box stops at the shelf's own margin, in
 * line with its title, never flush against the screen edge. (By default a row scrolls back only as
 * far as the screen edge, so after going right and coming back, the first box sat further left
 * than every other shelf.)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShelfScroll(edge: Dp = 40.dp, content: @Composable () -> Unit) {
    val edgePx = with(LocalDensity.current) { edge.toPx() }
    val spec = remember(edgePx) { ShelfBringIntoViewSpec(edgePx) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

@OptIn(ExperimentalFoundationApi::class)
internal class ShelfBringIntoViewSpec(private val edgePx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val start = edgePx
        val end = containerSize - edgePx
        return when {
            // Too big to fit between the margins: line its start up with the margin.
            size > end - start -> offset - start
            offset < start -> offset - start
            offset + size > end -> offset + size - end
            else -> 0f
        }
    }
}
