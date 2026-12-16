package com.openmate.core.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import dev.jeziellago.compose.markdowntext.MarkdownText

@Composable
fun AppMarkdownText(
    markdown: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    syntaxHighlightColor: Color = Color.LightGray,
    syntaxHighlightTextColor: Color = Color.Unspecified,
    isTextSelectable: Boolean = false,
    enableSoftBreakAddsNewLine: Boolean = false,
) {
    MarkdownText(
        markdown = markdown,
        modifier = modifier,
        style = style,
        syntaxHighlightColor = syntaxHighlightColor,
        syntaxHighlightTextColor = syntaxHighlightTextColor,
        isTextSelectable = isTextSelectable,
        enableSoftBreakAddsNewLine = enableSoftBreakAddsNewLine,
        afterSetMarkdown = { view ->
            MarkdownFocusTracker.track(view)
        },
    )
}
