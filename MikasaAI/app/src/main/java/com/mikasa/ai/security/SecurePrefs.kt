package com.mikasa.ai.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted local storage for API keys and assistant configuration.
 * Gemini, ElevenLabs, and Custom Voice Provider credentials are stored
 * under distinct keys and never hard-coded or logged.
 */
class SecurePrefs(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "mikasa_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    // Gemini Settings
    var geminiApiKey: String
        get() = prefs.getString(KEY_GEMINI_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_GEMINI_API_KEY, value.trim()).apply()

    var geminiModel: String
        get() = (prefs.getString(KEY_GEMINI_MODEL, "gemini-3.8-flash") ?: "gemini-3.8-flash")
            .let { saved ->
                if (saved == "gemini-2.0-flash") {
                    prefs.edit().putString(KEY_GEMINI_MODEL, "gemini-3.8-flash").apply()
                    "gemini-3.8-flash"
                } else saved
            }
        set(value) = prefs.edit().putString(KEY_GEMINI_MODEL, value.trim()).apply()

    var activeCompanion: String
        get() = prefs.getString(KEY_ACTIVE_COMPANION, "mikasa")?.takeIf { it in setOf("mikasa", "eren") } ?: "mikasa"
        set(value) = prefs.edit().putString(KEY_ACTIVE_COMPANION, if (value == "eren") "eren" else "mikasa").apply()

    // Voice Provider Selection: "elevenlabs", "custom", or "system"
    var voiceProviderType: String
        get() = prefs.getString(KEY_VOICE_PROVIDER, PROVIDER_ELEVENLABS) ?: PROVIDER_ELEVENLABS
        set(value) = prefs.edit().putString(KEY_VOICE_PROVIDER, value).apply()

    // ElevenLabs Settings
    var elevenLabsApiKey: String
        get() = prefs.getString(KEY_ELEVENLABS_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ELEVENLABS_API_KEY, value.trim()).apply()

    var elevenLabsVoiceId: String
        get() = prefs.getString(KEY_ELEVENLABS_VOICE_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_ELEVENLABS_VOICE_ID, value.trim()).apply()

    var erenElevenLabsVoiceId: String
        get() = prefs.getString(KEY_EREN_ELEVENLABS_VOICE_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_EREN_ELEVENLABS_VOICE_ID, value.trim()).apply()

    // Custom Voice Provider Settings
    var customVoiceEndpoint: String
        get() = prefs.getString(KEY_CUSTOM_VOICE_ENDPOINT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_VOICE_ENDPOINT, value.trim()).apply()

    var customVoiceApiKey: String
        get() = prefs.getString(KEY_CUSTOM_VOICE_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_VOICE_API_KEY, value.trim()).apply()

    var customVoiceId: String
        get() = prefs.getString(KEY_CUSTOM_VOICE_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CUSTOM_VOICE_ID, value.trim()).apply()

    // Home Assistant: a private HTTPS endpoint and a long-lived access token.
    var homeAssistantUrl: String
        get() = prefs.getString(KEY_HOME_ASSISTANT_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_HOME_ASSISTANT_URL, value.trim().trimEnd('/')).apply()

    var homeAssistantToken: String
        get() = prefs.getString(KEY_HOME_ASSISTANT_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_HOME_ASSISTANT_TOKEN, value.trim()).apply()

    var browserBookmarksJson: String
        get() = prefs.getString(KEY_BROWSER_BOOKMARKS, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_BROWSER_BOOKMARKS, value).apply()

    var browserHistoryJson: String
        get() = prefs.getString(KEY_BROWSER_HISTORY, "[]") ?: "[]"
        set(value) = prefs.edit().putString(KEY_BROWSER_HISTORY, value).apply()

    // Memory Settings
    var memoryEnabled: Boolean
        get() = prefs.getBoolean(KEY_MEMORY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MEMORY_ENABLED, value).apply()

    var cloudMemoryEnabled: Boolean
        get() = prefs.getBoolean(KEY_CLOUD_MEMORY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_CLOUD_MEMORY_ENABLED, value).apply()

    /** Versioned, encrypted catalog for integrations configured from the app. */
    var integrationConfigsJson: String
        get() = prefs.getString(KEY_INTEGRATION_CONFIGS, "{}") ?: "{}"
        set(value) = prefs.edit().putString(KEY_INTEGRATION_CONFIGS, value).apply()

    // Supabase client configuration and user session are distinct from provider API secrets.
    var supabaseUrl: String
        get() = prefs.getString(KEY_SUPABASE_URL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_URL, value.trim().trimEnd('/')).apply()

    var supabasePublishableKey: String
        get() = prefs.getString(KEY_SUPABASE_PUBLISHABLE_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_PUBLISHABLE_KEY, value.trim()).apply()

    var supabaseEmail: String
        get() = prefs.getString(KEY_SUPABASE_EMAIL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_EMAIL, value.trim()).apply()

    var supabaseAccessToken: String
        get() = prefs.getString(KEY_SUPABASE_ACCESS_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_ACCESS_TOKEN, value).apply()

    var supabaseRefreshToken: String
        get() = prefs.getString(KEY_SUPABASE_REFRESH_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_REFRESH_TOKEN, value).apply()

    var supabaseUserId: String
        get() = prefs.getString(KEY_SUPABASE_USER_ID, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SUPABASE_USER_ID, value).apply()

    fun clearSupabaseSession() {
        prefs.edit().remove(KEY_SUPABASE_ACCESS_TOKEN).remove(KEY_SUPABASE_REFRESH_TOKEN)
            .remove(KEY_SUPABASE_USER_ID).apply()
    }

    companion object {
        const val PROVIDER_ELEVENLABS = "elevenlabs"
        const val PROVIDER_CUSTOM = "custom"
        const val PROVIDER_SYSTEM = "system"

        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_ACTIVE_COMPANION = "active_companion"
        private const val KEY_VOICE_PROVIDER = "voice_provider_type"
        private const val KEY_ELEVENLABS_API_KEY = "elevenlabs_api_key"
        private const val KEY_ELEVENLABS_VOICE_ID = "elevenlabs_voice_id"
        private const val KEY_EREN_ELEVENLABS_VOICE_ID = "eren_elevenlabs_voice_id"
        private const val KEY_CUSTOM_VOICE_ENDPOINT = "custom_voice_endpoint"
        private const val KEY_CUSTOM_VOICE_API_KEY = "custom_voice_api_key"
        private const val KEY_CUSTOM_VOICE_ID = "custom_voice_id"
        private const val KEY_HOME_ASSISTANT_URL = "home_assistant_url"
        private const val KEY_HOME_ASSISTANT_TOKEN = "home_assistant_token"
        private const val KEY_BROWSER_BOOKMARKS = "browser_bookmarks"
        private const val KEY_BROWSER_HISTORY = "browser_history"
        private const val KEY_MEMORY_ENABLED = "memory_enabled"
        private const val KEY_CLOUD_MEMORY_ENABLED = "cloud_memory_enabled"
        private const val KEY_INTEGRATION_CONFIGS = "integration_configs_v1"
        private const val KEY_SUPABASE_URL = "supabase_url"
        private const val KEY_SUPABASE_PUBLISHABLE_KEY = "supabase_publishable_key"
        private const val KEY_SUPABASE_EMAIL = "supabase_email"
        private const val KEY_SUPABASE_ACCESS_TOKEN = "supabase_access_token"
        private const val KEY_SUPABASE_REFRESH_TOKEN = "supabase_refresh_token"
        private const val KEY_SUPABASE_USER_ID = "supabase_user_id"
    }
}
