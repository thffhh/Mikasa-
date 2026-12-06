package com.mikasa.ai.calls

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import java.util.concurrent.ConcurrentHashMap

/** Small bridge between Android Telecom and the in-call UI. */
object CallSession {
    @Volatile var activeCall: Call? = null
        private set
    @Volatile private var service: MikasaInCallService? = null
    @Volatile private var observer: (() -> Unit)? = null
    @Volatile private var promptedCall: Call? = null

    fun attach(owner: MikasaInCallService, call: Call) {
        service = owner
        activeCall = call
        promptedCall = null
        notifyChanged()
        owner.openCallScreen(call.state == Call.STATE_RINGING)
    }

    fun detach(call: Call) {
        if (activeCall === call) {
            activeCall = null
            promptedCall = null
            notifyChanged()
        }
    }

    fun setObserver(callback: (() -> Unit)?) {
        observer = callback
        callback?.invoke()
    }

    fun notifyChanged() {
        observer?.invoke()
    }

    fun wasPrompted(call: Call): Boolean = promptedCall === call
    fun markPrompted(call: Call) { promptedCall = call }

    fun answer() {
        try {
            activeCall?.takeIf { it.state == Call.STATE_RINGING }
                ?.answer(VideoProfile.STATE_AUDIO_ONLY)
        } catch (_: SecurityException) { }
    }

    fun decline() {
        try {
            activeCall?.takeIf { it.state == Call.STATE_RINGING }
                ?.reject(false, null)
        } catch (_: SecurityException) { }
    }

    fun disconnect() {
        try { activeCall?.disconnect() } catch (_: SecurityException) { }
    }

    fun setMuted(muted: Boolean) {
        try { service?.setMuted(muted) } catch (_: SecurityException) { }
    }

    fun setSpeaker(enabled: Boolean) {
        try { service?.setAudioRoute(if (enabled) CallAudioRoute.SPEAKER else CallAudioRoute.EARPIECE) }
        catch (_: SecurityException) { }
    }

    fun callerNumber(): String = activeCall?.details?.handle
        ?.takeIf { it.scheme == "tel" }
        ?.schemeSpecificPart.orEmpty()
}

private object CallAudioRoute {
    const val EARPIECE = CallAudioState.ROUTE_EARPIECE
    const val SPEAKER = CallAudioState.ROUTE_SPEAKER
}

class MikasaInCallService : InCallService() {
    private val callbacks = ConcurrentHashMap<Call, Call.Callback>()

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                CallSession.notifyChanged()
            }
            override fun onDetailsChanged(call: Call, details: Call.Details) {
                CallSession.notifyChanged()
            }
        }
        callbacks[call] = callback
        call.registerCallback(callback)
        CallSession.attach(this, call)
    }

    override fun onCallRemoved(call: Call) {
        callbacks.remove(call)?.let(call::unregisterCallback)
        CallSession.detach(call)
        super.onCallRemoved(call)
    }

    fun openCallScreen(incoming: Boolean) {
        val intent = Intent(this, InCallActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(InCallActivity.EXTRA_INCOMING, incoming)
        }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            // Telecom retains control of the call; the platform dialer remains the fallback.
        }
    }
}
