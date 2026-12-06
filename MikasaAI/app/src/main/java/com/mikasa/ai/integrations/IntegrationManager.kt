package com.mikasa.ai.integrations

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.mikasa.ai.security.SecurePrefs
import java.net.URI

data class IntegrationConfig(
    val enabled: Boolean = false,
    val account: String = "",
    val endpoint: String = "",
    val secret: String = "",
    val notes: String = "",
    val updatedAt: Long = 0L
)

/** Stores only user-entered configuration in encrypted prefs; provider execution stays in adapters. */
class IntegrationManager(private val prefs: SecurePrefs) {
    private val gson = Gson()
    private val type = object : TypeToken<MutableMap<String, IntegrationConfig>>() {}.type

    fun definitions(): List<IntegrationDefinition> = IntegrationCatalog.definitions

    fun config(id: String): IntegrationConfig = read()[id] ?: IntegrationConfig()

    fun save(id: String, value: IntegrationConfig): Result<Unit> {
        val definition = definitions().firstOrNull { it.id == id }
            ?: return Result.failure(IllegalArgumentException("Unknown integration"))
        if (value.endpoint.isNotBlank() && !isSafeEndpoint(value.endpoint)) {
            return Result.failure(IllegalArgumentException("Endpoint must use HTTPS (or a local Home Assistant address)."))
        }
        val map = read()
        map[id] = value.copy(
            account = value.account.trim(), endpoint = value.endpoint.trim().trimEnd('/'),
            secret = value.secret.trim(), notes = value.notes.trim(), updatedAt = System.currentTimeMillis()
        )
        prefs.integrationConfigsJson = gson.toJson(map)
        return Result.success(Unit)
    }

    fun maskedSecret(id: String): String {
        val value = config(id).secret
        if (value.isBlank()) return "Not saved"
        return if (value.length <= 6) "••••••" else "••••••${value.takeLast(4)}"
    }

    companion object {
        fun isSafeEndpoint(raw: String): Boolean = try {
            val uri = URI(raw.trim())
            uri.scheme.equals("https", true) ||
                (uri.scheme.equals("http", true) && (uri.host == "localhost" || uri.host == "127.0.0.1"))
        } catch (_: Exception) { false }
    }

    private fun read(): MutableMap<String, IntegrationConfig> = try {
        gson.fromJson<MutableMap<String, IntegrationConfig>>(prefs.integrationConfigsJson, type) ?: mutableMapOf()
    } catch (_: Exception) { mutableMapOf() }
}
