package com.mikasa.ai.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.mikasa.ai.security.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

/**
 * Fallback/offline Android system TextToSpeech provider.
 */
class SystemTtsProvider(context: Context, private val prefs: SecurePrefs? = null) : VoiceProvider {

    private var tts: TextToSpeech? = null
    private var isReady = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.getDefault()
                isReady = true
            }
        }
    }

    override suspend fun speak(
        text: String,
        onStart: () -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        withContext(Dispatchers.Main) {
            val engine = tts
            if (!isReady || engine == null) {
                onError("Sir, voice service temporarily unavailable hai.")
                return@withContext
            }

            engine.setPitch(if (prefs?.activeCompanion == "eren") 0.82f else 1.05f)

            val utteranceId = UUID.randomUUID().toString()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    if (id == utteranceId) onStart()
                }

                override fun onDone(id: String?) {
                    if (id == utteranceId) onDone()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId) onError("Sir, voice service temporarily unavailable hai.")
                }
            })

            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }
    }

    override fun stop() {
        tts?.stop()
    }

    override fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
