package com.mikasa.ai.ai

import android.util.Base64
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
    val reply: String = "",
    val memories: List<MemorySuggestion>? = null
)

data class MemorySuggestion(
    val category: String = "fact",
    val content: String = ""
)

class GeminiClient(context: Context, private val prefs: SecurePrefs) {

    private val appContext = context.applicationContext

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
        if (!hasInternetConnection()) {
            return@withContext Result.failure(Exception("Internet connection check kijiye."))
        }

        val model = prefs.geminiModel.ifBlank { "gemini-3.8-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

        val memoryBlock = if (recentMemories.isNotEmpty()) {
            "Recent memory context:\n" + recentMemories.joinToString("\n") { "- [${it.category}] ${it.content}" }
        } else {
            ""
        }

        val systemInstruction = """
            You are MIKASA AI, a futuristic, intelligent, JARVIS-style personal AI voice assistant.
            Respond naturally, concisely, and helpfully in the user's language (Hindi/Hinglish/Bengali/English).
            Available actions right now: CHAT, OPEN_APP, CALL_CONTACT, SEND_MESSAGE, PLAY_YOUTUBE, SETTINGS, FLOATING_MODE, IMAGE_ANALYSIS, CAMERA, MEMORY.
            IMAGE_ANALYSIS opens the photo chooser; CAMERA opens Mikasa's visible CameraX screen and asks before transmitting frames. Incoming-call answering is unavailable unless the user opts into Mikasa as the default phone app. Never claim an action succeeded unless the app can perform it.
            Suggest a memory only when the user clearly states durable information or a preference to remember. Do not infer facts from questions. Never save passwords, API keys, payment details, precise addresses, or sensitive health information. Return an empty memories array when there is nothing useful to remember.
            Always output ONLY valid JSON with these fields:
            {
              "action": "CHAT | OPEN_APP | CALL_CONTACT | SEND_MESSAGE | PLAY_YOUTUBE | SETTINGS | FLOATING_MODE | IMAGE_ANALYSIS | CAMERA | MEMORY",
              "target": "app name, contact name, or search query if applicable, else empty string",
              "message": "message body if SEND_MESSAGE, else empty string",
              "reply": "natural spoken response for the user",
              "memories": [{"category":"preference | fact | relationship | task","content":"short explicit memory"}]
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
                .addHeader("x-goog-api-key", apiKey)
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val message = when (response.code) {
                        400, 401, 403 -> "Gemini API key check kijiye."
                        429 -> "Gemini request limit reached hai. Thodi der baad try kijiye."
                        else -> "Sir, Gemini se response nahi aa raha."
                    }
                    return@withContext Result.failure(Exception(message))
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
            val message = if (e is java.io.IOException) {
                "Internet connection check kijiye."
            } else {
                "Sir, Gemini se response nahi aa raha."
            }
            Result.failure(Exception(message))
        }
    }

    private fun hasInternetConnection(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
