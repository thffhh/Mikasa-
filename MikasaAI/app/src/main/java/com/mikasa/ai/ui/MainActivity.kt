package com.mikasa.ai.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mikasa.ai.ai.GeminiClient
import com.mikasa.ai.commands.CommandRouter
import com.mikasa.ai.databinding.ActivityMainBinding
import com.mikasa.ai.floating.FloatingAssistantService
import com.mikasa.ai.memory.MemoryManager
import com.mikasa.ai.security.SecurePrefs
import com.mikasa.ai.voice.CustomVoiceProvider
import com.mikasa.ai.voice.ElevenLabsProvider
import com.mikasa.ai.voice.SpeechRecognizerManager
import com.mikasa.ai.voice.SystemTtsProvider
import com.mikasa.ai.voice.VoiceProvider
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: SecurePrefs
    private lateinit var geminiClient: GeminiClient
    private lateinit var memoryManager: MemoryManager
    private lateinit var commandRouter: CommandRouter
    private lateinit var sttManager: SpeechRecognizerManager
    private lateinit var chatAdapter: ChatAdapter

    private var voiceProvider: VoiceProvider? = null
    private var isContinuousActive = false
    private var isFloatingRunning = false

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startContinuousConversation()
        } else {
            updateState(AssistantState.IDLE, "Microphone permission required hai.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = SecurePrefs(this)
        geminiClient = GeminiClient(prefs)
        memoryManager = MemoryManager(this, prefs)
        commandRouter = CommandRouter(
            context = this,
            onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
            onToggleFloating = { toggleFloatingMode() }
        )

        initVoiceProvider()
        setupRecyclerView()
        setupSpeechRecognizer()
        setupButtons()
        updateState(AssistantState.IDLE, "Idle")
        if (intent.getBooleanExtra(EXTRA_START_VOICE, false) && !isContinuousActive) checkMicAndStart()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_START_VOICE, false) && !isContinuousActive) checkMicAndStart()
    }

    private fun initVoiceProvider() {
        voiceProvider?.release()
        voiceProvider = when (prefs.voiceProviderType) {
            SecurePrefs.PROVIDER_CUSTOM -> CustomVoiceProvider(this, prefs)
            SecurePrefs.PROVIDER_SYSTEM -> SystemTtsProvider(this)
            else -> ElevenLabsProvider(this, prefs)
        }
    }

    override fun onResume() {
        super.onResume()
        initVoiceProvider()
    }

    private fun setupRecyclerView() {
        chatAdapter = ChatAdapter()
        binding.chatRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = chatAdapter
        }
    }

    private fun setupSpeechRecognizer() {
        sttManager = SpeechRecognizerManager(
            context = this,
            onResult = { spokenText ->
                handleUserSpeech(spokenText)
            },
            onRmsChanged = { rms ->
                binding.voiceWaveform.updateAmplitude(rms)
            },
            onError = { err ->
                updateState(AssistantState.IDLE, err)
            },
            onListeningStateChanged = { listening ->
                if (listening) {
                    updateState(AssistantState.LISTENING, "Listening...")
                    binding.voiceWaveform.setActive(true)
                } else {
                    binding.voiceWaveform.setActive(false)
                }
            }
        )
    }

    private fun setupButtons() {
        binding.btnMic.setOnClickListener {
            if (isContinuousActive) {
                stopAll()
            } else {
                checkMicAndStart()
            }
        }

        binding.btnStopSpeaking.setOnClickListener {
            voiceProvider?.stop()
            binding.voiceWaveform.setActive(false)
            if (isContinuousActive) {
                sttManager.startListening(continuous = true)
            } else {
                updateState(AssistantState.IDLE, "Idle")
            }
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnModules.setOnClickListener {
            startActivity(Intent(this, ModulesActivity::class.java))
        }

        binding.btnFloating.setOnClickListener {
            toggleFloatingMode()
        }
    }

    private fun checkMicAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startContinuousConversation()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startContinuousConversation() {
        isContinuousActive = true
        binding.btnMic.text = "Stop Mic"
        sttManager.startListening(continuous = true)
    }

    private fun stopAll() {
        isContinuousActive = false
        binding.btnMic.text = "Start Mic"
        sttManager.stopListening()
        voiceProvider?.stop()
        binding.voiceWaveform.setActive(false)
        updateState(AssistantState.IDLE, "Idle")
    }

    private fun handleUserSpeech(text: String) {
        chatAdapter.addMessage(ChatMessage(text, isUser = true))
        binding.chatRecyclerView.scrollToPosition(chatAdapter.itemCount - 1)
        updateState(AssistantState.THINKING, "Thinking...")

        lifecycleScope.launch {
            memoryManager.save("conversation", "User: $text")
            val memories = memoryManager.getRecentContext(10)

            val result = geminiClient.generateResponse(text, memories)
            result.fold(
                onSuccess = { aiResponse ->
                    val reply = commandRouter.route(aiResponse)
                    memoryManager.save("conversation", "MIKASA: $reply")
                    chatAdapter.addMessage(ChatMessage(reply, isUser = false))
                    binding.chatRecyclerView.scrollToPosition(chatAdapter.itemCount - 1)

                    speakResponse(reply)
                },
                onFailure = { err ->
                    val msg = err.message ?: "Sir, Gemini se response nahi aa raha."
                    chatAdapter.addMessage(ChatMessage(msg, isUser = false))
                    speakResponse(msg)
                }
            )
        }
    }

    private fun speakResponse(text: String) {
        lifecycleScope.launch {
            voiceProvider?.speak(
                text = text,
                onStart = {
                    updateState(AssistantState.SPEAKING, "Speaking...")
                    binding.voiceWaveform.setActive(true)
                },
                onDone = {
                    binding.voiceWaveform.setActive(false)
                    if (isContinuousActive) {
                        sttManager.startListening(continuous = true)
                    } else {
                        updateState(AssistantState.IDLE, "Idle")
                    }
                },
                onError = { err ->
                    binding.voiceWaveform.setActive(false)
                    Toast.makeText(this@MainActivity, err, Toast.LENGTH_SHORT).show()
                    if (isContinuousActive) {
                        sttManager.startListening(continuous = true)
                    } else {
                        updateState(AssistantState.IDLE, "Idle")
                    }
                }
            )
        }
    }

    private fun toggleFloatingMode() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            Toast.makeText(this, "Please grant overlay permission for Floating Mode", Toast.LENGTH_LONG).show()
            return
        }

        val serviceIntent = Intent(this, FloatingAssistantService::class.java)
        if (isFloatingRunning) {
            stopService(serviceIntent)
            isFloatingRunning = false
            Toast.makeText(this, "Floating Mode Stopped", Toast.LENGTH_SHORT).show()
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            isFloatingRunning = true
            Toast.makeText(this, "Floating Mode Active", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateState(state: AssistantState, statusText: String) {
        binding.aiCoreView.state = state
        binding.tvStatus.text = when (state) {
            AssistantState.IDLE -> "IDLE · READY WHEN YOU ARE"
            AssistantState.LISTENING -> "LISTENING · I'M HERE"
            AssistantState.THINKING -> "THINKING · ONE MOMENT"
            AssistantState.SPEAKING -> "SPEAKING · MIKASA AI"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        sttManager.destroy()
        voiceProvider?.release()
    }

    companion object {
        const val EXTRA_START_VOICE = "com.mikasa.ai.START_VOICE"
    }
}
