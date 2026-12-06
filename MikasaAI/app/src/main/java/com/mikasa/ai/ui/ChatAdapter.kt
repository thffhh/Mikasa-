package com.mikasa.ai.ui

import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

data class ChatMessage(
    val text: String,
    val isUser: Boolean,
    val speaker: String = "MIKASA"
)

class ChatAdapter : RecyclerView.Adapter<ChatAdapter.ViewHolder>() {

    private val items = mutableListOf<ChatMessage>()

    fun addMessage(msg: ChatMessage) {
        items.add(msg)
        notifyItemInserted(items.size - 1)
    }

    fun replaceMessages(messages: List<ChatMessage>) {
        items.clear()
        items.addAll(messages)
        notifyDataSetChanged()
    }

    class ViewHolder(val container: LinearLayout, val textView: TextView) :
        RecyclerView.ViewHolder(container)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val container = LinearLayout(parent.context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(16, 8, 16, 8)
        }
        val tv = TextView(parent.context).apply {
            textSize = 15f
            setPadding(24, 16, 24, 16)
        }
        container.addView(tv)
        return ViewHolder(container, tv)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.textView.text = if (item.isUser) "You: ${item.text}" else "${item.speaker}: ${item.text}"
        holder.container.gravity = if (item.isUser) Gravity.END else Gravity.START
        holder.textView.setTextColor(
            if (item.isUser) Color.parseColor("#E0F7FA") else Color.parseColor("#00E5FF")
        )
        holder.textView.setBackgroundColor(
            if (item.isUser) Color.parseColor("#1A2B4C") else Color.parseColor("#0D1B2A")
        )
    }

    override fun getItemCount(): Int = items.size
}
