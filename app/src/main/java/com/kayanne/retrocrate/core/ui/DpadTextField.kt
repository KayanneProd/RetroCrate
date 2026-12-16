package com.kayanne.retrocrate.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange

/**
 * Lets the D-pad leave a text field. A text field keeps every arrow for its caret, so on a
 * controller the selection could get in and never out. Up and Down always leave; Left and Right
 * leave once the caret is already at that end of the text. Without a known caret (short fields
 * for a key, an email, a password) Left and Right always leave, so Save sits one press away. The keyboard goes away as the selection moves on.
 */
fun Modifier.dpadLeavesTextField(
    text: () -> String,
    selection: () -> TextRange? = { null },
): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val value = text()
        val sel = selection()
        val atStart = if (sel == null) true else sel.collapsed && sel.start == 0
        val atEnd = if (sel == null) true else sel.collapsed && sel.end == value.length
        val direction = when (event.key) {
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionLeft -> FocusDirection.Left.takeIf { atStart }
            Key.DirectionRight -> FocusDirection.Right.takeIf { atEnd }
            else -> null
        } ?: return@onPreviewKeyEvent false
        val moved = focusManager.moveFocus(direction)
        if (moved) keyboard?.hide()
        moved
    }
}
