package com.mikasa.ai.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.content.Intent
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.mikasa.ai.R

/** Shows which assistant modules are available and which still need implementation. */
class ModulesActivity : AppCompatActivity() {

    private data class Module(
        val name: String,
        val status: String,
        val description: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_modules)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<android.widget.Button>(R.id.btnAgentWorkforce).setOnClickListener {
            startActivity(Intent(this, com.mikasa.ai.agents.AgentWorkforceActivity::class.java))
        }

        val list = findViewById<LinearLayout>(R.id.moduleList)
        val intro = TextView(this).apply {
            text = "FEATURES & ROADMAP"
            setTextColor(Color.rgb(99, 145, 159))
            textSize = 11f
            letterSpacing = 0.18f
            setPadding(4, 4, 4, 14)
        }
        list.addView(intro)

        modules.forEach { module ->
            val card = createModuleCard(module)
            if (module.name == "Smart Home · Home Assistant") {
                card.setOnClickListener {
                    startActivity(Intent(this, com.mikasa.ai.smarthome.SmartHomeActivity::class.java))
                }
            } else if (module.name == "In-App Browser") {
                card.setOnClickListener {
                    startActivity(Intent(this, com.mikasa.ai.browser.BrowserActivity::class.java))
                }
            } else if (module.name == "Cloud Workspace · Projects & Tasks") {
                card.setOnClickListener {
                    startActivity(Intent(this, com.mikasa.ai.workspace.CloudWorkspaceActivity::class.java))
                }
            } else if (module.name == "Cloud Memory") {
                card.setOnClickListener {
                    startActivity(Intent(this, SettingsActivity::class.java))
                }
            } else if (module.name == "Integration Center") {
                card.setOnClickListener {
                    startActivity(Intent(this, com.mikasa.ai.integrations.IntegrationCenterActivity::class.java))
                }
            } else if (module.name == "Permission Center") {
                card.setOnClickListener {
                    startActivity(Intent(this, PermissionCenterActivity::class.java))
                }
            }
            list.addView(card)
        }
    }

    private fun createModuleCard(module: Module): LinearLayout {
        val statusColor = when (module.status) {
            "READY" -> Color.rgb(52, 211, 153)
            "LIMITED" -> Color.rgb(255, 190, 92)
            else -> Color.rgb(132, 151, 169)
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(15))
            background = GradientDrawable().apply {
                setColor(Color.rgb(10, 22, 33))
                setStroke(dp(1), Color.rgb(28, 53, 66))
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = module.name
            setTextColor(Color.rgb(225, 246, 251))
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val status = TextView(this).apply {
            text = module.status
            setTextColor(statusColor)
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setPadding(dp(9), dp(6), dp(9), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.argb(26, Color.red(statusColor), Color.green(statusColor), Color.blue(statusColor)))
                cornerRadius = dp(20).toFloat()
            }
        }
        header.addView(title)
        header.addView(status)
        card.addView(header)

        val detail = TextView(this).apply {
            text = module.description
            setTextColor(Color.rgb(153, 178, 188))
            textSize = 13f
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(9), 0, 0)
        }
        card.addView(detail)
        return card
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private val modules = listOf(
            Module("Voice Conversation", "LIMITED", "Hands-free turn-by-turn conversation works while Mikasa is active. Full-duplex, low-latency live call mode is not enabled."),
            Module("Feature Development", "LIMITED", "A separate Termux developer helper can turn a feature request into a source branch and pull request. The installed APK cannot rewrite or reinstall its own signed code."),
            Module("Floating Assistant", "READY", "The draggable orb opens Mikasa and starts voice input. Android may restrict microphone use while the app is in the background."),
            Module("Memory System", "READY", "Conversation history and explicit facts, preferences, relationships, and tasks can be stored locally in Room. Settings lets you view, delete, clear, or disable memory."),
            Module("Cloud Memory", "LIMITED", "Optional opt-in sync for explicit memories to the signed-in Supabase account. Settings lets you browse/delete individual cloud memories or clear them all; off by default."),
            Module("MIKASA + EREN Task Planning", "LIMITED", "Create bounded plans, assign text-only drafts to both agent roles, save progress locally, and resume unfinished steps. The planner does not invoke the separate browser, Home Assistant, workspace, or external actions; outputs remain unverified drafts."),
            Module("MIKASA / EREN Personas", "LIMITED", "Switch between distinct MIKASA and EREN chat personalities. Cloud histories and opt-in cloud memories are kept in separate companion records; configure EREN's ElevenLabs voice separately in Settings."),
            Module("Cloud Workspace · Projects & Tasks", "LIMITED", "With Supabase sign-in, create projects, add tasks, and update completion in your owner-only cloud workspace. This manages project records; it is not a remote desktop."),
            Module("Smart Home · Home Assistant", "LIMITED", "Connect an HTTPS Home Assistant server in Settings. View entity states; explicit tap and confirmation can toggle supported lights, switches, fans, and input booleans."),
            Module("In-App Browser", "LIMITED", "HTTPS browser with up to five tabs, encrypted bookmark/history storage, file upload/download, persisted WebView cookies, and an external-browser handoff. HTTP, geolocation, camera, and microphone web permissions are blocked."),
            Module("Custom Voice Providers", "READY", "Choose ElevenLabs, Android System TTS, or configure a custom audio endpoint in Settings."),
            Module("Open Android Apps", "READY", "Voice commands can launch installed apps through Android launcher intents."),
            Module("Phone Calls", "LIMITED", "Mikasa can look up a contact and open the system dialer. You confirm and place the call there."),
            Module("WhatsApp Messages", "LIMITED", "Mikasa can prepare a message in WhatsApp. Review and send it in WhatsApp yourself."),
            Module("YouTube Voice Search", "LIMITED", "Voice commands open YouTube search results. Automatic playback is not enabled."),
            Module("Live Call Mode", "PLANNED", "A real-time streaming voice session with reduced response delay has not been implemented."),
            Module("Incoming Call Assistant", "LIMITED", "Optional in Settings. Mikasa requests Android's default phone role, identifies callers when Contacts permission is granted, and answers only after you tap Answer or say yes."),
            Module("Photo Analysis", "READY", "Choose a photo or take one with Android's camera app, ask a question, and get a Gemini voice response."),
            Module("Camera Capture", "READY", "Mikasa can show an in-app CameraX preview and analyze one frame after you grant Camera permission."),
            Module("Continuous Camera Vision", "LIMITED", "Opt-in live vision sends one visible camera frame to Gemini about every 12 seconds and speaks the result. Stop it or leave the camera screen to stop uploads."),
            Module("Command & Action System", "LIMITED", "The modular router handles app launch, YouTube search, dialer, WhatsApp drafts, Settings, and floating mode. Other actions need their own handlers."),
            Module("Integration Center", "READY", "Add and manage provider connections from inside the app. Existing adapters open Settings; future providers are safely staged until an official adapter and permissions are available."),
            Module("Permission Center", "READY", "Review and grant microphone, camera, contacts, calling, and floating overlay access through official Android controls.")
        )
    }
}
