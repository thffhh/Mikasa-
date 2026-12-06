package com.mikasa.ai.smarthome

import android.graphics.Color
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
import kotlinx.coroutines.launch

/** Home Assistant entity viewer with explicit, domain-limited service calls. */
class SmartHomeActivity : AppCompatActivity() {
    private lateinit var client: HomeAssistantClient
    private lateinit var entityList: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_smart_home)
        client = HomeAssistantClient(this, SecurePrefs(this))
        entityList = findViewById(R.id.homeEntityList)
        status = findViewById(R.id.tvHomeStatus)
        findViewById<Button>(R.id.btnHomeBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnRefreshHome).setOnClickListener { refresh() }
        refresh()
    }

    private fun refresh() {
        if (!client.isConfigured()) {
            status.text = "CONFIGURE HTTPS URL AND TOKEN IN SETTINGS"
            entityList.removeAllViews()
            return
        }
        status.text = "CONNECTING TO HOME ASSISTANT…"
        lifecycleScope.launch {
            client.fetchEntities().fold(
                onSuccess = { entities ->
                    status.text = "${entities.size} ENTITIES · TOGGLE SUPPORTED LIGHT/SWITCH/FAN"
                    render(entities)
                },
                onFailure = { error ->
                    status.text = error.message ?: "Home Assistant unavailable."
                    entityList.removeAllViews()
                }
            )
        }
    }

    private fun render(entities: List<HomeAssistantEntity>) {
        entityList.removeAllViews()
        entities.forEach { entity ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(10, 22, 33))
                    setStroke(dp(1), Color.rgb(28, 53, 66))
                    cornerRadius = dp(14).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            val details = TextView(this).apply {
                text = "${entity.name}\n${entity.entityId} · ${entity.state}"
                setTextColor(Color.rgb(225, 246, 251))
                textSize = 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(details)
            if (entity.canToggle) {
                val turnOn = entity.state != "on"
                row.addView(Button(this).apply {
                    text = if (turnOn) "TURN ON" else "TURN OFF"
                    setOnClickListener {
                        AlertDialog.Builder(this@SmartHomeActivity)
                            .setTitle("Control ${entity.name}?")
                            .setMessage("Send a ${if (turnOn) "turn on" else "turn off"} request to Home Assistant?")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Confirm") { _, _ -> control(entity, turnOn) }
                            .show()
                    }
                })
            }
            entityList.addView(row)
        }
    }

    private fun control(entity: HomeAssistantEntity, turnOn: Boolean) {
        status.text = "SENDING REQUEST…"
        lifecycleScope.launch {
            client.setPower(entity, turnOn).fold(
                onSuccess = {
                    Toast.makeText(this@SmartHomeActivity, "Request sent to Home Assistant", Toast.LENGTH_SHORT).show()
                    refresh()
                },
                onFailure = { error ->
                    status.text = error.message ?: "Home Assistant request failed."
                    Toast.makeText(this@SmartHomeActivity, status.text, Toast.LENGTH_LONG).show()
                }
            )
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
