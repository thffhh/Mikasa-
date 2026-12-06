package com.mikasa.ai.actions

import android.content.Context
import android.content.Intent
import android.net.Uri

object YouTubeController {

    fun searchAndPlay(context: Context, query: String): Boolean {
        return try {
            val encoded = Uri.encode(query)
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=$encoded")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
