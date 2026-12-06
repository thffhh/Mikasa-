package com.mikasa.ai.memory

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "memories")
data class MemoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // e.g. "conversation", "preference", "fact", "relationship", "task"
    val content: String,
    val timestamp: Long = System.currentTimeMillis()
)
