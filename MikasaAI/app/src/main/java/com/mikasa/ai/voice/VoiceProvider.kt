package com.mikasa.ai.voice

/**
 * Modular voice output interface.
 * Allows switching between ElevenLabs, Custom Voice Provider, and System TTS
 * without changing conversation or UI logic.
 */
interface VoiceProvider {
    suspend fun speak(
        text: String,
        onStart: () -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    )

    fun stop()
    fun release()
}
