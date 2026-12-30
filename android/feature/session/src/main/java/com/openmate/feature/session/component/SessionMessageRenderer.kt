package com.openmate.feature.session.component
import com.openmate.core.ui.theme.rememberScaledTextStyle
import com.openmate.core.ui.component.AppDropdownMenu

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import com.openmate.core.domain.model.SessionMessage
import com.openmate.core.domain.model.SessionTurnStats
import com.openmate.core.domain.model.PermissionReply
import com.openmate.core.domain.model.PermissionRequest
import com.openmate.core.domain.model.QuestionRequest
import com.openmate.core.ui.component.MessageBubble
import com.openmate.core.ui.theme.CapAppFontScale
import com.openmate.feature.session.R
import com.openmate.feature.session.SessionMessageCompletion
import com.openmate.core.common.formatDurationMillis
import com.openmate.core.common.toTimeString
import com.openmate.core.ui.component.AppMarkdownText
import kotlinx.coroutines.delay
import com.openmate.core.domain.model.ToolCallState
import kotlinx.serialization.json.*
import kotlinx.serialization.json.put
import java.util.Locale

private val AgentColor = androidx.compose.ui.graphics.Color(0xFF9D7CD8)
private val CompactionCodeBlockBackground = androidx.compose.ui.graphics.Color(0xFF2a2a3a)
private val CompactionCodeBlockText = androidx.compose.ui.graphics.Color(0xFFe0e0f0)
private val TaskIdRegex = Regex("task_id:\\s*(ses_\\S+)")

private fun JsonObject?.str(key: String): String? =
    this?.get(key)?.let { if (it is JsonPrimitive) it.content else null }

internal fun extractSubtaskSessionId(
    metadata: JsonObject?,
    structured: JsonObject?,
    resultText: String?,
): String? {
    return metadata.str("sessionId")
        ?: metadata.str("sessionID")
        ?: structured.str("sessionId")
        ?: structured.str("sessionID")
        ?: resultText?.let { TaskIdRegex.find(it)?.groupValues?.getOrNull(1) }
}

