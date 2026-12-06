package com.mikasa.ai.actions

import android.content.Context
import android.content.Intent
import android.net.Uri

object MessagingManager {

    fun openWhatsAppMessage(context: Context, phoneNumber: String?, message: String): Boolean {
        return try {
            val cleanNumber = phoneNumber?.replace(Regex("[^0-9+]"), "").orEmpty()
            val encodedMsg = Uri.encode(message)
            val uri = if (cleanNumber.isNotEmpty()) {
                Uri.parse("https://wa.me/$cleanNumber?text=$encodedMsg")
            } else {
                Uri.parse("https://wa.me/?text=$encodedMsg")
            }
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
