package com.mikasa.ai.integrations

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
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
import com.mikasa.ai.security.SecurePrefs
import com.mikasa.ai.ui.SettingsActivity

/** One place to progressively connect services without installing arbitrary code. */
class IntegrationCenterActivity : AppCompatActivity() {
    private lateinit var manager: IntegrationManager
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        manager = IntegrationManager(SecurePrefs(this))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            setBackgroundColor(Color.rgb(5, 11, 20))
        }
        root.addView(TextView(this).apply {
            text = "INTEGRATION CENTER"
            textSize = 19f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0, 229, 255))
        })
        root.addView(TextView(this).apply {
            text = "Add services gradually. Credentials are encrypted locally; a saved future provider is not treated as active until its official adapter is available."
            textSize = 12f; setTextColor(Color.rgb(153, 178, 188)); setPadding(0, dp(7), 0, dp(12))
        })
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        render()
    }

    private fun render() {
        list.removeAllViews()
        manager.definitions().groupBy { it.category }.forEach { (category, entries) ->
            list.addView(TextView(this).apply {
                text = category.uppercase(); textSize = 11f; letterSpacing = .16f
                setTextColor(Color.rgb(99, 145, 159)); setPadding(2, dp(12), 2, dp(7))
            })
            entries.forEach { definition -> list.addView(card(definition)) }
        }
    }

    private fun card(definition: IntegrationDefinition): LinearLayout {
        val config = manager.config(definition.id)
        val active = config.enabled && definition.status != IntegrationDefinition.Status.PLANNED
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply { setColor(Color.rgb(10, 22, 33)); setStroke(dp(1), Color.rgb(28, 53, 66)); cornerRadius = dp(15).toFloat() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
            addView(LinearLayout(this@IntegrationCenterActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@IntegrationCenterActivity).apply {
                    text = definition.name; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(225, 246, 251))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(this@IntegrationCenterActivity).apply {
                    text = when { active -> "ENABLED"; definition.status == IntegrationDefinition.Status.READY -> "READY"; definition.status == IntegrationDefinition.Status.SETUP -> "SETUP"; else -> "PLANNED" }
                    setTextColor(if (active || definition.status == IntegrationDefinition.Status.READY) Color.rgb(52, 211, 153) else Color.rgb(255, 190, 92)); textSize = 10f
                })
            })
            addView(TextView(this@IntegrationCenterActivity).apply {
                text = definition.description + if (config.secret.isNotBlank()) "\nCredential: ${manager.maskedSecret(definition.id)}" else ""
                textSize = 12f; setTextColor(Color.rgb(153, 178, 188)); setPadding(0, dp(7), 0, dp(7))
            })
            addView(Button(this@IntegrationCenterActivity).apply {
                text = if (definition.settingsRoute) "Open Settings" else "Configure"
                setOnClickListener { if (definition.settingsRoute) startActivity(Intent(this@IntegrationCenterActivity, SettingsActivity::class.java)) else showEditor(definition) }
            })
        }
    }

    private fun showEditor(definition: IntegrationDefinition) {
        val old = manager.config(definition.id)
        val account = EditText(this).apply { hint = "Account / project (optional)"; setSingleLine(true); setText(old.account) }
        val endpoint = EditText(this).apply { hint = "HTTPS endpoint (optional)"; setSingleLine(true); setText(old.endpoint); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }
        val secret = EditText(this).apply { hint = "Token / API key (encrypted)"; setSingleLine(true); setText(old.secret); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val notes = EditText(this).apply { hint = "Notes (optional)"; setText(old.notes) }
        val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), 0); addView(account); addView(endpoint); addView(secret); addView(notes) }
        AlertDialog.Builder(this).setTitle(definition.name).setView(holder).setNegativeButton("Cancel", null).setPositiveButton("Save") { _, _ ->
            manager.save(definition.id, IntegrationConfig(enabled = definition.status != IntegrationDefinition.Status.PLANNED, account = account.text.toString(), endpoint = endpoint.text.toString(), secret = secret.text.toString(), notes = notes.text.toString())).fold(
                onSuccess = { render(); Toast.makeText(this, "Saved securely. Adapter status remains ${definition.status.name}.", Toast.LENGTH_LONG).show() },
                onFailure = { Toast.makeText(this, it.message ?: "Could not save", Toast.LENGTH_LONG).show() }
            )
        }.show()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
