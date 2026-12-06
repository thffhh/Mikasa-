package com.mikasa.ai.backend

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

data class SupabaseSessionResult(val userEmail: String, val userId: String)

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
            } catch (e: Exception) {
                Result.failure(Exception(e.message ?: "Supabase sign-in failed."))
            }
        }

    fun signOut() = prefs.clearSupabaseSession()

    suspend fun generate(
        systemInstruction: String,
        prompt: String,
        model: String,
        imageBytes: ByteArray? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isConfigured() || !isSignedIn()) {
            return@withContext Result.failure(Exception("Supabase sign-in required."))
        }
        try {
            var response = invokeFunction(prefs.supabaseAccessToken, systemInstruction, prompt, model, imageBytes)
            if (response.code == 401 && prefs.supabaseRefreshToken.isNotBlank()) {
                response.close()
                val session = requestJson(
                    "/auth/v1/token?grant_type=refresh_token",
                    mapOf("refresh_token" to prefs.supabaseRefreshToken),
                    null
                )
                saveSession(session, prefs.supabaseEmail)
                response = invokeFunction(prefs.supabaseAccessToken, systemInstruction, prompt, model, imageBytes)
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
        imageBytes: ByteArray?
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
