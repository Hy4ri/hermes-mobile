package com.m57.hermescontrol.ui.chat

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.rememberSelectionState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference

/**
 * Formats a transcript selection as a Markdown blockquote ("> " per line).
 * A trailing newline is dropped so no dangling quote marker is emitted.
 */
internal fun quoteSelectionText(text: String): String {
    if (text.isBlank()) return ""
    return text
        .lines()
        .dropLastWhile { it.isBlank() }
        .joinToString("\n") { "> $it" }
}

/**
 * Drop-in replacement for [SelectionContainer] that appends a "Reply" action to
 * the text-selection toolbar. The selected text — joined across Markdown blocks
 * by the selection state — is quoted and handed to [onReplyWithSelection].
 */
@Composable
internal fun ReplySelectionContainer(
    onReplyWithSelection: (String) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val selectionState = rememberSelectionState()
    val toolbar = remember { ReplySelectionToolbar() }
    var containerCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(modifier = modifier) {
        CompositionLocalProvider(LocalTextToolbar provides toolbar) {
            SelectionContainer(
                state = selectionState,
                modifier = Modifier.onGloballyPositioned { containerCoordinates = it },
            ) {
                content()
            }
        }

        val menu = toolbar.menuState
        val coordinates = containerCoordinates
        if (menu != null && coordinates != null) {
            val anchor = coordinates.localToWindow(Offset(menu.rect.left, menu.rect.bottom))
            SelectionToolbarPopup(
                anchor = anchor,
                onCopy = {
                    menu.onCopyRequested?.invoke()
                    toolbar.hide()
                },
                onSelectAll = { menu.onSelectAllRequested?.invoke() },
                onReply = {
                    val selected = selectionState.selectedTexts.joinToString("\n") { it.text }
                    toolbar.hide()
                    selectionState.clear()
                    if (selected.isNotBlank()) onReplyWithSelection(quoteSelectionText(selected))
                },
                onDismiss = toolbar::hide,
            )
        }
    }
}

private class ReplySelectionToolbar : TextToolbar {
    private val _menuState = mutableStateOf<SelectionMenuState?>(null)

    val menuState: SelectionMenuState?
        get() = _menuState.value

    override val status: TextToolbarStatus
        get() = if (_menuState.value == null) TextToolbarStatus.Hidden else TextToolbarStatus.Shown

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        _menuState.value =
            SelectionMenuState(
                rect = rect,
                onCopyRequested = onCopyRequested,
                onSelectAllRequested = onSelectAllRequested,
            )
    }

    override fun hide() {
        _menuState.value = null
    }
}

private data class SelectionMenuState(
    val rect: Rect,
    val onCopyRequested: (() -> Unit)?,
    val onSelectAllRequested: (() -> Unit)?,
)

@Composable
private fun SelectionToolbarPopup(
    anchor: Offset,
    onCopy: () -> Unit,
    onSelectAll: () -> Unit,
    onReply: () -> Unit,
    onDismiss: () -> Unit,
) {
    Popup(
        popupPositionProvider =
            remember(anchor) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize,
                    ): IntOffset {
                        val x =
                            anchor.x
                                .toInt()
                                .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
                        val y =
                            anchor.y
                                .toInt()
                                .coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
                        return IntOffset(x, y)
                    }
                }
            },
        onDismissRequest = onDismiss,
    ) {
        SelectionToolbarContent(
            onCopy = onCopy,
            onSelectAll = onSelectAll,
            onReply = onReply,
        )
    }
}

@Composable
private fun SelectionToolbarContent(
    onCopy: () -> Unit,
    onSelectAll: () -> Unit,
    onReply: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 3.dp,
    ) {
        Row {
            TextButton(onClick = onReply) {
                Text(text = stringResource(R.string.chat_selection_reply))
            }
            TextButton(onClick = onCopy) {
                Text(text = stringResource(R.string.chat_selection_copy))
            }
            TextButton(onClick = onSelectAll) {
                Text(text = stringResource(R.string.chat_selection_select_all))
            }
        }
    }
}

@Preview(name = "Reply selection toolbar", widthDp = 360, heightDp = 96)
@Composable
private fun ReplySelectionToolbarLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            SelectionToolbarContent(
                onCopy = {},
                onSelectAll = {},
                onReply = {},
            )
        }
    }
}

@Preview(name = "Reply selection toolbar dark", widthDp = 360, heightDp = 96, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ReplySelectionToolbarDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            SelectionToolbarContent(
                onCopy = {},
                onSelectAll = {},
                onReply = {},
            )
        }
    }
}

@Preview(name = "Reply selection toolbar arabic", widthDp = 400, heightDp = 96, fontScale = 1.5f, locale = "ar")
@Composable
private fun ReplySelectionToolbarArabicPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            SelectionToolbarContent(
                onCopy = {},
                onSelectAll = {},
                onReply = {},
            )
        }
    }
}
