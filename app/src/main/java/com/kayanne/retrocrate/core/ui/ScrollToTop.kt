package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch

/** True while D-pad focus is in the top bar. Provided by the app frame (AppChrome). */
val LocalTopBarFocused = compositionLocalOf { false }

/**
 * Pressing Up always reveals the top of the page before reaching the tabs: when focus reaches the
 * top bar, the page's list scrolls all the way back. Call once per top-level screen.
 */
@Composable
fun ScrollToTopWithTopBar(state: LazyListState) {
    val topBarFocused = LocalTopBarFocused.current
    LaunchedEffect(topBarFocused) {
        if (topBarFocused && (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)) {
            state.animateScrollToItem(0)
        }
    }
}

/** The same, for a page that scrolls as one column. */
@Composable
fun ScrollToTopWithTopBar(state: ScrollState) {
    val topBarFocused = LocalTopBarFocused.current
    LaunchedEffect(topBarFocused) {
        if (topBarFocused && state.value > 0) state.animateScrollTo(0)
    }
}

/**
 * For a page's first section (spotlight, header, search field): taking focus scrolls the list fully
 * to the top, not just far enough to show the focused button — so the page title isn't left cut off.
 */
fun Modifier.scrollsToTopOnFocus(state: LazyListState): Modifier = composed {
    val scope = rememberCoroutineScope()
    onFocusChanged {
        if (it.hasFocus && (state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)) {
            scope.launch { state.animateScrollToItem(0) }
        }
    }
}

/**
 * The same, for a page that scrolls as one column; also for what sits above the page, such as its
 * Back button: reaching it with Up shows the top of the page first, as reaching the tabs does.
 */
fun Modifier.scrollsToTopOnFocus(state: ScrollState): Modifier = composed {
    val scope = rememberCoroutineScope()
    onFocusChanged {
        if (it.hasFocus && state.value > 0) scope.launch { state.animateScrollTo(0) }
    }
}

/**
 * The other end: when a Down press lands focus at the end of the page, the page scrolls all the way
 * to the bottom, not just far enough to show the focused row, so nothing is left cut off below it.
 * Put on the scrolling list itself.
 */
fun Modifier.scrollsToEndOnDown(state: LazyListState): Modifier = scrollsToEndOnDown(
    nearEnd = {
        val info = state.layoutInfo
        info.totalItemsCount > 0 && info.visibleItemsInfo.lastOrNull()?.index == info.totalItemsCount - 1
    },
    canScroll = { state.canScrollForward },
    toEnd = { state.animateScrollToItem(state.layoutInfo.totalItemsCount - 1) },
)

/** The same, for a page that scrolls as one column. */
fun Modifier.scrollsToEndOnDown(state: ScrollState): Modifier = scrollsToEndOnDown(
    nearEnd = { state.maxValue - state.value <= state.viewportSize },
    canScroll = { state.canScrollForward },
    toEnd = { state.animateScrollTo(state.maxValue) },
)

private fun Modifier.scrollsToEndOnDown(
    nearEnd: () -> Boolean,
    canScroll: () -> Boolean,
    toEnd: suspend () -> Unit,
): Modifier = composed {
    val scope = rememberCoroutineScope()
    onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
            scope.launch {
                // Let the press move focus and start bringing the new row into view first.
                withFrameNanos { }
                withFrameNanos { }
                if (canScroll() && nearEnd()) toEnd()
            }
        }
        false // never consumes the press: focus moves as usual
    }
}
