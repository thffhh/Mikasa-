package com.mikasa.ai.voice

import android.content.Context
import android.media.MediaPlayer
import com.google.gson.Gson
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class ElevenLabsProvider(
    private val context: Context,
    private val prefs: SecurePrefs
) : VoiceProvider {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()
    private var mediaPlayer: MediaPlayer? = null

    override suspend fun speak(
        text: String,
        onStart: () -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        val apiKey = prefs.elevenLabsApiKey
        val voiceId = if (prefs.activeCompanion == "eren") {
            prefs.erenElevenLabsVoiceId.ifBlank { prefs.elevenLabsVoiceId }
        } else prefs.elevenLabsVoiceId

        if (apiKey.isBlank() || voiceId.isBlank()) {
            withContext(Dispatchers.Main) {
                onError("ElevenLabs API Key ya Voice ID Settings mein configure kijiye.")
            }
            return
        }

        val audioFile = withContext(Dispatchers.IO) {
            try {
                val url = "https://api.elevenlabs.io/v1/text-to-speech/$voiceId"
                val payload = mapOf(
                    "text" to text,
                    "model_id" to "eleven_multilingual_v2",
                    "voice_settings" to mapOf(
                        "stability" to 0.5,
                        "similarity_boost" to 0.75
                    )
                )
                val body = gson.toJson(payload)
                    .toRequestBody("application/json; charset=utf-8".toMediaType())

                val request = Request.Builder()
                    .url(url)
                    .addHeader("xi-api-key", apiKey)
                    .addHeader("Accept", "audio/mpeg")
                    .post(body)
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure<File>(
                            Exception("HTTP ${response.code}")
                        )
                    }
                    val bytes = response.body?.bytes()
                        ?: return@withContext Result.failure<File>(Exception("Empty audio"))
                    val tempFile = File(context.cacheDir, "mikasa_tts_elevenlabs.mp3")
                    FileOutputStream(tempFile).use { it.write(bytes) }
                    Result.success(tempFile)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

        audioFile.fold(
            onSuccess = { file ->
                withContext(Dispatchers.Main) {
                    playAudioFile(file, onStart, onDone, onError)
                }
            },
            onFailure = {
                withContext(Dispatchers.Main) {
                    onError("Sir, voice service temporarily unavailable hai.")
                }
            }
        )
    }

    private fun playAudioFile(
        file: File,
        onStart: () -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            stop()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnPreparedListener {
                    onStart()
                    start()
                }
                setOnCompletionListener {
                    onDone()
                }
                setOnErrorListener { _, _, _ ->
                    onError("Sir, voice service temporarily unavailable hai.")
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            onError("Sir, voice service temporarily unavailable hai.")
        }
    }

    override fun stop() {
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }
    }

    override fun release() {
        stop()
    }
}
