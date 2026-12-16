package com.openmate.feature.session.component

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.openmate.core.ui.component.AppAlertDialog
import com.openmate.core.ui.component.AppMarkdownText
import com.openmate.core.ui.theme.rememberScaledTextStyle
import com.openmate.feature.session.BtwError
import com.openmate.feature.session.BtwState
import com.openmate.feature.session.R

private val BtwCodeBlockBackground = Color(0xFF2a2a3a)
private val BtwCodeBlockText = Color(0xFFe0e0f0)

@Composable
fun BtwAnswerDialog(
    state: BtwState,
    onDismiss: () -> Unit,
) {
    val clipboardManager = LocalClipboardManager.current
    var copied by remember(state) { mutableStateOf(false) }
    val answer = state.answer

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.btw_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = state.question,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                when {
                    state.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.btw_thinking),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    state.error != null -> Text(
                        text = stringResource(
                            when (state.error) {
                                BtwError.UNSUPPORTED -> R.string.btw_unsupported
                                BtwError.EMPTY -> R.string.btw_empty
                                else -> R.string.btw_failed
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    else -> AppMarkdownText(
                        markdown = answer.orEmpty(),
                        style = rememberScaledTextStyle(
                            MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                        ),
                        syntaxHighlightColor = BtwCodeBlockBackground,
                        syntaxHighlightTextColor = BtwCodeBlockText,
                        isTextSelectable = true,
                    )
                }
            }
        },
        confirmButton = {
            if (!state.loading && state.error == null && !answer.isNullOrBlank()) {
                TextButton(
                    onClick = {
                        clipboardManager.setText(AnnotatedString(answer))
                        copied = true
                    },
                ) {
                    Text(stringResource(if (copied) R.string.btw_copied else R.string.btw_copy))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btw_close))
            }
        },
    )
}
