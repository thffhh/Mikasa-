package com.mikasa.ai.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager

/** Explains and requests only official Android permissions required by enabled features. */
class PermissionCenterActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(12)); setBackgroundColor(Color.rgb(5, 11, 20)) }
        root.addView(TextView(this).apply { text = "PERMISSION CENTER"; textSize = 19f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(0, 229, 255)) })
        root.addView(TextView(this).apply { text = "Permissions are requested only when a feature needs them. Android remains in control; Mikasa cannot silently grant access."; textSize = 12f; setTextColor(Color.rgb(153, 178, 188)); setPadding(0, dp(7), 0, dp(12)) })
        val scroll = ScrollView(this); list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)); setContentView(root); render()
    }

    override fun onResume() { super.onResume(); if (::list.isInitialized) render() }

    private fun render() {
        list.removeAllViews()
        val permissions = listOf(
            Manifest.permission.RECORD_AUDIO to "Microphone · voice conversation",
            Manifest.permission.CAMERA to "Camera · vision and photo analysis",
            Manifest.permission.READ_CONTACTS to "Contacts · caller lookup and messaging drafts",
            Manifest.permission.CALL_PHONE to "Phone · direct calling (confirmation required)"
        )
        permissions.forEach { (permission, label) ->
            val granted = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
            list.addView(row(label, if (granted) "GRANTED" else "NOT GRANTED") { requestPermissions.launch(arrayOf(permission)) })
        }
        val overlay = Settings.canDrawOverlays(this)
        list.addView(row("Floating overlay", if (overlay) "GRANTED" else "OPEN SETTINGS") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
    }

    private fun row(label: String, status: String, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(10)); setBackgroundColor(Color.rgb(10, 22, 33))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
        addView(TextView(this@PermissionCenterActivity).apply { text = label; textSize = 14f; setTextColor(Color.rgb(225, 246, 251)) })
        addView(TextView(this@PermissionCenterActivity).apply { text = status; textSize = 11f; setTextColor(if (status == "GRANTED") Color.rgb(52, 211, 153) else Color.rgb(255, 190, 92)); setPadding(0, dp(5), 0, dp(5)) })
        addView(Button(this@PermissionCenterActivity).apply { text = if (status == "GRANTED") "Review" else "Grant permission"; setOnClickListener { action() } })
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
