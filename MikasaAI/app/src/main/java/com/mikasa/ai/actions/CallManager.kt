package com.mikasa.ai.actions

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens the system dialer with the selected number. The user confirms the outgoing call.
 * Note: Automatic answering of incoming calls requires default-dialer / InCallService
 * privileges on modern Android and cannot be performed silently by a normal app.
 */
object CallManager {

    fun startCall(context: Context, phoneNumber: String): Boolean {
        return try {
            // ACTION_DIAL leaves the final call decision with the user and needs no call permission.
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phoneNumber")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
