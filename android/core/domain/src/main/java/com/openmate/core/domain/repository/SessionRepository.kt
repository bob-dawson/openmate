package com.openmate.core.domain.repository

import com.openmate.core.domain.model.Session
import com.openmate.core.domain.model.SessionRevert
import com.openmate.core.domain.model.SessionRetryStatus
import com.openmate.core.domain.model.Workspace
import kotlinx.coroutines.flow.Flow

interface SessionRepository {
    suspend fun getSessions(directory: String?, limit: Int?, start: Long?): List<Session>
    suspend fun getSession(id: String): Session?
    suspend fun findChildSessionId(parentID: String, title: String, directory: String? = null): String?
    suspend fun createSession(title: String?, directory: String? = null): Session
    suspend fun deleteSession(id: String)
    suspend fun updateSession(id: String, title: String?, directory: String? = null)
    suspend fun abortSession(id: String, directory: String? = null, resume: Boolean = false)
    suspend fun backgroundSession(id: String, directory: String? = null)
    suspend fun refreshSessionStatuses(directory: String? = null)
    suspend fun syncSessionStatusFromRemote(sessionID: String)
    fun observeSessions(directory: String?): Flow<List<Session>>
    fun observeSession(id: String): Flow<Session?>
    fun observeSessionRetryStatus(id: String): Flow<SessionRetryStatus?>
    fun observeWorkspaces(): Flow<List<Workspace>>
    suspend fun addSessionDuration(id: String, increment: Long)
    suspend fun updateSessionModel(id: String, providerID: String?, modelID: String?, modelName: String?)
    suspend fun updateSessionStatus(id: String, status: String)
    suspend fun getSessionRetryStatus(id: String): SessionRetryStatus?
    suspend fun revertSession(sessionID: String, messageID: String, partID: String? = null, directory: String? = null)
    suspend fun unrevertSession(sessionID: String, directory: String? = null)
    suspend fun updateLocalRevert(sessionID: String, revert: SessionRevert?)
    suspend fun resolveMessageID(sessionID: String, timeCreated: Long): String?
    suspend fun resolveEvtID(sessionID: String, messageID: String): String?
}
