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
import com.mikasa.ai.backend.SupabaseAssistantClient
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
    private lateinit var supabaseClient: SupabaseAssistantClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = SecurePrefs(this)
        memoryManager = MemoryManager(this, prefs)
        supabaseClient = SupabaseAssistantClient(prefs)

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
        binding.btnViewCloudMemory.setOnClickListener { showCloudMemories() }
        binding.btnClearCloudMemory.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear cloud memories?")
                .setMessage("This deletes all MIKASA memories from your signed-in cloud account.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete all") { _, _ ->
                    lifecycleScope.launch {
                        supabaseClient.clearCloudMemories(prefs.activeCompanion).fold(
                            onSuccess = { Toast.makeText(this@SettingsActivity, "Cloud memories cleared", Toast.LENGTH_SHORT).show() },
                            onFailure = { Toast.makeText(this@SettingsActivity, it.message, Toast.LENGTH_LONG).show() }
                        )
                    }
                }.show()
        }
        binding.btnViewCloudHistory.setOnClickListener { showCloudHistory() }
        binding.btnClearCloudHistory.setOnClickListener {
            val companion = prefs.activeCompanion
            AlertDialog.Builder(this)
                .setTitle("Clear ${companion.uppercase()} cloud conversations?")
                .setMessage("This permanently removes this companion's saved conversations and messages from your account.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete all") { _, _ ->
                    lifecycleScope.launch {
                        supabaseClient.clearCloudConversations(companion).fold(
                            onSuccess = { Toast.makeText(this@SettingsActivity, "Cloud conversation history cleared", Toast.LENGTH_SHORT).show() },
                            onFailure = { Toast.makeText(this@SettingsActivity, it.message, Toast.LENGTH_LONG).show() }
                        )
                    }
                }.show()
        }
        binding.btnRequestDialerRole.setOnClickListener { prepareDefaultDialerRole() }
        binding.btnSupabaseSignIn.setOnClickListener { authenticateSupabase(createAccount = false) }
        binding.btnSupabaseSignUp.setOnClickListener { authenticateSupabase(createAccount = true) }
        binding.btnSupabaseSignOut.setOnClickListener {
            binding.btnSupabaseSignOut.isEnabled = false
            lifecycleScope.launch {
                supabaseClient.signOut()
                binding.btnSupabaseSignOut.isEnabled = true
                updateSupabaseStatus()
                Toast.makeText(this@SettingsActivity, "Signed out", Toast.LENGTH_SHORT).show()
            }
        }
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
        binding.etSupabaseUrl.setText(prefs.supabaseUrl)
        binding.etSupabasePublishableKey.setText(prefs.supabasePublishableKey)
        binding.etSupabaseEmail.setText(prefs.supabaseEmail)
        updateSupabaseStatus()
        binding.etHomeAssistantUrl.setText(prefs.homeAssistantUrl)
        binding.etHomeAssistantToken.setText(prefs.homeAssistantToken)
        binding.etElevenLabsApiKey.setText(prefs.elevenLabsApiKey)
        binding.etElevenLabsVoiceId.setText(prefs.elevenLabsVoiceId)
        binding.etErenElevenLabsVoiceId.setText(prefs.erenElevenLabsVoiceId)
        binding.etCustomEndpoint.setText(prefs.customVoiceEndpoint)
        binding.etCustomApiKey.setText(prefs.customVoiceApiKey)
        binding.etCustomVoiceId.setText(prefs.customVoiceId)
        binding.switchMemory.isChecked = prefs.memoryEnabled
        binding.switchCloudMemory.isChecked = prefs.cloudMemoryEnabled

        when (prefs.voiceProviderType) {
            SecurePrefs.PROVIDER_CUSTOM -> binding.rgVoiceProvider.check(R.id.rbCustom)
            SecurePrefs.PROVIDER_SYSTEM -> binding.rgVoiceProvider.check(R.id.rbSystem)
            else -> binding.rgVoiceProvider.check(R.id.rbElevenLabs)
        }
    }

    private fun saveSettings() {
        prefs.geminiApiKey = binding.etGeminiApiKey.text.toString()
        saveSupabaseConfig()
        prefs.homeAssistantUrl = binding.etHomeAssistantUrl.text.toString()
        prefs.homeAssistantToken = binding.etHomeAssistantToken.text.toString()
        prefs.elevenLabsApiKey = binding.etElevenLabsApiKey.text.toString()
        prefs.elevenLabsVoiceId = binding.etElevenLabsVoiceId.text.toString()
        prefs.erenElevenLabsVoiceId = binding.etErenElevenLabsVoiceId.text.toString()
        prefs.customVoiceEndpoint = binding.etCustomEndpoint.text.toString()
        prefs.customVoiceApiKey = binding.etCustomApiKey.text.toString()
        prefs.customVoiceId = binding.etCustomVoiceId.text.toString()
        prefs.memoryEnabled = binding.switchMemory.isChecked
        prefs.cloudMemoryEnabled = binding.switchCloudMemory.isChecked

        prefs.voiceProviderType = when (binding.rgVoiceProvider.checkedRadioButtonId) {
            R.id.rbCustom -> SecurePrefs.PROVIDER_CUSTOM
            R.id.rbSystem -> SecurePrefs.PROVIDER_SYSTEM
            else -> SecurePrefs.PROVIDER_ELEVENLABS
        }

        Toast.makeText(this, "Settings saved securely", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun saveSupabaseConfig() {
        prefs.supabaseUrl = binding.etSupabaseUrl.text.toString()
        prefs.supabasePublishableKey = binding.etSupabasePublishableKey.text.toString()
        prefs.supabaseEmail = binding.etSupabaseEmail.text.toString()
    }

    private fun authenticateSupabase(createAccount: Boolean) {
        saveSupabaseConfig()
        val email = binding.etSupabaseEmail.text.toString()
        val password = binding.etSupabasePassword.text.toString()
        binding.btnSupabaseSignIn.isEnabled = false
        binding.btnSupabaseSignUp.isEnabled = false
        lifecycleScope.launch {
            val result = supabaseClient.signIn(email, password, createAccount)
            binding.btnSupabaseSignIn.isEnabled = true
            binding.btnSupabaseSignUp.isEnabled = true
            result.onSuccess {
                binding.etSupabasePassword.text?.clear()
                updateSupabaseStatus()
                Toast.makeText(this@SettingsActivity, "Signed in. Cloud Gemini is ready.", Toast.LENGTH_LONG).show()
            }.onFailure {
                updateSupabaseStatus()
                Toast.makeText(this@SettingsActivity, it.message ?: "Sign-in failed", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun updateSupabaseStatus() {
        binding.tvSupabaseSession.text = when {
            supabaseClient.isSignedIn() -> "Signed in: ${prefs.supabaseEmail}. Cloud AI is enabled."
            supabaseClient.isConfigured() -> "Cloud is configured. Sign in to enable the server Gemini function."
            else -> "Not connected. Configure project URL and publishable key to use cloud sign-in."
        }
    }

    private fun showCloudMemories() {
        lifecycleScope.launch {
            supabaseClient.listCloudMemories(prefs.activeCompanion).fold(
                onSuccess = { entries ->
                    if (entries.isEmpty()) {
                        Toast.makeText(this@SettingsActivity, "No cloud memories or sign-in required", Toast.LENGTH_SHORT).show()
                    } else {
                        AlertDialog.Builder(this@SettingsActivity)
                            .setTitle("${prefs.activeCompanion.uppercase()} cloud memories · tap to delete")
                            .setItems(entries.map { "${it.source}: ${it.content}" }.toTypedArray()) { _, index ->
                                val item = entries[index]
                                AlertDialog.Builder(this@SettingsActivity)
                                    .setMessage("Delete this cloud memory?\n\n${item.content}")
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton("Delete") { _, _ ->
                                        lifecycleScope.launch {
                                            supabaseClient.deleteCloudMemory(item.id, prefs.activeCompanion).fold(
                                                onSuccess = { Toast.makeText(this@SettingsActivity, "Cloud memory deleted", Toast.LENGTH_SHORT).show() },
                                                onFailure = { Toast.makeText(this@SettingsActivity, it.message, Toast.LENGTH_LONG).show() }
                                            )
                                        }
                                    }.show()
                            }.setPositiveButton("Close", null).show()
                    }
                },
                onFailure = { Toast.makeText(this@SettingsActivity, it.message, Toast.LENGTH_LONG).show() }
            )
        }
    }

    private fun showCloudHistory() {
        val companion = prefs.activeCompanion
        lifecycleScope.launch {
            supabaseClient.listCloudConversations(companion).fold(
                onSuccess = { entries ->
                    if (entries.isEmpty()) {
                        Toast.makeText(this@SettingsActivity, "No cloud conversations for ${companion.uppercase()}", Toast.LENGTH_SHORT).show()
                    } else {
                        AlertDialog.Builder(this@SettingsActivity)
                            .setTitle("${companion.uppercase()} cloud conversations")
                            .setItems(entries.map { it.title.ifBlank { it.lastMessage }.take(90) }.toTypedArray()) { _, index ->
                                val entry = entries[index]
                                AlertDialog.Builder(this@SettingsActivity)
                                    .setTitle(entry.title.ifBlank { "Conversation" })
                                    .setMessage(entry.lastMessage)
                                    .setNegativeButton("Close", null)
                                    .setPositiveButton("Delete") { _, _ ->
                                        lifecycleScope.launch {
                                            supabaseClient.deleteCloudConversation(entry.id).fold(
                                                onSuccess = { Toast.makeText(this@SettingsActivity, "Conversation deleted", Toast.LENGTH_SHORT).show() },
                                                onFailure = { Toast.makeText(this@SettingsActivity, it.message, Toast.LENGTH_LONG).show() }
                                            )
                                        }
                                    }.show()
                            }.setPositiveButton("Close", null).show()
                    }
                },
                onFailure = { Toast.makeText(this@SettingsActivity, it.message, Toast.LENGTH_LONG).show() }
            )
        }
    }
}
