package com.openmate.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.openmate.core.database.entity.SessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM SessionEntity WHERE id = :id")
    fun observeById(id: String): Flow<SessionEntity?>

    @Query("SELECT * FROM SessionEntity WHERE id = :id")
    suspend fun getById(id: String): SessionEntity?

    @Query("SELECT * FROM SessionEntity WHERE directory = :dir AND parentID IS NULL ORDER BY updatedAt DESC")
    fun observeByDirectory(dir: String): Flow<List<SessionEntity>>

    @Query("SELECT * FROM SessionEntity WHERE parentID IS NULL ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM SessionEntity WHERE parentID IS NULL ORDER BY updatedAt DESC")
    suspend fun getAll(): List<SessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: SessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(sessions: List<SessionEntity>)

    @Query("DELETE FROM SessionEntity WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE SessionEntity SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String?)

    @Query("UPDATE SessionEntity SET status = :status, startedAt = :startedAt WHERE id = :id")
    suspend fun updateStatusAndStartedAt(id: String, status: String?, startedAt: Long?)

    @Query("UPDATE SessionEntity SET totalDuration = COALESCE(totalDuration, 0) + :increment WHERE id = :id")
    suspend fun addDuration(id: String, increment: Long)

    @Query("UPDATE SessionEntity SET modelProviderID = :providerID, modelID = :modelID, modelName = :modelName WHERE id = :id")
    suspend fun updateModel(id: String, providerID: String?, modelID: String?, modelName: String?)

    @Query("SELECT * FROM SessionEntity WHERE status IN ('BUSY', 'RUNNING') AND parentID IS NULL")
    suspend fun getBusySessions(): List<SessionEntity>

    @Query("UPDATE SessionEntity SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: String, title: String)

    @Query("UPDATE SessionEntity SET revertMessageID = :revertMessageID, revertPartID = :revertPartID, revertFrom = :revertFrom, revertTo = :revertTo WHERE id = :id")
    suspend fun updateRevertFields(id: String, revertMessageID: String?, revertPartID: String?, revertFrom: String?, revertTo: String?): Int

    @Query("UPDATE SessionEntity SET revertMessageID = :revertMessageID, revertPartID = :revertPartID, revertFrom = :revertFrom WHERE id = :id")
    suspend fun updateRevertFromSse(id: String, revertMessageID: String?, revertPartID: String?, revertFrom: String?)
}
