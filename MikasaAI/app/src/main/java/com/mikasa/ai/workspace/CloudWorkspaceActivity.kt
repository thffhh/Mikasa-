package com.mikasa.ai.workspace

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mikasa.ai.backend.CloudProject
import com.mikasa.ai.backend.CloudTask
import com.mikasa.ai.backend.SupabaseAssistantClient
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.launch

/** A real Supabase-backed project and task workspace; it does not emulate a remote computer. */
class CloudWorkspaceActivity : AppCompatActivity() {
    private lateinit var api: SupabaseAssistantClient
    private lateinit var content: LinearLayout
    private var selectedProject: CloudProject? = null
    private var lastKnownSignedIn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        api = SupabaseAssistantClient(SecurePrefs(this))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(5, 11, 20))
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "CLOUD WORKSPACE"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0, 229, 255))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(Button(this).apply {
            text = "Projects"
            setOnClickListener { selectedProject = null; loadProjects() }
        })
        root.addView(header)
        root.addView(TextView(this).apply {
            text = "Projects and task records stored in your signed-in Supabase account."
            textSize = 12f
            setTextColor(Color.rgb(153, 178, 188))
            setPadding(0, dp(5), 0, dp(8))
        })
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        actions.addView(Button(this).apply {
            text = "+ Project"
            setOnClickListener { showProjectDialog() }
        })
        actions.addView(Button(this).apply {
            text = "+ Task"
            setOnClickListener { showTaskDialog() }
        })
        root.addView(actions)
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        lastKnownSignedIn = api.isSignedIn()
        if (!lastKnownSignedIn) {
            addNotice("Sign in from Settings to use cloud projects and tasks.")
            root.addView(Button(this).apply {
                text = "Open Settings"
                setOnClickListener { startActivity(android.content.Intent(this@CloudWorkspaceActivity, com.mikasa.ai.ui.SettingsActivity::class.java)) }
            })
        } else loadProjects()
    }

    override fun onResume() {
        super.onResume()
        val signedIn = api.isSignedIn()
        if (signedIn && !lastKnownSignedIn) loadProjects()
        lastKnownSignedIn = signedIn
    }

    private fun loadProjects() {
        selectedProject = null
        lifecycleScope.launch {
            content.removeAllViews()
            addNotice("Loading your projects…")
            api.listProjects().fold(
                onSuccess = { projects ->
                    content.removeAllViews()
                    if (projects.isEmpty()) addNotice("No projects yet. Create one to organize its tasks.")
                    projects.forEach { project -> content.addView(projectCard(project)) }
                },
                onFailure = { error ->
                    content.removeAllViews()
                    addNotice(error.message ?: "Could not load cloud projects.")
                }
            )
        }
    }

    private fun openProject(project: CloudProject) {
        selectedProject = project
        lifecycleScope.launch {
            content.removeAllViews()
            addNotice("Loading tasks for ${project.title}…")
            api.listProjectTasks(project.id).fold(
                onSuccess = { tasks ->
                    content.removeAllViews()
                    addNotice("${project.title} · ${project.status}\n${project.description}")
                    if (tasks.isEmpty()) addNotice("No tasks in this project yet. Use + Task to add one.")
                    tasks.forEach { task -> content.addView(taskCard(task)) }
                },
                onFailure = { error ->
                    content.removeAllViews()
                    addNotice(error.message ?: "Could not load project tasks.")
                }
            )
        }
    }

    private fun projectCard(project: CloudProject) = card().apply {
        addView(TextView(this@CloudWorkspaceActivity).apply {
            text = project.title
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0, 229, 255))
        })
        addView(TextView(this@CloudWorkspaceActivity).apply {
            text = project.description.ifBlank { "No description" } + "\n" + project.status
            textSize = 13f
            setTextColor(Color.rgb(190, 210, 218))
            setPadding(0, dp(6), 0, dp(8))
        })
        addView(Button(this@CloudWorkspaceActivity).apply {
            text = "Open project"
            setOnClickListener { openProject(project) }
        })
    }

    private fun taskCard(task: CloudTask) = card().apply {
        addView(TextView(this@CloudWorkspaceActivity).apply {
            text = (if (task.completed) "✓  " else "○  ") + task.title
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (task.completed) Color.rgb(52, 211, 153) else Color.rgb(225, 246, 251))
        })
        if (task.notes.isNotBlank()) addView(TextView(this@CloudWorkspaceActivity).apply {
            text = task.notes
            textSize = 13f
            setTextColor(Color.rgb(153, 178, 188))
            setPadding(0, dp(6), 0, dp(6))
        })
        addView(Button(this@CloudWorkspaceActivity).apply {
            text = if (task.completed) "Mark incomplete" else "Mark complete"
            setOnClickListener {
                isEnabled = false
                lifecycleScope.launch {
                    api.setProjectTaskCompleted(task.id, !task.completed).fold(
                        onSuccess = { selectedProject?.let(::openProject) },
                        onFailure = { error ->
                            isEnabled = true
                            Toast.makeText(this@CloudWorkspaceActivity, error.message, Toast.LENGTH_LONG).show()
                        }
                    )
                }
            }
        })
    }

    private fun showProjectDialog() {
        val fields = dialogFields("Project name", "Short description (optional)")
        AlertDialog.Builder(this)
            .setTitle("New cloud project")
            .setView(fields.first)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                lifecycleScope.launch {
                    api.createProject(fields.second[0].text.toString(), fields.second[1].text.toString()).fold(
                        onSuccess = { loadProjects() },
                        onFailure = { Toast.makeText(this@CloudWorkspaceActivity, it.message, Toast.LENGTH_LONG).show() }
                    )
                }
            }.show()
    }

    private fun showTaskDialog() {
        val project = selectedProject
        if (project == null) {
            Toast.makeText(this, "Open a project before adding a task.", Toast.LENGTH_SHORT).show()
            return
        }
        val fields = dialogFields("Task title", "Notes (optional)")
        AlertDialog.Builder(this)
            .setTitle("New task · ${project.title}")
            .setView(fields.first)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add") { _, _ ->
                lifecycleScope.launch {
                    api.createProjectTask(project.id, fields.second[0].text.toString(), fields.second[1].text.toString()).fold(
                        onSuccess = { openProject(project) },
                        onFailure = { Toast.makeText(this@CloudWorkspaceActivity, it.message, Toast.LENGTH_LONG).show() }
                    )
                }
            }.show()
    }

    private fun dialogFields(firstHint: String, secondHint: String): Pair<LinearLayout, List<EditText>> {
        val first = EditText(this).apply { hint = firstHint; setSingleLine(true) }
        val second = EditText(this).apply { hint = secondHint }
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(first)
            addView(second)
        }
        return holder to listOf(first, second)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(15), dp(13), dp(15), dp(13))
        background = GradientDrawable().apply {
            setColor(Color.rgb(10, 22, 33))
            setStroke(dp(1), Color.rgb(28, 53, 66))
            cornerRadius = dp(15).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        }
    }

    private fun addNotice(message: String) {
        content.addView(TextView(this).apply {
            text = message
            textSize = 14f
            setTextColor(Color.rgb(190, 210, 218))
            setPadding(dp(8), dp(10), dp(8), dp(10))
        })
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
