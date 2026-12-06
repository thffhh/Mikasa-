package com.mikasa.ai.ai

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.mikasa.ai.memory.MemoryEntry
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class AiCommandResponse(
    val action: String = "CHAT",
    val target: String = "",
    val message: String = "",
    val reply: String = ""
)

class GeminiClient(private val prefs: SecurePrefs) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    suspend fun generateResponse(
        userText: String,
        recentMemories: List<MemoryEntry> = emptyList(),
        imageBytes: ByteArray? = null
    ): Result<AiCommandResponse> = withContext(Dispatchers.IO) {
        val apiKey = prefs.geminiApiKey
        if (apiKey.isBlank()) {
            return@withContext Result.failure(Exception("Gemini API Key Settings mein configure kijiye."))
        }

        val model = prefs.geminiModel.ifBlank { "gemini-2.0-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"

        val memoryBlock = if (recentMemories.isNotEmpty()) {
            "Recent memory context:\n" + recentMemories.joinToString("\n") { "- [${it.category}] ${it.content}" }
        } else {
            ""
        }

        val systemInstruction = """
            You are MIKASA AI, a futuristic, intelligent, JARVIS-style personal AI voice assistant.
            Respond naturally, concisely, and helpfully in the user's language (Hindi/Hinglish/Bengali/English).
            Available actions right now: CHAT, OPEN_APP, CALL_CONTACT, SEND_MESSAGE, PLAY_YOUTUBE, SETTINGS, FLOATING_MODE.
            For camera, image analysis, incoming-call answering, or any unavailable feature, use CHAT and explain that it is not available yet. Never claim an action succeeded unless the app can perform it.
            Always output ONLY valid JSON with these fields:
            {
              "action": "CHAT | OPEN_APP | CALL_CONTACT | SEND_MESSAGE | PLAY_YOUTUBE | SETTINGS | FLOATING_MODE",
              "target": "app name, contact name, or search query if applicable, else empty string",
              "message": "message body if SEND_MESSAGE, else empty string",
              "reply": "natural spoken response for the user"
            }
            $memoryBlock
        """.trimIndent()

        val parts = mutableListOf<Map<String, Any>>()
        parts.add(mapOf("text" to "$systemInstruction\n\nUser: $userText"))

        if (imageBytes != null) {
            val base64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
            parts.add(
                mapOf(
                    "inline_data" to mapOf(
                        "mime_type" to "image/jpeg",
                        "data" to base64
                    )
                )
            )
        }

        val payload = mapOf(
            "contents" to listOf(
                mapOf("parts" to parts)
            ),
            "generationConfig" to mapOf(
                "temperature" to 0.7,
                "response_mime_type" to "application/json"
            )
        )

        try {
            val body = gson.toJson(payload)
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url(url)
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("Sir, Gemini se response nahi aa raha."))
                }
                val raw = response.body?.string().orEmpty()
                val root = JsonParser.parseString(raw).asJsonObject
                val text = root
                    .getAsJsonArray("candidates")
                    ?.get(0)?.asJsonObject
                    ?.getAsJsonObject("content")
                    ?.getAsJsonArray("parts")
                    ?.get(0)?.asJsonObject
                    ?.get("text")?.asString
                    ?: return@withContext Result.failure(Exception("Sir, Gemini se response nahi aa raha."))

                val parsed = try {
                    gson.fromJson(text, AiCommandResponse::class.java)
                } catch (_: Exception) {
                    AiCommandResponse(action = "CHAT", reply = text)
                }
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(Exception("Sir, Gemini se response nahi aa raha."))
        }
    }
}
