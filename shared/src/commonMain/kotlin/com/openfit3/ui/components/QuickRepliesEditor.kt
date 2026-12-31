package com.openfit3.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.openfit3.band.QuickMessageSettings

@Composable
internal fun QuickRepliesEditor(
    quickResponses: List<String>,
    onQuickResponsesChange: (List<String>) -> Unit,
    callRejectMessages: List<String>,
    onCallRejectMessagesChange: (List<String>) -> Unit,
    connected: Boolean,
    statusMessage: String?,
    errorMessage: String?,
    onSave: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Messages sent from your watch when replying to notifications or declining a call.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        QuickMessageListEditor(
            title = "Quick reply messages",
            description = "Used for quick replies to notifications.",
            messages = quickResponses,
            maxCount = QuickMessageSettings.MAX_QUICK_RESPONSES,
            addLabel = "Add quick reply",
            onChange = onQuickResponsesChange,
        )
        QuickMessageListEditor(
            title = "Call decline messages",
            description = "Shown under Decline with message during incoming calls.",
            messages = callRejectMessages,
            maxCount = QuickMessageSettings.MAX_CALL_REJECT_MESSAGES,
            addLabel = "Add decline message",
            onChange = onCallRejectMessagesChange,
        )
        Button(
            onClick = onSave,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (connected) "Save & sync to watch" else "Save messages")
        }
        statusMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        errorMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun QuickMessageListEditor(
    title: String,
    description: String,
    messages: List<String>,
    maxCount: Int,
    addLabel: String,
    onChange: (List<String>) -> Unit,
) {
    val listScrollState = rememberScrollState()
    Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(listScrollState),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        ) {
            messages.forEachIndexed { index, message ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = message,
                        onValueChange = { updated ->
                            if (updated.length <= QuickMessageSettings.MAX_MESSAGE_CHARS) {
                                onChange(messages.toMutableList().also { it[index] = updated })
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            onChange(messages.toMutableList().also { it.removeAt(index) })
                        },
                        enabled = messages.size > 1,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Remove $title",
                        )
                    }
                }
            }
        }
        TextButton(
            onClick = { onChange(messages + "") },
            enabled = messages.size < maxCount,
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(addLabel)
        }
    }
}
