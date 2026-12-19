package com.openmate.core.database.dao

import androidx.room.*
import com.openmate.core.database.entity.SessionMessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionMessageDao {
    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId ORDER BY timeCreated ASC")
    fun observeBySession(sessionId: String): Flow<List<SessionMessageEntity>>

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId ORDER BY timeCreated DESC LIMIT :limit")
    suspend fun getBySessionDesc(sessionId: String, limit: Int): List<SessionMessageEntity>

    @Query(
        """
        SELECT * FROM (
            SELECT * FROM session_message
            WHERE sessionId = :sessionId
            ORDER BY timeCreated DESC, id DESC
            LIMIT :limit
        ) ORDER BY timeCreated ASC, id ASC
        """,
    )
    suspend fun getRecentWindow(sessionId: String, limit: Int): List<SessionMessageEntity>

    @Query(
        """
        SELECT * FROM (
            SELECT * FROM session_message
            WHERE sessionId = :sessionId
              AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id < :beforeId))
            ORDER BY timeCreated DESC, id DESC
            LIMIT :limit
        ) ORDER BY timeCreated ASC, id ASC
        """,
    )
    suspend fun getOlderPage(
        sessionId: String,
        beforeTimeCreated: Long,
        beforeId: String,
        limit: Int,
    ): List<SessionMessageEntity>

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId ORDER BY timeCreated ASC")
    suspend fun getAllBySession(sessionId: String): List<SessionMessageEntity>

    @Query("SELECT * FROM session_message WHERE id = :id")
    suspend fun getById(id: String): SessionMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SessionMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SessionMessageEntity>)

    @Query("DELETE FROM session_message WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM session_message WHERE sessionId = :sessionId AND id >= :fromId AND id <= :toId")
    suspend fun deleteRange(sessionId: String, fromId: String, toId: String)

    @Query("DELETE FROM session_message WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: String)

    @Query("SELECT COUNT(*) FROM session_message WHERE sessionId = :sessionId")
    suspend fun countBySession(sessionId: String): Int

    @Query("""
        SELECT COUNT(*) FROM (
            SELECT type, data FROM session_message
            WHERE sessionId = :sessionId
            ORDER BY timeCreated DESC, id DESC
            LIMIT :limit
        )
        WHERE type = 'assistant' AND data LIKE '%"content":[]%'
    """)
    suspend fun countAssistantMessagesMissingParts(sessionId: String, limit: Int): Int

    @Query("SELECT id FROM session_message WHERE sessionId = :sessionId ORDER BY timeCreated ASC, id ASC LIMIT 1")
    suspend fun getFirstId(sessionId: String): String?

    @Query("SELECT id FROM session_message WHERE sessionId = :sessionId ORDER BY timeCreated DESC, id DESC LIMIT 1")
    suspend fun getLastId(sessionId: String): String?

    @Query("""
        SELECT * FROM session_message
        WHERE sessionId = :sessionId
          AND type = 'user'
          AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id < :beforeId))
        ORDER BY timeCreated DESC, id DESC
        LIMIT 1 OFFSET :offset
    """)
    suspend fun findNthOlderUserMessage(sessionId: String, beforeTimeCreated: Long, beforeId: String, offset: Int): SessionMessageEntity?

    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM session_message
            WHERE sessionId = :sessionId
              AND type = 'user'
              AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id < :beforeId))
        )
    """)
    suspend fun hasOlderUserMessage(sessionId: String, beforeTimeCreated: Long, beforeId: String): Boolean

    @Query("""
        SELECT * FROM session_message
        WHERE sessionId = :sessionId
          AND (timeCreated > :anchorTimeCreated OR (timeCreated = :anchorTimeCreated AND id >= :anchorId))
          AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id < :beforeId))
        ORDER BY timeCreated ASC, id ASC
    """)
    suspend fun getMessagesBetween(sessionId: String, anchorTimeCreated: Long, anchorId: String, beforeTimeCreated: Long, beforeId: String): List<SessionMessageEntity>

    @Transaction
    suspend fun getOlderPageByUserTurns(sessionId: String, beforeTimeCreated: Long, beforeId: String, userTurns: Int): List<SessionMessageEntity> {
        val anchor = findNthOlderUserMessage(sessionId, beforeTimeCreated, beforeId, userTurns - 1)
        return if (anchor != null) {
            getMessagesBetween(sessionId, anchor.timeCreated, anchor.id, beforeTimeCreated, beforeId)
        } else {
            getOlderPage(sessionId, beforeTimeCreated, beforeId, Int.MAX_VALUE)
        }
    }

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId AND type = 'assistant' AND roundMark = 0 AND completedAt IS NULL ORDER BY timeCreated DESC LIMIT 1")
    suspend fun getLatestIncompleteAssistant(sessionId: String): SessionMessageEntity?

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId AND type = 'assistant' AND roundMark = 0 ORDER BY timeCreated DESC LIMIT 1")
    suspend fun getLatestAssistant(sessionId: String): SessionMessageEntity?

    @Query("""
        SELECT CASE
            WHEN EXISTS (
                SELECT 1 FROM session_message
                WHERE sessionId = :sessionId
                  AND type = 'assistant'
                  AND completedAt IS NULL
            )
            THEN COALESCE(
                (SELECT m.timeCreated FROM session_message m
                 WHERE m.sessionId = :sessionId
                   AND m.type = 'user'
                   AND m.timeCreated < (
                     SELECT timeCreated FROM session_message
                     WHERE sessionId = :sessionId
                       AND type = 'assistant'
                       AND completedAt IS NULL
                     ORDER BY timeCreated ASC
                     LIMIT 1
                   )
                 ORDER BY m.timeCreated DESC
                 LIMIT 1),
                (SELECT timeCreated FROM session_message
                 WHERE sessionId = :sessionId
                 ORDER BY timeCreated ASC
                 LIMIT 1)
            )
            ELSE NULL
        END
    """)
    suspend fun findBusyStartTime(sessionId: String): Long?

    @Query("""
        SELECT id, timeCreated, completedAt FROM session_message
        WHERE sessionId = :sessionId
          AND type = 'assistant'
          AND completedAt IS NOT NULL
        ORDER BY timeCreated DESC, id DESC
        LIMIT 1
    """)
    suspend fun getLastCompletedAssistantTime(sessionId: String): LastAssistantTime?

    @Query("""
        SELECT id, timeCreated FROM session_message
        WHERE sessionId = :sessionId
          AND type = 'idle'
          AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id < :beforeId))
        ORDER BY timeCreated DESC, id DESC
        LIMIT 1
    """)
    suspend fun getLatestIdleBefore(
        sessionId: String,
        beforeTimeCreated: Long,
        beforeId: String,
    ): MessagePosition?

    @Query("""
        SELECT id, timeCreated FROM session_message
        WHERE sessionId = :sessionId
          AND type IN ('user', 'synthetic')
          AND (timeCreated > :afterTimeCreated OR (timeCreated = :afterTimeCreated AND id > :afterId))
          AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id < :beforeId))
        ORDER BY timeCreated ASC, id ASC
        LIMIT 1
    """)
    suspend fun getEarliestInputBetween(
        sessionId: String,
        afterTimeCreated: Long,
        afterId: String,
        beforeTimeCreated: Long,
        beforeId: String,
    ): MessagePosition?

    @Query("SELECT EXISTS(SELECT 1 FROM session_message WHERE sessionId = :sessionId AND type = 'idle')")
    suspend fun hasAnyIdle(sessionId: String): Boolean

    @Query("""
        SELECT id, timeCreated FROM session_message
        WHERE sessionId = :sessionId
          AND type IN ('user', 'synthetic')
          AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id < :beforeId))
        ORDER BY timeCreated ASC, id ASC
        LIMIT 1
    """)
    suspend fun getEarliestInputBefore(
        sessionId: String,
        beforeTimeCreated: Long,
        beforeId: String,
    ): MessagePosition?

    @Query("""
        SELECT id, timeCreated FROM session_message
        WHERE sessionId = :sessionId
          AND type IN ('user', 'synthetic')
          AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id < :beforeId))
        ORDER BY timeCreated DESC, id DESC
        LIMIT 1
    """)
    suspend fun getLatestInputBefore(
        sessionId: String,
        beforeTimeCreated: Long,
        beforeId: String,
    ): MessagePosition?

    @Query("""
        SELECT * FROM session_message
        WHERE sessionId = :sessionId
          AND type = 'assistant'
          AND (timeCreated > :afterTimeCreated OR (timeCreated = :afterTimeCreated AND id > :afterId))
          AND (timeCreated < :beforeTimeCreated OR (timeCreated = :beforeTimeCreated AND id <= :beforeId))
        ORDER BY timeCreated ASC, id ASC
    """)
    suspend fun getAssistantMessagesBetween(
        sessionId: String,
        afterTimeCreated: Long,
        afterId: String,
        beforeTimeCreated: Long,
        beforeId: String,
    ): List<SessionMessageEntity>

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId AND type = 'compaction' AND completedAt IS NULL ORDER BY timeCreated DESC LIMIT 1")
    suspend fun getLatestIncompleteCompaction(sessionId: String): SessionMessageEntity?

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId AND type = 'user' AND timeCreated > :afterTimeCreated ORDER BY timeCreated ASC LIMIT 1")
    suspend fun findUserMessageAfter(sessionId: String, afterTimeCreated: Long): SessionMessageEntity?

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId AND type = 'user' ORDER BY timeCreated DESC LIMIT 1")
    suspend fun findLatestUserMessage(sessionId: String): SessionMessageEntity?

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId AND type = 'assistant' AND data LIKE '%' || :callID || '%' ORDER BY timeCreated DESC LIMIT 1")
    suspend fun getAssistantByToolCallId(sessionId: String, callID: String): SessionMessageEntity?

    @Query("UPDATE session_message SET roundMark = 0 WHERE type = 'assistant' AND roundMark = 1 AND completedAt IS NULL")
    suspend fun fixRunningAssistantRoundMark()

    @Query("SELECT id FROM session_message WHERE sessionId = :sessionId AND timeCreated >= :timeCreated ORDER BY timeCreated ASC, id ASC LIMIT 1")
    suspend fun getFirstIdAfterTimeCreated(sessionId: String, timeCreated: Long): String?

    @Query("SELECT id FROM session_message WHERE sessionId = :sessionId AND id >= :fromId ORDER BY id DESC LIMIT 1")
    suspend fun getMaxIdGte(sessionId: String, fromId: String): String?

    @Query("SELECT * FROM session_message WHERE sessionId = :sessionId AND id >= :fromId AND id <= :toId ORDER BY id")
    suspend fun getInRange(sessionId: String, fromId: String, toId: String): List<SessionMessageEntity>

    @Transaction
    suspend fun replaceAllForSession(sessionId: String, messages: List<SessionMessageEntity>) {
        deleteBySession(sessionId)
        upsertAll(messages)
    }
}
