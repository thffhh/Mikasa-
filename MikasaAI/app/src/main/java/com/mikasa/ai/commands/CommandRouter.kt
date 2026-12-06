package com.mikasa.ai.commands

import android.content.Context
import com.mikasa.ai.actions.AppLauncher
import com.mikasa.ai.actions.CallManager
import com.mikasa.ai.actions.ContactsHelper
import com.mikasa.ai.actions.MessagingManager
import com.mikasa.ai.actions.YouTubeController
import com.mikasa.ai.ai.AiCommandResponse

class CommandRouter(
    private val context: Context,
    private val onOpenSettings: () -> Unit,
    private val onToggleFloating: () -> Unit
) {

    fun route(response: AiCommandResponse): String {
        return when (response.action.uppercase()) {
            "OPEN_APP" -> {
                val ok = AppLauncher.openAppByName(context, response.target)
                if (ok) response.reply else "${response.target} app nahi mila."
            }
            "PLAY_YOUTUBE" -> {
                val ok = YouTubeController.searchAndPlay(context, response.target)
                if (ok) response.reply else "YouTube open karne mein problem aayi."
            }
            "CALL_CONTACT" -> {
                val number = ContactsHelper.findPhoneNumber(context, response.target)
                if (number != null && CallManager.startCall(context, number)) {
                    "Dialer mein ${response.target} ka number khol diya hai. Review karke call dabaiye."
                } else {
                    "Contact nahi mila. Contacts permission di hai to contact name check kijiye."
                }
            }
            "SEND_MESSAGE" -> {
                val number = ContactsHelper.findPhoneNumber(context, response.target)
                val ok = MessagingManager.openWhatsAppMessage(context, number, response.message)
                if (ok) "WhatsApp mein message draft khol diya hai. Review karke Send dabaiye."
                else "WhatsApp message draft open nahi ho paya."
            }
            "SETTINGS" -> {
                onOpenSettings()
                response.reply
            }
            "FLOATING_MODE" -> {
                onToggleFloating()
                response.reply
            }
            else -> response.reply
        }
    }
}
