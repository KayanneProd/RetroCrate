package com.kayanne.retrocrate.core.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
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
