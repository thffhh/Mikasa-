package com.mikasa.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.mikasa.ai.ai.GeminiClient
import com.mikasa.ai.databinding.ActivityCameraVisionBinding
import com.mikasa.ai.memory.MemoryManager
import com.mikasa.ai.security.SecurePrefs
import com.mikasa.ai.voice.CustomVoiceProvider
import com.mikasa.ai.voice.ElevenLabsProvider
import com.mikasa.ai.voice.SystemTtsProvider
import com.mikasa.ai.voice.VoiceProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Camera preview is lifecycle-bound. Frames leave the device only after explicit analysis opt-in. */
class CameraVisionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCameraVisionBinding
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var geminiClient: GeminiClient
    private lateinit var memoryManager: MemoryManager
    private var voiceProvider: VoiceProvider? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var imageAnalysis: ImageAnalysis? = null

    @Volatile private var liveVisionActive = false
    @Volatile private var activePrompt = "Describe what you see."
    private val frameRequested = AtomicBoolean(false)
    private val frameInFlight = AtomicBoolean(false)
    private var lastFrameSentAt = 0L

    private val cameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) bindCamera()
        else binding.tvCameraStatus.text = "CAMERA PERMISSION REQUIRED"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCameraVisionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = SecurePrefs(this)
        geminiClient = GeminiClient(this, prefs)
        memoryManager = MemoryManager(this, prefs)
        voiceProvider = when (prefs.voiceProviderType) {
            SecurePrefs.PROVIDER_CUSTOM -> CustomVoiceProvider(this, prefs)
            SecurePrefs.PROVIDER_SYSTEM -> SystemTtsProvider(this, prefs)
            else -> ElevenLabsProvider(this, prefs)
        }
        cameraExecutor = Executors.newSingleThreadExecutor()
        binding.etVisionQuestion.setText(intent.getStringExtra(EXTRA_QUESTION).orEmpty().ifBlank {
            "Describe what you see."
        })
        binding.btnCameraBack.setOnClickListener { finish() }
        binding.btnAnalyzeFrame.setOnClickListener {
            updatePrompt()
            frameRequested.set(true)
            binding.tvCameraStatus.text = "CAPTURING FRAME…"
        }
        binding.btnLiveVision.setOnClickListener {
            if (liveVisionActive) stopLiveVision() else confirmStartLiveVision()
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            bindCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun bindCamera() {
        binding.tvCameraStatus.text = "OPENING CAMERA…"
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.cameraPreview.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(cameraExecutor, ::onCameraFrame)
                imageAnalysis = analysis
                provider.unbindAll()
                provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                binding.tvCameraStatus.text = "CAMERA READY · NO UPLOAD"
                if (intent.getBooleanExtra(EXTRA_START_LIVE_VISION, false)) confirmStartLiveVision()
            } catch (_: Exception) {
                binding.tvCameraStatus.text = "CAMERA UNAVAILABLE"
                Toast.makeText(this, "Camera start nahi ho paya.", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun confirmStartLiveVision() {
        updatePrompt()
        AlertDialog.Builder(this)
            .setTitle("Start Live Vision?")
            .setMessage("Mikasa sends one camera frame to Gemini about every 12 seconds and speaks each result. The camera stays active only while this screen is open. Stop Live Vision or close this screen to stop uploads.")
            .setNegativeButton("Not now", null)
            .setPositiveButton("Start") { _, _ -> startLiveVision() }
            .show()
    }

    private fun startLiveVision() {
        liveVisionActive = true
        lastFrameSentAt = 0L
        binding.btnLiveVision.text = "STOP LIVE"
        binding.tvCameraStatus.text = "LIVE VISION · SENDING FRAMES"
    }

    private fun stopLiveVision() {
        liveVisionActive = false
        binding.btnLiveVision.text = "START LIVE"
        binding.tvCameraStatus.text = if (frameInFlight.get()) "FINISHING CURRENT ANALYSIS" else "CAMERA READY · NO UPLOAD"
    }

    private fun updatePrompt() {
        activePrompt = binding.etVisionQuestion.text.toString().trim()
            .ifBlank { "Describe what you see." }
    }

    private fun onCameraFrame(proxy: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        val manuallyRequested = frameRequested.compareAndSet(true, false)
        val liveFrameDue = liveVisionActive && now - lastFrameSentAt >= LIVE_FRAME_INTERVAL_MS
        if ((!manuallyRequested && !liveFrameDue) || !frameInFlight.compareAndSet(false, true)) {
            proxy.close()
            return
        }

        val bitmap = try {
            proxy.toBitmap()
        } catch (_: Exception) {
            null
        } finally {
            proxy.close()
        }

        if (bitmap == null) {
            frameInFlight.set(false)
            runOnUiThread { binding.tvCameraStatus.text = "FRAME CAPTURE FAILED" }
            return
        }
        lastFrameSentAt = now
        val question = activePrompt
        runOnUiThread { binding.tvCameraStatus.text = "ANALYZING · IMAGE SENT TO GEMINI" }
        analyzeFrame(bitmap, question)
    }

    private fun analyzeFrame(bitmap: Bitmap, question: String) {
        lifecycleScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { bitmapToJpeg(bitmap) }
                bitmap.recycle()
                memoryManager.save("conversation", "Camera question: $question")
                val context = memoryManager.getRecentContext(10)
                val response = geminiClient.generateResponse(question, context, bytes).getOrThrow()
                val reply = response.reply.ifBlank { "Sir, image ka jawab nahi mil paya." }
                memoryManager.save("conversation", "MIKASA vision: $reply")
                binding.tvCameraStatus.text = "MIKASA SPEAKING"
                voiceProvider?.speak(
                    text = reply,
                    onStart = { runOnUiThread { binding.tvCameraStatus.text = "MIKASA SPEAKING" } },
                    onDone = { finishFrameTurn() },
                    onError = { error ->
                        runOnUiThread {
                            binding.tvCameraStatus.text = error
                            Toast.makeText(this@CameraVisionActivity, error, Toast.LENGTH_SHORT).show()
                        }
                        frameInFlight.set(false)
                    }
                ) ?: finishFrameTurn()
            } catch (error: Exception) {
                bitmap.recycleSafely()
                val message = error.message ?: "Sir, vision analysis nahi ho paya."
                binding.tvCameraStatus.text = message
                Toast.makeText(this@CameraVisionActivity, message, Toast.LENGTH_LONG).show()
                frameInFlight.set(false)
            }
        }
    }

    private fun finishFrameTurn() {
        frameInFlight.set(false)
        runOnUiThread {
            binding.tvCameraStatus.text = if (liveVisionActive) {
                "LIVE VISION · ACTIVE"
            } else {
                "CAMERA READY · NO UPLOAD"
            }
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
        return ByteArrayOutputStream().use { output ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)
            if (scaled !== bitmap) scaled.recycle()
            output.toByteArray()
        }
    }

    private fun Bitmap.recycleSafely() {
        if (!isRecycled) recycle()
    }

    override fun onDestroy() {
        liveVisionActive = false
        imageAnalysis?.clearAnalyzer()
        cameraProvider?.unbindAll()
        cameraExecutor.shutdown()
        voiceProvider?.release()
        super.onDestroy()
    }

    override fun onStop() {
        if (liveVisionActive) stopLiveVision()
        super.onStop()
    }

    companion object {
        const val EXTRA_QUESTION = "com.mikasa.ai.VISION_QUESTION"
        const val EXTRA_START_LIVE_VISION = "com.mikasa.ai.START_LIVE_VISION"
        private const val LIVE_FRAME_INTERVAL_MS = 12_000L
    }
}
