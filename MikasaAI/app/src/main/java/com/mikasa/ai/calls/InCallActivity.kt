package com.mikasa.ai.calls

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.telecom.Call
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.mikasa.ai.actions.ContactsHelper
import com.mikasa.ai.databinding.ActivityInCallBinding
import com.mikasa.ai.security.SecurePrefs
import com.mikasa.ai.voice.CustomVoiceProvider
import com.mikasa.ai.voice.ElevenLabsProvider
import com.mikasa.ai.voice.SpeechRecognizerManager
import com.mikasa.ai.voice.SystemTtsProvider
import com.mikasa.ai.voice.VoiceProvider
import kotlinx.coroutines.launch

/** Telecom-provided call surface. Answer requires an explicit button tap or spoken yes. */
class InCallActivity : AppCompatActivity() {

    private lateinit var binding: ActivityInCallBinding
    private var voiceProvider: VoiceProvider? = null
    private var speechRecognizer: SpeechRecognizerManager? = null
    private var voiceAnswerEnabled = false

    private val microphonePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startIncomingPrompt()
        else binding.tvCallAssistantStatus.text = "Tap Answer or allow microphone for voice confirmation."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInCallBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = SecurePrefs(this)
        voiceProvider = when (prefs.voiceProviderType) {
            SecurePrefs.PROVIDER_CUSTOM -> CustomVoiceProvider(this, prefs)
            SecurePrefs.PROVIDER_SYSTEM -> SystemTtsProvider(this, prefs)
            else -> ElevenLabsProvider(this, prefs)
        }
        speechRecognizer = SpeechRecognizerManager(
            context = this,
            onResult = ::handleVoiceAnswer,
            onRmsChanged = {},
            onError = { binding.tvCallAssistantStatus.text = it },
            onListeningStateChanged = { listening ->
                if (listening && CallSession.activeCall?.state == Call.STATE_RINGING) {
                    binding.tvCallAssistantStatus.text = "Say yes to answer or no to decline."
                }
            }
        )

        binding.btnAnswerCall.setOnClickListener { CallSession.answer() }
        binding.btnDeclineCall.setOnClickListener { CallSession.decline() }
        binding.btnEndCall.setOnClickListener { CallSession.disconnect() }
        binding.btnMuteCall.setOnClickListener {
            val muted = binding.btnMuteCall.tag != true
            binding.btnMuteCall.tag = muted
            CallSession.setMuted(muted)
            binding.btnMuteCall.text = if (muted) "UNMUTE" else "MUTE"
        }
        binding.btnSpeakerCall.setOnClickListener {
            val enabled = binding.btnSpeakerCall.tag != true
            binding.btnSpeakerCall.tag = enabled
            CallSession.setSpeaker(enabled)
            binding.btnSpeakerCall.text = if (enabled) "EARPIECE" else "SPEAKER"
        }

