package com.mikasa.ai.agents

import android.content.Context
import com.mikasa.ai.ai.GeminiClient
import com.mikasa.ai.memory.MemoryDatabase
import com.mikasa.ai.security.SecurePrefs
import java.util.UUID

/** Persistent, bounded foreground task runner. Results are drafts until another tool verifies them. */
class AgentTaskManager(context: Context, prefs: SecurePrefs) {
    private val dao = MemoryDatabase.getInstance(context).agentTaskDao()
    private val ai = GeminiClient(context, prefs)

    suspend fun pauseInterruptedTasks() {
        dao.pauseInterruptedTasks(System.currentTimeMillis())
    }

    suspend fun createPlan(goal: String): Result<String> {
        if (goal.isBlank()) return Result.failure(IllegalArgumentException("Task likhiye."))
        return ai.planAgentTasks(goal.trim()).mapCatching { plan ->
            val goalId = UUID.randomUUID().toString()
            dao.insertAll(plan.mapIndexed { index, step ->
                AgentTask(
                    goalId = goalId,
                    goal = goal.trim().take(1000),
                    stepIndex = index,
                    title = step.title,
                    instructions = step.instructions,
                    agent = step.agent,
                    requiresApproval = step.requiresApproval
                )
            })
            goalId
        }
    }

    suspend fun getGoal(goalId: String): List<AgentTask> = dao.getForGoal(goalId)

    suspend fun getRecentGoals(limit: Int = 20): List<AgentTask> = dao.getRecentGoals(limit)

    suspend fun cancelGoal(goalId: String) {
        dao.updateActiveForGoal(goalId, AgentTask.STATUS_CANCELLED, System.currentTimeMillis())
    }

    suspend fun runGoal(goalId: String, onStepChanged: suspend () -> Unit = {}) {
        val steps = dao.getForGoal(goalId)
        if (steps.isEmpty()) return
        val completed = steps.filter { it.status == AgentTask.STATUS_COMPLETED || it.status == AgentTask.STATUS_VERIFIED }
        var context = completed.joinToString("\n\n") { "${it.agent} · ${it.title}:\n${it.output}" }

        for (step in steps) {
            if (step.status != AgentTask.STATUS_PLANNED && step.status != AgentTask.STATUS_PAUSED) continue
            dao.updateStatus(step.id, AgentTask.STATUS_RUNNING, System.currentTimeMillis())
            onStepChanged()
            val result = ai.runAgentStep(
                agent = step.agent,
                goal = step.goal,
                title = step.title,
                instructions = step.instructions,
                previousResults = context
            )
            result.fold(
                onSuccess = { output ->
                    val qualified = if (step.requiresApproval) {
                        "Draft only. Approval and a supported integration are required before any external action.\n\n$output"
                    } else output
                    dao.updateResult(
                        id = step.id,
                        status = AgentTask.STATUS_COMPLETED,
                        output = qualified.take(12_000),
                        verified = false,
                        updatedAt = System.currentTimeMillis()
                    )
                    context = (context + "\n\n${step.agent} · ${step.title}:\n$qualified").takeLast(12_000)
                },
                onFailure = { error ->
                    dao.updateResult(
                        id = step.id,
                        status = AgentTask.STATUS_FAILED,
                        output = error.message ?: "Task failed.",
                        verified = false,
                        updatedAt = System.currentTimeMillis()
                    )
                }
            )
            onStepChanged()
        }
    }
}
