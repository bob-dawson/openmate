package com.openmate.core.domain.repository

import com.openmate.core.domain.model.DiffFile
import com.openmate.core.domain.model.SessionMessage
import com.openmate.core.domain.model.SessionMessageSyncEvent
import com.openmate.core.domain.model.SessionMessageSyncResult
import kotlinx.coroutines.flow.Flow

interface SessionMessageRepository {
    fun observeMessages(sessionId: String): Flow<List<SessionMessage>>
    fun observeSyncEvents(): Flow<SessionMessageSyncEvent>
    suspend fun getRecentWindow(sessionId: String, limit: Int): List<SessionMessage>
    suspend fun getOlderPage(sessionId: String, beforeTimeCreated: Long, beforeId: String, limit: Int): List<SessionMessage>
    suspend fun getOlderPageByUserTurns(sessionId: String, beforeTimeCreated: Long, beforeId: String, userTurns: Int): List<SessionMessage>
    suspend fun hasOlderUserMessage(sessionId: String, beforeTimeCreated: Long, beforeId: String): Boolean
    suspend fun findOlderUserMessage(sessionId: String, beforeTimeCreated: Long, beforeId: String): SessionMessage?
    suspend fun findBusyStartTime(sessionId: String): Long?
    suspend fun getLastRoundDuration(sessionId: String): Long? = null
    suspend fun getTurnStats(sessionId: String, finalAssistantMessageId: String): com.openmate.core.domain.model.SessionTurnStats? = null
    suspend fun needsContentRepair(sessionId: String, limit: Int = 30): Boolean
    suspend fun refreshRecentWindow(sessionId: String, limit: Int = 30)
    suspend fun initSync(sessionId: String, limit: Int = 30): SessionMessageSyncResult
    suspend fun incrementalSync(sessionId: String)
    suspend fun incrementalSyncAndNotify(sessionId: String)
    suspend fun fetchFullMessage(sessionId: String, messageId: String)
    suspend fun fetchMessageData(sessionId: String, messageId: String): kotlinx.serialization.json.JsonObject
    suspend fun fetchDiffFiles(sessionId: String, messageId: String, toolName: String, targetFilePath: String?): List<DiffFile>
    suspend fun fetchDiffFiles(
        sessionId: String,
        messageId: String,
        toolName: String,
        targetFilePath: String?,
        toolCallId: String?,
    ): List<DiffFile> = fetchDiffFiles(sessionId, messageId, toolName, targetFilePath)
    suspend fun getLastSeq(sessionId: String): Long?
    suspend fun rollbackSeq(sessionId: String, count: Long)
    suspend fun deleteMessage(sessionId: String, messageId: String)
}
