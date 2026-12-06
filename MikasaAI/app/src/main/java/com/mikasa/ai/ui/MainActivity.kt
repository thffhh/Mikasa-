package com.mikasa.ai.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mikasa.ai.ai.AiCommandResponse
import com.mikasa.ai.ai.GeminiClient
import com.mikasa.ai.backend.StoredChatMessage
import com.mikasa.ai.backend.SupabaseAssistantClient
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: SecurePrefs
    private lateinit var geminiClient: GeminiClient
    private lateinit var memoryManager: MemoryManager
    private lateinit var commandRouter: CommandRouter
    private lateinit var sttManager: SpeechRecognizerManager
    private lateinit var chatAdapter: ChatAdapter
    private lateinit var cloudClient: SupabaseAssistantClient

    private var voiceProvider: VoiceProvider? = null
    private var isContinuousActive = false
    private var isThinking = false
    private var lastSignedInState = false
    private var isFloatingRunning = false
    private var pendingContactResponse: AiCommandResponse? = null
    private var pendingImagePrompt = "Describe this image."

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startContinuousConversation()
        } else {
            updateState(AssistantState.IDLE, "Microphone permission required hai.")
        }
    }

    private val contactsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingContactResponse
        pendingContactResponse = null
        if (pending == null) return@registerForActivityResult
        if (granted) deliverAssistantResponse(pending)
        else completeAssistantTurn("Contacts permission required hai.")
    }

    private val photoPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) {
            resumeListeningOrIdle()
        } else {
            lifecycleScope.launch {
                val bytes = withContext(Dispatchers.IO) { readImageAsJpeg(uri) }
                if (bytes == null) {
                    completeAssistantTurn("Sir, photo open nahi ho payi. Dusri image select kijiye.")
                } else {
                    askImageQuestion(bytes, pendingImagePrompt)
                }
            }
        }
    }

    private val cameraCapture = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap == null) {
            resumeListeningOrIdle()
        } else {
            lifecycleScope.launch {
                val bytes = withContext(Dispatchers.IO) { bitmapToJpeg(bitmap) }
                askImageQuestion(bytes, pendingImagePrompt)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = SecurePrefs(this)
        cloudClient = SupabaseAssistantClient(prefs)
        lastSignedInState = cloudClient.isSignedIn()
        geminiClient = GeminiClient(this, prefs)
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
        updateCompanionUi()
        loadCompanionHistory()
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
            SecurePrefs.PROVIDER_SYSTEM -> SystemTtsProvider(this, prefs)
            else -> ElevenLabsProvider(this, prefs)
        }
    }

    override fun onResume() {
        super.onResume()
        initVoiceProvider()
        val isSignedIn = cloudClient.isSignedIn()
        if (isSignedIn != lastSignedInState) {
            lastSignedInState = isSignedIn
            if (isSignedIn) loadCompanionHistory() else chatAdapter.replaceMessages(emptyList())
        }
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
        binding.btnCompanion.setOnClickListener {
            if (isThinking) {
                Toast.makeText(this, "Wait for this response before switching companions.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (isContinuousActive) stopAll()
            voiceProvider?.stop()
            prefs.activeCompanion = if (prefs.activeCompanion == "mikasa") "eren" else "mikasa"
            updateCompanionUi()
            loadCompanionHistory()
        }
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

        binding.btnImage.setOnClickListener { showImageSourceDialog() }

        binding.btnModules.setOnClickListener {
            startActivity(Intent(this, ModulesActivity::class.java))
        }

        binding.btnFloating.setOnClickListener {
            toggleFloatingMode()
        }
    }

    private fun updateCompanionUi() {
        val eren = prefs.activeCompanion == "eren"
        binding.btnCompanion.text = if (eren) "EREN" else "MIKASA"
        binding.tvCoreInitial.text = if (eren) "E" else "M"
        binding.tvAppTitle.text = if (eren) "MIKASA AI · EREN" else "MIKASA AI"
    }

    private fun loadCompanionHistory() {
        chatAdapter.replaceMessages(emptyList())
        if (!cloudClient.isConfigured() || !cloudClient.isSignedIn()) return
        val requestedCompanion = prefs.activeCompanion
        lifecycleScope.launch {
            cloudClient.loadRecentConversation(requestedCompanion).onSuccess { messages ->
                if (prefs.activeCompanion != requestedCompanion || chatAdapter.itemCount > 0) return@onSuccess
                val speaker = if (requestedCompanion == "eren") "EREN" else "MIKASA"
                val display = messages.mapNotNull { message ->
                    when (message.role) {
                        "user" -> ChatMessage(message.content, isUser = true)
                        "model" -> ChatMessage(message.content, isUser = false, speaker = speaker)
                        else -> null
                    }
                }
                chatAdapter.replaceMessages(display)
                if (display.isNotEmpty()) binding.chatRecyclerView.scrollToPosition(display.lastIndex)
            }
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
        askGemini(text)
    }

    private fun askGemini(text: String, imageBytes: ByteArray? = null) {
        if (text.isBlank()) return
        isThinking = true
        chatAdapter.addMessage(ChatMessage(text, isUser = true))
        binding.chatRecyclerView.scrollToPosition(chatAdapter.itemCount - 1)
        updateState(AssistantState.THINKING, "Thinking...")
        lifecycleScope.launch {
            try {
                memoryManager.save("conversation", "User: $text")
                val memories = memoryManager.getRecentContext(10)
                val result = geminiClient.generateResponse(text, memories, imageBytes)
                isThinking = false
                result.fold(
                    onSuccess = { aiResponse ->
                        saveSuggestedMemories(aiResponse)
                        when (aiResponse.action.uppercase()) {
                            "IMAGE_ANALYSIS" -> launchPhotoAnalysis(aiResponse.target)
                            "CAMERA" -> openLiveCameraVision(aiResponse.target)
                            "CALL_CONTACT", "SEND_MESSAGE" -> requestContactsOrDeliver(aiResponse)
                            else -> deliverAssistantResponse(aiResponse)
                        }
                    },
                    onFailure = { err ->
                        val msg = err.message ?: "Sir, Gemini se response nahi aa raha."
                        completeAssistantTurn(msg)
                    }
                )
            } catch (error: Exception) {
                isThinking = false
                completeAssistantTurn(error.message ?: "Sir, Gemini se response nahi aa raha.")
            }
        }
    }

    private suspend fun saveSuggestedMemories(response: AiCommandResponse) {
        val allowedCategories = setOf("preference", "fact", "relationship", "task")
        response.memories.orEmpty().take(5).forEach { memory ->
            val category = memory.category.trim().lowercase()
            val content = memory.content.trim().take(400)
            if (category in allowedCategories && content.isNotBlank()) {
                memoryManager.save(category, content)
            }
        }
    }

    private fun requestContactsOrDeliver(response: AiCommandResponse) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            == PackageManager.PERMISSION_GRANTED
        ) {
            deliverAssistantResponse(response)
        } else {
            pendingContactResponse = response
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    private fun deliverAssistantResponse(response: AiCommandResponse) {
        val reply = commandRouter.route(response).ifBlank { response.reply }
        completeAssistantTurn(reply)
    }

    private fun completeAssistantTurn(reply: String) {
        lifecycleScope.launch {
            memoryManager.save("conversation", "MIKASA: $reply")
        }
        chatAdapter.addMessage(ChatMessage(reply, isUser = false, speaker = prefs.activeCompanion.uppercase()))
        binding.chatRecyclerView.scrollToPosition(chatAdapter.itemCount - 1)
        speakResponse(reply)
    }

    private fun showImageSourceDialog(initialQuestion: String = "Describe this image.") {
        AlertDialog.Builder(this)
            .setTitle("Analyze an image")
            .setItems(arrayOf("Choose a photo", "Take one photo", "Open Live Camera Vision")) { _, which ->
                when (which) {
                    0 -> launchPhotoAnalysis(initialQuestion)
                    1 -> launchCameraAnalysis(initialQuestion)
                    else -> openLiveCameraVision(initialQuestion)
                }
            }
            .setNegativeButton("Cancel") { _, _ -> resumeListeningOrIdle() }
            .show()
    }

    private fun launchPhotoAnalysis(question: String) {
        pendingImagePrompt = question.ifBlank { "Describe this image." }
        photoPicker.launch("image/*")
    }

    private fun launchCameraAnalysis(question: String) {
        pendingImagePrompt = question.ifBlank { "Describe this image." }
        try {
            cameraCapture.launch(null)
        } catch (_: Exception) {
            completeAssistantTurn("Sir, camera app open nahi ho paya.")
        }
    }

    private fun openLiveCameraVision(question: String) {
        val intent = Intent(this, CameraVisionActivity::class.java).apply {
            putExtra(CameraVisionActivity.EXTRA_QUESTION, question)
            putExtra(CameraVisionActivity.EXTRA_START_LIVE_VISION, true)
        }
        startActivity(intent)
    }

    private fun askImageQuestion(imageBytes: ByteArray, suggestedQuestion: String) {
        val input = EditText(this).apply {
            hint = "Ask something about this image"
            setText(suggestedQuestion)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
        }
        AlertDialog.Builder(this)
            .setTitle("Ask Mikasa about this image")
            .setView(input)
            .setNegativeButton("Cancel") { _, _ -> resumeListeningOrIdle() }
            .setPositiveButton("Analyze") { _, _ ->
                val question = input.text.toString().trim().ifBlank { "Describe this image." }
                askGemini(question, imageBytes)
            }
            .show()
    }

    private fun readImageAsJpeg(uri: Uri): ByteArray? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsStream = contentResolver.openInputStream(uri) ?: return null
            boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null
            bitmapToJpeg(bitmap).also { bitmap.recycle() }
        } catch (_: Exception) {
            null
        }
    }

    private fun bitmapToJpeg(bitmap: Bitmap): ByteArray {
        val longest = maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)
        val scale = minOf(1f, 1280f / longest)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 84, output)
        if (scaled !== bitmap) scaled.recycle()
        return output.toByteArray()
    }

    private fun resumeListeningOrIdle() {
        if (isContinuousActive) sttManager.startListening(continuous = true)
        else updateState(AssistantState.IDLE, "Idle")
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