internal fun extractToolItems(
    data: JsonObject,
    sessionId: String = "",
    messageId: String = "",
    imageLabel: String = "[image]",
    fileLabel: String = "[file]",
): List<DisplayItem.ToolItem> {
    val content = data["content"]?.jsonArray ?: return emptyList()
    val items = mutableListOf<DisplayItem.ToolItem>()
    val patches = mutableListOf<List<String>>()
    var index = 0
    while (index < content.size) {
        val obj = content[index].jsonObject
        when (obj["type"]?.jsonPrimitive?.contentOrNull) {
            "tool" -> {
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "tool"
                val state = obj["state"]?.jsonObject
                val status = state?.get("status")?.jsonPrimitive?.contentOrNull ?: ""
                val input = state?.get("input")?.toString()
                val structuredResult = state?.get("structured")
                val contentArr = state?.get("content")?.jsonArray
                val errorObj = state?.get("error")
                val callID = obj["callID"]?.jsonPrimitive?.contentOrNull
                    ?: state?.get("callID")?.jsonPrimitive?.contentOrNull
                    ?: obj["id"]?.jsonPrimitive?.contentOrNull
                val metadata = state?.get("metadata")?.jsonObject
                val structuredSessionId = (structuredResult as? JsonObject)?.str("sessionId")
                    ?: (structuredResult as? JsonObject)?.str("sessionID")
                val mergedMetadata = if (metadata != null) {
                    if (structuredSessionId != null && metadata.str("sessionId") == null && metadata.str("sessionID") == null) {
                        buildJsonObject {
                            metadata.forEach { (key, value) -> put(key, value) }
                            put("sessionId", JsonPrimitive(structuredSessionId))
                        }
                    } else {
                        metadata
                    }
                } else if (structuredSessionId != null) {
                    buildJsonObject { put("sessionId", JsonPrimitive(structuredSessionId)) }
                } else {
                    null
                }
                val resultText = when {
                    errorObj != null -> errorObj.toString()
                    contentArr != null && contentArr.isNotEmpty() -> {
                        contentArr.mapNotNull { elem ->
                            val item = elem as? JsonObject
                            when (item?.get("type")?.jsonPrimitive?.contentOrNull) {
                                "text" -> item["text"]?.jsonPrimitive?.contentOrNull
                                "file" -> {
                                    val mime = item["mime"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                    val name = item["name"]?.jsonPrimitive?.contentOrNull
                                        ?: item["filename"]?.jsonPrimitive?.contentOrNull
                                    val label = if (mime.startsWith("image/")) imageLabel else fileLabel
                                    if (name.isNullOrBlank()) label else "$label $name"
                                }
                                else -> null
                            }
                        }.joinToString("\n").ifBlank { null }
                    }
                    structuredResult != null -> structuredResult.toString()
                    else -> null
                }
                val nextPatchFiles = if (index + 1 < content.size) {
                    content[index + 1].jsonObject.takeIf {
                        it["type"]?.jsonPrimitive?.contentOrNull == "patch"
                    }?.get("files")?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
                } else {
                    null
                }
                items.add(
                    DisplayItem.ToolItem(
                        toolName = name,
                        state = when (status) {
                            "streaming" -> ToolCallState.RUNNING
                            "running" -> ToolCallState.RUNNING
                            "completed" -> ToolCallState.COMPLETED
                            "error" -> ToolCallState.ERROR
                            else -> ToolCallState.COMPLETED
                        },
                        args = input,
                        result = resultText,
                        files = nextPatchFiles ?: patches.removeFirstOrNull() ?: emptyList(),
                        hash = null,
                        callID = callID,
                        metadata = mergedMetadata,
                        sessionId = sessionId,
                        messageId = messageId,
                    ),
                )
                if (nextPatchFiles != null) {
                    index++
                }
            }
            "patch" -> {
                val files = obj["files"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
                patches.add(files)
            }
        }
        index++
    }
    return items
}

@Composable
fun SessionMessageRenderer(
    entity: SessionMessage,
    showReasoning: Boolean = true,
    compactMode: Boolean = false,
    isQueued: Boolean = false,
    userModelName: String? = null,
    onFullContentRequest: (messageId: String) -> Unit,
    onNavigateToSubtask: (subtaskSessionID: String, title: String) -> Unit = { _, _ -> },
    pendingQuestions: List<QuestionRequest> = emptyList(),
    pendingPermissions: List<PermissionRequest> = emptyList(),
    onReplyQuestion: (String, List<List<String>>) -> Unit = { _, _ -> },
    onRejectQuestion: (String) -> Unit = {},
    onReplyPermission: (String, PermissionReply, String?) -> Unit = { _, _, _ -> },
    runningAnchors: Map<String, Long> = emptyMap(),
    turnStats: SessionTurnStats? = null,
    onViewFile: ((filePath: String) -> Unit)? = null,
    onViewDiff: ((sessionId: String, messageId: String, toolName: String, filePath: String?, toolCallId: String?) -> Unit)? = null,
    onRevertToMessage: (String) -> Unit = {},
    onImageClick: ((messageId: String, index: Int) -> Unit)? = null,
    subtaskSessionIds: Map<String, String> = emptyMap(),
    onResolveSubtask: (String, String) -> Unit = { _, _ -> },
) {
    val dataJson = remember(entity.data) {
        runCatching { Json.parseToJsonElement(entity.data).jsonObject }.getOrNull()
    } ?: return

    when (entity.type) {
        "user" -> {
            val hasText = dataJson["text"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true
            val hasFiles = dataJson["files"]?.jsonArray?.isNotEmpty() == true || dataJson["content"]?.jsonArray?.any { it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "file" } == true
            if (!hasText && !hasFiles) return
            Column(modifier = Modifier.fillMaxWidth()) {
                UserMessageItem(
                    data = dataJson,
                    messageID = entity.id,
                    onRevertToMessage = onRevertToMessage,
                    onImageClick = onImageClick?.let { callback ->
                        { index -> callback(entity.id, index) }
                    },
                )
                MessageMetadata(
                    messageId = entity.id,
                    timeCreated = entity.timeCreated,
                    completedAt = null,
                    modelName = userModelName,
                    isQueued = isQueued,
                    runningAnchors = runningAnchors,
                )
            }
        }
        "assistant" -> {
            val content = dataJson["content"]?.jsonArray
            val errorMessage = extractAssistantErrorMessage(dataJson)
            val hasVisible = content?.any { item ->
                val obj = item.jsonObject
                val type = obj["type"]?.jsonPrimitive?.contentOrNull
                when (type) {
                    "text" -> obj["text"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true
                    "tool" -> !compactMode
                    "reasoning" -> !compactMode && obj["text"]?.jsonPrimitive?.contentOrNull?.isNotBlank() == true
                    "file" -> true
                    "step-start", "step-finish", "agent", "subtask", "compaction", "retry" -> !compactMode
                    else -> false
                }
            } == true || errorMessage != null
            if (!hasVisible) return
            val modelObj = dataJson["model"]?.jsonObject
            val modelName = modelObj?.get("name")?.jsonPrimitive?.contentOrNull
                ?: modelObj?.get("id")?.jsonPrimitive?.contentOrNull
            val finish = dataJson["finish"]?.jsonPrimitive?.contentOrNull
            val isStepRunning = entity.completedAt == null && finish == null
            val toolCount = if (compactMode) 0 else content?.count { it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "tool" } ?: 0
            Column(modifier = Modifier.fillMaxWidth()) {
                AssistantMessageItem(
                    data = dataJson,
                    sessionId = entity.sessionId,
                    messageId = entity.id,
                    showReasoning = showReasoning,
                    compactMode = compactMode,
                    onNavigateToSubtask = onNavigateToSubtask,
                    pendingQuestions = pendingQuestions,
                    pendingPermissions = pendingPermissions,
                    onReplyQuestion = onReplyQuestion,
                    onRejectQuestion = onRejectQuestion,
                    onReplyPermission = onReplyPermission,
                    onViewFile = onViewFile,
                    onViewDiff = onViewDiff,
                    subtaskSessionIds = subtaskSessionIds,
                    onResolveSubtask = onResolveSubtask,
                )
                if (errorMessage != null) {
                    AssistantErrorCard(errorMessage)
                }
                MessageMetadata(
                    messageId = entity.id,
                    timeCreated = entity.timeCreated,
                    completedAt = entity.completedAt,
                    modelName = modelName,
                    isQueued = false,
                    isStepRunning = isStepRunning,
                    toolCount = toolCount,
                    finish = finish,
                    runningAnchors = runningAnchors,
                    turnStats = if (entity.roundMark) turnStats else null,
                )
            }
        }
        "compaction" -> {
            CompactionMessageItem(
                entity = entity,
                data = dataJson,
                runningAnchors = runningAnchors,
            )
        }
        "synthetic" -> {
            SyntheticMessageItem(data = dataJson)
        }
        "skill" -> {
            SkillMessageItem(data = dataJson)
        }
        "shell" -> {
            ShellLifecycleMessageItem(data = dataJson)
        }
        "system" -> {
            SystemNoticeItem(data = dataJson)
        }
        else -> { }
    }
}

@Composable
private fun CompactionMessageItem(
    entity: SessionMessage,
    data: JsonObject,
    runningAnchors: Map<String, Long>,
) {
    val summary = data["summary"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val failed = data["status"]?.jsonPrimitive?.contentOrNull == "failed"
    val errorText = if (failed) extractAssistantErrorMessage(data) else null
    val completedAt = SessionMessageCompletion.displayCompletedAt(
        entity.completedAt,
        entity.type,
        data,
        entity.timeCreated,
    )
    val isRunning = completedAt == null
    var expanded by rememberSaveable(key = "compaction") { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = when {
                failed -> stringResource(R.string.compaction_failed)
                expanded -> "▾ ${stringResource(R.string.compaction_label)}"
                else -> "▸ ${stringResource(R.string.compaction_label)}"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = 4.dp, vertical = 3.dp)
                .clickable(enabled = summary.isNotBlank()) { expanded = !expanded },
        )
        MessageMetadata(
            messageId = entity.id,
            timeCreated = entity.timeCreated,
            completedAt = completedAt,
            modelName = null,
            isQueued = false,
            isStepRunning = isRunning,
            runningAnchors = runningAnchors,
        )
        if (errorText != null) {
            AssistantErrorCard(errorText)
        }
        AnimatedVisibility(visible = expanded && summary.isNotBlank()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                AppMarkdownText(
                    markdown = summary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    style = rememberScaledTextStyle(
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                    ),
                    syntaxHighlightColor = CompactionCodeBlockBackground,
                    syntaxHighlightTextColor = CompactionCodeBlockText,
                    isTextSelectable = true,
                )
            }
        }
    }
}

@Composable
private fun SystemNoticeItem(data: JsonObject) {
    val description = data["description"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    val text = data["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val collapsedLabel = description ?: text
    if (collapsedLabel.isBlank()) return
    var expanded by rememberSaveable(key = "system-notice") { mutableStateOf(false) }
    val canExpand = text.isNotBlank() && text != collapsedLabel
    Text(
        text = if (expanded && canExpand) text else collapsedLabel,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded && canExpand) Int.MAX_VALUE else 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp)
            .clickable(enabled = canExpand) { expanded = !expanded },
    )
}

private val SHELL_TEXT_COMMAND = Regex("""command="([^"]*)"""")
/**
 * V2 `synthetic` 消息：目前用于后台 shell 完成通知（metadata.source = "shell"），
 * 文本形如 `<shell id="sh_..." state="completed" command="sleep 60">`。
 */
@Composable
private fun SyntheticMessageItem(data: JsonObject) {
    val metadata = data["metadata"]?.jsonObject
    val source = metadata?.get("source")?.jsonPrimitive?.contentOrNull
    val text = data["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val description = data["description"]?.jsonPrimitive?.contentOrNull

    if (source == "shell") {
        val command = SHELL_TEXT_COMMAND.find(text)?.groupValues?.getOrNull(1).orEmpty()
        ShellNoticeRow(
            command = command.ifBlank { description.orEmpty() },
            state = metadata?.get("state")?.jsonPrimitive?.contentOrNull,
            exit = metadata?.get("exit")?.jsonPrimitive?.contentOrNull,
        )
    } else {
        val label = description?.takeIf { it.isNotBlank() }
            ?: text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        if (label.isNotBlank()) SystemNoticeRow(label = label)
    }
}

/** V2 `skill` 消息：只显示技能名称。 */
@Composable
private fun SkillMessageItem(data: JsonObject) {
    val name = data["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
    SystemNoticeRow(prefix = "skill", label = name.ifBlank { "skill" })
}

/** V2 `shell` 消息（独立 shell 生命周期记录）。 */
@Composable
private fun ShellLifecycleMessageItem(data: JsonObject) {
    ShellNoticeRow(
        command = data["command"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        state = data["status"]?.jsonPrimitive?.contentOrNull,
        exit = data["exit"]?.jsonPrimitive?.contentOrNull,
    )
}

@Composable
private fun ShellNoticeRow(command: String, state: String?, exit: String?) {
    val stateLabel = when {
        state.isNullOrBlank() -> null
        state.startsWith("complete") -> "complete"
        state.startsWith("run") -> "running"
        state == "error" || state == "failed" -> "failed"
        else -> state
    }
    val exitLabel = exit
        ?.takeIf { it.isNotBlank() && it != "0" && it != "null" }
        ?.let { formatExitCode(it) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "shell",
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.tertiary,
        )
        if (stateLabel != null) {
            Spacer(modifier = Modifier.width(6.dp))
            ToolTag(stateLabel)
        }
        if (command.isNotBlank()) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = command,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (exitLabel != null) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "exit $exitLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun formatExitCode(raw: String): String {
    val value = raw.trim().toLongOrNull() ?: return raw
    return if (value > Int.MAX_VALUE && value <= 0xFFFF_FFFFL) {
        (value - 0x1_0000_0000L).toString()
    } else {
        raw
    }
}

@Composable
private fun SystemNoticeRow(label: String, prefix: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (prefix != null) {
            Text(
                text = prefix,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.tertiary,
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun extractAssistantErrorMessage(data: JsonObject): String? {
    val error = data["error"] ?: return null
    if (error is JsonPrimitive && error.isString) {
        return error.content.takeIf { it.isNotBlank() }
    }
    val errorObject = error.jsonObject
    val direct = errorObject["message"]?.jsonPrimitive?.contentOrNull
    if (!direct.isNullOrBlank()) return direct
    val nested = errorObject["data"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    return nested?.takeIf { it.isNotBlank() }
}

@Composable
private fun MessageMetadata(
    messageId: String,
    timeCreated: Long,
    completedAt: Long?,
    modelName: String?,
    isQueued: Boolean,
    isStepRunning: Boolean = false,
    toolCount: Int = 0,
    finish: String? = null,
    runningAnchors: Map<String, Long> = emptyMap(),
    turnStats: SessionTurnStats? = null,
) {
    if (timeCreated <= 0) return
    val timeText = timeCreated.toTimeString()

    val hmsFmt = stringResource(R.string.duration_hms)
    val msFmt = stringResource(R.string.duration_ms)
    val sFmt = stringResource(R.string.duration_s)

    val durationText = if (isStepRunning) {
        val phoneAnchor = runningAnchors[messageId] ?: SystemClock.elapsedRealtime()
        var elapsed by remember { mutableStateOf(SystemClock.elapsedRealtime() - phoneAnchor) }
        LaunchedEffect(phoneAnchor) {
            while (true) {
                delay(1000)
                elapsed = SystemClock.elapsedRealtime() - phoneAnchor
            }
        }
        formatDurationMillis(elapsed,
            formatHms = { h, m, s -> hmsFmt.format(h, m, s) },
            formatMs = { m, s -> msFmt.format(m, s) },
            formatS = { s -> sFmt.format(s) },
        )
    } else if (completedAt != null && completedAt > timeCreated) {
        formatDurationMillis(completedAt - timeCreated,
            formatHms = { h, m, s -> hmsFmt.format(h, m, s) },
            formatMs = { m, s -> msFmt.format(m, s) },
            formatS = { s -> sFmt.format(s) },
        )
    } else ""

    val modelText = modelName?.let { " · $it" } ?: ""
    val toolText = if (toolCount > 0) stringResource(R.string.tool_count, toolCount) else ""
    val finishText = when {
        isStepRunning -> ""
        finish == "tool-calls" -> stringResource(R.string.step_continuing)
        finish == "error" -> stringResource(R.string.step_error)
        finish == "stop" -> ""
        else -> ""
    }
    val turnStatsText = if (turnStats != null) {
        val turnDurationText = formatDurationMillis(
            turnStats.durationMs,
            formatHms = { h, m, s -> hmsFmt.format(h, m, s) },
            formatMs = { m, s -> msFmt.format(m, s) },
            formatS = { s -> sFmt.format(s) },
        )
        val speedText = turnStats.tokensPerSecond?.let { speed ->
            stringResource(R.string.tokens_per_second, String.format(Locale.US, "%.1f", speed))
        } ?: ""
        stringResource(R.string.turn_duration, turnDurationText) + speedText
    } else ""

    // Metadata is secondary: cap its scale so it stays on one line at extra-large sizes.
    CapAppFontScale(maxFontScale = 1.5f) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isStepRunning) {
            CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                strokeWidth = 1.5.dp,
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        if (isQueued) {
            QueuedBadge()
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = timeText +
                (if (durationText.isNotBlank()) " · $durationText" else "") +
                toolText + finishText + modelText + turnStatsText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AssistantErrorCard(message: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
fun UserMessageItem(
    data: JsonObject,
    messageID: String,
    onRevertToMessage: (String) -> Unit = {},
    onImageClick: ((Int) -> Unit)? = null,
) {
    var showMenu by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
    val text = data["text"]?.jsonPrimitive?.contentOrNull ?: ""

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = { showMenu = true },
            ),
    ) {
        Column {
            if (text.isNotBlank()) {
                MessageBubble(text = text, isUser = true, isTextSelectable = false, modifier = Modifier.fillMaxWidth())
            }
            val files = data["files"]?.jsonArray
            if (files != null) {
                var imageIndex = 0
                val imageIndexes = mutableListOf<Int>()
                val otherFiles = mutableListOf<Pair<String, String>>()
                for (file in files) {
                    val obj = file as? JsonObject ?: continue
                    val mime = obj["mime"]?.jsonPrimitive?.contentOrNull ?: "file"
                    val name = obj["name"]?.jsonPrimitive?.contentOrNull
                        ?: obj["filename"]?.jsonPrimitive?.contentOrNull
                    if (mime.startsWith("image/")) {
                        imageIndexes += imageIndex
                        imageIndex++
                    } else if (name != null) {
                        otherFiles += mime to name
                    }
                }
                if (imageIndexes.isNotEmpty()) {
                    Row(
                        modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        imageIndexes.forEach { index ->
                            ImageChip(index = index + 1, onClick = { onImageClick?.invoke(index) })
                        }
                    }
                }
                otherFiles.forEach { (mime, name) ->
                    FileAttachmentTag(mime = mime, filename = name)
                }
            }
            val content = data["content"]?.jsonArray
            if (content != null) {
                for (item in content) {
                    val obj = item.jsonObject
                    if (obj["type"]?.jsonPrimitive?.contentOrNull == "file") {
                        val mime = obj["mime"]?.jsonPrimitive?.contentOrNull ?: "file"
                        val filename = obj["filename"]?.jsonPrimitive?.contentOrNull
                        if (filename != null) {
                            FileAttachmentTag(mime = mime, filename = filename)
                        }
                    }
                }
            }
        }
        AppDropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            DropdownMenuItem(
                text = { Text("Copy") },
                onClick = {
                    if (text.isNotBlank()) {
                        clipboardManager.setText(AnnotatedString(text))
                    }
                    showMenu = false
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.revert_to_here)) },
                onClick = {
                    onRevertToMessage(messageID)
                    showMenu = false
                },
            )
        }
    }
}

@Composable
fun AssistantMessageItem(
    data: JsonObject,
    sessionId: String = "",
    messageId: String = "",
    showReasoning: Boolean = true,
    compactMode: Boolean = false,
    onNavigateToSubtask: (String, String) -> Unit = { _, _ -> },
    pendingQuestions: List<QuestionRequest> = emptyList(),
    pendingPermissions: List<PermissionRequest> = emptyList(),
    onReplyQuestion: (String, List<List<String>>) -> Unit = { _, _ -> },
    onRejectQuestion: (String) -> Unit = {},
    onReplyPermission: (String, PermissionReply, String?) -> Unit = { _, _, _ -> },
    onViewFile: ((filePath: String) -> Unit)? = null,
    onViewDiff: ((sessionId: String, messageId: String, toolName: String, filePath: String?, toolCallId: String?) -> Unit)? = null,
    subtaskSessionIds: Map<String, String> = emptyMap(),
    onResolveSubtask: (String, String) -> Unit = { _, _ -> },
) {
    val content = data["content"]?.jsonArray ?: return
    val reasoningExpanded = rememberSaveable(key = "reasoning") { mutableStateOf(false) }
    val imageLabel = stringResource(R.string.tool_file_image_placeholder)
    val fileLabel = stringResource(R.string.tool_file_file_placeholder)
    val toolItems = remember(data, sessionId, messageId, imageLabel, fileLabel) {
        extractToolItems(
            data = data,
            sessionId = sessionId,
            messageId = messageId,
            imageLabel = imageLabel,
            fileLabel = fileLabel,
        )
    }
    var toolIndex = 0

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
        for (item in content) {
            val obj = item.jsonObject
            when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                "text" -> {
                    val text = obj["text"]?.jsonPrimitive?.contentOrNull ?: ""
                    if (text.isNotBlank()) {
                        MessageBubble(text = text, isUser = false, modifier = Modifier.fillMaxWidth())
                    }
                }
                "tool" -> {
                    val displayItem = toolItems.getOrNull(toolIndex++) ?: continue
                    val name = displayItem.toolName
                    val status = when (displayItem.state) {
                        ToolCallState.PENDING -> "pending"
                        ToolCallState.RUNNING -> "running"
                        ToolCallState.COMPLETED -> "completed"
                        ToolCallState.ERROR -> "error"
                    }
                    if (compactMode) {
                        val isInteractiveQuestion = name == "question" && status == "running"
                        val isPendingPermission = status in listOf("pending", "running") &&
                            displayItem.callID?.let { cid -> pendingPermissions.any { it.tool?.callID == cid } } == true
                        if (!isInteractiveQuestion && !isPendingPermission) continue
                    }
                    val input = displayItem.args
                    val resultText = displayItem.result
                    val metadata = displayItem.metadata
                    val callID = displayItem.callID
                    val structuredResult = runCatching {
                        displayItem.result?.let { Json.parseToJsonElement(it).jsonObject }
                    }.getOrNull()

                    if (status == "pending" || status == "running") {
                        val matchedQ = callID?.let { cid ->
                            pendingQuestions.find { it.tool?.callID == cid }
                        }
                        if (matchedQ != null) {
                            QuestionCard(
                                questions = matchedQ.questions,
                                matchedRequest = matchedQ,
                                onReply = { answers -> onReplyQuestion(matchedQ.id, answers) },
                                onReject = { onRejectQuestion(matchedQ.id) },
                            )
                        } else if (name == "question" && status == "running") {
                            val parsedQuestions = remember(input) { parseQuestionArgs(input) }
                            if (parsedQuestions != null) {
                                QuestionCard(
                                    questions = parsedQuestions,
                                    matchedRequest = null,
                                    onReply = null,
                                    onReject = null,
                                )
                            } else {
                                InlineToolLine(displayItem, onViewFile)
                            }
                        } else {
                            val matchedPerm = callID?.let { cid ->
                                pendingPermissions.find { it.tool?.callID == cid }
                            }
                            if (matchedPerm != null) {
                                PermissionCard(
                                    request = matchedPerm,
                                    onReply = { reply, msg -> onReplyPermission(matchedPerm.id, reply, msg) },
                                )
                            } else if (name == "subagent") {
                                val summary = toolSummary(name, input, resultText, metadata)
                                val subtaskSessionID = remember(metadata, structuredResult, resultText, callID, subtaskSessionIds) {
                                    extractSubtaskSessionId(
                                        metadata = metadata,
                                        structured = structuredResult?.jsonObject,
                                        resultText = resultText,
                                    ) ?: callID?.let { subtaskSessionIds[it] }
                                }
                                LaunchedEffect(callID, subtaskSessionID) {
                                    if (subtaskSessionID == null && callID != null && summary.text.isNotBlank()) {
                                        onResolveSubtask(callID, summary.text)
                                    }
                                }
                                val subtaskPerms = subtaskSessionID?.let { sid ->
                                    pendingPermissions.filter { it.sessionID == sid }
                                } ?: emptyList()
                                val subtaskQs = subtaskSessionID?.let { sid ->
                                    pendingQuestions.filter { it.sessionID == sid }
                                } ?: emptyList()
                                TaskToolLine(
                                    item = displayItem,
                                    summary = summary,
                                    subtaskSessionID = subtaskSessionID,
                                    onNavigate = onNavigateToSubtask,
                                    subtaskPermissions = subtaskPerms,
                                    subtaskQuestions = subtaskQs,
                                    onReplyPermission = onReplyPermission,
                                    onReplyQuestion = onReplyQuestion,
                                    onRejectQuestion = onRejectQuestion,
                                )
                            } else if (status == "pending") {
                                PendingToolLine(displayItem)
                            } else {
                                val summary = toolSummary(name, input, resultText, metadata)
                                if (name == "execute") {
                                    ExecuteToolLine(displayItem, onViewFile)
                                } else if (shouldExpandRunningTool(displayItem)) {
                                    BlockToolLine(displayItem, summary, onViewFile, onViewDiff)
                                } else {
                                    RunningToolLine(displayItem, onViewFile)
                                }
                            }
                        }
                    } else if (name == "subagent") {
                        val summary = toolSummary(name, input, resultText, metadata)
                        TaskToolLine(
                            item = displayItem,
                            summary = summary,
                            subtaskSessionID = displayItem.callID?.let { subtaskSessionIds[it] },
                            onNavigate = onNavigateToSubtask,
                        )
                    } else if (status == "error") {
                        if (name == "question" && isDismissedQuestionError(resultText)) {
                            DismissedQuestionToolLine()
                        } else {
                            ErrorToolLine(displayItem)
                        }
                    } else {
                        val summary = toolSummary(name, input, resultText, metadata)
                        val questionAnswers = if (name == "question") extractQuestionAnswers(metadata) else null
                        val parsedQuestions = if (name == "question") parseQuestionArgs(input) else null
                        if (name == "question" && parsedQuestions != null && questionAnswers != null) {
                            CompletedQuestionToolCard(
                                questions = parsedQuestions,
                                answers = questionAnswers,
                            )
                        } else if (name == "execute") {
                            ExecuteToolLine(displayItem, onViewFile)
                        } else if (summary.isBlock) {
                            BlockToolLine(displayItem, summary, onViewFile, onViewDiff)
                        } else {
                            InlineToolLine(displayItem, onViewFile)
                        }
                    }
                }
                "reasoning" -> {
                    val text = obj["text"]?.jsonPrimitive?.contentOrNull ?: ""
                    if (text.isNotBlank() && showReasoning) {
                        val filtered = text.replace(Regex("\\[REDACTED\\][\\s\\S]*?\\[REDACTED\\]"), "[REDACTED]")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 8.dp, top = 4.dp)
                                .clickable { reasoningExpanded.value = !reasoningExpanded.value },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(16.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (reasoningExpanded.value) "▼ Thinking" else "▶ Thinking",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                            )
                        }
                        AnimatedVisibility(visible = reasoningExpanded.value) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .fillMaxWidth()
                                        .padding(start = 8.dp)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = filtered,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                            }
                        }
                    }
                }
                "step-start" -> {}
                "step-finish" -> {}
                "agent" -> {
                    if (compactMode) continue
                    val agentName = obj["name"]?.jsonPrimitive?.contentOrNull ?: ""
                    Text(
                        text = "▸ agent: $agentName",
                        style = MaterialTheme.typography.bodySmall,
                        color = AgentColor,
                        modifier = Modifier.padding(vertical = 1.dp),
                    )
                }
                "subtask" -> {
                    if (compactMode) continue
                    val desc = obj["description"]?.jsonPrimitive?.contentOrNull
                        ?: obj["prompt"]?.jsonPrimitive?.contentOrNull ?: ""
                    Text(
                        text = "▸ subtask: $desc",
                        style = MaterialTheme.typography.bodySmall,
                        color = AgentColor,
                        modifier = Modifier.padding(vertical = 1.dp),
                    )
                }
                "compaction" -> {
                    if (compactMode) continue
                    Text(
                        text = "▸ ${stringResource(R.string.compaction_label)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 1.dp),
                    )
                }
                "retry" -> {
                    if (compactMode) continue
                    val attempt = obj["attempt"]?.jsonPrimitive?.intOrNull
                    val error = obj["error"]?.jsonPrimitive?.contentOrNull
                    val retryText = "▸ retry" + (attempt?.let { " #$it" } ?: "") + (error?.let { ": $it" } ?: "")
                    Text(
                        text = retryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueuedBadge() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.primary)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = stringResource(R.string.queued),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

@Composable
private fun ImageChip(index: Int, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = stringResource(R.string.image_n, index),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun FileAttachmentTag(mime: String, filename: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(4.dp),
                )
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = mime.ifBlank { "file" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .background(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(4.dp),
                )
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = filename,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
