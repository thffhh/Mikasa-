package com.mikasa.ai.agents

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mikasa.ai.R
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** In-app foreground planner for persistent Mikasa and Eren AI drafts. */
class AgentWorkforceActivity : AppCompatActivity() {
    private lateinit var manager: AgentTaskManager
    private lateinit var goalInput: android.widget.EditText
    private lateinit var status: TextView
    private lateinit var taskList: LinearLayout
    private lateinit var planButton: Button
    private lateinit var runButton: Button
    private lateinit var cancelButton: Button
    private var selectedGoalId: String? = null
    private var runJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_agent_workforce)
        manager = AgentTaskManager(this, SecurePrefs(this))
        goalInput = findViewById(R.id.etAgentGoal)
        status = findViewById(R.id.tvAgentStatus)
        taskList = findViewById(R.id.agentTaskList)
        planButton = findViewById(R.id.btnPlanGoal)
        runButton = findViewById(R.id.btnRunGoal)
        cancelButton = findViewById(R.id.btnCancelGoal)

        findViewById<Button>(R.id.btnAgentBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnRecentGoals).setOnClickListener { showRecentGoals() }
        planButton.setOnClickListener { createPlan() }
        runButton.setOnClickListener { runSelectedGoal() }
        cancelButton.setOnClickListener { cancelSelectedGoal() }
        setRunning(false)
        lifecycleScope.launch { manager.pauseInterruptedTasks() }
    }

    private fun createPlan() {
        val goal = goalInput.text.toString().trim()
        if (goal.isBlank()) {
            goalInput.error = "Describe the objective first"
            return
        }
        planButton.isEnabled = false
        status.text = "MIKASA IS PLANNING · GEMINI REQUIRED"
        lifecycleScope.launch {
            val result = manager.createPlan(goal)
            result.fold(
                onSuccess = { goalId ->
                    selectedGoalId = goalId
                    status.text = "PLAN READY · AI DRAFTS ONLY"
                    setRunning(false)
                    renderGoal(goalId)
                },
                onFailure = { error ->
                    status.text = error.message ?: "Plan create hoyni."
                    Toast.makeText(this@AgentWorkforceActivity, status.text, Toast.LENGTH_LONG).show()
                }
            )
            planButton.isEnabled = true
        }
    }

    private fun runSelectedGoal() {
        val goalId = selectedGoalId ?: return
        if (runJob?.isActive == true) return
        setRunning(true)
        status.text = "AGENTS WORKING · FOREGROUND SESSION"
        runJob = lifecycleScope.launch {
            try {
                manager.runGoal(goalId) { renderGoal(goalId) }
                val finalSteps = manager.getGoal(goalId)
                renderGoal(goalId)
                status.text = if (finalSteps.any { it.status == AgentTask.STATUS_FAILED }) {
                    "SOME STEPS FAILED · CHECK THE SAVED RESULTS"
                } else {
                    "DRAFT STEPS FINISHED · RESULTS ARE UNVERIFIED"
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                status.text = "TASK STOPPED · PROGRESS SAVED"
                throw cancelled
            } catch (error: Exception) {
                status.text = error.message ?: "Task stopped safely."
            } finally {
                setRunning(false)
            }
        }
    }

    private fun cancelSelectedGoal() {
        val goalId = selectedGoalId ?: return
        runJob?.cancel()
        lifecycleScope.launch {
            manager.cancelGoal(goalId)
            renderGoal(goalId)
            status.text = "TASK CANCELLED"
            setRunning(false)
        }
    }

    private fun showRecentGoals() {
        lifecycleScope.launch {
            val goals = manager.getRecentGoals()
            if (goals.isEmpty()) {
                Toast.makeText(this@AgentWorkforceActivity, "No saved agent plans", Toast.LENGTH_SHORT).show()
                return@launch
            }
            AlertDialog.Builder(this@AgentWorkforceActivity)
                .setTitle("Recent plans")
                .setItems(goals.map { "${it.goal.take(100)} · ${it.status}" }.toTypedArray()) { _, index ->
                    val selected = goals[index]
                    selectedGoalId = selected.goalId
                    goalInput.setText(selected.goal)
                    status.text = "PLAN LOADED · REVIEW OUTPUTS BEFORE USE"
                    setRunning(false)
                    lifecycleScope.launch { renderGoal(selected.goalId) }
                }
                .setNegativeButton("Close", null)
                .show()
        }
    }

    private suspend fun renderGoal(goalId: String) {
        val steps = manager.getGoal(goalId)
        taskList.removeAllViews()
        steps.forEach { step ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(10, 22, 33))
                    setStroke(dp(1), Color.rgb(28, 53, 66))
                    cornerRadius = dp(14).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            val heading = TextView(this).apply {
                text = "${step.stepIndex + 1}. ${step.agent} · ${step.title}\n${step.status}${if (step.verified) " · VERIFIED" else " · UNVERIFIED"}"
                setTextColor(if (step.verified) Color.rgb(52, 211, 153) else Color.rgb(128, 216, 255))
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
            }
            card.addView(heading)
            val detailText = step.output.ifBlank { step.instructions }
            card.addView(TextView(this).apply {
                text = detailText.take(1800)
                setTextColor(Color.rgb(190, 210, 218))
                textSize = 13f
                setPadding(0, dp(8), 0, 0)
            })
            if (step.requiresApproval) {
                card.addView(TextView(this).apply {
                    text = "External action needs a supported integration and your approval. This screen only creates a draft."
                    setTextColor(Color.rgb(255, 190, 92))
                    textSize = 11f
                    setPadding(0, dp(8), 0, 0)
                })
            }
            taskList.addView(card)
        }
    }

    private fun setRunning(running: Boolean) {
        planButton.isEnabled = !running
        runButton.isEnabled = !running && selectedGoalId != null
        cancelButton.isEnabled = running || selectedGoalId != null
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
