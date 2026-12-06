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

/**
 * Custom Voice Provider for self-hosted or third-party TTS endpoints.
 * Sends POST JSON { "text": "...", "voice_id": "..." } with optional Bearer token
 * and expects an audio stream (MP3/WAV) in response.
 */
class CustomVoiceProvider(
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
        val endpoint = prefs.customVoiceEndpoint
        val apiKey = prefs.customVoiceApiKey
        val voiceId = prefs.customVoiceId

        if (endpoint.isBlank()) {
            withContext(Dispatchers.Main) {
                onError("Custom Voice Endpoint URL Settings mein configure kijiye.")
            }
            return
        }

        val audioFile = withContext(Dispatchers.IO) {
            try {
                val payload = mutableMapOf<String, Any>("text" to text)
                if (voiceId.isNotBlank()) {
                    payload["voice_id"] = voiceId
                }

                val body = gson.toJson(payload)
                    .toRequestBody("application/json; charset=utf-8".toMediaType())

                val builder = Request.Builder()
                    .url(endpoint)
                    .addHeader("Accept", "audio/*")
                    .post(body)

                if (apiKey.isNotBlank()) {
                    builder.addHeader("Authorization", "Bearer $apiKey")
                }

                client.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure<File>(Exception("HTTP ${response.code}"))
                    }
                    val bytes = response.body?.bytes()
                        ?: return@withContext Result.failure<File>(Exception("Empty audio"))
                    val tempFile = File(context.cacheDir, "mikasa_tts_custom.audio")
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
                    try {
                        stop()
                        mediaPlayer = MediaPlayer().apply {
                            setDataSource(file.absolutePath)
                            setOnPreparedListener {
                                onStart()
                                start()
                            }
                            setOnCompletionListener { onDone() }
                            setOnErrorListener { _, _, _ ->
                                onError("Sir, voice service temporarily unavailable hai.")
                                true
                            }
                            prepareAsync()
                        }
                    } catch (_: Exception) {
                        onError("Sir, voice service temporarily unavailable hai.")
                    }
                }
            },
            onFailure = {
                withContext(Dispatchers.Main) {
                    onError("Sir, voice service temporarily unavailable hai.")
                }
            }
        )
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
