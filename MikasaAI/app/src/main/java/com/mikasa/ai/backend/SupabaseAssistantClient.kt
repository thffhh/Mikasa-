package com.mikasa.ai.backend

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

data class SupabaseSessionResult(val userEmail: String, val userId: String)
data class CloudProject(val id: String, val title: String, val description: String, val status: String)
data class CloudTask(val id: String, val projectId: String?, val title: String, val notes: String, val completed: Boolean, val priority: String)
data class CloudMemory(val id: String, val title: String, val content: String, val source: String)
data class StoredChatMessage(val role: String, val content: String)
data class CloudConversation(val id: String, val title: String, val lastMessage: String)

/** Supabase Auth and authenticated calls to the existing Mikasa Gemini Edge Function. */
class SupabaseAssistantClient(private val prefs: SecurePrefs) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val gson = Gson()

    fun isConfigured(): Boolean =
        prefs.supabaseUrl.startsWith("https://") && prefs.supabasePublishableKey.isNotBlank()

    fun isSignedIn(): Boolean = prefs.supabaseAccessToken.isNotBlank()

    suspend fun signIn(email: String, password: String, createAccount: Boolean): Result<SupabaseSessionResult> =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) return@withContext Result.failure(Exception("Supabase URL aur publishable key configure kijiye."))
            if (email.isBlank() || password.length < 6) return@withContext Result.failure(Exception("Valid email aur kam-se-kam 6 character password dijiye."))
            try {
                val endpoint = if (createAccount) "/auth/v1/signup" else "/auth/v1/token?grant_type=password"
                val result = requestJson(endpoint, mapOf("email" to email.trim(), "password" to password), null)
                saveSession(result, email)
                Result.success(SupabaseSessionResult(prefs.supabaseEmail, prefs.supabaseUserId))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Result.failure(Exception(e.message ?: "Supabase sign-in failed."))
            }
        }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("${prefs.supabaseUrl}/auth/v1/logout")
                .header("apikey", prefs.supabasePublishableKey)
                .header("Authorization", "Bearer ${prefs.supabaseAccessToken}")
                .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(request).execute().close()
        } catch (_: Exception) {
            // Always clear locally even if the phone is offline.
        } finally {
            prefs.clearSupabaseSession()
        }
    }

    /** Store a completed chat turn in the existing owner-only Supabase conversation tables. */
    suspend fun persistConversationTurn(userText: String, assistantText: String, companionId: String = "mikasa") =
        withContext(Dispatchers.IO) {
            if (!isConfigured() || !isSignedIn() || userText.isBlank() || assistantText.isBlank()) {
                return@withContext false
            }
            if (companionId !in setOf("mikasa", "eren")) return@withContext false
            try {
                val userId = prefs.supabaseUserId
                val session = prefs.supabaseAccessToken
                val listPath = "/rest/v1/conversations?select=id&user_id=eq.$userId" +
                    "&companion_id=eq.$companionId&archived=eq.false&temporary=eq.false" +
                    "&order=updated_at.desc&limit=1"
                val existing = restCall(listPath, "GET", null, session)
                val existingRows = JsonParser.parseString(existing).asJsonArray
                val conversationId = if (existingRows.size() > 0) {
                    existingRows[0].asJsonObject.get("id").asString
                } else {
                    val created = restCall(
                        "/rest/v1/conversations?select=id",
                        "POST",
                        listOf(
                            mapOf(
                                "user_id" to userId,
                                "companion_id" to companionId,
                                "title" to userText.take(80),
                                "last_message" to assistantText.take(300),
                                "archived" to false,
                                "temporary" to false
                            )
                        ),
                        session,
                        returnRepresentation = true
                    )
                    JsonParser.parseString(created).asJsonArray[0].asJsonObject.get("id").asString
                }
                val messages = listOf(
                    mapOf(
                        "conversation_id" to conversationId,
                        "user_id" to userId,
                        "companion_id" to companionId,
                        "role" to "user",
                        "content" to userText.take(24_000)
                    ),
                    mapOf(
                        "conversation_id" to conversationId,
                        "user_id" to userId,
                        "companion_id" to companionId,
                        "role" to "model",
                        "content" to assistantText.take(24_000)
                    )
                )
                restCall("/rest/v1/chat_messages", "POST", messages, session)
                restCall(
                    "/rest/v1/conversations?id=eq.$conversationId&user_id=eq.$userId",
                    "PATCH",
                    mapOf(
                        "last_message" to assistantText.take(300),
                        "updated_at" to java.time.Instant.now().toString()
                    ),
                    session
                )
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Cloud history is best-effort; a successful assistant answer must remain visible.
                false
            }
        }

    suspend fun loadRecentConversation(companionId: String): Result<List<StoredChatMessage>> = cloudCall {
        require(companionId in setOf("mikasa", "eren"))
        val conversationsPath = "/rest/v1/conversations?select=id&user_id=eq.${prefs.supabaseUserId}" +
            "&companion_id=eq.$companionId&archived=eq.false&temporary=eq.false&order=updated_at.desc&limit=1"
        val conversations = JsonParser.parseString(restCall(conversationsPath, "GET", null, prefs.supabaseAccessToken)).asJsonArray
        if (conversations.isEmpty()) return@cloudCall emptyList()
        val id = conversations[0].asJsonObject.get("id").asString
        val messagesPath = "/rest/v1/chat_messages?select=role,content&user_id=eq.${prefs.supabaseUserId}" +
            "&conversation_id=eq.$id&order=created_at.desc&limit=100"
        JsonParser.parseString(restCall(messagesPath, "GET", null, prefs.supabaseAccessToken)).asJsonArray.toList().asReversed().map { row ->
            val item = row.asJsonObject
            StoredChatMessage(item.get("role")?.asString.orEmpty(), item.get("content")?.asString.orEmpty())
        }
    }

    suspend fun listCloudConversations(companionId: String): Result<List<CloudConversation>> = cloudCall {
        require(companionId in setOf("mikasa", "eren"))
        val path = "/rest/v1/conversations?select=id,title,last_message&user_id=eq.${prefs.supabaseUserId}" +
            "&companion_id=eq.$companionId&archived=eq.false&temporary=eq.false&order=updated_at.desc&limit=100"
        JsonParser.parseString(restCall(path, "GET", null, prefs.supabaseAccessToken)).asJsonArray.map { row ->
            val item = row.asJsonObject
            CloudConversation(
                item.get("id").asString,
                item.get("title")?.asString.orEmpty(),
                item.get("last_message")?.asString.orEmpty()
            )
        }
    }

    suspend fun deleteCloudConversation(conversationId: String): Result<Unit> = cloudCall {
        restCall(
            "/rest/v1/conversations?id=eq.$conversationId&user_id=eq.${prefs.supabaseUserId}&companion_id=eq.${prefs.activeCompanion}",
            "DELETE",
            null,
            prefs.supabaseAccessToken
        )
        Unit
    }

    suspend fun clearCloudConversations(companionId: String): Result<Unit> = cloudCall {
        require(companionId in setOf("mikasa", "eren"))
        restCall(
            "/rest/v1/conversations?user_id=eq.${prefs.supabaseUserId}&companion_id=eq.$companionId&temporary=eq.false",
            "DELETE",
            null,
            prefs.supabaseAccessToken
        )
        Unit
    }

    suspend fun listProjects(): Result<List<CloudProject>> = cloudCall {
        val path = "/rest/v1/user_projects?select=id,title,description,status&user_id=eq.${prefs.supabaseUserId}&order=updated_at.desc&limit=100"
        JsonParser.parseString(restCall(path, "GET", null, prefs.supabaseAccessToken)).asJsonArray.map { row ->
            val item = row.asJsonObject
            CloudProject(
                id = item.get("id").asString,
                title = item.get("title")?.asString.orEmpty(),
                description = item.get("description")?.asString.orEmpty(),
                status = item.get("status")?.asString.orEmpty()
            )
        }
    }

    suspend fun createProject(title: String, description: String): Result<CloudProject> = cloudCall {
        require(title.isNotBlank()) { "Project title dijiye." }
        val row = mapOf(
            "user_id" to prefs.supabaseUserId,
            "title" to title.trim().take(120),
            "description" to description.trim().take(2000),
            "status" to "ACTIVE"
        )
        val response = restCall("/rest/v1/user_projects?select=id,title,description,status", "POST", listOf(row), prefs.supabaseAccessToken, true)
        val item = JsonParser.parseString(response).asJsonArray[0].asJsonObject
        CloudProject(item.get("id").asString, item.get("title").asString, item.get("description").asString, item.get("status").asString)
    }

    suspend fun listProjectTasks(projectId: String): Result<List<CloudTask>> = cloudCall {
        val path = "/rest/v1/user_tasks?select=id,project_id,title,notes,completed,priority&user_id=eq.${prefs.supabaseUserId}" +
            "&project_id=eq.$projectId&order=created_at.desc&limit=200"
        JsonParser.parseString(restCall(path, "GET", null, prefs.supabaseAccessToken)).asJsonArray.map { row ->
            val item = row.asJsonObject
            CloudTask(
                id = item.get("id").asString,
                projectId = item.get("project_id")?.takeUnless { it.isJsonNull }?.asString,
                title = item.get("title")?.asString.orEmpty(),
                notes = item.get("notes")?.asString.orEmpty(),
                completed = item.get("completed")?.asBoolean ?: false,
                priority = item.get("priority")?.asString.orEmpty()
            )
        }
    }

    suspend fun createProjectTask(projectId: String, title: String, notes: String): Result<Unit> = cloudCall {
        require(title.isNotBlank()) { "Task title dijiye." }
        restCall(
            "/rest/v1/user_tasks",
            "POST",
            listOf(
                mapOf(
                    "user_id" to prefs.supabaseUserId,
                    "project_id" to projectId,
                    "title" to title.trim().take(180),
                    "notes" to notes.trim().take(2000),
                    "priority" to "MEDIUM",
                    "completed" to false
                )
            ),
            prefs.supabaseAccessToken
        )
        Unit
    }

    suspend fun setProjectTaskCompleted(taskId: String, completed: Boolean): Result<Unit> = cloudCall {
        restCall(
            "/rest/v1/user_tasks?id=eq.$taskId&user_id=eq.${prefs.supabaseUserId}",
            "PATCH",
            mapOf("completed" to completed),
            prefs.supabaseAccessToken
        )
        Unit
    }

    suspend fun listCloudMemories(companionId: String = "mikasa"): Result<List<CloudMemory>> = cloudCall {
        require(companionId in setOf("mikasa", "eren"))
        val path = "/rest/v1/companion_memories?select=id,title,content,source&user_id=eq.${prefs.supabaseUserId}" +
            "&companion_id=eq.$companionId&order=updated_at.desc&limit=100"
        JsonParser.parseString(restCall(path, "GET", null, prefs.supabaseAccessToken)).asJsonArray.map { row ->
            val item = row.asJsonObject
            CloudMemory(item.get("id").asString, item.get("title")?.asString.orEmpty(), item.get("content")?.asString.orEmpty(), item.get("source")?.asString.orEmpty())
        }
    }

    suspend fun saveCloudMemory(category: String, content: String, companionId: String = "mikasa"): Result<Unit> = cloudCall {
        require(category in setOf("preference", "fact", "relationship", "task")) { "Unsupported memory category." }
        require(companionId in setOf("mikasa", "eren"))
        require(content.isNotBlank()) { "Memory cannot be empty." }
        restCall(
            "/rest/v1/companion_memories",
            "POST",
            listOf(
                mapOf(
                    "user_id" to prefs.supabaseUserId,
                    "companion_id" to companionId,
                    "title" to content.trim().take(100),
                    "content" to content.trim().take(1000),
                    "source" to category
                )
            ),
            prefs.supabaseAccessToken
        )
        Unit
    }

    suspend fun deleteCloudMemory(memoryId: String, companionId: String = "mikasa"): Result<Unit> = cloudCall {
        require(companionId in setOf("mikasa", "eren"))
        restCall(
            "/rest/v1/companion_memories?id=eq.$memoryId&user_id=eq.${prefs.supabaseUserId}&companion_id=eq.$companionId",
            "DELETE",
            null,
            prefs.supabaseAccessToken
        )
        Unit
    }

    suspend fun clearCloudMemories(companionId: String = "mikasa"): Result<Unit> = cloudCall {
        require(companionId in setOf("mikasa", "eren"))
        restCall(
            "/rest/v1/companion_memories?user_id=eq.${prefs.supabaseUserId}&companion_id=eq.$companionId",
            "DELETE",
            null,
            prefs.supabaseAccessToken
        )
        Unit
    }

    private suspend fun <T> cloudCall(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        if (!isConfigured() || !isSignedIn()) return@withContext Result.failure(Exception("Settings theke Supabase account-e sign in korun."))
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Cloud workspace request failed."))
        }
    }

    suspend fun generate(
        systemInstruction: String,
        prompt: String,
        model: String,
        imageBytes: ByteArray? = null,
        history: List<StoredChatMessage> = emptyList()
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isConfigured() || !isSignedIn()) {
            return@withContext Result.failure(Exception("Supabase sign-in required."))
        }
        try {
            var response = invokeFunction(prefs.supabaseAccessToken, systemInstruction, prompt, model, imageBytes, history)
            if (response.code == 401 && prefs.supabaseRefreshToken.isNotBlank()) {
                response.close()
                val session = requestJson(
                    "/auth/v1/token?grant_type=refresh_token",
                    mapOf("refresh_token" to prefs.supabaseRefreshToken),
                    null
                )
                saveSession(session, prefs.supabaseEmail)
                response = invokeFunction(prefs.supabaseAccessToken, systemInstruction, prompt, model, imageBytes, history)
            }
            response.use {
                if (!it.isSuccessful) {
                    val message = when (it.code) {
                        401 -> "Supabase session expire hoyeche. Settings theke abar sign in korun."
                        429 -> "AI request limit reached. Pore abar try korun."
                        503 -> "Server Gemini API configure kora nei."
                        else -> "Server AI response paowa jayni (${it.code})."
                    }
                    return@withContext Result.failure(Exception(message))
                }
                val json = JsonParser.parseString(it.body?.string().orEmpty()).asJsonObject
                val text = json.get("text")?.takeIf { value -> value.isJsonPrimitive }?.asString
                if (text.isNullOrBlank()) Result.failure(Exception("Server AI response khali chhilo."))
                else Result.success(text)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: IOException) {
            Result.failure(Exception("Internet connection check kijiye."))
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Server AI response paowa jayni."))
        }
    }

    private fun invokeFunction(
        accessToken: String,
        systemInstruction: String,
        prompt: String,
        model: String,
        imageBytes: ByteArray?,
        history: List<StoredChatMessage>
    ): okhttp3.Response {
        val payload = mutableMapOf<String, Any>(
            "systemInstruction" to systemInstruction.take(12_000),
            "prompt" to prompt.take(24_000),
            "model" to model
        )
        if (imageBytes != null) {
            payload["imageBase64"] = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
            payload["imageMimeType"] = "image/jpeg"
        }
        payload["history"] = history.takeLast(16).mapNotNull { item ->
            if (item.role !in setOf("user", "model") || item.content.isBlank()) null
            else mapOf("role" to item.role, "content" to item.content.take(12_000))
        }
        val body = gson.toJson(payload).toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url("${prefs.supabaseUrl}/functions/v1/mikasa-gemini-chat")
            .header("apikey", prefs.supabasePublishableKey)
            .header("Authorization", "Bearer $accessToken")
            .post(body)
            .build()
        return http.newCall(request).execute()
    }

    private fun requestJson(path: String, payload: Map<String, String>, bearer: String?): com.google.gson.JsonObject {
        val request = Request.Builder()
            .url("${prefs.supabaseUrl}$path")
            .header("apikey", prefs.supabasePublishableKey)
            .header("Content-Type", "application/json")
            .apply { if (!bearer.isNullOrBlank()) header("Authorization", "Bearer $bearer") }
            .post(gson.toJson(payload).toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = if (response.code == 400 || response.code == 401) {
                    "Email/password check korun. Email confirmation lagte pare."
                } else "Supabase request failed (${response.code})."
                throw IOException(message)
            }
            return JsonParser.parseString(raw).asJsonObject
        }
    }

    private fun restCall(
        path: String,
        method: String,
        payload: Any?,
        bearer: String,
        returnRepresentation: Boolean = false
    ): String {
        val builder = Request.Builder()
            .url("${prefs.supabaseUrl}$path")
            .header("apikey", prefs.supabasePublishableKey)
            .header("Authorization", "Bearer $bearer")
            .header("Content-Type", "application/json")
        if (returnRepresentation) builder.header("Prefer", "return=representation")
        val body = payload?.let {
            gson.toJson(it).toRequestBody("application/json; charset=utf-8".toMediaType())
        }
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: "{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            "PATCH" -> builder.patch(body ?: "{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            "DELETE" -> builder.delete()
            else -> throw IllegalArgumentException("Unsupported REST method")
        }
        val request = builder.build()
        var response = http.newCall(request).execute()
        if (response.code == 401 && prefs.supabaseRefreshToken.isNotBlank()) {
            response.close()
            val refreshed = requestJson(
                "/auth/v1/token?grant_type=refresh_token",
                mapOf("refresh_token" to prefs.supabaseRefreshToken),
                null
            )
            saveSession(refreshed, prefs.supabaseEmail)
            response = http.newCall(
                request.newBuilder().header("Authorization", "Bearer ${prefs.supabaseAccessToken}").build()
            ).execute()
        }
        response.use {
            val result = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw IOException("Cloud request failed (${it.code}).")
            return result
        }
    }

    private fun saveSession(json: com.google.gson.JsonObject, fallbackEmail: String) {
        val access = json.get("access_token")?.asString.orEmpty()
        val refresh = json.get("refresh_token")?.asString.orEmpty()
        val user = json.getAsJsonObject("user") ?: throw IOException("Supabase response-e user session paowa jayni.")
        val id = user.get("id")?.asString.orEmpty()
        if (access.isBlank() || refresh.isBlank() || id.isBlank()) {
            throw IOException("Supabase session toiri hoyni. Email confirmation setting check korun.")
        }
        prefs.supabaseAccessToken = access
        prefs.supabaseRefreshToken = refresh
        prefs.supabaseUserId = id
        prefs.supabaseEmail = user.get("email")?.asString ?: fallbackEmail.trim()
    }
}
