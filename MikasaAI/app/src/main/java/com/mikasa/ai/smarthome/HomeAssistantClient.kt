package com.mikasa.ai.smarthome

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.gson.JsonParser
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class HomeAssistantEntity(
    val entityId: String,
    val name: String,
    val state: String,
    val domain: String,
    val canToggle: Boolean
)

/** Official Home Assistant REST API adapter. Control is limited to explicit user taps. */
class HomeAssistantClient(context: Context, private val prefs: SecurePrefs) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun isConfigured(): Boolean = validBaseUrl(prefs.homeAssistantUrl) && prefs.homeAssistantToken.isNotBlank()

    suspend fun fetchEntities(): Result<List<HomeAssistantEntity>> = withContext(Dispatchers.IO) {
        val baseUrl = runCatching { baseUrlOrError() }.getOrElse {
            return@withContext Result.failure(it)
        }
        val request = authorizedRequest("${baseUrl}api/states")
            .get()
            .build()
        execute(request) { body ->
            JsonParser.parseString(body).asJsonArray.mapNotNull { element ->
                runCatching {
                    val state = element.asJsonObject
                    val entityId = state.get("entity_id").asString
                    val domain = entityId.substringBefore('.')
                    if ('.' !in entityId) return@runCatching null
                    val attributes = state.getAsJsonObject("attributes")
                    HomeAssistantEntity(
                        entityId = entityId,
                        name = attributes?.get("friendly_name")?.asString?.takeIf(String::isNotBlank) ?: entityId,
                        state = state.get("state")?.asString ?: "unknown",
                        domain = domain,
                        canToggle = domain in TOGGLE_DOMAINS
                    )
                }.getOrNull()
            }.sortedWith(compareBy<HomeAssistantEntity> { it.domain }.thenBy { it.name.lowercase() })
        }
    }

    suspend fun setPower(entity: HomeAssistantEntity, turnOn: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        if (!entity.canToggle || entity.domain !in TOGGLE_DOMAINS || !ENTITY_ID.matches(entity.entityId)) {
            return@withContext Result.failure(IllegalArgumentException("This Home Assistant entity is read-only in Mikasa."))
        }
        val baseUrl = runCatching { baseUrlOrError() }.getOrElse {
            return@withContext Result.failure(it)
        }
        val body = """{"entity_id":"${entity.entityId}"}"""
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = authorizedRequest("${baseUrl}api/services/${entity.domain}/${if (turnOn) "turn_on" else "turn_off"}")
            .post(body)
            .build()
        execute(request) { Unit }
    }

    private fun baseUrlOrError(): String {
        val url = prefs.homeAssistantUrl.trim().trimEnd('/')
        require(validBaseUrl(url)) { "Set a valid Home Assistant HTTPS URL in Settings." }
        require(prefs.homeAssistantToken.isNotBlank()) { "Add a Home Assistant access token in Settings." }
        require(hasInternetConnection()) { "Internet connection check kijiye." }
        return "$url/"
    }

    private fun authorizedRequest(url: String): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer ${prefs.homeAssistantToken}")
        .header("Accept", "application/json")

    private inline fun <T> execute(request: Request, parse: (String) -> T): Result<T> {
        return try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val message = when (response.code) {
                        401, 403 -> "Home Assistant token check kijiye."
                        404 -> "Home Assistant API endpoint nahi mila. URL check kijiye."
                        else -> "Home Assistant request failed (${response.code})."
                    }
                    Result.failure(IllegalStateException(message))
                } else {
                    Result.success(parse(response.body?.string().orEmpty()))
                }
            }
        } catch (error: Exception) {
            Result.failure(IllegalStateException(error.message ?: "Home Assistant connection failed."))
        }
    }

    private fun hasInternetConnection(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun validBaseUrl(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)

    companion object {
        private val TOGGLE_DOMAINS = setOf("light", "switch", "fan", "input_boolean")
        private val ENTITY_ID = Regex("^[a-z_]+\\.[a-zA-Z0-9_]+$")
    }
}
