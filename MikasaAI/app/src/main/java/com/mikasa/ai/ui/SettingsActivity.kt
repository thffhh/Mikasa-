package com.mikasa.ai.ui

import android.os.Bundle
import android.os.Build
import android.app.role.RoleManager
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.mikasa.ai.R
import com.mikasa.ai.databinding.ActivitySettingsBinding
import com.mikasa.ai.memory.MemoryManager
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private val callPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { requestDefaultDialerRole() }

    private val dialerRoleRequest = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        Toast.makeText(
            this,
            if (result.resultCode == RESULT_OK) "Mikasa is now the default phone app."
            else "Default phone app selection was not changed.",
            Toast.LENGTH_LONG
        ).show()
    }

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: SecurePrefs
    private lateinit var memoryManager: MemoryManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = SecurePrefs(this)
        memoryManager = MemoryManager(this, prefs)

        loadSettings()

        binding.btnSaveSettings.setOnClickListener {
            saveSettings()
        }

        binding.btnClearMemory.setOnClickListener {
            lifecycleScope.launch {
                memoryManager.clearAll()
                Toast.makeText(this@SettingsActivity, "All memories cleared", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnViewMemory.setOnClickListener { showMemories() }
        binding.btnRequestDialerRole.setOnClickListener { prepareDefaultDialerRole() }
    }

    private fun prepareDefaultDialerRole() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Toast.makeText(this, "Android default dialer role requires Android 10 or newer.", Toast.LENGTH_LONG).show()
            return
        }
        val required = arrayOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.RECORD_AUDIO
        )
        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
        if (missing.isNotEmpty()) callPermissions.launch(missing) else requestDefaultDialerRole()
    }

    private fun requestDefaultDialerRole() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager.isRoleHeld(RoleManager.ROLE_DIALER)) {
            Toast.makeText(this, "Mikasa is already the default phone app.", Toast.LENGTH_SHORT).show()
        } else {
            dialerRoleRequest.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
        }
    }

    private fun showMemories() {
        lifecycleScope.launch {
            val entries = memoryManager.getRecentContext(100)
            if (entries.isEmpty()) {
                Toast.makeText(this@SettingsActivity, "No saved memories", Toast.LENGTH_SHORT).show()
                return@launch
            }
            AlertDialog.Builder(this@SettingsActivity)
                .setTitle("Memory · tap an item to delete")
                .setItems(entries.map { "${it.category}: ${it.content}" }.toTypedArray()) { _, index ->
                    val selected = entries[index]
                    AlertDialog.Builder(this@SettingsActivity)
                        .setMessage("Delete this memory?\n\n${selected.content}")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            lifecycleScope.launch {
                                memoryManager.deleteMemory(selected.id)
                                Toast.makeText(this@SettingsActivity, "Memory deleted", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .show()
                }
                .setPositiveButton("Close", null)
                .show()
        }
    }

    private fun loadSettings() {
        binding.etGeminiApiKey.setText(prefs.geminiApiKey)
        binding.etHomeAssistantUrl.setText(prefs.homeAssistantUrl)
        binding.etHomeAssistantToken.setText(prefs.homeAssistantToken)
        binding.etElevenLabsApiKey.setText(prefs.elevenLabsApiKey)
        binding.etElevenLabsVoiceId.setText(prefs.elevenLabsVoiceId)
        binding.etCustomEndpoint.setText(prefs.customVoiceEndpoint)
        binding.etCustomApiKey.setText(prefs.customVoiceApiKey)
        binding.etCustomVoiceId.setText(prefs.customVoiceId)
        binding.switchMemory.isChecked = prefs.memoryEnabled

        when (prefs.voiceProviderType) {
            SecurePrefs.PROVIDER_CUSTOM -> binding.rgVoiceProvider.check(R.id.rbCustom)
            SecurePrefs.PROVIDER_SYSTEM -> binding.rgVoiceProvider.check(R.id.rbSystem)
            else -> binding.rgVoiceProvider.check(R.id.rbElevenLabs)
        }
    }

    private fun saveSettings() {
        prefs.geminiApiKey = binding.etGeminiApiKey.text.toString()
        prefs.homeAssistantUrl = binding.etHomeAssistantUrl.text.toString()
        prefs.homeAssistantToken = binding.etHomeAssistantToken.text.toString()
        prefs.elevenLabsApiKey = binding.etElevenLabsApiKey.text.toString()
        prefs.elevenLabsVoiceId = binding.etElevenLabsVoiceId.text.toString()
        prefs.customVoiceEndpoint = binding.etCustomEndpoint.text.toString()
        prefs.customVoiceApiKey = binding.etCustomApiKey.text.toString()
        prefs.customVoiceId = binding.etCustomVoiceId.text.toString()
        prefs.memoryEnabled = binding.switchMemory.isChecked

        prefs.voiceProviderType = when (binding.rgVoiceProvider.checkedRadioButtonId) {
            R.id.rbCustom -> SecurePrefs.PROVIDER_CUSTOM
            R.id.rbSystem -> SecurePrefs.PROVIDER_SYSTEM
            else -> SecurePrefs.PROVIDER_ELEVENLABS
        }

        Toast.makeText(this, "Settings saved securely", Toast.LENGTH_SHORT).show()
        finish()
    }
}
