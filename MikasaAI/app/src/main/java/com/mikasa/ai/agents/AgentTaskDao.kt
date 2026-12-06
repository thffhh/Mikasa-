package com.mikasa.ai.agents

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AgentTaskDao {
    @Insert
    suspend fun insertAll(tasks: List<AgentTask>)

    @Query("SELECT * FROM agent_tasks WHERE goalId = :goalId ORDER BY stepIndex ASC")
    suspend fun getForGoal(goalId: String): List<AgentTask>

    @Query("SELECT * FROM agent_tasks WHERE stepIndex = 0 ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getRecentGoals(limit: Int = 20): List<AgentTask>

    @Query("UPDATE agent_tasks SET status = :status, output = :output, verified = :verified, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateResult(
        id: Long,
        status: String,
        output: String,
        verified: Boolean,
        updatedAt: Long
    )

    @Query("UPDATE agent_tasks SET status = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, updatedAt: Long)

    @Query("UPDATE agent_tasks SET status = 'PAUSED', updatedAt = :now WHERE status = 'RUNNING'")
    suspend fun pauseInterruptedTasks(now: Long)

    @Query("UPDATE agent_tasks SET status = :status, updatedAt = :now WHERE goalId = :goalId AND status IN ('PLANNED', 'PAUSED', 'RUNNING')")
    suspend fun updateActiveForGoal(goalId: String, status: String, now: Long)
}
