package com.mikasa.ai.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mikasa.ai.R
import com.mikasa.ai.databinding.ActivitySettingsBinding
import com.mikasa.ai.memory.MemoryManager
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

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
