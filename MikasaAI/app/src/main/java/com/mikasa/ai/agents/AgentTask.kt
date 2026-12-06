package com.mikasa.ai.agents

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A durable task step. AI-generated outputs are drafts until a supported tool verifies them. */
@Entity(
    tableName = "agent_tasks",
    indices = [Index(value = ["goalId"]), Index(value = ["status"])]
)
data class AgentTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: String,
    val goal: String,
    val stepIndex: Int,
    val title: String,
    val instructions: String,
    val agent: String,
    val status: String = STATUS_PLANNED,
    val output: String = "",
    val requiresApproval: Boolean = false,
    val verified: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_PLANNED = "PLANNED"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_WAITING_APPROVAL = "WAITING_APPROVAL"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_VERIFIED = "VERIFIED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_CANCELLED = "CANCELLED"
    }
}

data class AgentTaskPlan(
    val title: String = "",
    val instructions: String = "",
    val agent: String = "EREN",
    val requiresApproval: Boolean = false
)
