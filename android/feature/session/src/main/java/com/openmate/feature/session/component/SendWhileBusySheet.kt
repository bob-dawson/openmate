package com.openmate.feature.session.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openmate.core.ui.component.AppModalBottomSheet
import com.openmate.feature.session.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendWhileBusySheet(
    canAskAside: Boolean,
    onSteer: () -> Unit,
    onQueue: () -> Unit,
    onAside: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
        ) {
            Text(
                text = stringResource(R.string.pending_send_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            BusySendOption(
                title = stringResource(R.string.pending_send_steer),
                description = stringResource(R.string.pending_send_steer_desc),
                enabled = true,
                onClick = onSteer,
            )
            BusySendOption(
                title = stringResource(R.string.pending_send_queue),
                description = stringResource(R.string.pending_send_queue_desc),
                enabled = true,
                onClick = onQueue,
            )
            BusySendOption(
                title = stringResource(R.string.pending_send_aside),
                description = stringResource(
                    if (canAskAside) R.string.pending_send_aside_desc else R.string.pending_send_aside_unavailable,
                ),
                enabled = canAskAside,
                onClick = onAside,
            )
        }
    }
}

@Composable
private fun BusySendOption(
    title: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val titleColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val descColor = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = titleColor,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = descColor,
        )
    }
}