        CallSession.setObserver { runOnUiThread { renderCall() } }
        renderCall()
        maybeStartIncomingPrompt()
    }

    private fun renderCall() {
        val call = CallSession.activeCall
        if (call == null) {
            binding.tvCallState.text = "CALL ENDED"
            binding.btnAnswerCall.visibility = View.GONE
            binding.btnDeclineCall.visibility = View.GONE
            binding.btnEndCall.visibility = View.GONE
            binding.layoutCallControls.visibility = View.GONE
            window.decorView.postDelayed({ if (!isFinishing) finish() }, 900L)
            return
        }

        val number = CallSession.callerNumber()
        val contact = ContactsHelper.findContactNameByPhoneNumber(this, number)
        binding.tvCallerName.text = contact ?: number.ifBlank { "Private number" }
        binding.tvCallerNumber.text = if (contact != null) number else ""
        when (call.state) {
            Call.STATE_RINGING -> {
                binding.tvCallState.text = "INCOMING CALL"
                binding.btnAnswerCall.visibility = View.VISIBLE
                binding.btnDeclineCall.visibility = View.VISIBLE
                binding.btnEndCall.visibility = View.GONE
                binding.layoutCallControls.visibility = View.GONE
            }
            Call.STATE_DIALING, Call.STATE_CONNECTING -> {
                binding.tvCallState.text = "CALLING"
                binding.btnAnswerCall.visibility = View.GONE
                binding.btnDeclineCall.visibility = View.GONE
                binding.btnEndCall.visibility = View.VISIBLE
                binding.layoutCallControls.visibility = View.VISIBLE
            }
            Call.STATE_ACTIVE, Call.STATE_HOLDING -> {
                binding.tvCallState.text = if (call.state == Call.STATE_HOLDING) "ON HOLD" else "CONNECTED"
                binding.btnAnswerCall.visibility = View.GONE
                binding.btnDeclineCall.visibility = View.GONE
                binding.btnEndCall.visibility = View.VISIBLE
                binding.layoutCallControls.visibility = View.VISIBLE
                speechRecognizer?.stopListening()
                voiceProvider?.stop()
            }
            Call.STATE_DISCONNECTED -> {
                binding.tvCallState.text = "CALL ENDED"
                binding.btnAnswerCall.visibility = View.GONE
                binding.btnDeclineCall.visibility = View.GONE
                binding.btnEndCall.visibility = View.GONE
                binding.layoutCallControls.visibility = View.GONE
            }
        }
    }

    private fun maybeStartIncomingPrompt() {
        val call = CallSession.activeCall ?: return
        if (call.state != Call.STATE_RINGING || CallSession.wasPrompted(call)) return
        CallSession.markPrompted(call)
        voiceAnswerEnabled = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startIncomingPrompt()
        } else {
            binding.tvCallAssistantStatus.text = "Requesting microphone for spoken answer confirmation."
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startIncomingPrompt() {
        val call = CallSession.activeCall ?: return
        if (call.state != Call.STATE_RINGING) return
        val number = CallSession.callerNumber()
        val caller = ContactsHelper.findContactNameByPhoneNumber(this, number)
            ?: number.ifBlank { "Unknown caller" }
        val phrase = "Incoming call from $caller. Answer karna hai? Yes ya no boliye."
        binding.tvCallAssistantStatus.text = phrase
        lifecycleScope.launch {
            voiceProvider?.speak(
                text = phrase,
                onStart = {},
                onDone = { window.decorView.postDelayed({ listenForAnswer() }, 800L) },
                onError = { listenForAnswer() }
            ) ?: listenForAnswer()
        }
    }

    private fun listenForAnswer() {
        if (voiceAnswerEnabled && CallSession.activeCall?.state == Call.STATE_RINGING) {
            speechRecognizer?.startListening(continuous = true)
        }
    }

    private fun handleVoiceAnswer(spoken: String) {
        val answer = spoken.trim().lowercase()
        val yes = listOf("yes", "yeah", "yep", "haan", "han", "ha", "জি", "হ্যাঁ", "হা", "answer", "pick up")
        val no = listOf("no", "nope", "nahi", "nahin", "না", "নাহ", "decline", "reject")
        when {
            yes.any(answer::contains) -> {
                binding.tvCallAssistantStatus.text = "Answering after your confirmation."
                CallSession.answer()
            }
            no.any(answer::contains) -> {
                binding.tvCallAssistantStatus.text = "Declining after your confirmation."
                CallSession.decline()
            }
            else -> {
                binding.tvCallAssistantStatus.text = "Please say yes to answer or no to decline."
                listenForAnswer()
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        renderCall()
        maybeStartIncomingPrompt()
    }

    override fun onDestroy() {
        voiceAnswerEnabled = false
        CallSession.setObserver(null)
        speechRecognizer?.destroy()
        voiceProvider?.release()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_INCOMING = "com.mikasa.ai.calls.INCOMING"
    }
}
