package com.mikasa.ai.ai

import android.util.Base64
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.mikasa.ai.agents.AgentTaskPlan
import com.mikasa.ai.agents.AgentPlanValidator
import com.mikasa.ai.backend.SupabaseAssistantClient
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

private data class AgentPlanEnvelope(val steps: List<AgentTaskPlan> = emptyList())

class GeminiClient(context: Context, private val prefs: SecurePrefs) {

    private val appContext = context.applicationContext

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()
    private val backend = SupabaseAssistantClient(prefs)

    /** Plans bounded, reviewable AI work. This does not execute Android or external actions. */
    suspend fun planAgentTasks(goal: String): Result<List<AgentTaskPlan>> {
        if (goal.isBlank()) return Result.failure(IllegalArgumentException("Task likhiye."))
        val system = """
            You are MIKASA, the project manager for a mobile assistant. Turn the user's goal into
            1 to 6 small, useful reasoning or drafting steps. Assign each step to MIKASA (planning,
            user communication, synthesis) or EREN (research, technical analysis, coding guidance).
            The agent task runner does not invoke external tools. Separate app modules can open
            HTTPS pages, manage signed-in project/task records, or control a configured Home
            Assistant after explicit user action. Do not claim those modules were used here.
            Do not plan purchases, publishing, repository changes, device control, or messages as
            completed actions. Mark external steps as drafts/recommendations requiring approval.
            Return only JSON: {"steps":[{"title":"...","instructions":"...","agent":"MIKASA|EREN","requiresApproval":false}]}.
            Keep each instruction concise and the complete plan within 6 steps.
        """.trimIndent()
        return requestAgentText(system, goal, json = true).mapCatching { response ->
            val clean = response.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val envelope = gson.fromJson(clean, AgentPlanEnvelope::class.java)
            AgentPlanValidator.sanitize(envelope.steps)
        }
    }

    /** Runs one text-only agent step and labels the result as unverified AI output. */
    suspend fun runAgentStep(
        agent: String,
        goal: String,
        title: String,
        instructions: String,
        previousResults: String
    ): Result<String> {
        val agentName = if (agent.equals("MIKASA", true)) "MIKASA" else "EREN"
        val role = if (agentName == "EREN") {
            "You are EREN, Mikasa's technical research and coding-analysis agent. Be precise, state uncertainty, and provide a useful draft."
        } else {
            "You are MIKASA, the user's primary assistant and project manager. Synthesize context into a clear, practical draft."
        }
        val system = """
            $role
            This agent step does not invoke external tools or a code execution environment. Do not
            claim that you browsed, edited files, deployed software, contacted people, controlled
            devices, made purchases, or verified an external result. Return a draft only.
            Flag facts that need independent verification. Be concise and use the user's language.
        """.trimIndent()
        val input = """
            Overall goal: $goal
            Assigned step: $title
            Instructions: $instructions
            Earlier agent drafts (unverified):
            ${previousResults.take(9000)}
        """.trimIndent()
        return requestAgentText(system, input, json = false)
    }

    private suspend fun requestAgentText(
        systemInstruction: String,
        userContent: String,
        json: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!hasInternetConnection()) return@withContext Result.failure(Exception("Internet connection check kijiye."))
        if (backend.isConfigured() && backend.isSignedIn()) {
            return@withContext backend.generate(
                systemInstruction,
                userContent,
                prefs.geminiModel,
            )
        }
        val apiKey = prefs.geminiApiKey
        if (apiKey.isBlank()) return@withContext Result.failure(Exception("Supabase sign in ya Gemini API Key Settings mein configure kijiye."))
        try {
            val payload = mutableMapOf<String, Any>(
                "systemInstruction" to mapOf("parts" to listOf(mapOf("text" to systemInstruction))),
                "contents" to listOf(mapOf("parts" to listOf(mapOf("text" to userContent)))),
                "generationConfig" to if (json) mapOf(
                    "temperature" to 0.2,
                    "response_mime_type" to "application/json"
                ) else mapOf("temperature" to 0.5)
            )
            val body = gson.toJson(payload).toRequestBody("application/json; charset=utf-8".toMediaType())
            val url = "https://generativelanguage.googleapis.com/v1beta/models/${prefs.geminiModel}:generateContent"
            val request = Request.Builder().url(url).addHeader("x-goog-api-key", apiKey).post(body).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val message = when (response.code) {
                        400, 401, 403 -> "Gemini API key check kijiye."
                        429 -> "Gemini request limit reached hai. Thodi der baad try kijiye."
                        else -> "Sir, Gemini se response nahi aa raha."
                    }
                    return@withContext Result.failure(Exception(message))
                }
                val root = JsonParser.parseString(response.body?.string().orEmpty()).asJsonObject
                val text = root.getAsJsonArray("candidates")?.get(0)?.asJsonObject
                    ?.getAsJsonObject("content")?.getAsJsonArray("parts")?.get(0)?.asJsonObject
                    ?.get("text")?.asString
                if (text.isNullOrBlank()) Result.failure(Exception("Sir, Gemini se response nahi aa raha."))
                else Result.success(text)
            }
        } catch (error: Exception) {
            Result.failure(Exception(if (error is java.io.IOException) "Internet connection check kijiye." else "Sir, Gemini se response nahi aa raha."))
        }
    }

    suspend fun generateResponse(
        userText: String,
        recentMemories: List<MemoryEntry> = emptyList(),
        imageBytes: ByteArray? = null
    ): Result<AiCommandResponse> = withContext(Dispatchers.IO) {
        if (!hasInternetConnection()) {
            return@withContext Result.failure(Exception("Internet connection check kijiye."))
        }

        val model = prefs.geminiModel.ifBlank { "gemini-3.8-flash" }
        val companionId = prefs.activeCompanion
        val persona = if (companionId == "eren") {
            "You are EREN, the user's secondary male AI companion. Be direct, curious, technically minded, and clearly distinct from MIKASA. Use the user's language and never pretend to be MIKASA."
        } else {
            "You are MIKASA, the user's primary female AI companion. Be warm, calm, capable, and use the user's language."
        }
        if (backend.isConfigured() && backend.isSignedIn()) {
            val memoryBlock = if (recentMemories.isNotEmpty()) {
                "Recent memory context:\n" + recentMemories.joinToString("\n") { "- [${it.category}] ${it.content}" }
            } else ""
            val system = """
                $persona Reply naturally and concisely. Available actions: CHAT, OPEN_APP, CALL_CONTACT, SEND_MESSAGE,
                PLAY_YOUTUBE, SETTINGS, FLOATING_MODE, IMAGE_ANALYSIS, CAMERA, MEMORY.
                Never claim an action succeeded unless the app can perform it. Suggest memory only for
                explicit durable preferences/facts. Never store secrets or sensitive data.
                Return only valid JSON with fields action, target, message, reply, memories.
                $memoryBlock
            """.trimIndent()
            val prompt = """
                User: $userText
                Return an object matching: {"action":"CHAT","target":"","message":"","reply":"...","memories":[]}
            """.trimIndent()
            val history = backend.loadRecentConversation(companionId).getOrNull().orEmpty()
            val response = backend.generate(system, prompt, model, imageBytes, history)
            if (response.isFailure) return@withContext Result.failure(response.exceptionOrNull()!!)
            val text = response.getOrThrow()
            val parsed = try {
                gson.fromJson(text, AiCommandResponse::class.java)
            } catch (_: Exception) {
                AiCommandResponse(action = "CHAT", reply = text)
            }
            backend.persistConversationTurn(userText, parsed.reply.ifBlank { text }, companionId)
            return@withContext Result.success(parsed)
        }
        val apiKey = prefs.geminiApiKey
        if (apiKey.isBlank()) {
            return@withContext Result.failure(Exception("Supabase sign in ya Gemini API Key Settings mein configure kijiye."))
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

        val memoryBlock = if (recentMemories.isNotEmpty()) {
            "Recent memory context:\n" + recentMemories.joinToString("\n") { "- [${it.category}] ${it.content}" }
        } else {
            ""
        }

        val systemInstruction = """
            $persona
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
